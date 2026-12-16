package com.watube.yard.services

import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.getSystemService
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.watube.yard.WatubeApp.Companion.PLAYLIST_DOWNLOAD_ENQUEUE_CHANNEL_NAME
import com.watube.yard.R
import com.watube.yard.api.MediaServiceRepository
import com.watube.yard.api.PlaylistsHelper
import com.watube.yard.api.StreamsCache
import com.watube.yard.api.obj.Playlist
import com.watube.yard.api.obj.PipedStream
import com.watube.yard.api.obj.StreamItem
import com.watube.yard.constants.IntentData
import com.watube.yard.db.DatabaseHolder
import com.watube.yard.db.obj.DownloadPlaylist
import com.watube.yard.db.obj.DownloadPlaylistVideosCrossRef
import com.watube.yard.enums.NotificationId
import com.watube.yard.enums.PlaylistType
import com.watube.yard.extensions.TAG
import com.watube.yard.extensions.getWhileDigit
import com.watube.yard.extensions.serializableExtra
import com.watube.yard.extensions.toID
import com.watube.yard.extensions.toastFromMainDispatcher
import com.watube.yard.helpers.DownloadEncryption
import com.watube.yard.helpers.DownloadHelper
import com.watube.yard.helpers.ErrorMessages
import com.watube.yard.helpers.ImageHelper
import com.watube.yard.helpers.ScreenPrivacy
import com.watube.yard.parcelable.DownloadData
import com.watube.yard.util.PlaylistPages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.nio.file.Path

// region Downloads
class PlaylistDownloadEnqueueService : LifecycleService() {
    private lateinit var nManager: NotificationManager

    private lateinit var playlistId: String
    private lateinit var playlistType: PlaylistType
    private var playlistName: String? = null
    private var maxVideoQuality: Int? = null
    private var maxAudioQuality: Int? = null
    private var audioLanguage: String? = null
    private var captionLanguage: String? = null
    private var amountOfVideos = 0
    private var amountOfVideosDone = 0

