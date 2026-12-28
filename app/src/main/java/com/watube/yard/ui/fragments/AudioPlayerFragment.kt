package com.watube.yard.ui.fragments

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.DateUtils
import android.view.View
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedCallback
import androidx.constraintlayout.motion.widget.MotionLayout
import androidx.constraintlayout.motion.widget.TransitionAdapter
import androidx.core.math.MathUtils.clamp
import com.watube.yard.extensions.bundleOf
import androidx.core.view.doOnLayout
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.core.view.updatePaddingRelative
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.commit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import com.watube.yard.R
import com.watube.yard.api.JsonHelper
import com.watube.yard.api.obj.ChapterSegment
import com.watube.yard.constants.IntentData
import com.watube.yard.databinding.FragmentAudioPlayerBinding
import com.watube.yard.enums.PlayerCommand
import com.watube.yard.extensions.dpToPx
import com.watube.yard.extensions.navigateVideo
import com.watube.yard.extensions.seekBy
import com.watube.yard.extensions.toID
import com.watube.yard.extensions.togglePlayPauseState
import com.watube.yard.extensions.updateIfChanged
import com.watube.yard.helpers.AudioHelper
import com.watube.yard.helpers.BackgroundHelper
import com.watube.yard.helpers.ClipboardHelper
import com.watube.yard.helpers.ImageHelper
import com.watube.yard.helpers.NavigationHelper
import com.watube.yard.helpers.PlayerHelper
import com.watube.yard.helpers.ThemeHelper
import com.watube.yard.parcelable.PlayerData
import com.watube.yard.services.AbstractPlayerService
import com.watube.yard.services.OfflinePlayerService
import com.watube.yard.services.OnlinePlayerService
import com.watube.yard.ui.activities.AbstractPlayerHostActivity
import com.watube.yard.ui.extensions.getSystemInsets
import com.watube.yard.ui.extensions.preferLowFrameRate
import com.watube.yard.ui.extensions.setOnBackPressed
import com.watube.yard.ui.interfaces.AudioPlayerOptions
import com.watube.yard.ui.listeners.AudioPlayerThumbnailListener
import com.watube.yard.ui.models.ChaptersViewModel
import com.watube.yard.ui.models.CommonPlayerViewModel
import com.watube.yard.ui.sheets.ChaptersBottomSheet
import com.watube.yard.ui.sheets.PlaybackOptionsSheet
import com.watube.yard.ui.sheets.PlayingQueueSheet
import com.watube.yard.ui.sheets.SleepTimerSheet
import com.watube.yard.ui.sheets.VideoOptionsBottomSheet
import com.watube.yard.ui.tools.SleepTimer
import com.watube.yard.ui.views.VolumeControl
import com.watube.yard.util.DataSaverMode
import com.watube.yard.util.PlayingQueue
import com.watube.yard.util.liveDelayMs
import com.watube.yard.util.returnToLive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.absoluteValue

@androidx.annotation.OptIn(UnstableApi::class)
class AudioPlayerFragment : Fragment(R.layout.fragment_audio_player), AudioPlayerOptions {
    // region Background Playback
    private var _binding: FragmentAudioPlayerBinding? = null

    private val viewModel: CommonPlayerViewModel by activityViewModels()
    // endregion

    // region Chapters
    private val chaptersModel: ChaptersViewModel by activityViewModels()
    // endregion

    // region Background Playback
    // for the transition
    private var transitionStartId = 0
    private var transitionEndId = 0

    private var handler = Handler(Looper.getMainLooper())

    /** whether an update of the seek bar / chapter index is already pending */
    private var seekBarUpdateScheduled = false
    // endregion

    // region Chapters
    private var chapterIndexUpdateScheduled = false

    private fun scheduleChapterIndexUpdate(delayMs: Long) {
        if (chapterIndexUpdateScheduled || !isPolling) return
        chapterIndexUpdateScheduled = true
        handler.postDelayed({
            chapterIndexUpdateScheduled = false
            updateChapterIndex()
        }, delayMs)
    }

    private fun updateChapterIndex() {
        // nothing to follow without chapters: called again once the next metadata brings some
        if (_binding == null || chaptersModel.chapters.isEmpty()) return

        scheduleChapterIndexUpdate(
            if (playerController?.isPlaying == true) CHAPTER_UPDATE_INTERVAL_PLAYING
            else CHAPTER_UPDATE_INTERVAL_PAUSED
        )

        val currentIndex =
            PlayerHelper.getCurrentChapterIndex(
                playerController?.currentPosition ?: return,
                chaptersModel.chapters
            )
        chaptersModel.currentChapterIndex.updateIfChanged(currentIndex ?: return)
    }
    // endregion

