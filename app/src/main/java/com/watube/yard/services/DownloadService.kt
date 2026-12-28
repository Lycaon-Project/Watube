package com.watube.yard.services

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.PendingIntent.FLAG_CANCEL_CURRENT
import android.app.PendingIntent.FLAG_UPDATE_CURRENT
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.SparseBooleanArray
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationCompat.Builder
import androidx.core.app.PendingIntentCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.getSystemService
import androidx.core.util.contains
import androidx.core.util.keyIterator
import androidx.core.util.set
import androidx.core.util.valueIterator
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.watube.yard.WatubeApp.Companion.DOWNLOAD_CHANNEL_NAME
import com.watube.yard.R
import com.watube.yard.api.MediaServiceRepository
import com.watube.yard.api.StreamsCache
import com.watube.yard.api.obj.PipedStream
import com.watube.yard.api.obj.Streams
import com.watube.yard.constants.IntentData
import com.watube.yard.db.DatabaseHolder.Database
import com.watube.yard.db.obj.Download
import com.watube.yard.db.obj.DownloadChapter
import com.watube.yard.db.obj.DownloadItem
import com.watube.yard.enums.FileType
import com.watube.yard.enums.NotificationId
import com.watube.yard.extensions.TAG
import com.watube.yard.extensions.formatAsFileSize
import com.watube.yard.extensions.ignoreErrors
import com.watube.yard.extensions.parcelableExtra
import com.watube.yard.extensions.toLocalDate
import com.watube.yard.extensions.toastFromMainDispatcher
import com.watube.yard.extensions.toastFromMainThread
import com.watube.yard.helpers.DownloadEncryption
import com.watube.yard.helpers.DownloadHelper
import com.watube.yard.helpers.DownloadHelper.getNotificationId
import com.watube.yard.helpers.ErrorMessages
import com.watube.yard.helpers.ImageHelper
import com.watube.yard.helpers.ProxyHelper
import com.watube.yard.helpers.ScreenPrivacy
import com.watube.yard.helpers.NetworkHelper
import com.watube.yard.helpers.PlayerHelper
import com.watube.yard.obj.DownloadStatus
import com.watube.yard.parcelable.DownloadData
import com.watube.yard.receivers.NotificationReceiver
import com.watube.yard.receivers.NotificationReceiver.Companion.ACTION_DOWNLOAD_PAUSE
import com.watube.yard.receivers.NotificationReceiver.Companion.ACTION_DOWNLOAD_RESUME
import com.watube.yard.receivers.NotificationReceiver.Companion.ACTION_DOWNLOAD_STOP
import com.watube.yard.repo.DownloadProgressResult
import com.watube.yard.repo.DownloadProvider
import com.watube.yard.repo.RawByteStreamDownloadProvider
import com.watube.yard.repo.SabrDownloadProvider
import com.watube.yard.ui.activities.MainActivity
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okio.buffer
import okio.sink
import java.net.HttpURLConnection
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.coroutines.cancellation.CancellationException
import kotlin.io.path.createFile
import kotlin.io.path.deleteIfExists
import kotlin.io.path.div
import kotlin.io.path.fileSize

// region Downloads
/**
 * Download service with custom implementation of downloading using [HttpURLConnection].
 */
class DownloadService : LifecycleService() {
    private val binder = LocalBinder()
    private val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val coroutineContext = dispatcher + SupervisorJob()

    private lateinit var notificationManager: NotificationManager
    private lateinit var summaryNotificationBuilder: Builder

    /**
     * Last time the progress notification of a download has been posted to the system,
     * used to avoid one binder call per downloaded chunk.
     */
    private val lastNotificationUpdate = ConcurrentHashMap<Int, Long>()

    /**
     * Maps all currently running downloads to `true`, and all paused or stopped downloads to `false`.
     */
    private val downloadQueue = SparseBooleanArray()
    private val _downloadFlow = MutableSharedFlow<Pair<Int, DownloadStatus>>()
    val downloadFlow: SharedFlow<Pair<Int, DownloadStatus>> = _downloadFlow

    /**
     * Cache that contains all the already-loaded video info.
     */
    private val cachedStreamsInfo: MutableMap<String, Streams> = mutableMapOf()