    override fun onCreate() {
        super.onCreate()

        ServiceCompat.startForeground(
            this,
            NotificationId.ENQUEUE_PLAYLIST_DOWNLOAD.id,
            buildNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        nManager = getSystemService()!!

        playlistId = intent!!.getStringExtra(IntentData.playlistId)!!
        playlistName = intent.getStringExtra(IntentData.playlistName)!!
        playlistType = intent.serializableExtra(IntentData.playlistType)!!
        maxVideoQuality = intent.getIntExtra(IntentData.maxVideoQuality, 0).takeIf { it != 0 }
        maxAudioQuality = intent.getIntExtra(IntentData.maxAudioQuality, 0).takeIf { it != 0 }
        captionLanguage = intent.getStringExtra(IntentData.captionLanguage)
        audioLanguage = intent.getStringExtra(IntentData.audioLanguage)

        nManager.notify(NotificationId.ENQUEUE_PLAYLIST_DOWNLOAD.id, buildNotification())

        // the videos ticked in the download sheet, in playlist order; absent means all of them
        val chosenIds = intent.getStringArrayListExtra(IntentData.videoIds)

        lifecycleScope.launch(Dispatchers.IO) {
            if (chosenIds != null) {
                enqueueChosenVideos(chosenIds)
            } else if (playlistType != PlaylistType.PUBLIC) {
                enqueuePrivatePlaylist()
            } else {
                enqueuePublicPlaylist()
            }
        }

        return super.onStartCommand(intent, flags, startId)
    }

    private fun buildNotification(): Notification {
        return NotificationCompat.Builder(this, PLAYLIST_DOWNLOAD_ENQUEUE_CHANNEL_NAME)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(
                getString(R.string.enqueueing_playlist_download, playlistName ?: "...")
            )
            .setProgress(amountOfVideos, amountOfVideosDone, false)
            .setOnlyAlertOnce(true)
            // the title carries the playlist name
            .setVisibility(ScreenPrivacy.lockScreenVisibility)
            .build()
    }

    private suspend fun enqueuePrivatePlaylist() {
        val playlist = try {
            PlaylistsHelper.getPlaylist(playlistId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            toastFromMainDispatcher(ErrorMessages.of(e))
            stopSelf()
            return
        }
        amountOfVideos = playlist.videos
        enqueueStreams(playlistId, playlist.relatedStreams)
    }

    /**
     * Only the videos ticked in the sheet: no paging through the playlist again, the sheet
     * already did it. A public playlist still gets its name, description and cover saved.
     */
    private suspend fun enqueueChosenVideos(videoIds: List<String>) {
        if (playlistType == PlaylistType.PUBLIC) {
            val playlist = try {
                MediaServiceRepository.instance.getPlaylist(playlistId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toastFromMainDispatcher(ErrorMessages.of(e))
                stopSelf()
                return
            }
            savePlaylistInfo(playlist)
        }
        amountOfVideos = videoIds.size
        enqueueVideoIds(playlistId, videoIds)
    }

    private suspend fun enqueuePublicPlaylist() {
        val playlist = try {
            MediaServiceRepository.instance.getPlaylist(playlistId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            toastFromMainDispatcher(ErrorMessages.of(e))
            stopSelf()
            return
        }
        savePlaylistInfo(playlist)

        amountOfVideos = playlist.videos
        enqueueStreams(playlistId, playlist.relatedStreams)

        var nextPage = playlist.nextpage
        // retry each api call once when fetching next pages to increase success chances
        var alreadyRetriedOnce = false

        // an instance that always announces another page must not keep the service running
        val requestedPages = mutableSetOf<String>()

        while (nextPage != null && requestedPages.size < PlaylistPages.MAX_PAGES) {
            if (!alreadyRetriedOnce && !requestedPages.add(nextPage)) break
            val playlistPage = runCatching {
                MediaServiceRepository.instance.getPlaylistNextPage(playlistId, nextPage)
            }.getOrNull()

            if (playlistPage == null && alreadyRetriedOnce) {
                toastFromMainDispatcher(R.string.unknown_error)
                stopSelf()
                return
            }

            if (playlistPage == null) {
                // retry if previous attempt failed
                alreadyRetriedOnce = true
                continue
            }

            alreadyRetriedOnce = false
            enqueueStreams(playlistId, playlistPage.relatedStreams)
            nextPage = playlistPage.nextpage
        }
    }

    /** The playlist itself (name, description, cover) for the Downloads screen. */
    private suspend fun savePlaylistInfo(playlist: Playlist) {
        // stored encrypted, like every download (see DownloadEncryption)
        val thumbnailPath = DownloadEncryption.encryptedPathOf(
            getDownloadPath(DownloadHelper.PLAYLIST_THUMBNAIL_DIR, playlistId)
        )
        CoroutineScope(Dispatchers.IO).launch {
            val url = playlist.thumbnailUrl ?: return@launch
            // a missing cover must not bring the app down: the playlist is saved without one
            try {
                ImageHelper.downloadImage(this@PlaylistDownloadEnqueueService, url, thumbnailPath)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG(), "Failed to save the playlist thumbnail", e)
            }
        }

        DatabaseHolder.Database.downloadDao().insertPlaylist(
            DownloadPlaylist(
                playlistId = playlistId,
                title = playlist.name.orEmpty(),
                description = playlist.description,
                thumbnailPath = thumbnailPath,
            )
        )
    }

    private suspend fun enqueueStreams(playlistId: String, streams: List<StreamItem>) =
        enqueueVideoIds(playlistId, streams.mapNotNull { it.url?.toID() })

    private suspend fun enqueueVideoIds(playlistId: String, videoIds: List<String>) {
        nManager.notify(NotificationId.ENQUEUE_PLAYLIST_DOWNLOAD.id, buildNotification())

        for (videoId in videoIds) {
            // link the playlist to the video, so that we can later query all videos contained in the playlist
            DatabaseHolder.Database.downloadDao().insertPlaylistVideoConnection(
                DownloadPlaylistVideosCrossRef(
                    videoId = videoId,
                    playlistId = playlistId
                )
            )

            // only download videos that have not been downloaded before
            if (!DatabaseHolder.Database.downloadDao().exists(videoId)) {
                // the download service then finds these streams in the cache: one extraction
                val videoInfo = runCatching {
                    StreamsCache.forDownload(videoId)
                }.getOrNull()

                if (videoInfo != null) {
                    val videoStream = getStream(videoInfo.videoStreams, maxVideoQuality)
                    val audioStream = getStream(videoInfo.audioStreams, maxAudioQuality)

                    val downloadData = DownloadData(
                        videoId = videoId,
                        videoFormat = videoStream?.format,
                        videoQuality = videoStream?.quality,
                        audioFormat = audioStream?.format,
                        audioQuality = audioStream?.quality,
                        audioLanguage = audioLanguage.takeIf {
                            videoInfo.audioStreams.any { it.audioTrackLocale == audioLanguage }
                        },
                        subtitleCode = captionLanguage.takeIf {
                            videoInfo.subtitles.any { it.code == captionLanguage }
                        }
                    )
                    DownloadHelper.startDownloadService(this, downloadData)
                }
            }
            // TODO: inform the user if an already downloaded video has been skipped

            amountOfVideosDone++
            nManager.notify(NotificationId.ENQUEUE_PLAYLIST_DOWNLOAD.id, buildNotification())
        }

        if (amountOfVideos == amountOfVideosDone) stopSelf()
    }

    private fun getStream(streams: List<PipedStream>, maxQuality: Int?): PipedStream? {
        val maxStreamQuality = maxQuality ?: return null

        // sort streams by their quality/bitrate
        val sortedStreams = streams
            .sortedBy { it.quality.getWhileDigit() }

        // return the last item below the maximum quality - or if there's none - the stream with
        // the lowest quality available
        return sortedStreams
            .lastOrNull { (it.quality.getWhileDigit() ?: Int.MAX_VALUE) <= maxStreamQuality }
            ?: sortedStreams.firstOrNull()
    }

    @Suppress("SameParameterValue")
    private fun getDownloadPath(directory: String, fileName: String): Path {
        return DownloadHelper.resolveDownloadPath(
            DownloadHelper.getDownloadDir(this, directory),
            fileName
        )
    }

    override fun onDestroy() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()

        super.onDestroy()
    }
}
// endregion