    // region Background Playback
    /** last values shown in the seek bar labels, used to skip redundant text layouts */
    private var lastDurationText: String? = null
    private var lastPositionText: String? = null
    private var lastLiveState = false to false

    private var isPaused = !PlayerHelper.playAutomatically

    var isOffline: Boolean = false
        private set
    private var playerController: MediaController? = null

    val binding get() = _binding!!

    private val activity get() = context as AbstractPlayerHostActivity

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)


        isOffline = requireArguments().getBoolean(IntentData.offlinePlayer)

        BackgroundHelper.startMediaService(
            requireContext(),
            if (isOffline) OfflinePlayerService::class.java else OnlinePlayerService::class.java,
            // the session was stopped from outside: close the screen. killFragment() clears
            // playerController before its own release, so that one is skipped here.
            onDisconnected = { if (_binding != null && playerController === it) killFragment(false) },
        ) {
            if (_binding == null) {
                it.sendCustomCommand(AbstractPlayerService.stopServiceCommand, Bundle.EMPTY)
                it.release()
                return@startMediaService
            }

            playerController = it
            handleServiceConnection()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentAudioPlayerBinding.bind(view)
        super.onViewCreated(view, savedInstanceState)

        // manually apply additional padding for edge-to-edge compatibility
        activity.getSystemInsets()?.let { systemBars ->
            with(binding.audioPlayerMain) {
                setPadding(
                    paddingLeft,
                    paddingTop + systemBars.top,
                    paddingRight,
                    paddingBottom + systemBars.bottom
                )
            }
        }

        initializeTransitionLayout()

        // select the title TV in order for it to automatically scroll
        binding.title.isSelected = true
        binding.uploader.isSelected = true

        binding.title.setOnLongClickListener {
            ClipboardHelper.save(requireContext(), text = binding.title.text.toString())
            true
        }

        binding.minimizePlayer.setOnClickListener {
            activity.minimizePlayerContainerLayout()
            binding.playerMotionLayout.transitionToEnd()
        }

        binding.autoPlay.isChecked = PlayerHelper.autoPlayEnabled
        binding.autoPlay.setOnCheckedChangeListener { _, isChecked ->
            PlayerHelper.autoPlayEnabled = isChecked
        }

        binding.prev.setOnClickListener {
            playerController?.navigateVideo(PlayingQueue.getPrev() ?: return@setOnClickListener)
        }

        binding.next.setOnClickListener {
            playerController?.navigateVideo(PlayingQueue.getNext() ?: return@setOnClickListener)
        }

        binding.rewindBTN.setOnClickListener {
            playerController?.seekBy(-PlayerHelper.seekIncrement)
        }
        binding.forwardBTN.setOnClickListener {
            playerController?.seekBy(PlayerHelper.seekIncrement)
        }

        childFragmentManager.setFragmentResultListener(
            PlayingQueueSheet.PLAYING_QUEUE_REQUEST_KEY,
            viewLifecycleOwner
        ) { _, args ->
            playerController?.navigateVideo(
                args.getString(IntentData.videoId) ?: return@setFragmentResultListener
            )
        }
        binding.openQueue.setOnClickListener {
            PlayingQueueSheet().show(childFragmentManager)
        }

        binding.playbackOptions.setOnClickListener {
            playerController?.let {
                PlaybackOptionsSheet(it)
                    .show(childFragmentManager)
            }
        }

        binding.sleepTimer.setOnClickListener {
            SleepTimerSheet().show(childFragmentManager)
        }

        binding.openVideo.setOnClickListener {
            val currentId = PlayingQueue.getCurrent()?.url?.toID()
            switchToVideoMode(currentId ?: return@setOnClickListener)
        }

        childFragmentManager.setFragmentResultListener(
            ChaptersBottomSheet.SEEK_TO_POSITION_REQUEST_KEY,
            viewLifecycleOwner
        ) { _, bundle ->
            playerController?.seekTo(bundle.getLong(IntentData.currentPosition))
        }

        chaptersModel.chaptersLiveData.observe(viewLifecycleOwner) { chapters ->
            _binding?.openChapters?.isVisible = !chapters.isNullOrEmpty()
        }

        binding.openChapters.setOnClickListener {
            ChaptersBottomSheet()
                .apply {
                    arguments = bundleOf(
                        IntentData.duration to playerController?.duration?.div(1000)
                    )
                }
                .show(childFragmentManager)
        }

        binding.miniPlayerClose.setOnClickListener {
            killFragment(true)
        }

        val listener = AudioPlayerThumbnailListener(requireContext(), this)
        binding.thumbnail.setOnTouchListener(listener)

        binding.playPause.setOnClickListener {
            playerController?.togglePlayPauseState()
        }

        binding.miniPlayerPause.setOnClickListener {
            playerController?.togglePlayPauseState()
        }

        binding.showMore.setOnClickListener {
            onLongTap()
        }

        volumeControl = VolumeControl(
            AudioHelper(requireContext()),
            binding.volumeControls,
            binding.volumeProgressBar,
            binding.volumeImageView,
            binding.volumeTextView
        )

        if (!PlayerHelper.playAutomatically) updatePlayPauseButton()

        updateChapterIndex()

        val onBackPressedCallback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                binding.audioPlayerContainer.isClickable = false
                binding.playerMotionLayout.transitionToEnd()
                activity.minimizePlayerContainerLayout()
                activity.requestOrientationChange()
            }

            override fun handleOnBackProgressed(backEvent: BackEventCompat) {
                binding.playerMotionLayout.progress = backEvent.progress
            }

            override fun handleOnBackCancelled() {
                binding.playerMotionLayout.transitionToStart()
            }
        }
        setOnBackPressed(onBackPressedCallback)

        viewModel.isMiniPlayerVisible.observe(viewLifecycleOwner) { isMiniPlayerVisible ->
            // re-add the callback on top of the back pressed dispatcher listeners stack,
            // so that it's the first one to become called while the full player is visible
            if (!isMiniPlayerVisible) {
                onBackPressedCallback.remove()
                setOnBackPressed(onBackPressedCallback)
            }

            // if the player is minimized, the fragment behind the player should handle the event
            onBackPressedCallback.isEnabled = isMiniPlayerVisible != true

            // collapsed: the same rounded Solar card as the video mini player; expanded: the
            // plain full screen surface (the card outline must not frame the whole screen)
            if (isMiniPlayerVisible == true) {
                val glass = activity.miniPlayerBackground(binding.audioPlayerContainer)
                if (glass != null) {
                    binding.audioPlayerContainer.background = glass
                } else {
                    binding.audioPlayerContainer.setBackgroundResource(R.drawable.watube_miniplayer_background)
                }
            } else {
                binding.audioPlayerContainer.setBackgroundColor(
                    ThemeHelper.getThemeColor(
                        requireContext(),
                        com.google.android.material.R.attr.colorSurfaceContainer
                    )
                )
            }
        }
    }

    fun switchToVideoMode(videoId: String) {
        playerController?.sendCustomCommand(
            AbstractPlayerService.runPlayerActionCommand,
            bundleOf(PlayerCommand.TOGGLE_AUDIO_ONLY_MODE.name to false)
        )

        killFragment(false)

        NavigationHelper.openVideoPlayerFragment(
            context = requireContext(),
            playerData = PlayerData(
                videoId = videoId,
                isOffline = isOffline
            ),
            alreadyStarted = true
        )
    }

    private fun killFragment(stopPlayer: Boolean) {
        viewModel.isMiniPlayerVisible.value = false

        if (stopPlayer) playerController?.sendCustomCommand(
            AbstractPlayerService.stopServiceCommand,
            Bundle.EMPTY
        )
        playerController?.release()
        playerController = null

        viewModel.isFullscreen.value = false
        binding.playerMotionLayout.transitionToEnd()
        // removed before the transition ends: clear the dim behind the player here
        activity.minimizePlayerContainerLayout()
        activity.supportFragmentManager.commit {
            remove(this@AudioPlayerFragment)
        }
    }

    /** Returns false when this screen has no live player left to play [videoId]. */
    fun playNextVideo(videoId: String, playerData: PlayerData? = null): Boolean {
        val controller = playerController?.takeIf { it.isConnected } ?: return false
        controller.navigateVideo(videoId, playerData)
        return true
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun initializeTransitionLayout() {
        activity.setPlayerContainerProgress(0f)

        binding.playerMotionLayout.addTransitionListener(object : TransitionAdapter() {
            override fun onTransitionChange(
                motionLayout: MotionLayout?,
                startId: Int,
                endId: Int,
                progress: Float
            ) {
                activity.setPlayerContainerProgress(progress.absoluteValue)
                transitionEndId = endId
                transitionStartId = startId
            }

            override fun onTransitionCompleted(motionLayout: MotionLayout?, currentId: Int) {
                if (currentId == transitionEndId) {
                    viewModel.isMiniPlayerVisible.value = true
                    activity.minimizePlayerContainerLayout()
                } else if (currentId == transitionStartId) {
                    viewModel.isMiniPlayerVisible.value = false
                    activity.maximizePlayerContainerLayout()
                }
            }
        })

        // fix the initial state now, animate once laid out: a transition started before the
        // first layout pass of the MotionLayout is sometimes dropped (same as PlayerFragment)
        val minimize = arguments?.getBoolean(IntentData.minimizeByDefault, false) == true
        binding.playerMotionLayout.progress = if (minimize) 0f else 1f
        binding.playerMotionLayout.doOnLayout {
            val binding = _binding ?: return@doOnLayout
            if (minimize) binding.playerMotionLayout.transitionToEnd()
            else binding.playerMotionLayout.transitionToStart()
        }
    }

    /**
     * Load the information from a new stream into the UI
     */
    private fun updateStreamInfo(metadata: MediaMetadata) {
        val binding = _binding ?: return

        binding.title.text = metadata.title
        binding.miniPlayerTitle.text = metadata.title

        binding.uploader.text = metadata.artist
        binding.uploader.setOnClickListener {
            val uploaderId = metadata.composer?.toString() ?: return@setOnClickListener
            NavigationHelper.navigateChannel(requireContext(), uploaderId)
        }

        val artworkUri = metadata.artworkUri
        val artworkData = metadata.artworkData
        when {
            artworkUri != null -> updateThumbnailAsync { ImageHelper.getImage(requireContext(), artworkUri) }
            // a download: its cover is decrypted in memory and never gets a file or an URI
            artworkData != null -> updateThumbnailAsync { decodeArtwork(artworkData) }
        }

        initializeSeekBar()
    }

    private suspend fun decodeArtwork(artwork: ByteArray): Bitmap? = withContext(Dispatchers.Default) {
        BitmapFactory.decodeByteArray(artwork, 0, artwork.size)
    }

    private fun updateThumbnailAsync(loadThumbnail: suspend () -> Bitmap?) {
        if (DataSaverMode.isEnabled(requireContext()) && !isOffline) {
            binding.progress.isVisible = false
            binding.thumbnail.setImageResource(R.drawable.ic_launcher_monochrome)
            val primaryColor = ThemeHelper.getThemeColor(
                requireContext(),
                androidx.appcompat.R.attr.colorPrimary
            )
            binding.thumbnail.setColorFilter(primaryColor)
            return
        }

        binding.progress.isVisible = true
        binding.thumbnail.isGone = true
        // reset color filter if data saver mode got toggled or conditions for it changed
        binding.thumbnail.setColorFilter(Color.TRANSPARENT)

        // tied to the view: the bitmap must never land in the views of a destroyed fragment
        viewLifecycleOwner.lifecycleScope.launch {
            val bitmap = loadThumbnail()
            val binding = _binding ?: return@launch
            binding.thumbnail.setImageBitmap(bitmap)
            binding.miniPlayerThumbnail.setImageBitmap(bitmap)
            // no picture (data saver, image unavailable): the bubble keeps no empty slot, its
            // title starts at the same distance from the edge as the buttons end
            binding.miniPlayerThumbnail.isVisible = bitmap != null
            binding.miniPlayerTitle.updatePaddingRelative(
                start = (if (bitmap != null) MINI_TITLE_GAP_DP else MINI_EDGE_DP).dpToPx()
            )
            binding.thumbnail.isVisible = true
            binding.progress.isGone = true
        }
    }

    private fun initializeSeekBar() {
        listOf(binding.timeBar, binding.currentPosition, binding.duration).forEach { it.preferLowFrameRate() }
        binding.timeBar.addOnChangeListener { _, value, fromUser ->
            if (!fromUser) return@addOnChangeListener
            val position = value.toLong() * 1000
            playerController?.let {
                val isLiveEdge = it.isCurrentMediaItemLive && it.liveDelayMs(position) == 0L
                if (isLiveEdge) it.seekToDefaultPosition() else it.seekTo(position)
            }
        }
        binding.currentPosition.setOnClickListener {
            playerController?.takeIf { it.isCurrentMediaItemLive }?.returnToLive()
        }
        updateSeekBar()
    }

    /**
     * Battery: the labels are only polled while the screen shows them. In the background (the
     * usual case for audio, screen off) the loops used to run for the whole listening session.
     */
    private val isPolling get() = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    override fun onResume() {
        super.onResume()
        // the loops stopped while hidden: catch up and start them again (the fragment only
        // counts as started once onStart() returned, hence here)
        updateSeekBar()
        updateChapterIndex()
    }

    /**
     * Only ever keeps one seek bar update pending, so that repeated initializations
     * don't stack multiple polling loops on top of each other.
     */
    private fun scheduleSeekBarUpdate(delayMs: Long) {
        if (seekBarUpdateScheduled || !isPolling) return
        seekBarUpdateScheduled = true
        handler.postDelayed({
            seekBarUpdateScheduled = false
            updateSeekBar()
        }, delayMs)
    }

    /**
     * Update the position, duration and text views belonging to the seek bar
     */
    private fun updateSeekBar() {
        val binding = _binding ?: return
        val isLive = playerController?.isCurrentMediaItemLive == true
        val liveDelay = if (isLive) playerController?.liveDelayMs() ?: 0 else 0
        showLiveState(isLive, isBehind = liveDelay > 0)
        if (isLive && liveDelay == 0L) {
            // a live has no progress: the bar is full as long as playback follows it
            binding.timeBar.value = binding.timeBar.valueTo
            setTimeLabels(getString(R.string.live), "")
            scheduleSeekBarUpdate(SEEK_BAR_UPDATE_INTERVAL_PAUSED)
            return
        }
        val duration = playerController?.duration?.takeIf { it > 0 } ?: let {
            // if there's no duration available, clear everything
            binding.timeBar.value = 0f
            setTimeLabels("", "")
            scheduleSeekBarUpdate(SEEK_BAR_UPDATE_INTERVAL_PAUSED)
            return
        }
        val currentPosition = playerController?.currentPosition?.toFloat() ?: 0f

        if (isLive) {
            setTimeLabels(getString(R.string.live), "-${DateUtils.formatElapsedTime(liveDelay / 1000)}")
        } else {
            setTimeLabels(
                DateUtils.formatElapsedTime((currentPosition / 1000).toLong()),
                DateUtils.formatElapsedTime(duration / 1000)
            )
        }

        // update the time bar current value and maximum value
        binding.timeBar.valueTo = (duration / 1000).toFloat()
        binding.timeBar.value = clamp(
            currentPosition / 1000,
            binding.timeBar.valueFrom,
            binding.timeBar.valueTo
        )

        scheduleSeekBarUpdate(
            if (playerController?.isPlaying == true) nextSeekBarChange(currentPosition.toLong(), duration)
            else SEEK_BAR_UPDATE_INTERVAL_PAUSED
        )
    }

    /** Only writes the labels when they change, to avoid a text layout every tick. */
    private fun setTimeLabels(position: String, duration: String) {
        if (duration != lastDurationText) {
            lastDurationText = duration
            binding.duration.text = duration
        }
        if (position != lastPositionText) {
            lastPositionText = position
            binding.currentPosition.text = position
        }
    }

    /** The mark of a live stream, as in the video player: a dot, faded once the user went back. */
    private fun showLiveState(isLive: Boolean, isBehind: Boolean) {
        val state = isLive to isBehind
        if (state == lastLiveState) return
        lastLiveState = state

        val context = requireContext()
        val dot = if (isLive) context.getDrawable(R.drawable.watube_live_dot)?.mutate() else null
        if (isBehind) dot?.setTint(binding.duration.currentTextColor)
        binding.currentPosition.compoundDrawablePadding = LIVE_DOT_GAP_DP.dpToPx()
        binding.currentPosition.setCompoundDrawablesRelativeWithIntrinsicBounds(dot, null, null, null)

        val color = if (isLive) {
            context.getColor(R.color.watube_live)
        } else {
            ThemeHelper.getThemeColor(context, androidx.appcompat.R.attr.colorPrimary)
        }
        binding.timeBar.trackActiveTintList = ColorStateList.valueOf(color)
        binding.timeBar.thumbTintList = ColorStateList.valueOf(color)
    }

    /**
     * Battery: time until something changes on screen, the thumb moving by a pixel or the elapsed
     * second, whichever comes first. An hour-long mix moves it by a pixel every few seconds.
     */
    private fun nextSeekBarChange(position: Long, duration: Long): Long {
        val speed = playerController?.playbackParameters?.speed ?: 1f
        val pixel = duration / binding.timeBar.trackWidth.coerceAtLeast(1)
        val second = SECOND_MS - position % SECOND_MS
        return (minOf(maxOf(pixel, SEEK_BAR_UPDATE_INTERVAL_PLAYING), second) / speed).toLong()
            .coerceAtLeast(SEEK_BAR_MIN_DELAY)
    }

    private fun updatePlayPauseButton() {
        playerController?.let {
            val binding = _binding ?: return

            val iconRes = PlayerHelper.getPlayPauseActionIcon(it)
            binding.playPause.setIconResource(iconRes)
            binding.miniPlayerPause.setImageResource(iconRes)
            val label = getString(PlayerHelper.getPlayPauseActionLabel(it))
            binding.playPause.contentDescription = label
            binding.miniPlayerPause.contentDescription = label
        }
    }

    private fun handleServiceConnection() {
        playerController?.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                super.onIsPlayingChanged(isPlaying)

                updatePlayPauseButton()
                isPaused = !isPlaying
                if (isPlaying) {
                    SleepTimer.startForVideo(requireContext(), PlayingQueue.getCurrent()?.url?.toID())
                }

                // the polling runs less frequently while paused, refresh right away instead
                updateSeekBar()
                updateChapterIndex()
            }

            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                super.onMediaMetadataChanged(mediaMetadata)

                updateStreamInfo(mediaMetadata)
                // JSON-encode as work-around for https://github.com/androidx/media/issues/564
                val chapters: List<ChapterSegment>? =
                    mediaMetadata.extras?.getString(IntentData.chapters)?.let {
                        JsonHelper.json.decodeFromString(it)
                    }
                chaptersModel.chaptersLiveData.value = chapters
                updateChapterIndex()
            }
        })
        playerController?.mediaMetadata?.let { updateStreamInfo(it) }
        // JSON-encode as work-around for https://github.com/androidx/media/issues/564
        chaptersModel.chaptersLiveData.value =
            playerController?.mediaMetadata?.extras?.getString(IntentData.chapters)?.let {
                JsonHelper.json.decodeFromString(it)
            }

        updatePlayPauseButton()
        updateChapterIndex()
        initializeSeekBar()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        // stop the seek bar and chapter polling loops
        handler.removeCallbacksAndMessages(null)
        volumeControl = null
        // a new view starts with neither
        lastLiveState = false to false
        lastDurationText = null
        lastPositionText = null
        _binding = null
    }

    override fun onSingleTap() {
        playerController?.togglePlayPauseState()
    }

    override fun onLongTap() {
        val current = PlayingQueue.getCurrent() ?: return
        VideoOptionsBottomSheet()
            .apply {
                arguments = bundleOf(IntentData.streamItem to current)
            }
            .show(childFragmentManager)
    }
    // endregion

    // region Player Gestures
    private var volumeControl: VolumeControl? = null

    override fun onSwipe(distanceY: Float) {
        if (!PlayerHelper.swipeGestureEnabled) return

        volumeControl?.move(distanceY / VOLUME_SWIPE_LENGTH_PX)
    }

    override fun onSwipeEnd() {
        if (!PlayerHelper.swipeGestureEnabled) return

        volumeControl?.hide()
    }
    // endregion

    companion object {
        // region Player Gestures
        private const val LIVE_DOT_GAP_DP = 4f

        // Swipe that goes through the whole volume range
        private const val VOLUME_SWIPE_LENGTH_PX = 300f
        // endregion

        // region Background Playback
        private const val SEEK_BAR_UPDATE_INTERVAL_PLAYING = 200L
        private const val SEEK_BAR_UPDATE_INTERVAL_PAUSED = 500L
        private const val SEEK_BAR_MIN_DELAY = 50L
        private const val SECOND_MS = 1000L
        // endregion

        // region Chapters
        private const val CHAPTER_UPDATE_INTERVAL_PLAYING = 500L
        private const val CHAPTER_UPDATE_INTERVAL_PAUSED = 1000L
        // endregion

        /** Mini player: the title's gap after the thumbnail (as in the layout), and from the edge. */
        private const val MINI_TITLE_GAP_DP = 8f
        private const val MINI_EDGE_DP = 16f
    }
}