    override fun onCreate() {
        super.onCreate()
        IS_DOWNLOAD_RUNNING = true
        notifyForeground()
        sendBroadcast(Intent(ACTION_SERVICE_STARTED).setPackage(packageName))
        registerNetworkChangedCallback()
    }

    /**
     * Listen for network changes and pause the download if the network connection becomes metered
     */
    private val networkChangedCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            super.onAvailable(network)

            // pause all downloads when switching to a metered connection
            if (NetworkHelper.isNetworkMetered(this@DownloadService)) {
                for (download in downloadQueue.keyIterator()) {
                    pause(download)
                }
            }
        }
    }

    /**
     * Registered once for the life of the service, then unregistered in [onDestroy]: registering
     * it at each start command, as before, piled up callbacks that each outlived the service.
     * Delivered on the main thread, where the other pause requests (notification actions) arrive
     * too, rather than on Android's own connectivity thread.
     */
    private fun registerNetworkChangedCallback() {
        getSystemService<ConnectivityManager>()
            ?.registerDefaultNetworkCallback(networkChangedCallback, Handler(Looper.getMainLooper()))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val downloadId = intent?.getIntExtra("id", -1)
        when (intent?.action) {
            ACTION_DOWNLOAD_RESUME -> resume(downloadId!!)
            ACTION_DOWNLOAD_PAUSE -> pause(downloadId!!)
            ACTION_DOWNLOAD_STOP -> stop(downloadId!!)
            ACTION_RESUME_ALL -> resumeAll()
        }

        val downloadData = intent?.parcelableExtra<DownloadData>(IntentData.downloadData)
            ?: return START_NOT_STICKY
        val videoId = downloadData.videoId

        lifecycleScope.launch(coroutineContext) {
            val streams = loadStreamsInfo(videoId) ?: return@launch

            storeVideoMetadata(videoId, streams)

            val downloadItems = streams.toDownloadItems(downloadData)
            for (downloadItem in downloadItems) {
                start(downloadItem)
            }
        }

        return START_NOT_STICKY
    }

    private suspend fun loadStreamsInfo(videoId: String): Streams? {
        if (cachedStreamsInfo.contains(videoId))
            return cachedStreamsInfo[videoId]

        val streams = try {
            withContext(Dispatchers.IO) {
                // the sheet (or the player) usually extracted them a moment ago
                StreamsCache.forDownload(videoId)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG(), e.stackTraceToString())
            toastFromMainDispatcher(ErrorMessages.of(e))
            return null
        }

        cachedStreamsInfo[videoId] = streams
        return streams
    }

    private suspend fun storeVideoMetadata(videoId: String, streams: Streams) {
        // the thumbnail tells what was downloaded: it is stored encrypted as well
        val thumbnailTargetPath = DownloadEncryption.encryptedPathOf(
            getDownloadPath(DownloadHelper.THUMBNAIL_DIR, videoId)
        )

        val download = Download(
            videoId,
            streams.title,
            streams.description,
            streams.uploader,
            streams.duration,
            streams.uploadTimestamp?.toLocalDate(),
            thumbnailTargetPath,
            streams.uploaderUrl,
            streams.views,
            streams.likes,
            streams.dislikes,
        )
        Database.downloadDao().insertDownload(download)

        // REPLACE sur "download" ne touche pas downloadChapters (pas de FK) : on repurge
        // les chapitres de la vidéo avant de réécrire la liste courante
        Database.downloadDao().deleteChaptersForVideo(videoId)
        for (chapter in streams.chapters) {
            val downloadChapter = DownloadChapter(
                videoId = videoId,
                name = chapter.title,
                start = chapter.start,
                thumbnailUrl = chapter.image
            )
            Database.downloadDao().insertDownloadChapter(downloadChapter)
        }

        // asynchronously load the remaining metadata
        // this allows the main thread to already start the actual download items (i.e. video/audio)
        // while the thumbnail and SponsorBlock segments are loaded in the background
        coroutineScope {
            launch(Dispatchers.IO) {
                downloadExtraVideoMetadata(videoId, streams.thumbnailUrl, thumbnailTargetPath)
            }
        }
    }

    /**
     * Download the thumbnail and SponsorBlock segments for the given [videoId].
     */
    private suspend fun downloadExtraVideoMetadata(
        videoId: String,
        thumbnailUrl: String,
        thumbnailTargetPath: Path
    ) {
        coroutineScope {
            // SponsorBlock turned off: the video id is not sent to it for downloads either
            if (PlayerHelper.sponsorBlockEnabled) launch {
                val segmentData = try {
                    val categories = PlayerHelper.getSponsorBlockCategories()
                    MediaServiceRepository.instance.getSegments(videoId, categories.map { it.key })
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG(), "failed to download SponsorBlock segments")
                    Log.e(TAG(), e.stackTraceToString())
                    return@launch
                }

                Database.downloadDao().insertSponsorBlockSegments(
                    segmentData.segments.map { it.toDownloadSegment(videoId) }
                )
            }

            launch {
                try {
                    ImageHelper.downloadImage(
                        this@DownloadService,
                        thumbnailUrl,
                        thumbnailTargetPath
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // never log the thumbnail url: it carries the video id
                    Log.e(TAG(), "failed to download the video image")
                }
            }
        }
    }

    /**
     * Download file and emit [DownloadStatus] to the collectors of [downloadFlow]
     * and notification.
     */
    @SuppressLint("UnsafeOptInUsageError")
    private suspend fun selectFormatAndDownloadFile(item: DownloadItem) {
        val streams = loadStreamsInfo(item.videoId) ?: return
        val provider = try {
            downloadProviderFor(item, streams) ?: return
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // an address missing, malformed or refused (a Piped instance supplies them)
            Log.e(TAG(), "no usable stream to download: $e")
            toastFromMainThread("${getString(R.string.download)}: ${getString(R.string.unknown_error)}")
            downloadQueue[item.id] = false
            stopServiceIfDone()
            return
        }
        downloadFile(item, provider)
    }

    /** A provider for [item] with the URLs of a new session, or null when there is none. */
    private suspend fun renewedProviderFor(item: DownloadItem): DownloadProvider? {
        cachedStreamsInfo.remove(item.videoId)
        StreamsCache.remove(item.videoId)
        return try {
            loadStreamsInfo(item.videoId)?.let { downloadProviderFor(item, it) }
        } catch (e: IOException) {
            Log.e(TAG(), "no new session to download from: $e")
            null
        }
    }

    private fun downloadProviderFor(item: DownloadItem, streams: Streams): DownloadProvider? {
        val url = if (item.type == FileType.SUBTITLE) {
            // subtitles are always plain files and don't use SABR
            val subtitle = streams.subtitles.firstOrNull { it.code == item.language } ?: return null
            subtitle.url.orEmpty()
        } else {
            val selectedStream = selectMatchingStream(streams, item) ?: return null
            selectedStream.url?.takeIf { it.startsWith("http") }
                ?: return SabrDownloadProvider(item, streams, selectedStream)
        }
        // the same way as the player: through the proxy of the instance in the pure Piped mode
        val target = ProxyHelper.streamUrl(url) ?: throw IOException("YouTube media held back: no instance proxy")
        return RawByteStreamDownloadProvider(target.toHttpUrl())
    }

    /**
     * Starts and progresses until the download is canceled or finished.
     *
     * You should probably not call this directly, call [selectFormatAndDownloadFile].
     */
    private suspend fun downloadFile(
        item: DownloadItem,
        downloadProvider: DownloadProvider,
    ) {
        var provider = downloadProvider
        var renewalsLeft = MAX_STREAM_RENEWALS
        downloadQueue[item.id] = true
        val notificationBuilder = getNotificationBuilder(item, titleOf(item))
        setResumeNotification(notificationBuilder, item)

        if (!prepareFile(item, notificationBuilder)) {
            downloadQueue[item.id] = false
            stopServiceIfDone()
            return
        }
        val sink = item.path.sink(StandardOpenOption.APPEND).buffer()
        var totalRead = item.path.fileSize()
        var numberOfTries = 0
        var completed = false
        while (downloadQueue[item.id] && !item.isFinished) {
            try {
                when (val result = provider.downloadNextChunk(item, sink)) {
                    DownloadProgressResult.DownloadComplete -> {
                        // still counted as running until encrypted, which keeps the service up
                        completed = true
                        break
                    }
                    DownloadProgressResult.Failed -> {
                        if (numberOfTries < MAX_SEGMENT_RETRIES) {
                            // try to download segment again after a short delay
                            delay(200)
                            numberOfTries++
                        } else if (renewalsLeft > 0) {
                            // YouTube serves some sessions for about a minute of media only: the
                            // rest of the same file is asked to a new one
                            renewalsLeft--
                            numberOfTries = 0
                            val renewed = renewedProviderFor(item)
                            // no answer (offline...): the last tries, then the pause
                            if (renewed == null) renewalsLeft = 0
                            provider = renewed ?: provider
                        } else {
                            setPauseNotification(notificationBuilder, item, false)
                            pause(item.id)
                            break
                        }
                    }
                    is DownloadProgressResult.Progressed -> {
                        numberOfTries = 0
                        totalRead += result.bytes
                        _downloadFlow.emit(
                            item.id to DownloadStatus.Progress(
                                result.bytes,
                                totalRead,
                                item.downloadSize
                            )
                        )
                        updateNotification(notificationBuilder, item, totalRead)
                    }
                }
            } catch (_: CancellationException) {
                break
            } catch (e: Exception) {
                toastFromMainThread("${getString(R.string.download)}: ${e.message}")
                Log.e(this@DownloadService::class.java.name, e.stackTraceToString())
                _downloadFlow.emit(item.id to DownloadStatus.Error(e.message.toString(), e))
                break
            }
        }

        withContext(Dispatchers.IO) {
            sink.flush()
            sink.close()
        }

        // a download complete but not encrypted yet (the app was stopped in between) too
        if (completed || item.isFinished && !DownloadHelper.isStored(this@DownloadService, item.path)) {
            finishDownload(item, notificationBuilder)
        }
        downloadQueue[item.id] = false

        // start the next download if there are any remaining ones enqueued
        startNextEnqueueDownload()

        // explicitly send a pause event if the user paused the download, although it's not yet finished
        if (!item.isFinished) pause(item.id)

        // if no new download was enqueued (i.e. there's no paused/stopped download left),
        // look if any downloads are still running, and if not, stop the service
        stopServiceIfDone()
    }

    private suspend fun startNextEnqueueDownload() {
        for (id in downloadQueue.keyIterator()) {
            if (downloadQueue[id]) continue

            val dbItem = Database.downloadDao().findDownloadItemById(id)
            if (dbItem != null && (dbItem.downloadSize <= 0L || dbItem.path.fileSize() < dbItem.downloadSize)) {
                resume(id)
                return
            }
        }
    }

    private fun updateNotification(
        notificationBuilder: Builder,
        item: DownloadItem,
        totalRead: Long
    ) {
        val notificationId = item.getNotificationId()

        // throttle the notification updates, each one is a call into the system server
        val now = SystemClock.elapsedRealtime()
        if (now - (lastNotificationUpdate[notificationId] ?: 0L) < MIN_NOTIFICATION_UPDATE_INTERVAL) {
            return
        }
        lastNotificationUpdate[notificationId] = now

        notificationBuilder
            .setContentText(
                totalRead.formatAsFileSize(this) + " / " +
                        item.downloadSize.formatAsFileSize(this)
            )

        val downloadSize = item.downloadSize
        when {
            downloadSize <= 0L -> notificationBuilder.setProgress(0, 0, true)
            // the notification progress is int based, use percentages for huge files
            downloadSize <= Int.MAX_VALUE -> notificationBuilder.setProgress(
                downloadSize.toInt(),
                totalRead.coerceIn(0L, downloadSize).toInt(),
                false
            )

            else -> notificationBuilder.setProgress(
                100,
                ((totalRead * 100) / downloadSize).coerceIn(0L, 100L).toInt(),
                false
            )
        }

        notificationManager.notify(
            notificationId,
            notificationBuilder.build()
        )
    }

    /**
     * Returns true if the current amount of downloads is still less than the maximum amount of
     * concurrent downloads.
     */
    private fun mayStartNewDownload(): Boolean {
        val downloadCount = downloadQueue.valueIterator().asSequence().count { it }
        return downloadCount < DownloadHelper.MAX_CONCURRENT_DOWNLOADS
    }

    /**
     * Initiate download [Job] using [DownloadItem] by creating file according to [FileType]
     * for the requested file.
     */
    private fun start(item: DownloadItem) {
        // written in private storage while it runs, encrypted into place once complete
        item.path = DownloadHelper.resolveDownloadPath(
            DownloadHelper.getPartialDownloadDir(this, DownloadHelper.directoryOf(item.type)),
            item.fileName
        ).apply { deleteIfExists() }.createFile()

        lifecycleScope.launch(coroutineContext) {
            item.id = Database.downloadDao().insertDownloadItem(item).toInt()

            if (mayStartNewDownload()) {
                selectFormatAndDownloadFile(item)
            } else {
                pause(item.id)
            }
        }
    }

    /**
     * Resume download which may have been paused.
     */
    fun resume(id: Int) {
        // If file is already downloading then avoid new download job.
        if (downloadQueue[id]) return

        if (!mayStartNewDownload()) {
            toastFromMainThread(getString(R.string.concurrent_downloads_limit_reached))
            lifecycleScope.launch(coroutineContext) {
                _downloadFlow.emit(id to DownloadStatus.Paused)
            }
            return
        }

        lifecycleScope.launch(coroutineContext) {
            val file = Database.downloadDao().findDownloadItemById(id) ?: return@launch
            selectFormatAndDownloadFile(file)
        }
    }

    /**
     * Pause downloading job for given [id]. If no downloads are active, stop the service.
     */
    fun pause(id: Int) {
        downloadQueue[id] = false

        lifecycleScope.launch(coroutineContext) {
            _downloadFlow.emit(id to DownloadStatus.Paused)
        }

        stopServiceIfDone()
    }

    /**
     * Resume all downloads: Queue them all, then fill empty slots.
     */
    private fun resumeAll() {
        lifecycleScope.launch(coroutineContext) {
            val incompleteItems = withContext(Dispatchers.IO) {
                Database.downloadDao().getAll()
                    .flatMap { it.downloadItems }
                    .filter { !it.isFinished }
            }

            incompleteItems.forEach {
                if (!downloadQueue.contains(it.id)) {
                    downloadQueue.put(it.id, false)
                }
            }

            val current = downloadQueue.valueIterator().asSequence().count { it }
            val slotsToFill = DownloadHelper.MAX_CONCURRENT_DOWNLOADS - current

            if (slotsToFill > 0) {
                val candidates = incompleteItems.filter { !downloadQueue[it.id] }
                    .take(slotsToFill)

                candidates.forEach { item ->
                    launch {
                        selectFormatAndDownloadFile(item)
                    }
                }
            }
        }
    }

    /**
     * Stop downloading job for given [id]. If no downloads are active, stop the service.
     */
    private fun stop(id: Int) = lifecycleScope.launch(coroutineContext) {
        downloadQueue[id] = false
        // the part already received goes too; an encryption under way is waited for, then
        // its encrypted copy is deleted (it is never left behind, nor announced complete)
        val item = withContext(Dispatchers.IO) { DownloadHelper.discardDownloadItem(id) }
        _downloadFlow.emit(id to DownloadStatus.Stopped)
        item?.let { notificationManager.cancel(it.getNotificationId()) }
        stopServiceIfDone()
    }

    /**
     * Stop service if no downloads are active
     */
    private fun stopServiceIfDone() {
        if (downloadQueue.valueIterator().asSequence().none { it }) {
            ServiceCompat.stopForeground(this@DownloadService, ServiceCompat.STOP_FOREGROUND_DETACH)
            sendBroadcast(Intent(ACTION_SERVICE_STOPPED).setPackage(packageName))
            stopSelf()
        }
    }

    private fun selectMatchingStream(streams: Streams, item: DownloadItem): PipedStream? {
        val stream = when (item.type) {
            FileType.AUDIO -> streams.audioStreams
            FileType.VIDEO -> streams.videoStreams
            FileType.SUBTITLE -> null
        }
        return stream?.find {
            it.format == item.format && it.quality == item.quality && it.audioTrackLocale == item.language
        }
    }

    /**
     * Check whether the file downloading or not.
     */
    fun isDownloading(id: Int): Boolean {
        return downloadQueue[id]
    }

    private fun notifyForeground() {
        notificationManager = getSystemService()!!

        summaryNotificationBuilder = Builder(this, DOWNLOAD_CHANNEL_NAME)
            .setSmallIcon(R.drawable.ic_launcher_lockscreen)
            .setContentTitle(getString(R.string.downloading))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setGroup(DOWNLOAD_NOTIFICATION_GROUP)
            .setVisibility(ScreenPrivacy.lockScreenVisibility)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
            .setGroupSummary(true)

        ServiceCompat.startForeground(
            this, NotificationId.DOWNLOAD_IN_PROGRESS.id, summaryNotificationBuilder.build(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
    }

    /** The video's title, stored before its files are downloaded; the file name without it. */
    private suspend fun titleOf(item: DownloadItem): String =
        Database.downloadDao().findById(item.videoId)?.download?.title
            ?.takeIf { it.isNotBlank() } ?: item.fileName

    /** What the file holds, in words: shown beside the app's name, above the title. */
    private fun typeLabel(type: FileType): String = getString(
        when (type) {
            FileType.AUDIO -> R.string.download_audio_only
            FileType.VIDEO -> R.string.video
            FileType.SUBTITLE -> R.string.captions
        }
    )

    private fun getNotificationBuilder(item: DownloadItem, title: String): Builder {
        val intent = Intent(this@DownloadService, MainActivity::class.java)
            .putExtra(IntentData.OPEN_DOWNLOADS, true)
        val activityIntent = PendingIntentCompat
            .getActivity(this@DownloadService, 0, intent, FLAG_CANCEL_CURRENT, false)

        return Builder(this, DOWNLOAD_CHANNEL_NAME)
            .setContentTitle(title)
            .setSubText(typeLabel(item.type))
            .setProgress(0, 0, true)
            .setOngoing(true)
            .setContentIntent(activityIntent)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
            .setGroup(DOWNLOAD_NOTIFICATION_GROUP)
            // the file name is the video title
            .setVisibility(ScreenPrivacy.lockScreenVisibility)
    }

    private fun setResumeNotification(
        notificationBuilder: Builder,
        item: DownloadItem
    ) {
        notificationBuilder
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setWhen(System.currentTimeMillis())
            .setOngoing(true)
            .clearActions()
            .addAction(getPauseAction(item.id))
            .addAction(getStopAction(item.id))

        notificationManager.notify(item.getNotificationId(), notificationBuilder.build())
    }

    private fun setPauseNotification(
        notificationBuilder: Builder,
        item: DownloadItem,
        isCompleted: Boolean = false
    ) {
        notificationBuilder
            .setProgress(0, 0, false)
            .setOngoing(false)
            .clearActions()

        if (isCompleted) {
            notificationBuilder
                .setSmallIcon(R.drawable.ic_done)
                .setContentText(getString(R.string.download_completed))
        } else {
            notificationBuilder
                .setSmallIcon(R.drawable.ic_pause)
                .setContentText(getString(R.string.download_paused))
                .addAction(getResumeAction(item.id))
                .addAction(getStopAction(item.id))
        }
        notificationManager.notify(item.getNotificationId(), notificationBuilder.build())
    }

    private fun getResumeAction(id: Int): NotificationCompat.Action {
        val intent = Intent(this, NotificationReceiver::class.java)
            .setAction(ACTION_DOWNLOAD_RESUME)
            .putExtra("id", id)

        return NotificationCompat.Action.Builder(
            R.drawable.ic_play,
            getString(R.string.resume),
            PendingIntentCompat.getBroadcast(this, id, intent, FLAG_UPDATE_CURRENT, false)
        ).build()
    }

    private fun getPauseAction(id: Int): NotificationCompat.Action {
        val intent = Intent(this, NotificationReceiver::class.java)
            .setAction(ACTION_DOWNLOAD_PAUSE)
            .putExtra("id", id)

        return NotificationCompat.Action.Builder(
            R.drawable.ic_pause,
            getString(R.string.pause),
            PendingIntentCompat.getBroadcast(this, id, intent, FLAG_UPDATE_CURRENT, false)
        ).build()
    }

    private fun getStopAction(id: Int): NotificationCompat.Action {
        val intent = Intent(this, NotificationReceiver::class.java).apply {
            action = ACTION_DOWNLOAD_STOP
            putExtra("id", id)
        }

        // the request code must differ from the one of the pause/resume action
        val requestCode = Int.MAX_VALUE / 2 - id
        return NotificationCompat.Action.Builder(
            R.drawable.ic_stop,
            getString(R.string.stop),
            PendingIntentCompat.getBroadcast(this, requestCode, intent, FLAG_UPDATE_CURRENT, false)
        ).build()
    }

    /**
     * Brings the file of [item] where a running download is written (see
     * DownloadHelper.moveToPartialDir). False when the download does not go on: stopped,
     * complete already, or the file could not be moved (left where it is, nothing is lost).
     */
    private suspend fun prepareFile(item: DownloadItem, notificationBuilder: Builder): Boolean {
        val goesOn = try {
            withContext(Dispatchers.IO) { DownloadHelper.moveToPartialDir(this@DownloadService, item) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG(), "Could not move the download in progress", e)
            toastFromMainThread(
                if (e is DownloadHelper.NotEnoughSpaceException) {
                    getString(R.string.download_no_space)
                } else {
                    "${getString(R.string.download)}: ${e.message}"
                }
            )
            setPauseNotification(notificationBuilder, item, false)
            _downloadFlow.emit(item.id to DownloadStatus.Error(e.message.toString(), e))
            return false
        }
        if (!goesOn) {
            if (DownloadHelper.isStored(this, item.path)) {
                setPauseNotification(notificationBuilder, item, true)
                _downloadFlow.emit(item.id to DownloadStatus.Completed)
            } else {
                notificationManager.cancel(item.getNotificationId())
            }
        }
        return goesOn
    }

    /**
     * Encrypts a complete download into its place among the downloads (see
     * DownloadHelper.encryptInPlace), then announces it: it can be played right away.
     */
    private suspend fun finishDownload(item: DownloadItem, notificationBuilder: Builder) {
        try {
            withContext(Dispatchers.IO) {
                DownloadHelper.encryptInPlace(this@DownloadService, item) {
                    setPauseNotification(notificationBuilder, item, true)
                    _downloadFlow.emit(item.id to DownloadStatus.Completed)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: DownloadHelper.NotEnoughSpaceException) {
            // kept as it is and encrypted on a later start, once room was made
            toastFromMainThread(getString(R.string.download_encrypt_no_space))
            setPauseNotification(notificationBuilder, item, false)
            _downloadFlow.emit(item.id to DownloadStatus.Error(e.message.toString(), e))
        } catch (e: Exception) {
            Log.e(TAG(), "Could not encrypt the finished download", e)
            setPauseNotification(notificationBuilder, item, false)
            _downloadFlow.emit(item.id to DownloadStatus.Error(e.message.toString(), e))
        }
    }

    /**
     * Get a [Path] from the corresponding download directory and the file name
     */
    private fun getDownloadPath(directory: String, fileName: String): Path {
        return DownloadHelper.resolveDownloadPath(
            DownloadHelper.getDownloadDir(this, directory),
            fileName
        )
    }

    override fun onDestroy() {
        ignoreErrors {
            getSystemService<ConnectivityManager>()
                ?.unregisterNetworkCallback(networkChangedCallback)
        }
        downloadQueue.clear()
        IS_DOWNLOAD_RUNNING = false
        sendBroadcast(Intent(ACTION_SERVICE_STOPPED).setPackage(packageName))
        super.onDestroy()
    }

    override fun onBind(intent: Intent): IBinder {
        super.onBind(intent)
        intent.getIntArrayExtra("ids")?.forEach { resume(it) }
        return binder
    }

    inner class LocalBinder : Binder() {
        fun getService(): DownloadService = this@DownloadService
    }

    companion object {
        private const val DOWNLOAD_NOTIFICATION_GROUP = "download_notification_group"
        const val ACTION_SERVICE_STARTED =
            "com.watube.yard.services.DownloadService.ACTION_SERVICE_STARTED"
        const val ACTION_SERVICE_STOPPED =
            "com.watube.yard.services.DownloadService.ACTION_SERVICE_STOPPED"
        const val ACTION_RESUME_ALL =
            "com.watube.yard.services.DownloadService.ACTION_RESUME_ALL"

        private const val MAX_SEGMENT_RETRIES = 3

        /** Sessions asked again during one download. */
        private const val MAX_STREAM_RENEWALS = 3

        /** minimal delay between two progress notifications of the same download */
        private const val MIN_NOTIFICATION_UPDATE_INTERVAL = 500L
        var IS_DOWNLOAD_RUNNING = false
            private set
    }
}
// endregion
