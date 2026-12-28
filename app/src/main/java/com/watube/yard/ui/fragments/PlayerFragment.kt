package com.watube.yard.ui.fragments

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.graphics.Outline
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.Surface
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams
import android.view.ViewOutlineProvider
import android.view.animation.PathInterpolator
import androidx.activity.BackEventCompat
import androidx.activity.ComponentDialog
import androidx.activity.OnBackPressedCallback
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.trackPipAnimationHintView
import androidx.constraintlayout.motion.widget.MotionLayout
import androidx.constraintlayout.motion.widget.TransitionAdapter
import androidx.core.animation.doOnEnd
import androidx.core.content.ContextCompat
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.getSystemService
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toDrawable
import androidx.core.net.toUri
import androidx.core.os.postDelayed
import androidx.core.view.doOnLayout
import androidx.core.view.isGone
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.commit
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.session.MediaController
import androidx.recyclerview.widget.LinearLayoutManager
import com.watube.yard.R
import com.watube.yard.api.JsonHelper
import com.watube.yard.api.obj.ChapterSegment
import com.watube.yard.api.obj.Segment
import com.watube.yard.api.obj.Streams
import com.watube.yard.compat.PictureInPictureCompat
import com.watube.yard.compat.PictureInPictureParamsCompat
import com.watube.yard.compat.ProposedRotationListener
import com.watube.yard.constants.IntentData
import com.watube.yard.databinding.FragmentPlayerBinding
import com.watube.yard.db.DatabaseHolder
import com.watube.yard.enums.FileType
import com.watube.yard.enums.PlayerCommand
import com.watube.yard.cast.CastTarget
import com.watube.yard.cast.Stolm
import com.watube.yard.cast.StolmPlayer.Companion.isRemote
import com.watube.yard.databinding.StolmOverlayBinding
import com.watube.yard.ui.sheets.StolmSheet
import androidx.core.view.ViewCompat
import com.watube.yard.enums.PlayerEvent
import com.watube.yard.enums.SbSkipOptions
import com.watube.yard.enums.ShareObjectType
import com.watube.yard.extensions.formatShort
import com.watube.yard.extensions.navigateVideo
import com.watube.yard.extensions.parcelable
import com.watube.yard.extensions.serializableExtra
import com.watube.yard.extensions.toID
import com.watube.yard.extensions.toastFromMainThread
import com.watube.yard.extensions.togglePlayPauseState
import com.watube.yard.extensions.updateIfChanged
import com.watube.yard.helpers.BackgroundHelper
import com.watube.yard.helpers.DownloadHelper
import com.watube.yard.helpers.ImageHelper
import com.watube.yard.helpers.IntentHelper
import com.watube.yard.helpers.NavigationHelper
import com.watube.yard.helpers.PlayerHelper
import com.watube.yard.helpers.PlayerHelper.getCurrentSegment
import com.watube.yard.helpers.ScreenPrivacy
import com.watube.yard.helpers.ThemeHelper
import com.watube.yard.helpers.WindowHelper
import com.watube.yard.obj.ShareData
import com.watube.yard.obj.VideoResolution
import com.watube.yard.parcelable.PlayerData
import com.watube.yard.player.SabrAttestationException
import com.watube.yard.services.AbstractPlayerService
import com.watube.yard.services.OfflinePlayerService
import com.watube.yard.services.OnlinePlayerService
import com.watube.yard.ui.activities.AbstractPlayerHostActivity
import com.watube.yard.ui.activities.NoInternetActivity
import com.watube.yard.ui.adapters.VideoCardsAdapter
import com.watube.yard.ui.base.BaseActivity
import com.watube.yard.ui.dialogs.AddToPlaylistDialog
import com.watube.yard.ui.dialogs.PlayOfflineDialog
import com.watube.yard.ui.dialogs.ShareDialog
import com.watube.yard.ui.extensions.animateDown
import com.watube.yard.ui.extensions.getSystemInsets
import com.watube.yard.ui.extensions.preferLowFrameRate
import com.watube.yard.ui.extensions.setOnBackPressed
import com.watube.yard.ui.extensions.setupSubscriptionButton
import com.watube.yard.ui.interfaces.CustomPlayerCallback
import com.watube.yard.ui.interfaces.TimeFrameReceiver
import com.watube.yard.ui.listeners.SeekbarPreviewListener
import com.watube.yard.ui.models.ChaptersViewModel
import com.watube.yard.ui.models.CommentsViewModel
import com.watube.yard.ui.models.CommonPlayerViewModel
import com.watube.yard.ui.models.PlayerViewModel
import com.watube.yard.ui.sheets.CommentsSheet
import com.watube.yard.ui.sheets.ExternalLinkSheet
import com.watube.yard.ui.sheets.PlayingQueueSheet
import com.watube.yard.ui.tools.SleepTimer
import com.watube.yard.ui.views.Efecto
import com.watube.yard.ui.views.PlayerAmbience
import com.watube.yard.ui.views.VideoReturnFrame
import com.watube.yard.util.ExternalLink
import com.watube.yard.util.OfflineTimeFrameReceiver
import com.watube.yard.util.OnlineTimeFrameReceiver
import com.watube.yard.util.PlayingQueue
import com.watube.yard.util.TextUtils
import com.watube.yard.util.TextUtils.toTimeInSeconds
import com.google.android.material.snackbar.Snackbar
import com.watube.yard.extensions.ignoreErrors
import java.text.NumberFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.io.path.exists
import kotlin.math.absoluteValue
import kotlin.math.roundToInt

// region Fullscreen
/** Time given to a restored orientation request to rotate the activity before re-checking */
private const val ORIENTATION_SETTLE_DELAY_MS = 1000L

/** Continuity animation between the page and fullscreen (Material 3 medium duration) */
private const val FULLSCREEN_TRANSITION_MS = 300L

/** Refresh of the mini player's progress bar while it plays */
private const val MINI_PROGRESS_TICK_MS = 500L
// endregion

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerFragment : Fragment(R.layout.fragment_player), CustomPlayerCallback {
    // region Video Player
    private var _binding: FragmentPlayerBinding? = null

    private val commonPlayerViewModel: CommonPlayerViewModel by activityViewModels()
    private val viewModel: PlayerViewModel by viewModels()
    // endregion

    // region Comments
    private val commentsViewModel: CommentsViewModel by activityViewModels()

    private fun dismissCommentsSheet() {
        childFragmentManager.fragments
            .filterIsInstance<CommentsSheet>()
            .firstOrNull()
            ?.dismiss()
    }
    // endregion

    // region Chapters
    private val chaptersViewModel: ChaptersViewModel by activityViewModels()
    // endregion

    // region Video Player
    private var playlistId: String? = null
    private var channelId: String? = null
    var isOffline: Boolean = false
        private set

    private val handler = Handler(Looper.getMainLooper())

    /** True once this screen released its own controller (rotation, switch to audio). */
    private var controllerReleasedHere = false
    // endregion

    // region Seekbar Preview
    private var seekBarPreviewListener: SeekbarPreviewListener? = null

    /** Feeds [seekBarPreviewListener]: an offline one keeps the downloaded file open. */
    private var previewFrameReceiver: TimeFrameReceiver? = null

    private fun releasePreviewFrames() {
        previewFrameReceiver?.release()
        previewFrameReceiver = null
    }

    private suspend fun getTimeFrameReceiver(): TimeFrameReceiver? = withContext(Dispatchers.IO) {
        return@withContext if (isOffline) {
            if (!::videoId.isInitialized) return@withContext null

            val downloadItems =
                DatabaseHolder.Database.downloadDao().getDownloadById(videoId)?.downloadItems
            downloadItems?.firstOrNull { it.path.exists() && it.type == FileType.VIDEO }?.path?.let {
                OfflineTimeFrameReceiver(requireContext(), it)
            }
        } else {
            if (!::streams.isInitialized) return@withContext null

            OnlineTimeFrameReceiver(requireContext(), streams.previewFrames)
        }
    }
    // endregion

    // region Picture-in-Picture
    private var closedVideo = false
    // endregion

    // region Related Videos
    /** la liste des vidéos associées est elle affichée sous la feuille ? (titre « À suivre ») */
    private var hasRelatedStreams = false

    private suspend fun showRelatedStreams() {
        if (!PlayerHelper.relatedStreamsEnabled) return

        val relatedStreams = if (isOffline) {
            withContext(Dispatchers.IO) {
                DatabaseHolder.Database.downloadDao().getAll()
                    .filter { it.download.videoId != videoId }
                    .map { it.download.toStreamItem() }
            }
        } else {
            streams.relatedStreams.filter { !it.title.isNullOrBlank() }
        }

        withContext(Dispatchers.Main) {
            val binding = _binding ?: return@withContext
            val relatedLayoutManager = binding.relatedRecView.layoutManager as LinearLayoutManager

            hasRelatedStreams = relatedStreams.isNotEmpty()
            binding.watubeNextTitle.isInvisible =
                !hasRelatedStreams || !binding.descriptionLayout.isVisible

            binding.relatedRecView.adapter = VideoCardsAdapter(
                columnWidthDp = if (relatedLayoutManager.orientation == LinearLayoutManager.HORIZONTAL) 250f else null
            ).also { adapter ->
                adapter.submitList(relatedStreams)
            }
        }
    }
    // endregion

    // region Playback Options
    /** format de la vitesse de lecture affiché par la pastille flottante (1,5× / 1.5x) */
    private val speedFormat = NumberFormat.getNumberInstance().apply {
        isGroupingUsed = false
        maximumFractionDigits = 2
    }

    /**
     * The video [setPlayerDefaults] last ran for. The same video loaded again (a cast following a
     * new quality or audio track, a recovered error) keeps the tracks chosen on it: they used to be
     * reset to the defaults, the TV falling back to automatic quality after each choice.
     */
    private var defaultsVideoId: String? = null

    private fun setPlayerDefaults() {
        if (!::playerController.isInitialized) return

        playerControlsBinding.exoProgress.clearSegments()
        playerControlsBinding.sbToggle.isGone = true

        commentsViewModel.reset()

        hideSkipButton()

        val currentVideoId = if (::videoId.isInitialized) videoId else null
        if (currentVideoId != null && currentVideoId == defaultsVideoId) return
        defaultsVideoId = currentVideoId

        playerController.sendCustomCommand(
            AbstractPlayerService.runPlayerActionCommand,
            Bundle().apply {
                putInt(PlayerCommand.SET_AUDIO_ROLE_FLAGS.name, C.ROLE_FLAG_MAIN)
            }
        )

        setAutoPlayCountdownEnabled(PlayerHelper.autoPlayCountdown)

        binding.player.updateCurrentSubtitle(viewModel.currentCaptionId)

        binding.player.setToDefaultResolution()

        if (streams.category == Streams.CATEGORY_MUSIC) {
            playerController.setPlaybackSpeed(1f)
        }
    }

    /** Met à jour les pastilles flottantes du contrôleur : chapitre, vitesse de lecture, qualité. */
    private fun updateOverlayChips() {
        if (_binding == null || !::playerController.isInitialized) return
        val controls = playerControlsBinding

        val chapters = chaptersViewModel.chapters
        if (chapters.isEmpty()) {
            controls.watubeChapterChip.isGone = true
        } else {
            val index = (chaptersViewModel.currentChapterIndex.value ?: 0)
                .coerceIn(0, chapters.size - 1)
            controls.watubeChapterChip.isVisible = true
            controls.watubeChapterChip.text =
                getString(R.string.player_chapter_chip, index + 1, chapters.size)
        }

        controls.watubeSpeedChip.isVisible = true
        controls.watubeSpeedChip.text = getString(
            R.string.player_speed_chip,
            speedFormat.format(playerController.playbackParameters.speed.toDouble())
        )

        val videoHeight = playerController.videoSize.height
        controls.watubeQualityChip.isVisible = videoHeight > 0
        if (videoHeight > 0) {
            controls.watubeQualityChip.text =
                getString(
                    R.string.player_quality_chip,
                    VideoResolution.snapToStandardHeight(videoHeight)
                )
        }
    }
    // endregion

    // region Autoplay
    private var autoPlayCountdownEnabled = PlayerHelper.autoPlayCountdown

    private fun setAutoPlayCountdownEnabled(enabled: Boolean) {
        if (!::playerController.isInitialized) return

        this.autoPlayCountdownEnabled = enabled

        playerController.sendCustomCommand(
            AbstractPlayerService.runPlayerActionCommand,
            Bundle().apply {
                putBoolean(PlayerCommand.SET_AUTOPLAY_COUNTDOWN_ENABLED.name, enabled)
            }
        )
    }

    private fun showAutoPlayCountdown() {
        if (!PlayingQueue.hasNext()) return

        disableController()
        playerBackgroundBinding.autoplayCountdown.setHideSelfListener {
            ignoreErrors {
                playerBackgroundBinding.autoplayCountdown.isGone = true
                binding.player.useController = true
            }
        }
        playerBackgroundBinding.autoplayCountdown.startCountdown {
            playNextVideo()
        }
    }
    // endregion

    // region Fullscreen
    private var playerLayoutOrientation = Int.MIN_VALUE
    // endregion

    // region Picture-in-Picture
    private var pipActivity: Activity? = null
    private var isEnteringPiPMode = false

    /** dernière taille vidéo connue : conserve le ratio de la fenêtre PiP pendant les pauses */
    private var lastPipVideoSize: VideoSize? = null
    // endregion

    // region Background Playback
    /** Whether the video track is turned off, the screen being unseen (see [onStop]). */
    private var videoTurnedOff = false

    /** The last frame seen, laid over the video while it comes back (see [bringVideoBack]). */
    private var returnFrame: VideoReturnFrame? = null
    // endregion

    // region Video Player
    /** limite les tentatives de reprise après une erreur source (évite la boucle infinie) */
    private var playbackErrorRetries = 0

    /**
     * Après une longue veille, les URLs de flux YouTube expirent : la reprise en place
     * échoue alors en boucle (HTTP 403/410). Ce drapeau garantit qu'on ne relance
     * l'extraction complète du flux qu'une seule fois par vidéo, remis à zéro dès que
     * la lecture repart (STATE_READY).
     */
    private var hasReExtractedOnError = false
    // endregion

    // region Fullscreen
    /** Black behind the fullscreen video, faded by the continuity animation */
    private val fullscreenBackdrop = Color.BLACK.toDrawable()

    /** Where the video sat in the page when fullscreen started (screen pixels) */
    private var inlineVideoBounds: Rect? = null
    private var inlineOrientation = Configuration.ORIENTATION_UNDEFINED

    /** Concludes the running page <-> fullscreen animation, also when it has not started yet */
    private var finishFullscreenTransition: (() -> Unit)? = null

    /** Waits for the device to match the orientation the fullscreen button turned to */
    private var orientationHold: ProposedRotationListener? = null

    private val fullscreenDialog by lazy {
        object : ComponentDialog(requireContext(), android.R.style.Theme_Black_NoTitleBar_Fullscreen) {
            override fun onCreate(savedInstanceState: Bundle?) {
                super.onCreate(savedInstanceState)
                // translucent: the page stays visible under the backdrop while it fades
                window?.setFormat(PixelFormat.TRANSLUCENT)
                window?.setBackgroundDrawable(fullscreenBackdrop)
                // not bound to the dialog lifecycle: ComponentDialog destroys it on every dismiss,
                // which dropped the callback after the first exit, so back then closed the dialog
                // without leaving fullscreen (player gone from the page, fullscreen state stuck)
                onBackPressedDispatcher.addCallback { unsetFullscreen(animate = true, byUser = true) }
            }

            override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
                if (_binding?.player?.onKeyUp(keyCode, event) == true) {
                    return true
                }
                return super.onKeyUp(keyCode, event)
            }
        }
    }
    // endregion

    // region Picture-in-Picture
    private val playerActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!::playerController.isInitialized) return
            val event = intent.serializableExtra<PlayerEvent>(PlayerHelper.CONTROL_TYPE) ?: return

            if (PlayerHelper.handlePlayerAction(playerController, event)) return

            when (event) {
                PlayerEvent.Next -> {
                    PlayingQueue.getNext()?.let { playVideo(it) }
                }
                PlayerEvent.Prev -> {
                    PlayingQueue.getPrev()?.let { playVideo(it) }
                }
                PlayerEvent.Background -> {
                    switchToAudioMode()
                    handler.postDelayed(500) {
                        pipActivity?.moveTaskToBack(false)
                        pipActivity = null
                    }
                }
                else -> Unit
            }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode)
        // dispatché aussi pendant la transition qui suit onDestroyView : sans cette
        // garde l'accès au binding (et aux vues dérivées) provoquait un NPE
        val binding = _binding ?: return
        if (isInPictureInPictureMode) {
            disableController()

            binding.player.updateCurrentSubtitle(null)
            hideSkipButton()

            openOrCloseFullscreenDialog(true)
            pipActivity = activity
            // a TV playing the video keeps its quality
            if (::playerController.isInitialized && !playerController.isRemote) {
                binding.player.setPipResolutionCap(true)
            }
        } else {
            binding.player.useController = true
            binding.player.setPipResolutionCap(false)

            if (lifecycle.currentState == Lifecycle.State.CREATED) {
                if (::playerController.isInitialized) {
                    playerController.pause()
                }
                closedVideo = true
            }

            binding.player.updateCurrentSubtitle(viewModel.currentCaptionId)

            if (commonPlayerViewModel.isFullscreen.value != true) {
                openOrCloseFullscreenDialog(false)
            }
        }
    }

    fun onUserLeaveHint() {
        if (shouldStartPiP()) {
            PictureInPictureCompat.enterPictureInPictureMode(requireActivity(), pipParams)
        }
    }

    private val pipParams: PictureInPictureParamsCompat
        get() = run {
            // nothing to show in a window while the video plays on a TV
            val isPlaying = ::playerController.isInitialized && playerController.isPlaying &&
                !playerController.isRemote

            if (::playerController.isInitialized &&
                playerController.videoSize.width > 0 &&
                playerController.videoSize.height > 0
            ) {
                lastPipVideoSize = playerController.videoSize
            }

            PictureInPictureParamsCompat.Builder()
                .setActions(
                    PlayerHelper.getPiPModeActions(
                        requireActivity(),
                        isPlaying
                    )
                )
                .setAutoEnterEnabled(isPlaying && PlayerHelper.autoPipEnabled)
                .apply {
                    // On ne retire JAMAIS l'aspect ratio : sans lui le système
                    // re-border la fenêtre PiP avec le ratio par défaut (écran),
                    // ce qui cassait l'affichage après réouverture de l'application.
                    lastPipVideoSize?.let { setAspectRatio(it) }
                }
                .build()
        }

    private fun isPipAvailable() =
        PictureInPictureCompat.isPictureInPictureAvailable(requireContext())
                && PictureInPictureCompat.isPictureInPictureEnabled(requireContext())

    private fun shouldStartPiP(): Boolean {
        return PlayerHelper.autoPipEnabled && isPipAvailable() && ::playerController.isInitialized &&
            playerController.isPlaying && !playerController.isRemote
    }
    // endregion

    // region Video Player
    private var bufferingTimeoutTask: Runnable? = null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            PictureInPictureCompat.setPictureInPictureParams(requireActivity(), pipParams)
            if (isPlaying && ::videoId.isInitialized) SleepTimer.startForVideo(requireActivity(), videoId)
            // the mini player's bar only ticks while the video plays
            restartMiniProgress()

            if (isPlaying && PlayerHelper.sponsorBlockEnabled) {
                handler.removeCallbacks(segmentsChecker)
                handler.postDelayed(segmentsChecker, 100)
            }
        }

        override fun onEvents(player: Player, events: Player.Events) {
            super.onEvents(player, events)

            if (events.containsAny(
                    Player.EVENT_PLAYBACK_STATE_CHANGED,
                    Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_PLAY_WHEN_READY_CHANGED
                ) && _binding != null
            ) {
                updatePlayPauseButton()
            }

            if (events.containsAny(
                    Player.EVENT_PLAYBACK_PARAMETERS_CHANGED,
                    Player.EVENT_VIDEO_SIZE_CHANGED
                ) && _binding != null
            ) {
                updateOverlayChips()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                // On réarme seulement les tentatives « en place ». hasReExtractedOnError n'est
                // volontairement PAS réarmé ici : sinon une erreur qui revient toujours au même
                // point relancerait une ré-extraction → redémarrage → même erreur, en boucle.
                playbackErrorRetries = 0
            }

            if (!::playerController.isInitialized) return

            if (playbackState == Player.STATE_BUFFERING && streams.isLive &&
                playerController.duration - playerController.currentPosition < 700
            ) {
                playerController.setPlaybackSpeed(1f)
            }

            if (playbackState == Player.STATE_ENDED) {
                hideSkipButton()

                val isTransitioning = playerController.currentTracks.isEmpty
                // with autoplay off, nothing follows, even in a playlist; a repeated video starts
                // again on its own
                if (PlayingQueue.playsNextOnItsOwn() && PlayingQueue.hasNext() &&
                    autoPlayCountdownEnabled && !isTransitioning &&
                    PlayingQueue.repeatMode != Player.REPEAT_MODE_ONE
                ) {
                    showAutoPlayCountdown()
                } else {
                    binding.player.showControllerPermanently()
                }
            }

            if (playbackState == PlaybackState.STATE_STOPPED &&
                PictureInPictureCompat.isInPictureInPictureMode(requireActivity())
            ) {
                activity?.finish()
            }

            if (playbackState == Player.STATE_BUFFERING) {
                if (bufferingTimeoutTask == null) {
                    bufferingTimeoutTask = Runnable {
                        if (::playerController.isInitialized) {
                            playerController.pause()
                        }
                    }
                }
                handler.postDelayed(bufferingTimeoutTask!!, PlayerHelper.MAX_BUFFER_DELAY)
            } else {
                bufferingTimeoutTask?.let { handler.removeCallbacks(it) }
            }

            super.onPlaybackStateChanged(playbackState)
        }

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
            super.onMediaMetadataChanged(mediaMetadata)

            val maybeStreams: Streams? = mediaMetadata.extras?.getString(IntentData.streams)?.let {
                JsonHelper.json.decodeFromString(it)
            }
            maybeStreams?.let { streams ->
                this@PlayerFragment.streams = streams
                viewModel.segments.postValue(emptyList())
                updatePlayerView()
            }
        }

        override fun onPlaylistMetadataChanged(mediaMetadata: MediaMetadata) {
            super.onPlaylistMetadataChanged(mediaMetadata)

            mediaMetadata.extras?.getString(IntentData.videoId)?.let {
                videoId = it
                if (_binding != null) playerBackgroundBinding.autoplayCountdown.cancelAndHideCountdown()

                arguments?.run {
                    val playerData =
                        parcelable<PlayerData>(IntentData.playerData)!!.copy(videoId = videoId)
                    putParcelable(IntentData.playerData, playerData)
                }
            }

            val segments: List<Segment>? =
                mediaMetadata.extras?.getString(IntentData.segments)?.let {
                    JsonHelper.json.decodeFromString(it)
                }
            viewModel.segments.postValue(segments.orEmpty())
            // the skip button loop waits for segments: runs after the value lands (same looper)
            handler.post(segmentsChecker)
        }

        override fun onPlayerError(error: PlaybackException) {
            super.onPlayerError(error)
            // the service is already replacing a session flagged by YouTube, at the same
            // position: a retry from here would race it (only the cause's message survives the
            // trip to the controller, not its class)
            if (error.cause?.message == SabrAttestationException.MESSAGE) return
            // Erreurs transitoires (coupure réseau brève, fenêtre live dépassée) : on
            // retente la même source en place. Plafonné, sinon un live dont la source
            // est morte déclenche une boucle prepare()/play() infinie.
            val transient = error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW ||
                error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE ||
                error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED ||
                error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED
            // Source périmée : après une longue veille, l'URL de flux a expiré
            // (HTTP 403/410, 416, fichier introuvable). Retenter la même URL est
            // inutile — il faut ré-extraire le flux pour obtenir des URLs fraîches.
            val staleSource = error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ||
                error.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ||
                error.errorCode == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE
            try {
                when {
                    ::playerController.isInitialized && transient && playbackErrorRetries < 3 -> {
                        playbackErrorRetries++
                        // back to the live edge for a live stream only: for a video the default
                        // position is 0:00, every network hiccup used to restart it from the start
                        if (playerController.isCurrentMediaItemLive) playerController.seekToDefaultPosition()
                        // togglePlayPauseState prepares an errored player again before playing,
                        // a plain play() left it stuck
                        playerController.togglePlayPauseState()
                    }
                    // Source périmée, ou reprise en place épuisée : on relance une
                    // extraction complète de la vidéo courante (une seule fois), ce qui
                    // réarme aussi la SeekBar restée inactive sur un lecteur en erreur.
                    ::playerController.isInitialized && ::videoId.isInitialized &&
                        !hasReExtractedOnError && (staleSource || playbackErrorRetries >= 3) -> {
                        hasReExtractedOnError = true
                        playVideo(videoId)
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        override fun onRenderedFirstFrame() {
            // the video moves again after its return: the frame laid over it gives way
            returnFrame?.reveal()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            super.onMediaItemTransition(mediaItem, reason)
            // the frame kept belongs to the video before
            returnFrame?.clear()
            if (mediaItem == null) {
                toggleVideoInfoVisibility(false)
                disableController()
                binding.titleTextView.text = ""
            }
        }
    }

    val binding get() = _binding!!

    private val playerControlsBinding get() = binding.player.binding
    private val playerBackgroundBinding get() = binding.player.backgroundBinding

    private lateinit var playerController: MediaController

    private lateinit var videoId: String

    private lateinit var streams: Streams

    private val baseActivity get() = activity as AbstractPlayerHostActivity

    /** Ground of the page, cleared with the view. */
    private var ambience: PlayerAmbience? = null
    private var ambienceJob: Job? = null

    /** The page reflects the thumbnail at [url] until the video shows its first picture. */
    private fun showAmbience(url: String) {
        ambienceJob?.cancel()
        if (!Efecto.isOn) return
        ambienceJob = viewLifecycleOwner.lifecycleScope.launch {
            ImageHelper.getTinyImage(requireContext(), url)?.let { ambience?.reflect(it) }
        }
    }

    /** The glass of this page for a sheet opened over it; null with Efecto off. */
    fun sheetPane() = ambience?.takeIf { Efecto.isOn }?.sheetPane()

    /** The insets of the fullscreen window, with the bars it shows; null outside fullscreen. */
    fun fullscreenInsets() = _binding?.player
        ?.takeIf { commonPlayerViewModel.isFullscreen.value == true }
        ?.let { ViewCompat.getRootWindowInsets(it) }

    /** The surface of the video while its moving picture is next to the page or a sheet. */
    private fun playingSurface(): SurfaceView? {
        val besidePage = ::playerController.isInitialized && playerController.isPlaying &&
            !playerController.isRemote &&
            // in fullscreen only a sheet still shows the reflection
            (commonPlayerViewModel.isFullscreen.value != true || commonPlayerViewModel.sheetExpand.value != null) &&
            !PictureInPictureCompat.isInPictureInPictureMode(requireActivity())
        return if (besidePage) _binding?.player?.videoSurfaceView as? SurfaceView else null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        ContextCompat.registerReceiver(
            requireContext(),
            playerActionReceiver,
            IntentFilter(PlayerHelper.getIntentActionName(requireContext())),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentPlayerBinding.bind(view)
        super.onViewCreated(view, savedInstanceState)
        returnFrame = VideoReturnFrame(playerBackgroundBinding.returnFrame) {
            _binding?.player?.videoSurfaceView as? SurfaceView
        }
        // the docked card in glass while the glass effect is on, else its glossy XML card
        (activity as? AbstractPlayerHostActivity)?.miniPlayerBackground(binding.mainContainer)
            ?.let { binding.mainContainer.background = it }
        ambience = PlayerAmbience(
            player = binding.playerMotionLayout,
            video = binding.mainContainer,
            panels = listOfNotNull<View>(
                binding.playerScrollView,
                // beside the video in landscape
                binding.relatedContainer
            ),
            page = ThemeHelper.getThemeColor(requireContext(), android.R.attr.colorBackground),
            night = ThemeHelper.isDarkMode(requireContext())
        ).also { binding.root.background = it }
        // ticks twice a second in the mini player
        binding.miniplayerProgress.preferLowFrameRate()

        activity?.getSystemInsets()?.let { systemBars ->
            with(binding.root) {
                setPadding(
                    paddingLeft,
                    paddingTop + systemBars.top,
                    paddingRight,
                    paddingBottom
                )
            }
            // the end of the page ("Up next") stays above the 3-button navigation bar,
            // while the content still scrolls behind it
            binding.linLayout.updatePadding(bottom = systemBars.bottom)
        }

        val playerData = requireArguments().parcelable<PlayerData>(IntentData.playerData)!!
        playerData.videoId?.let { videoId = it }
        isOffline = playerData.isOffline
        playlistId = playerData.playlistId
        channelId = playerData.channelId

        requireArguments().putBoolean(IntentData.alreadyStarted, true)

        changeOrientationMode()

        playerLayoutOrientation = resources.configuration.orientation

        initializeTransitionLayout(
            restoreMiniPlayer = savedInstanceState != null &&
                commonPlayerViewModel.isMiniPlayerVisible.value == true
        )
        initializeOnClickActions()

        // isFullscreen lives in the activity scoped view model: after a recreation that
        // happened in fullscreen (density, navigation mode, theme...) it is still true, but the
        // fullscreen dialog died with the previous instance. Left as is, the portrait layout
        // stayed stuck in a landscape window (restartActivityIfNeeded() skips while
        // "fullscreen") and the screen could not be used anymore: reopen it for real instead.
        // A brand new player never inherits a stale value.
        val restoreFullscreen = savedInstanceState != null &&
            commonPlayerViewModel.isFullscreen.value == true
        if (savedInstanceState == null) commonPlayerViewModel.isFullscreen.value = false
        if (restoreFullscreen || (PlayerHelper.autoFullscreenEnabled &&
                resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
        ) {
            setFullscreen()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                requireActivity().trackPipAnimationHintView(binding.player)
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                if (Efecto.isOn) ambience?.follow(::playingSurface)
            }
        }

        chaptersViewModel.chaptersLiveData.observe(viewLifecycleOwner) {
            binding.player.setCurrentChapterName()
            playerControlsBinding.exoProgress.setChapters(it.orEmpty())
            updateOverlayChips()
        }

        chaptersViewModel.currentChapterIndex.observe(viewLifecycleOwner) {
            updateOverlayChips()
        }

        viewModel.segments.observe(viewLifecycleOwner) { segments ->
            binding.descriptionLayout.setSegments(segments)
            playerControlsBinding.exoProgress.setSegments(segments)
            playerControlsBinding.sbToggle.isVisible = segments.isNotEmpty()
            getHighlight(segments)?.let {
                lifecycleScope.launch(Dispatchers.IO) { initializeHighlight(it) }
            }
        }

        if (!isOffline) {
            viewLifecycleOwner.lifecycleScope.launch {
                val localDownloadVersion = withContext(Dispatchers.IO) {
                    DatabaseHolder.Database.downloadDao().findById(videoId)
                }

                if (localDownloadVersion != null) {
                    val fragmentManager = requireActivity().supportFragmentManager

                    fragmentManager.setFragmentResultListener(
                        PlayOfflineDialog.PLAY_OFFLINE_DIALOG_REQUEST_KEY, viewLifecycleOwner
                    ) { _, bundle ->
                        isOffline = bundle.getBoolean(IntentData.isPlayingOffline)
                        attachToPlayerService(playerData)
                    }

                    val downloadInfo = withContext(Dispatchers.IO) {
                        DownloadHelper.extractDownloadInfoText(
                            requireContext(),
                            localDownloadVersion
                        ).toTypedArray()
                    }

                    PlayOfflineDialog().apply {
                        arguments = Bundle().apply {
                            putString(IntentData.videoId, videoId)
                            putString(IntentData.videoTitle, localDownloadVersion.download.title)
                            putStringArray(IntentData.downloadInfo, downloadInfo)
                        }
                    }.show(fragmentManager, null)
                } else {
                    attachToPlayerService(playerData)
                }
            }
        } else {
            attachToPlayerService(playerData)
        }

        val onBackPressedCallback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (commonPlayerViewModel.isFullscreen.value == true) unsetFullscreen(byUser = true)
                else {
                    binding.playerMotionLayout.setTransitionDuration(250)
                    binding.playerMotionLayout.transitionToEnd()
                    baseActivity.minimizePlayerContainerLayout()
                    baseActivity.requestOrientationChange()
                }
            }

            override fun handleOnBackProgressed(backEvent: BackEventCompat) {
                binding.playerMotionLayout.progress = backEvent.progress
            }

            override fun handleOnBackCancelled() {
                binding.playerMotionLayout.transitionToStart()
            }
        }
        setOnBackPressed(onBackPressedCallback)

        commonPlayerViewModel.isMiniPlayerVisible.observe(viewLifecycleOwner) { isMiniPlayerVisible ->
            if (!isMiniPlayerVisible) {
                onBackPressedCallback.remove()
                setOnBackPressed(onBackPressedCallback)
            }
            onBackPressedCallback.isEnabled = isMiniPlayerVisible != true

            // mini-player chrome: rounded video corners + discreet progress bar
            updateMiniPlayerChrome(isMiniPlayerVisible == true)
        }

        toggleVideoInfoVisibility(false)

        // onPictureInPictureModeChanged() n'est dispatché que sur TRANSITION : si
        // l'activity est (re)créée alors qu'elle est déjà en PiP (réouverture de
        // l'app), le callback n'arrive jamais et le lecteur reste dans le layout
        // normal -> la fenêtre PiP affiche l'UI de l'application au lieu de la vidéo.
        if (PictureInPictureCompat.isInPictureInPictureMode(requireActivity())) {
            onPictureInPictureModeChanged(true)
        }
    }

    private fun attachToPlayerService(playerData: PlayerData) {
        val (serviceClass, args) = if (isOffline) {
            val isNoInternet = activity is NoInternetActivity

            OfflinePlayerService::class.java to Bundle().apply {
                putParcelable(IntentData.playerData, playerData.copy(downloadTab = playerData.downloadTab ?: DownloadTab.VIDEO))
                putBoolean(IntentData.noInternet, isNoInternet)
            }
        } else {
            OnlinePlayerService::class.java to Bundle().apply {
                putParcelable(IntentData.playerData, playerData)
                putBoolean(IntentData.audioOnly, false)
            }
        }

        BackgroundHelper.startMediaService(
            requireContext(),
            serviceClass,
            args,
            onDisconnected = { controller ->
                // the session was stopped from outside (notification, media button, system):
                // close the screen instead of keeping a dead player on it
                handler.post {
                    if (_binding != null && !controllerReleasedHere &&
                        ::playerController.isInitialized && playerController === controller
                    ) killPlayerFragment()
                }
            },
        ) {
            if (_binding == null) {
                if (::playerController.isInitialized) {
                    playerController.sendCustomCommand(
                        AbstractPlayerService.stopServiceCommand,
                        Bundle.EMPTY
                    )
                    playerController.release()
                }
                return@startMediaService
            }

            playerController = it
            playerController.addListener(playerListener)
            // a screen reopened from the notification finds the video turned off by the last one
            setVideoTrackTypeDisabled(!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
            connectToPlayerView(playerController)
            updatePlayPauseButton()
        }
    }

    private fun initializeOnClickActions() {
        binding.closeImageView.setOnClickListener {
            killPlayerFragment()
        }
        playerControlsBinding.closeImageButton.setOnClickListener {
            killPlayerFragment()
        }

        binding.playImageView.setOnClickListener {
            if (::playerController.isInitialized) playerController.togglePlayPauseState()
        }

        activity?.supportFragmentManager
            ?.setFragmentResultListener(
                CommentsSheet.HANDLE_LINK_REQUEST_KEY,
                viewLifecycleOwner
            ) { _, bundle ->
                bundle.getString(IntentData.url)?.let { handleLink(it) }
            }
        childFragmentManager.setFragmentResultListener(
            ExternalLinkSheet.REQUEST_KEY,
            viewLifecycleOwner
        ) { _, bundle ->
            bundle.getString(IntentData.url)?.let { openExternalLink(it) }
        }

        binding.commentsToggle.setOnClickListener {
            if (!this::streams.isInitialized) return@setOnClickListener
            updateMaxSheetHeight()
            commentsViewModel.videoIdLiveData.updateIfChanged(videoId)
            CommentsSheet()
                .apply {
                    arguments = Bundle().apply {
                        putString(IntentData.channelAvatar, streams.uploaderAvatar)
                        putBoolean(IntentData.isLive, streams.isLive)
                    }
                }
                .show(childFragmentManager)
        }

        binding.relPlayerShare.setOnClickListener {
            if (!this::streams.isInitialized) return@setOnClickListener
            val bundle = Bundle().apply {
                putString(IntentData.id, videoId)
                putSerializable(IntentData.shareObjectType, ShareObjectType.VIDEO)
                putParcelable(IntentData.shareData, ShareData(
                    currentVideo = streams.title,
                    currentPosition = if (::playerController.isInitialized) playerController.currentPosition / 1000 else 0
                ))
            }
            val newShareDialog = ShareDialog()
            newShareDialog.arguments = bundle
            newShareDialog.show(childFragmentManager, ShareDialog::class.java.name)
        }

        binding.relPlayerBackground.setOnClickListener {
            switchToAudioMode()
        }

        binding.relPlayerPip.isVisible = isPipAvailable()

        binding.relPlayerPip.setOnClickListener {
            PictureInPictureCompat.enterPictureInPictureMode(requireActivity(), pipParams)
            isEnteringPiPMode = true
        }

        binding.relatedRecView.layoutManager = LinearLayoutManager(
            context,
            if (resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT) {
                LinearLayoutManager.HORIZONTAL
            } else {
                LinearLayoutManager.VERTICAL
            },
            false
        )

        binding.relPlayerSave.setOnClickListener {
            if (!::streams.isInitialized) return@setOnClickListener

            AddToPlaylistDialog().apply {
                arguments = Bundle().apply {
                    putParcelable(IntentData.videoInfo, streams.toStreamItem(videoId))
                }
            }.show(childFragmentManager, AddToPlaylistDialog::class.java.name)
        }

        playerControlsBinding.skipPrev.setOnClickListener {
            PlayingQueue.getPrev()?.let { prev -> playVideo(prev) }
        }

        playerControlsBinding.skipNext.setOnClickListener {
            PlayingQueue.getNext()?.let { next -> playVideo(next) }
        }

        initializeStolm()

        binding.relPlayerDownload.setOnClickListener {
            if (!this::streams.isInitialized) return@setOnClickListener

            DownloadHelper.startDownloadDialog(requireContext(), childFragmentManager, videoId)
        }

        binding.relPlayerScreenshot.setOnClickListener {
            if (!this::streams.isInitialized) return@setOnClickListener
            val surfaceView =
                binding.player.videoSurfaceView as? SurfaceView ?: return@setOnClickListener

            val bmp = createBitmap(surfaceView.width, surfaceView.height)

            PixelCopy.request(surfaceView, bmp, { _ ->
                screenshotBitmap = bmp
                val currentPosition =
                    if (::playerController.isInitialized) playerController.currentPosition.toFloat() / 1000 else 0f
                openScreenshotFile.launch("${streams.title}-${currentPosition}.png")
            }, handler)
        }

        binding.relPlayerQueue.setOnClickListener {
            PlayingQueueSheet().show(requireActivity().supportFragmentManager)
        }

        playerControlsBinding.watubeChapterChip.setOnClickListener {
            playerControlsBinding.chapterName.callOnClick()
        }

        binding.playerChannel.setOnClickListener {
            if (!this::streams.isInitialized) return@setOnClickListener

            NavigationHelper.navigateChannel(requireContext(), streams.uploaderUrl)
        }

        binding.descriptionLayout.handleLink = this::handleLink
    }

    private fun updateMaxSheetHeight() {
        val systemBars = baseActivity.getSystemInsets() ?: return
        val maxHeight = binding.root.height - (binding.player.height + systemBars.top)
        commonPlayerViewModel.maxSheetHeightPx = maxHeight
        chaptersViewModel.maxSheetHeightPx = maxHeight
    }

    override fun onStart() {
        super.onStart()
        bringVideoBack()
    }

    /**
     * The video turned off while unseen comes back as the screen starts, before its first frame
     * is drawn: the last frame seen shows at once over the video, which the renderer brings back
     * joining the playing sound (no pause, no rebuffer of the sound), and gives way to it as soon
     * as it moves again.
     */
    private fun bringVideoBack() {
        if (!videoTurnedOff) return
        returnFrame?.show()
        setVideoTrackTypeDisabled(false)
    }

    /**
     * Battery: nobody sees the video once the screen is stopped (another app, home screen, screen
     * off), so it is no longer decoded; the sound goes on. Decoding an unseen video kept a CPU core
     * two-thirds busy on the reference phone. PiP stays visible, a rotation comes right back.
     */
    override fun onStop() {
        super.onStop()
        val activity = requireActivity()
        if (!activity.isChangingConfigurations &&
            !PictureInPictureCompat.isInPictureInPictureMode(activity)
        ) {
            setVideoTrackTypeDisabled(true)
        } else if (!videoTurnedOff) {
            // the video stays on: no frame to bring back
            returnFrame?.clear()
        }
    }

    override fun onPause() {
        super.onPause()

        // battery: le tick du mini-lecteur ne sert à rien hors de l'avant-plan
        // (écran éteint ou app en arrière-plan) — on l'arrête, il repart dans onResume
        handler.removeCallbacks(miniProgressUpdater)
        // same for the rotation watched by a pending hold
        orientationHold?.disable()

        if (!::playerController.isInitialized) return

        // the surface still shows the video here, not once stopped: its frame is kept in case
        // the video is turned off (screen off below, or onStop)
        if (!videoTurnedOff && !isEnteringPiPMode) returnFrame?.capture()

        val isInteractive = requireContext().getSystemService<PowerManager>()?.isInteractive ?: true

        if (!isInteractive && !isEnteringPiPMode) {
            setAutoPlayCountdownEnabled(false)
            setVideoTrackTypeDisabled(true)
        }

        // a video playing on a TV goes on when the phone's screen turns off
        if (PlayerHelper.pausePlayerOnScreenOffEnabled && !isInteractive && !isEnteringPiPMode &&
            !playerController.isRemote
        ) {
            playerController.pause()
        }

        isEnteringPiPMode = false
    }

    override fun onResume() {
        super.onResume()
        orientationHold?.enable()

        if (closedVideo) {
            closedVideo = false
        }

        if (!::playerController.isInitialized) return

        // the screen turned off and on again without stopping the fragment
        bringVideoBack()
        // a pause that kept the video on (a dialog, PiP) leaves a frame nobody needs
        if (returnFrame?.isShowing == false) returnFrame?.clear()

        setAutoPlayCountdownEnabled(PlayerHelper.autoPlayCountdown)

        // the skip button loop stopped while unseen
        checkForSegments()

        // battery: relancer le tick du mini-lecteur seulement s'il est réellement affiché
        if (commonPlayerViewModel.isMiniPlayerVisible.value == true) {
            handler.removeCallbacks(miniProgressUpdater)
            handler.post(miniProgressUpdater)
        }
    }

    private fun setVideoTrackTypeDisabled(disabled: Boolean) {
        if (!::playerController.isInitialized) return

        playerController.sendCustomCommand(
            AbstractPlayerService.runPlayerActionCommand,
            Bundle().apply {
                putBoolean(PlayerCommand.SET_VIDEO_TRACK_TYPE_DISABLED.name, disabled)
            }
        )
        videoTurnedOff = disabled
    }

    override fun onDestroy() {
        super.onDestroy()

        handler.removeCallbacksAndMessages(null)

        if (::playerController.isInitialized && playerController.isConnected) {
            playerController.removeListener(playerListener)
            playerController.pause()

            playerController.sendCustomCommand(
                AbstractPlayerService.stopServiceCommand,
                Bundle.EMPTY
            )
            playerController.release()
        }

        ignoreErrors {
            PictureInPictureCompat
                .setPictureInPictureParams(requireActivity(), pipParams)
        }

        ignoreErrors {
            if (fullscreenDialog.isShowing) fullscreenDialog.dismiss()
        }

        ignoreErrors {
            context?.unregisterReceiver(playerActionReceiver)
        }

        releaseOrientationHold()
        baseActivity.requestOrientationChange()

        _binding = null
    }

    private fun killPlayerFragment() {
        // a second close request (double tap on X, end of the swipe-out animation) may come
        // in once the view is already gone
        val binding = _binding ?: return
        binding.playerMotionLayout.transitionToEnd()
        // closed while maximized (session stopped from outside), the transition end that
        // clears the dim behind the player never comes: the fragment is removed first
        baseActivity.minimizePlayerContainerLayout()

        commonPlayerViewModel.isMiniPlayerVisible.value = false

        if (commonPlayerViewModel.isFullscreen.value == true) {
            binding.playerMotionLayout.addTransitionListener(object : TransitionAdapter() {
                override fun onTransitionCompleted(motionLayout: MotionLayout?, currentId: Int) {
                    super.onTransitionCompleted(motionLayout, currentId)

                    baseActivity.supportFragmentManager.commit {
                        remove(this@PlayerFragment)
                    }
                }
            })

            unsetFullscreen()
        } else {
            baseActivity.supportFragmentManager.commit {
                remove(this@PlayerFragment)
            }
        }
    }

    /** Returns false when this screen has no live player left to play [videoId]. */
    /** [playerData]: see [com.watube.yard.extensions.navigateVideo]. */
    fun playVideo(videoId: String, playerData: PlayerData? = null): Boolean {
        if (!::playerController.isInitialized || !playerController.isConnected) return false

        // Nouvelle vidéo (navigation, file d'attente) : on réarme les garde-fous de
        // récupération d'erreur. Une ré-extraction de la vidéo courante (même id, déclenchée
        // depuis onPlayerError) les laisse inchangés, garantissant une seule ré-extraction par
        // vidéo et évitant la boucle « erreur → redémarrage » signalée par les utilisateurs.
        if (!this::videoId.isInitialized || this.videoId != videoId) {
            playbackErrorRetries = 0
            hasReExtractedOnError = false
        }

        playerController.navigateVideo(videoId, playerData)
        return true
    }

    private fun connectToPlayerView(player: Player) {
        binding.player.initialize(
            chaptersViewModel,
            commonPlayerViewModel,
            viewModel,
            viewLifecycleOwner,
            this,
            player
        )
    }

    @SuppressLint("SetTextI18n")
    private fun updatePlayerView() {
        dismissCommentsSheet()

        setPlayerDefaults()

        binding.player.useController = false

        if (binding.playerMotionLayout.progress != 1.0f) {
            val inPipMode = PictureInPictureCompat.isInPictureInPictureMode(requireActivity())
            if (!inPipMode) {
                binding.player.useController = true
            }
        }

        viewModel.isOrientationChangeInProgress = false
        // a rotation that arrived while the previous recreation was still in progress was
        // skipped by restartActivityIfNeeded(): catch up now, or the layout of the wrong
        // orientation would stay on screen (never from picture-in-picture, whose window has
        // its own orientation)
        if (!PictureInPictureCompat.isInPictureInPictureMode(requireActivity())) {
            restartActivityIfNeeded()
        }

        binding.descriptionLayout.setStreams(streams)

        toggleVideoInfoVisibility(true)

        binding.apply {
            showAmbience(streams.thumbnailUrl)
            ImageHelper.loadImage(streams.uploaderAvatar, binding.playerChannelImage, true)
            binding.playerChannelImage.isVisible = streams.uploaderAvatar != null

            playerChannelName.text = streams.uploader
            titleTextView.text = streams.title

            playerChannelSubCount.text = context?.getString(
                R.string.subscribers,
                streams.uploaderSubscriberCount.formatShort()
            )
            playerChannelSubCount.isVisible = streams.uploaderSubscriberCount >= 0

            relPlayerDownload.isVisible = !streams.isLive && !isOffline
        }
        playerControlsBinding.exoTitle.text = streams.title
        updateOverlayChips()

        chaptersViewModel.chaptersLiveData.postValue(streams.chapters)

        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.Default) {
            showRelatedStreams()
        }

        if (streams.uploaderUrl != null) {
            binding.playerSubscribe.setupSubscriptionButton(
                streams.uploaderUrl!!.toID(),
                streams.uploader,
                streams.uploaderAvatar,
                streams.uploaderVerified
            )
        } else {
            binding.playerSubscribe.isGone = true
        }

        playerControlsBinding.seekbarPreview.isGone = true
        seekBarPreviewListener?.let { playerControlsBinding.exoProgress.removeSeekBarListener(it) }
        releasePreviewFrames()

        viewLifecycleOwner.lifecycleScope.launch {
            val timeFrameReceiver = getTimeFrameReceiver() ?: return@launch
            previewFrameReceiver = timeFrameReceiver
            val listener = SeekbarPreviewListener(
                timeFrameReceiver,
                playerControlsBinding,
                streams.duration * 1000
            )

            seekBarPreviewListener = listener
            playerControlsBinding.exoProgress.addSeekBarListener(listener)
        }

        if (binding.playerMotionLayout.progress == 0f && PlayerHelper.autoFullscreenShortsEnabled && streams.isShort) {
            setFullscreen()
        }

        getHighlight(viewModel.segments.value.orEmpty())?.let {
            viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) { initializeHighlight(it) }
        }
    }

    private fun disableController() {
        binding.player.useController = false
        binding.player.hideController()
    }

    fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        return _binding?.player?.onKeyUp(keyCode, event) ?: false
    }

    override fun onDestroyView() {
        super.onDestroyView()
        // its end moves the player back to the page: not possible once the view is gone
        finishFullscreenTransition?.invoke()
        // a new view gets the defaults of its video again
        defaultsVideoId = null
        handler.removeCallbacks(miniProgressUpdater)
        releaseOrientationHold()
        releasePreviewFrames()
        returnFrame?.clear()
        returnFrame = null
        ambience = null
        _binding = null
    }

    override fun getVideoId(): String {
        return videoId
    }

    override fun isVideoShort(): Boolean {
        return ::streams.isInitialized && streams.isShort
    }

    override fun isVideoLive(): Boolean {
        return ::streams.isInitialized && streams.isLive
    }
    // endregion

    // region Fullscreen
    private val lockedOrientations = listOf(
        ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT,
        ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
    )

    private fun updateFullscreenOrientation(fromButton: Boolean) {
        if (!this::streams.isInitialized) return
        val orientation = PlayerHelper.getFullscreenOrientation(streams.isShort)
        if (!PlayerHelper.autoFullscreenEnabled) {
            baseActivity.requestedOrientation = orientation
        } else if (fromButton && fullscreenRotatesScreen()) {
            // the sensor drives auto fullscreen, but the button has to turn the screen when the
            // video needs it: a 16:9 video went "fullscreen" in portrait in an upright phone
            holdOrientationUntilDeviceMatches(orientation)
        }
    }

    /**
     * Auto fullscreen: keeps the orientation the fullscreen button turned the screen to until
     * the device is held that way, then the sensor drives again. Released at once, the sensor
     * would turn the screen straight back (and re-enter or leave fullscreen with it). The system
     * tells how the device is held: the app reads no sensor. On Android 12 it does not tell, and
     * the orientation is kept until the fullscreen button is used or the player is minimized.
     */
    private fun holdOrientationUntilDeviceMatches(orientation: Int) {
        releaseOrientationHold()
        baseActivity.requestedOrientation = orientation
        val landscape = orientation == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        orientationHold = ProposedRotationListener(baseActivity) { rotation ->
            if (isLandscape(rotation) == landscape) {
                releaseOrientationHold()
                baseActivity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR
            }
        }.apply { enable() }
    }

    private fun releaseOrientationHold() {
        orientationHold?.disable()
        orientationHold = null
    }

    private fun setFullscreen(animate: Boolean = false, fromButton: Boolean = false) {
        finishFullscreenTransition?.invoke()
        inlineVideoBounds = videoBoundsOnScreen()
        inlineOrientation = resources.configuration.orientation

        commonPlayerViewModel.isFullscreen.value = true
        updateFullscreenOrientation(fromButton)

        commonPlayerViewModel.setSheetExpand(null)

        openOrCloseFullscreenDialog(true)

        binding.player.updateMarginsByFullscreenMode()

        if (animate) animateFullscreen(enter = true) {}
    }

    /**
     * [byUser]: the exit button or back. With auto fullscreen, leaving it that way while the
     * device is held sideways shows the page upright until the device is (the sensor alone
     * kept landscape, and auto fullscreen came straight back).
     */
    @SuppressLint("SourceLockedOrientationActivity")
    fun unsetFullscreen(animate: Boolean = false, byUser: Boolean = false) {
        if (activity == null || _binding == null) return

        finishFullscreenTransition?.invoke()
        commonPlayerViewModel.isFullscreen.value = false

        if (byUser && PlayerHelper.autoFullscreenEnabled &&
            displayOrientation() == Configuration.ORIENTATION_LANDSCAPE
        ) {
            holdOrientationUntilDeviceMatches(ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT)
        } else {
            // back to the sensor (auto fullscreen) or to the app's orientation setting
            changeOrientationMode()
        }

        val leaveFullscreenWindow = {
            openOrCloseFullscreenDialog(false)
            binding.player.updateMarginsByFullscreenMode()
        }
        // the page is still laid out as when fullscreen started: the video can travel back
        if (animate && fullscreenDialog.isShowing &&
            inlineOrientation == resources.configuration.orientation
        ) {
            animateFullscreen(enter = false, onEnd = leaveFullscreenWindow)
        } else {
            leaveFullscreenWindow()
        }

        // Leaving fullscreen while the device is still held in landscape causes no
        // configuration change (the activity already is in landscape), so the player kept its
        // portrait layout: a cropped video overflowing the screen. Check again once the
        // restored orientation request has been applied; it is a no-op when a rotation back to
        // the layout orientation happens (or already triggered the check) in the meantime.
        handler.postDelayed(ORIENTATION_SETTLE_DELAY_MS) {
            if (_binding == null ||
                PictureInPictureCompat.isInPictureInPictureMode(requireActivity()) ||
                // the screen is already rotated but the activity did not get the matching
                // configuration yet: onConfigurationChanged() will take care of it
                displayOrientation() != resources.configuration.orientation
            ) return@postDelayed
            restartActivityIfNeeded()
        }
    }

    /**
     * Orientation the display is physically rotated to right now, which the system applies
     * before it delivers the matching configuration to the activity.
     */
    private fun displayOrientation(): Int {
        val rotation = ContextCompat.getDisplayOrDefault(requireActivity()).rotation
        return if (isLandscape(rotation)) Configuration.ORIENTATION_LANDSCAPE
        else Configuration.ORIENTATION_PORTRAIT
    }

    /** Whether the screen is landscape once turned to [rotation], a `Surface.ROTATION_*` value. */
    private fun isLandscape(rotation: Int): Boolean {
        val mode = ContextCompat.getDisplayOrDefault(requireActivity()).mode
        val naturalLandscape = mode.physicalWidth > mode.physicalHeight
        val quarterTurn = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270
        return naturalLandscape != quarterTurn
    }

    override fun toggleFullscreen() {
        binding.player.hideController()

        val isFullscreen = commonPlayerViewModel.isFullscreen.value == true
        if (!isFullscreen) {
            setFullscreen(animate = !fullscreenRotatesScreen(), fromButton = true)
        } else {
            unsetFullscreen(animate = true, byUser = true)
        }
    }

    /** Whether going fullscreen turns the screen: the system animates that rotation itself. */
    private fun fullscreenRotatesScreen(): Boolean {
        if (!this::streams.isInitialized) return false
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        return when (PlayerHelper.getFullscreenOrientation(streams.isShort)) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE -> !landscape
            ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT -> landscape
            else -> false
        }
    }

    /** The video frame of the player in screen pixels, its transformations ignored. */
    private fun videoBoundsOnScreen(): Rect {
        val player = binding.player
        val frame = player.backgroundBinding.exoContentFrame
        val bounds = Rect(0, 0, frame.width, frame.height)
        player.offsetDescendantRectToMyCoords(frame, bounds)
        val origin = IntArray(2).also { player.getLocationOnScreen(it) }
        bounds.offset(origin[0], origin[1])
        return bounds
    }

    /**
     * Continuity between the page and the fullscreen window, instead of a cut: the video travels
     * from its place in the page to its fullscreen place (or back), the black around it is
     * cropped until it unfolds, and the backdrop fades over the page. [onEnd] runs at the end
     * (right away when there is nothing to animate).
     */
    private fun animateFullscreen(enter: Boolean, onEnd: () -> Unit) {
        val inline = inlineVideoBounds?.takeUnless { it.isEmpty } ?: return onEnd()
        val player = binding.player
        var animator: ValueAnimator? = null
        var finished = false
        val finish = {
            if (!finished) {
                finished = true
                finishFullscreenTransition = null
                animator?.removeAllListeners()
                animator?.cancel()
                // leaving, the player moves back to the page first: resetting it while still in
                // the fullscreen window would flash it there for a frame
                onEnd()
                player.scaleX = 1f
                player.scaleY = 1f
                player.translationX = 0f
                player.translationY = 0f
                player.resetPivot()
                player.clipBounds = null
                fullscreenBackdrop.alpha = 255
            }
        }
        finishFullscreenTransition = finish
        if (enter) fullscreenBackdrop.alpha = 0

        // entering, the fullscreen window is measured during its first layout, before any frame
        player.doOnLayout {
            if (finished) return@doOnLayout
            val full = videoBoundsOnScreen()
            if (full.isEmpty) return@doOnLayout finish()
            val origin = IntArray(2).also { player.getLocationOnScreen(it) }
            val scale = inline.width().toFloat() / full.width()
            val dx = inline.exactCenterX() - full.exactCenterX()
            val dy = inline.exactCenterY() - full.exactCenterY()
            val video = Rect(full).apply { offset(-origin[0], -origin[1]) }
            val clip = Rect()
            fun lerp(from: Int, to: Int, f: Float) = (from + (to - from) * f).roundToInt()

            player.pivotX = video.exactCenterX()
            player.pivotY = video.exactCenterY()
            // 0 = the video in its place in the page, 1 = fullscreen
            animator = ValueAnimator.ofFloat(if (enter) 0f else 1f, if (enter) 1f else 0f).apply {
                duration = FULLSCREEN_TRANSITION_MS
                // Material 3 "emphasized" easing
                interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
                addUpdateListener {
                    val f = it.animatedValue as Float
                    val s = scale + (1 - scale) * f
                    player.scaleX = s
                    player.scaleY = s
                    player.translationX = dx * (1 - f)
                    player.translationY = dy * (1 - f)
                    clip.set(
                        lerp(video.left, 0, f), lerp(video.top, 0, f),
                        lerp(video.right, player.width, f), lerp(video.bottom, player.height, f)
                    )
                    player.clipBounds = clip
                    fullscreenBackdrop.alpha = lerp(0, 255, f)
                }
                doOnEnd { finish() }
                start()
            }
        }
    }

    /** Hands [event], in screen pixels, to the fullscreen window; false when it is not open. */
    fun dispatchToFullscreen(event: MotionEvent): Boolean {
        if (commonPlayerViewModel.isFullscreen.value != true || !fullscreenDialog.isShowing) return false
        fullscreenDialog.dispatchTouchEvent(event)
        return true
    }

    private fun openOrCloseFullscreenDialog(open: Boolean) {
        val playerView = binding.player
        (playerView.parent as ViewGroup).removeView(playerView)

        if (open) {
            fullscreenBackdrop.alpha = 255
            fullscreenDialog.addContentView(
                binding.player,
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            )
            // configured before it is shown, so its first frame is already fullscreen; a
            // dismissed dialog has no window on screen, closing needs nothing
            WindowHelper.applyFullscreen(fullscreenDialog.window!!)
            ScreenPrivacy.applyTo(fullscreenDialog.window!!)
            fullscreenDialog.show()
            // Force the dialog window to fill the whole screen. Without this it keeps its
            // default (smaller) size, so the player - and therefore the seek bar - only
            // reaches part of the way down, leaving an empty band below the controls.
            fullscreenDialog.window?.setLayout(
                LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT
            )
            playerView.currentWindow = fullscreenDialog.window
        } else {
            binding.playerMotionLayout.addView(playerView)
            playerView.currentWindow = null
            fullscreenDialog.dismiss()
        }
    }

    @SuppressLint("SourceLockedOrientationActivity")
    private fun changeOrientationMode() {
        releaseOrientationHold()
        if (PlayerHelper.autoFullscreenEnabled) {
            baseActivity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR
        } else {
            baseActivity.requestedOrientation =
                (requireActivity() as BaseActivity).screenOrientationPref
        }
    }

    private fun restartActivityIfNeeded() {
        if (baseActivity.screenOrientationPref in lockedOrientations || viewModel.isOrientationChangeInProgress) return

        val orientation = resources.configuration.orientation
        if (commonPlayerViewModel.isFullscreen.value != true && orientation != playerLayoutOrientation) {
            playerLayoutOrientation = orientation

            viewModel.isOrientationChangeInProgress = true

            binding.player.detachPlayer()

            controllerReleasedHere = true
            if (::playerController.isInitialized) playerController.release()

            activity?.recreate()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // a rotation relays everything out: the trip the animation computed is void
        finishFullscreenTransition?.invoke()

        if (_binding == null ||
            PictureInPictureCompat.isInPictureInPictureMode(requireActivity())
        ) {
            return
        }

        if (PlayerHelper.autoFullscreenEnabled) {
            // the rotation may be the one the fullscreen button asked for: already handled,
            // and entering again would record the fullscreen bounds as the page's ones
            val isFullscreen = commonPlayerViewModel.isFullscreen.value == true
            when (newConfig.orientation) {
                Configuration.ORIENTATION_LANDSCAPE -> if (!isFullscreen) setFullscreen()
                else -> if (isFullscreen) unsetFullscreen()
            }
        }

        restartActivityIfNeeded()
    }
    // endregion

    // region Screenshot
    private var screenshotBitmap: Bitmap? = null
    private val openScreenshotFile =
        registerForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
            if (uri == null) {
                screenshotBitmap = null
                return@registerForActivityResult
            }

            lifecycleScope.launch(Dispatchers.IO) {
                context?.contentResolver?.openOutputStream(uri)?.use { outputStream ->
                    screenshotBitmap?.compress(Bitmap.CompressFormat.PNG, 100, outputStream)
                }
                screenshotBitmap = null

                withContext(Dispatchers.Main) {
                    _binding?.let { binding ->
                        Snackbar.make(
                            binding.root,
                            R.string.screenshot_saved,
                            2500
                        ).apply {
                            setAction(R.string.share) {
                                startActivity(Intent.createChooser(Intent().apply {
                                    action = Intent.ACTION_SEND
                                    type = "image/png"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                }, null))
                            }
                            show()
                        }
                    }
                }
            }
        }
    // endregion

    // region SponsorBlock
    private val segmentsChecker = Runnable { checkForSegments() }

    /** Skippable segment under the playhead, and until when its arrival is announced. */
    private var skippableSegment: Segment? = null
    private var skipAnnouncedUntil = 0L
    private val skipAnnounceEnd = Runnable {
        if (_binding != null && skippableSegment != null) updateSkipButton()
    }

    /**
     * The skip button stays out of the way of the video: it shows for a few seconds when a
     * segment starts, then only together with the player controls (tap, pause...).
     */
    private fun updateSkipButton() {
        val show = skippableSegment != null &&
            (binding.player.isControllerFullyVisible ||
                SystemClock.elapsedRealtime() < skipAnnouncedUntil) &&
            commonPlayerViewModel.isMiniPlayerVisible.value != true &&
            !PictureInPictureCompat.isInPictureInPictureMode(requireActivity())
        playerBackgroundBinding.sbSkipBtn.isVisible = show
    }

    private fun hideSkipButton() {
        skippableSegment = null
        playerBackgroundBinding.sbSkipBtn.isGone = true
    }

    override fun onControllerVisibilityChanged(visible: Boolean) {
        if (_binding != null && skippableSegment != null) updateSkipButton()
    }

    private fun checkForSegments() {
        // a single loop: play / pause / play within one tick used to leave two of them running
        handler.removeCallbacks(segmentsChecker)
        if (!::playerController.isInitialized || !playerController.isPlaying || !PlayerHelper.sponsorBlockEnabled) return
        // battery: the loop only drives the skip button (the service does the skipping), so it
        // stops while unseen or for a video without segments, most of them; onResume() and the
        // arrival of segments start it again
        if (viewModel.segments.value.isNullOrEmpty()) {
            hideSkipButton()
            return
        }
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return

        // battery: 200 ms au lieu de 100 ms — latence de saut imperceptible, mais
        // deux fois moins de réveils du thread principal pendant toute la lecture
        handler.postDelayed(segmentsChecker, 200)

        val segmentData = playerController.getCurrentSegment(
            viewModel.segments.value.orEmpty(),
            viewModel.sponsorBlockConfig
        )

        if (segmentData != null && commonPlayerViewModel.isMiniPlayerVisible.value != true) {
            val (segment, sbSkipOption) = segmentData

            val autoSkipTemporarilyDisabled =
                !binding.player.sponsorBlockAutoSkip && sbSkipOption != SbSkipOptions.OFF

            if (sbSkipOption in arrayOf(
                    SbSkipOptions.AUTOMATIC_ONCE,
                    SbSkipOptions.MANUAL
                ) || autoSkipTemporarilyDisabled
            ) {
                if (skippableSegment !== segment) {
                    skippableSegment = segment
                    skipAnnouncedUntil = SystemClock.elapsedRealtime() + SKIP_ANNOUNCE_MS
                    // the segment loop stops while paused: end the announcement anyway
                    handler.postDelayed(skipAnnounceEnd, SKIP_ANNOUNCE_MS)
                }
                updateSkipButton()
                playerBackgroundBinding.sbSkipBtn.setOnClickListener {
                    playerController.seekTo((segment.segmentStartAndEnd.second * 1000f).toLong())
                    segment.skipped = true
                }
            } else {
                hideSkipButton()
            }
        } else {
            hideSkipButton()
        }
    }

    private fun getHighlight(segments: List<Segment>): Segment? {
        return segments.firstOrNull { it.category == PlayerHelper.SPONSOR_HIGHLIGHT_CATEGORY }
    }

    private suspend fun initializeHighlight(highlight: Segment) {
        val frameReceiver = getTimeFrameReceiver() ?: return

        val highlightStart = highlight.segmentStartAndEnd.first.toLong()
        val frame = withContext(Dispatchers.IO) {
            try {
                frameReceiver.getFrameAtTime(highlightStart * 1000)
            } finally {
                frameReceiver.release()
            }
        }
        val highlightChapter = ChapterSegment(
            title = getString(R.string.chapters_videoHighlight),
            start = highlightStart,
            highlightDrawable = frame?.toDrawable(requireContext().resources)
        )
        chaptersViewModel.chaptersLiveData.postValue(
            chaptersViewModel.chapters.plus(highlightChapter).sortedBy { it.start }
        )
    }

    companion object {
        /** How long the skip button shows by itself when a segment starts. */
        private const val SKIP_ANNOUNCE_MS = 4_000L
    }
    // endregion

    // region Stolm
    private var stolmOverlay: StolmOverlayBinding? = null

    /** Android 17: the TV could not reach the phone, retried once local network access is allowed. */
    private var pendingCastTarget: Bundle? = null
    private val requestLocalNetwork =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            pendingCastTarget?.takeIf { granted }?.let(::castTo)
            pendingCastTarget = null
        }

    private fun initializeStolm() {
        binding.relPlayerCast.setOnClickListener {
            if (!::playerController.isInitialized) return@setOnClickListener
            // Watube's own sheet on every Android version (the user's choice over the system
            // picker of Android 17, which showed a different screen)
            StolmSheet.newInstance(
                playerController.deviceVolume,
                binding.player.translationSummary(),
                binding.player.qualitySummary()
            ).show(childFragmentManager)
        }

        childFragmentManager.setFragmentResultListener(StolmSheet.REQUEST_KEY, viewLifecycleOwner) { _, result ->
            if (!::playerController.isInitialized) return@setFragmentResultListener
            result.getBundle(StolmSheet.TARGET)?.let(::castTo)
            if (result.getBoolean(StolmSheet.STOP)) sendStolmCommand(PlayerCommand.STOP_CAST, Bundle.EMPTY)
            if (result.containsKey(StolmSheet.VOLUME)) {
                playerController.setDeviceVolume(result.getInt(StolmSheet.VOLUME), 0)
            }
            // the options put forward during a cast: the player's own sheets, the TV's tracks in them
            if (result.getBoolean(StolmSheet.TRANSLATION)) binding.player.showTranslationOptions()
            if (result.getBoolean(StolmSheet.QUALITY)) binding.player.showQualityOptions()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                Stolm.state.collect(::renderStolm)
            }
        }
    }

    private fun castTo(target: Bundle) = sendStolmCommand(PlayerCommand.CAST_TO, target)

    private fun sendStolmCommand(command: PlayerCommand, value: Bundle) {
        if (!::playerController.isInitialized) return
        playerController.sendCustomCommand(
            AbstractPlayerService.runPlayerActionCommand,
            Bundle().apply { putBundle(command.name, value) }
        )
    }

    private fun renderStolm(state: Stolm.State) {
        val deviceName = when (state) {
            is Stolm.State.Casting -> state.deviceName
            is Stolm.State.Connecting -> state.deviceName
            else -> null
        }
        binding.relPlayerCast.text = deviceName ?: getString(R.string.tooltip_cast)

        val casting = state is Stolm.State.Casting
        if (casting && stolmOverlay == null) {
            stolmOverlay = StolmOverlayBinding.inflate(layoutInflater, binding.player.overlayFrameLayout, true)
        }
        stolmOverlay?.let { overlay ->
            overlay.root.isVisible = casting
            overlay.root.text = deviceName?.let { getString(R.string.stolm_casting_to, it) }
        }

        if (state is Stolm.State.Unreachable) {
            Stolm.update(Stolm.State.Idle)
            // on Android 17 the TV may have been kept away by the local network protection
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN && ContextCompat.checkSelfPermission(
                    requireContext(), Manifest.permission.ACCESS_LOCAL_NETWORK
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                pendingCastTarget = state.target.toBundle()
                requestLocalNetwork.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
            }
        }
    }
    // endregion

    // region Mini Player
    /**
     * Ticks the mini-player progress bar while the player is collapsed and playing. Paused, the
     * bar cannot move: it is drawn once at the exact position and the tick stops until the
     * playback goes on (see [restartMiniProgress]).
     */
    private val miniProgressUpdater = object : Runnable {
        override fun run() {
            val binding = _binding ?: return
            if (::playerController.isInitialized) {
                val duration = playerController.duration
                if (duration > 0) {
                    binding.miniplayerProgress.progress =
                        (playerController.currentPosition * 1000 / duration).toInt()
                }
                if (!playerController.isPlaying) return
            }
            handler.postDelayed(this, MINI_PROGRESS_TICK_MS)
        }
    }

    /** Redraws the mini player's bar now and ticks it again if it is on show and playing. */
    private fun restartMiniProgress() {
        handler.removeCallbacks(miniProgressUpdater)
        if (commonPlayerViewModel.isMiniPlayerVisible.value == true &&
            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        ) {
            handler.post(miniProgressUpdater)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun initializeTransitionLayout(restoreMiniPlayer: Boolean) {
        baseActivity.setPlayerContainerProgress(0f)

        binding.playerMotionLayout.addTransitionListener(object : TransitionAdapter() {
            override fun onTransitionChange(
                motionLayout: MotionLayout?,
                startId: Int,
                endId: Int,
                progress: Float
            ) {
                if (_binding == null) return

                baseActivity.setPlayerContainerProgress(progress.absoluteValue)
                ambience?.onPageMoved()
                // once per transition, not on every frame (it restarts a fade animation)
                if (binding.player.useController) disableController()
                commonPlayerViewModel.setSheetExpand(false)
            }

            override fun onTransitionCompleted(motionLayout: MotionLayout?, currentId: Int) {
                if (_binding == null) return

                ambience?.invalidateSelf()
                when (currentId) {
                    R.id.start -> onPlayerMaximized()
                    R.id.end -> onPlayerMinimized()
                }
            }
        })

        binding.playerMotionLayout
            .addSwipeDownListener {
                if (commonPlayerViewModel.isMiniPlayerVisible.value == true) {
                    closeMiniPlayer()
                }
            }

        // Le lecteur s'ouvre en glissant du mini (progress 1) vers le plein écran
        // (progress 0). Lancer transitionToStart() ici, avant la première passe de
        // layout du MotionLayout, est non déterministe : ~1 fois sur 3 la transition
        // était ignorée et le lecteur restait en mini (petit carré à gauche, le son
        // tournant). On fixe l'état mini tout de suite, puis on anime une fois le
        // layout effectué (doOnLayout s'exécute aussitôt si la vue est déjà mesurée).
        // A player that was collapsed when the activity got recreated (rotation) stays the
        // mini player instead of popping back open over the content.
        binding.playerMotionLayout.progress = 1F
        binding.playerMotionLayout.doOnLayout {
            if (_binding == null) return@doOnLayout
            if (restoreMiniPlayer) onPlayerMinimized()
            else binding.playerMotionLayout.transitionToStart()
        }

        val activity = requireActivity()
        PictureInPictureCompat.setPictureInPictureParams(activity, pipParams)
    }

    private fun onPlayerMaximized() {
        commonPlayerViewModel.isMiniPlayerVisible.value = false
        binding.player.updateCurrentSubtitle(viewModel.currentCaptionId)
        binding.player.useController = true
        baseActivity.setPlayerContainerProgress(0f)
        // the page settling behind the fullscreen window must not turn the screen back
        if (commonPlayerViewModel.isFullscreen.value != true) {
            commonPlayerViewModel.setSheetExpand(true)
            changeOrientationMode()
        }
        baseActivity.clearSearchViewFocus()
        updateMaxSheetHeight()
    }

    private fun onPlayerMinimized() {
        commonPlayerViewModel.isMiniPlayerVisible.value = true
        binding.player.updateCurrentSubtitle(null)
        disableController()
        commonPlayerViewModel.setSheetExpand(null)
        hideSkipButton()

        baseActivity.setPlayerContainerProgress(1f)
        releaseOrientationHold()
        baseActivity.requestOrientationChange()
        updateMaxSheetHeight()
    }

    private fun closeMiniPlayer() {
        binding
            .playerMotionLayout
            .animateDown(
                duration = 300L,
                dy = 500F,
                onEnd = ::killPlayerFragment
            )
    }

    private fun updatePlayPauseButton() {
        if (!::playerController.isInitialized) return
        val playPauseAction = PlayerHelper.getPlayPauseActionIcon(playerController)
        binding.playImageView.setImageResource(playPauseAction)
        binding.playImageView.contentDescription =
            getString(PlayerHelper.getPlayPauseActionLabel(playerController))
    }

    /**
     * Applies the collapsed mini-player chrome: the video thumbnail gets rounded corners
     * matching the card, and a discreet progress bar tracks playback. Both are reverted
     * (square corners, hidden bar) once the player is expanded again.
     */
    private fun updateMiniPlayerChrome(mini: Boolean) {
        if (_binding == null) return

        binding.player.clipToOutline = mini
        binding.player.outlineProvider = if (mini) {
            object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(
                        0, 0, view.width, view.height,
                        resources.getDimension(R.dimen.watube_mini_player_video_radius)
                    )
                }
            }
        } else {
            ViewOutlineProvider.BACKGROUND
        }

        binding.miniplayerProgress.isVisible = mini
        handler.removeCallbacks(miniProgressUpdater)
        if (mini) handler.post(miniProgressUpdater)
    }
    // endregion

    // region Background Playback
    fun switchToAudioMode() {
        if (!::playerController.isInitialized) return

        playerController.sendCustomCommand(
            AbstractPlayerService.runPlayerActionCommand,
            Bundle().apply {
                putBoolean(PlayerCommand.TOGGLE_AUDIO_ONLY_MODE.name, true)
            }
        )
        playerController.sendCustomCommand(
            AbstractPlayerService.runPlayerActionCommand,
            Bundle().apply {
                putBoolean(PlayerCommand.SET_AUTOPLAY_COUNTDOWN_ENABLED.name, false)
            }
        )

        binding.player.detachPlayer()

        controllerReleasedHere = true
        playerController.release()
        killPlayerFragment()

        NavigationHelper.openAudioPlayerFragment(requireContext(), offlinePlayer = isOffline)
    }
    // endregion

    // region Playing Queue
    fun playNextVideo() {
        if (!::playerController.isInitialized) return

        playerController.sendCustomCommand(
            AbstractPlayerService.runPlayerActionCommand,
            Bundle().apply {
                putString(PlayerCommand.PLAY_NEXT_VIDEO.name, "")
            }
        )
    }
    // endregion

    // region Video Details
    private fun toggleVideoInfoVisibility(show: Boolean) {
        binding.descriptionLayout.collapseDescription()
        binding.descriptionLayout.isInvisible = !show
        binding.relatedRecView.isInvisible = !show
        binding.playerChannel.isInvisible = !show
        binding.watubeNextTitle.isInvisible = !show || !hasRelatedStreams
        playerBackgroundBinding.videoTransitionProgress.isVisible = !show
    }

    private fun handleLink(link: String) {
        val uri = link.toUri()
        val videoId = TextUtils.getVideoIdFromUri(uri)

        if (videoId.isNullOrEmpty()) {
            // description links are untrusted: never hand a foreign scheme to another app
            val ctx = context ?: return
            // a link whose real destination cannot be shown (ExternalLink.parse) is not opened
            if (!IntentHelper.isAllowedLink(link) || ExternalLink.parse(link) == null) {
                ctx.toastFromMainThread(R.string.error)
                return
            }
            // the user sees where it really leads first (ExternalLinkSheet, then openExternalLink)
            ExternalLinkSheet.newInstance(link).show(childFragmentManager)
            return
        }

        if (videoId == this.videoId) {
            uri.getQueryParameter("t")?.toTimeInSeconds()?.let {
                if (::playerController.isInitialized) {
                    playerController.seekTo(it * 1000)
                }
            }
        } else {
            playVideo(videoId)
        }
    }

    /** A link confirmed in [ExternalLinkSheet], already cleaned of its trackers. */
    private fun openExternalLink(link: String) {
        val ctx = context ?: return
        onUserLeaveHint()
        try {
            startActivity(Intent(Intent.ACTION_VIEW, link.toUri()))
        } catch (_: Exception) {
            ctx.toastFromMainThread(R.string.error)
        }
    }
    // endregion
}
