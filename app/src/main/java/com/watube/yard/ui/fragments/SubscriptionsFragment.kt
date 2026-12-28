package com.watube.yard.ui.fragments

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.widget.Button
import androidx.core.text.bold
import androidx.core.text.buildSpannedString
import androidx.core.text.color
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.children
import androidx.core.view.isGone
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.watube.yard.R
import com.watube.yard.api.obj.StreamItem
import com.watube.yard.constants.IntentData
import com.watube.yard.constants.PreferenceKeys
import com.watube.yard.databinding.FragmentSubscriptionsBinding
import com.watube.yard.db.DatabaseHelper
import com.watube.yard.db.DatabaseHolder
import com.watube.yard.extensions.bundleOf
import com.watube.yard.extensions.toID
import com.watube.yard.helpers.NavigationHelper
import com.watube.yard.helpers.PreferenceHelper
import com.watube.yard.helpers.ThemeHelper
import com.watube.yard.obj.SelectableOption
import com.watube.yard.parcelable.PlayerData
import com.watube.yard.ui.adapters.RailChannel
import com.watube.yard.ui.adapters.SubscriptionRailAdapter
import com.watube.yard.ui.adapters.VideoCardsAdapter
import com.watube.yard.ui.base.BottomBarOverlay
import com.watube.yard.ui.base.DynamicLayoutManagerFragment
import com.watube.yard.ui.base.RunsUnderTopBar
import com.watube.yard.ui.base.UnderTopBar
import com.watube.yard.ui.models.SubscriptionsViewModel
import com.watube.yard.ui.sheets.ChannelGroupsSheet
import com.watube.yard.ui.sheets.FilterSortBottomSheet
import com.watube.yard.ui.sheets.FilterSortBottomSheet.Companion.FILTER_SORT_REQUEST_KEY
import com.watube.yard.ui.sheets.SubscriptionsBottomSheet
import com.watube.yard.ui.views.Efecto
import com.watube.yard.util.PlayingQueue
import com.google.android.material.chip.Chip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

// region Feed
class SubscriptionsFragment :
    DynamicLayoutManagerFragment(R.layout.fragment_subscriptions), RunsUnderTopBar {
    private var _binding: FragmentSubscriptionsBinding? = null

    /** Height of the app's top bar, which the header (and the feed) run on under. */
    private var topBar = 0

    /** Refits the feed's frame under the header, for a new top bar height. */
    private var refitFeed: (() -> Unit)? = null
    private val binding get() = _binding!!

    private val viewModel: SubscriptionsViewModel by activityViewModels()

    // -1: all
    // -2: ungrouped
    private var selectedFilterGroup
        set(value) = PreferenceHelper.putInt(PreferenceKeys.SELECTED_CHANNEL_GROUP, value)
        get() = PreferenceHelper.getInt(PreferenceKeys.SELECTED_CHANNEL_GROUP, -1)

    private var isAppBarFullyExpanded = true

    /** guards the feed progress bar hide animation against stale, still-pending end actions */
    private var feedProgressAnimToken = 0

    private var feedAdapter = VideoCardsAdapter()
    private val railAdapter = SubscriptionRailAdapter(::onRailChannelSelected)
    private val compactRailAdapter = SubscriptionRailAdapter(::onRailChannelSelected, compact = true)

    private var selectedSortOrder = PreferenceHelper.getInt(PreferenceKeys.FEED_SORT_ORDER, 0)
        set(value) {
            PreferenceHelper.putInt(PreferenceKeys.FEED_SORT_ORDER, value)
            field = value
        }

    private var hideWatched =
        PreferenceHelper.getBoolean(PreferenceKeys.HIDE_WATCHED_FROM_FEED, false)
        set(value) {
            PreferenceHelper.putBoolean(PreferenceKeys.HIDE_WATCHED_FROM_FEED, value)
            field = value
        }

    private var showUpcoming =
        PreferenceHelper.getBoolean(PreferenceKeys.SHOW_UPCOMING_IN_FEED, true)
        set(value) {
            PreferenceHelper.putBoolean(PreferenceKeys.SHOW_UPCOMING_IN_FEED, value)
            field = value
        }

    override fun setLayoutManagers(gridItems: Int) {
        _binding?.subFeed?.layoutManager = GridLayoutManager(context, gridItems)
    }

    @SuppressLint("SetTextI18n")
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentSubscriptionsBinding.bind(view)
        super.onViewCreated(view, savedInstanceState)

        // read once, before the feed observer below marks the newest video as seen: kept in the
        // activity scoped view model so a rotation or a channel visit keeps the badges
        if (viewModel.feedSeenBefore == null) {
            viewModel.feedSeenBefore = PreferenceHelper.getLastCheckedFeedTime(seenByUser = true)
        }

        setupSortAndFilter()

        binding.subFeed.adapter = feedAdapter

        // the feed runs on under the compact bar and the top bar, which show it through
        // Efecto's glass
        refitFeed = Efecto.runFrameUnder(
            binding.subscriptionsAppBar,
            binding.subBackdrop,
            overlap = { topBar + foldedRoom() }
        ) { room -> _binding?.let { Efecto.padUnder(it.subFeed, room) } }
        fitUnderTopBar()

        // Check if the AppBarLayout is fully expanded, and fold the header with the scroll
        binding.subscriptionsAppBar.addOnOffsetChangedListener { appBar, verticalOffset ->
            isAppBarFullyExpanded = verticalOffset == 0
            // the top bar's buttons sit on the glass alone, never over the header
            UnderTopBar.clip(binding.subsExpanded, verticalOffset)
            val range = appBar.totalScrollRange
            applyHeaderFold(if (range > 0) -verticalOffset / range.toFloat() else 0f)
        }

        // Determine if the child can scroll up
        binding.subRefresh.setOnChildScrollUpCallback { _, _ ->
            !isAppBarFullyExpanded || binding.subFeed.canScrollVertically(-1)
        }

        binding.subRefresh.isEnabled = true
        binding.subProgress.isVisible = true

        // none loaded yet, or loaded before a subscription change (empty before the first one)
        if (viewModel.currentFeed == null) {
            viewModel.fetchFeed(requireContext(), forceRefresh = false)
        }

        // only restore the previous state (i.e. scroll position) the first time the feed is shown
        // any other feed updates are caused by manual refreshing and thus should reset the scroll
        // position to zero
        var alreadyShowedFeedOnce = false
        viewModel.videoFeed.observe(viewLifecycleOwner) { feed ->
            if (feed != null) {
                lifecycleScope.launch {
                    showFeed(!alreadyShowedFeedOnce)
                    // the "all caught up" separator inside showFeed must be computed with the
                    // PREVIOUS seen timestamp, so the new one is written only afterwards
                    feed.firstOrNull { !it.isUpcoming }?.uploaded?.let {
                        PreferenceHelper.updateLastFeedWatchedTime(it, true)
                    }
                }
                alreadyShowedFeedOnce = true
            }

            // ungrouped chip is hidden if the user doesn't use channel groups
            binding.chipUngrouped.isVisible = !viewModel.groups.value.isNullOrEmpty()
                    && filterUngroupedStreamItems(feed.orEmpty()).isNotEmpty()
        }

        viewModel.feedProgress.observe(viewLifecycleOwner) { progress ->
            // Every update invalidates a hide animation that is still in flight: its
            // end action is still scheduled (it also runs after cancel()) and used to
            // hide the bar again one frame after a new progress had re-shown it.
            val shown = binding.feedProgressContainer.isVisible
            // the last "n/n" too, so the bar fades out full and not one channel short
            if (progress != null && progress.total > 0) {
                binding.feedProgressText.text = "${progress.currentProgress}/${progress.total}"
                binding.feedProgressBar.max = progress.total
                // one load at a time: the progress only grows and glides, except when the bar
                // appears (it must not sweep back from the previous load)
                binding.feedProgressBar.setProgressCompat(progress.currentProgress, shown)
            }
            if (progress != null && progress.currentProgress < progress.total) {
                feedProgressAnimToken++
                binding.feedProgressContainer.animate().cancel()
                binding.feedProgressContainer.isVisible = true
                binding.feedProgressContainer.alpha = 1f
            } else {
                if (!binding.feedProgressContainer.isVisible) return@observe

                val token = ++feedProgressAnimToken
                binding.feedProgressContainer.animate()
                    .alpha(0f)
                    .withEndAction {
                        val binding = _binding ?: return@withEndAction
                        if (token != feedProgressAnimToken) return@withEndAction
                        binding.feedProgressContainer.isGone = true
                        binding.feedProgressContainer.alpha = 1f
                    }
                    .setDuration(200)
                    .start()
            }
        }

        binding.subRefresh.setOnRefreshListener {
            viewModel.fetchFeed(requireContext(), forceRefresh = true)
        }

        // header button of the mockup's .shd row: same refresh action as the swipe
        binding.headerRefresh.setOnClickListener {
            viewModel.fetchFeed(requireContext(), forceRefresh = true)
        }

        binding.manageSubs.setOnClickListener {
            SubscriptionsBottomSheet()
                .show(childFragmentManager)
        }

        binding.subsRail.adapter = railAdapter
        // the adapter dims the other channels itself: item animations would reset that alpha
        binding.subsRail.itemAnimator = null
        binding.subsRailCompact.adapter = compactRailAdapter
        binding.subsRailCompact.itemAnimator = null
        // drawn as the selected chip of the full header (selected is not an XML attribute)
        binding.subsGroupCompact.isSelected = true
        binding.subsGroupCompact.setOnClickListener {
            binding.subscriptionsAppBar.setExpanded(true, true)
        }
        // the chevron is the chip's end icon: it answers the same way as the chip
        binding.subsGroupCompact.setOnCloseIconClickListener {
            binding.subscriptionsAppBar.setExpanded(true, true)
        }
        ViewCompat.setAccessibilityDelegate(binding.manageSubs, ButtonRoleDelegate)
        railAdapter.selectedId = viewModel.selectedRailChannel
        compactRailAdapter.selectedId = viewModel.selectedRailChannel

        binding.channelGroups.setOnCheckedStateChangeListener { group, _ ->
            selectedFilterGroup = group.children.indexOfFirst { it.id == group.checkedChipId } - 1 // 0th index is "all" button
            updateCompactGroup()

            lifecycleScope.launch {
                showFeed(restoreScrollState = false)
            }
        }

        viewModel.groups.observe(viewLifecycleOwner) {
            lifecycleScope.launch { initChannelGroups() }
        }

        binding.editGroups.setOnClickListener {
            ChannelGroupsSheet().show(childFragmentManager, null)
        }

        binding.subFeed.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                super.onScrollStateChanged(recyclerView, newState)
                viewModel.subFeedRecyclerViewState =
                    recyclerView.layoutManager?.onSaveInstanceState()?.takeIf {
                        recyclerView.computeVerticalScrollOffset() != 0
                    }
            }
        })

        lifecycleScope.launch(Dispatchers.IO) {
            val groups = DatabaseHolder.Database.subscriptionGroupsDao().getAll()
                .sortedBy { it.index }
            viewModel.groups.postValue(groups)
        }
    }

    private fun setupSortAndFilter() {
        binding.filterSort.setOnClickListener {
            childFragmentManager.setFragmentResultListener(
                FILTER_SORT_REQUEST_KEY,
                viewLifecycleOwner
            ) { _, resultBundle ->
                selectedSortOrder = resultBundle.getInt(IntentData.sortOptions)
                hideWatched = resultBundle.getBoolean(IntentData.hideWatched)
                showUpcoming = resultBundle.getBoolean(IntentData.showUpcoming)
                lifecycleScope.launch { showFeed() }
            }

            FilterSortBottomSheet()
                .apply {
                    arguments = bundleOf(
                        IntentData.sortOptions to fetchSortOptions(),
                        IntentData.hideWatched to hideWatched,
                        IntentData.showUpcoming to showUpcoming,
                    )
                }
                .show(childFragmentManager)
        }
    }

    private fun fetchSortOptions(): List<SelectableOption> {
        return resources.getStringArray(R.array.sortOptions)
            .mapIndexed { index, option ->
                SelectableOption(isSelected = index == selectedSortOrder, name = option)
            }
    }

    override fun onResume() {
        super.onResume()
        // Efecto may have been switched in the settings meanwhile
        _binding?.let { Efecto.applyToHeader(it.subscriptionsAppBar, it.subBackdrop) }
    }

    /**
     * The feed runs on under the top bar (brand, theme, bell, menu) as the home does: the
     * header's glass, or its plain fill with Efecto off, covers the bar and runs on down to the
     * compact selection once the header is folded. The loading circle and the empty state stay
     * centred below the bar.
     */
    override fun fitTopBar(height: Int) {
        topBar = height
        if (_binding == null) return
        fitUnderTopBar()
        refitFeed?.invoke()
    }

    /**
     * Room the folded header keeps under the top bar: the compact selection, and under it the
     * glass's fading edge, so the selection stays in the middle of the band that reads as solid.
     */
    private fun foldedRoom() =
        resources.getDimensionPixelSize(R.dimen.watube_subs_compact_bar_height) +
            resources.getDimensionPixelSize(R.dimen.watube_glass_header_fade)

    private fun fitUnderTopBar() {
        UnderTopBar.fitCollapsing(binding.subscriptionsCollapsingTb, topBar, foldedRoom())
        UnderTopBar.fitRefresh(binding.subRefresh, topBar)
        BottomBarOverlay.centerBelow(binding.subProgress, topBar)
        binding.emptyFeed.translationY = topBar / 2f
    }

    override fun onDestroyView() {
        refitFeed = null
        // the adapters outlive the view: detach them so they do not keep the old view tree
        _binding?.subsRail?.adapter = null
        _binding?.subsRailCompact?.adapter = null
        _binding?.subFeed?.adapter = null
        super.onDestroyView()
        _binding = null
    }

    private suspend fun playByGroup(groupIndex: Int) {
        val streams = viewModel.videoFeed.value.orEmpty()
            .filterByGroup(groupIndex)
            .let {
                DatabaseHelper.filterByStreamTypeAndWatchPosition(it, hideWatched, showUpcoming)
            }
            .sortedBySelectedOrder()

        if (streams.isEmpty()) return

        PlayingQueue.setStreams(streams)

        NavigationHelper.navigateVideo(
            requireContext(),
            playerData = PlayerData(
                videoId = streams.first().url,
                keepQueue = true
            )
        )
    }

    private fun filterUngroupedStreamItems(streamItems: List<StreamItem>): List<StreamItem> {
        val groups = viewModel.groups.value.orEmpty()

        return streamItems.filter { streamItem ->
            groups.none { it.channels.contains(streamItem.uploaderUrl.orEmpty().toID()) }
        }
    }

    @SuppressLint("InflateParams")
    private fun initChannelGroups() {
        val binding = _binding ?: return

        val groups = viewModel.groups.value.orEmpty()

        binding.chipAll.isChecked = selectedFilterGroup == -1
        binding.chipAll.setOnLongClickListener {
            lifecycleScope.launch { playByGroup(0) }
            true
        }

        binding.chipUngrouped.isChecked = selectedFilterGroup == -2
        binding.chipUngrouped.setOnLongClickListener {
            lifecycleScope.launch { playByGroup(-1) }
            true
        }

        binding.channelGroups.removeAllViews()
        binding.channelGroups.addView(binding.chipAll)

        groups.forEachIndexed { index, group ->
            val chip = layoutInflater.inflate(R.layout.filter_chip, null) as Chip
            chip.apply {
                id = View.generateViewId()
                isCheckable = true
                text = group.name
                // filter_chip.xml is not part of the editable shell file set, so the
                // mockup metrics carried by @style/Watube.Chip.Subs are mirrored here
                setTextAppearance(R.style.WatubeChipLabel)
                setChipMinHeight(resources.getDimension(R.dimen.watube_chip_min_height))
                setChipStartPadding(0f)
                setTextStartPadding(resources.getDimension(R.dimen.watube_chip_h_padding))
                setTextEndPadding(resources.getDimension(R.dimen.watube_chip_h_padding))
                setChipEndPadding(0f)
                setOnLongClickListener {
                    // the index must be increased by one to skip the "all channels" group button
                    lifecycleScope.launch { playByGroup(index + 1) }
                    true
                }
            }

            binding.channelGroups.addView(chip)

            if (index == selectedFilterGroup) binding.channelGroups.check(chip.id)
        }

        // only show "ungrouped" chip category if there actually are any ungrouped subscriptions
        // not sure if it's worth loading them here
        binding.channelGroups.addView(binding.chipUngrouped)
        updateCompactGroup()
    }

    /** The pinned bar names the group in view; a tap on it brings the whole header back. */
    private fun updateCompactGroup() {
        val binding = _binding ?: return
        val groups = binding.channelGroups
        val name = groups.findViewById<Chip>(groups.checkedChipId)?.text ?: getString(R.string.all)
        binding.subsGroupCompact.text = name
        binding.subsGroupCompact.contentDescription = "${getString(R.string.channel_groups)}, $name"
    }

    /**
     * Folds the header with the scroll ([fraction]: 0 open, 1 folded). The full header fades
     * out while it leaves, then the compact bar fades in and settles from slightly above. The
     * scroll drives it (alpha and translation only, no layout pass), so it follows the finger;
     * the snap of the app bar finishes it when the finger lifts.
     */
    private fun applyHeaderFold(fraction: Float) {
        val binding = _binding ?: return
        val leaving = ((fraction - HEADER_FADE_START) / HEADER_FADE_SPAN).coerceIn(0f, 1f)
        binding.subsExpanded.alpha = 1f - leaving
        binding.subsExpanded.isInvisible = leaving >= 1f
        val arriving = ((fraction - COMPACT_FADE_START) / (1f - COMPACT_FADE_START)).coerceIn(0f, 1f)
        binding.subsCompactBar.alpha = arriving
        binding.subsCompactBar.translationY =
            -(1f - arriving) * COMPACT_SLIDE_DP * resources.displayMetrics.density
        binding.subsCompactBar.isInvisible = arriving <= 0f
    }

    private fun List<StreamItem>.filterByGroup(groupIndex: Int): List<StreamItem> {
        if (groupIndex == -1) return this
        if (groupIndex == -2) return filterUngroupedStreamItems(this)

        val group = viewModel.groups.value?.getOrNull(groupIndex)
        return filter {
            val channelId = it.uploaderUrl.orEmpty().toID()
            group?.channels?.contains(channelId) != false
        }
    }

    private fun List<StreamItem>.filterBySelectedChannel(): List<StreamItem> {
        val channelId = viewModel.selectedRailChannel ?: return this
        return filter { it.uploaderUrl.orEmpty().toID() == channelId }
    }

    private fun onRailChannelSelected(channel: RailChannel?) {
        viewModel.selectedRailChannel = channel?.id
        railAdapter.selectedId = channel?.id
        compactRailAdapter.selectedId = channel?.id
        lifecycleScope.launch { showFeed(restoreScrollState = false) }
    }

    /**
     * Fills the rail with the channels of [groupFeed]: those with new videos first, then by
     * their latest upload. A selection that left the group (another group was picked) is dropped.
     */
    private fun updateRail(groupFeed: List<StreamItem>) {
        val binding = _binding ?: return

        val channels = groupFeed
            .filter { !it.isUpcoming && !it.uploaderUrl.isNullOrEmpty() }
            .groupBy { it.uploaderUrl.orEmpty().toID() }
            .map { (id, streams) ->
                val latest = streams.maxBy { it.uploaded }
                // no previous visit: nothing is "new", every channel would be badged otherwise
                val seenBefore = viewModel.feedSeenBefore ?: 0L
                val newCount = if (seenBefore == 0L) 0 else streams.count { it.uploaded > seenBefore }
                latest.uploaded to RailChannel(
                    id = id,
                    url = latest.uploaderUrl.orEmpty(),
                    name = latest.uploaderName.orEmpty(),
                    avatar = latest.uploaderAvatar,
                    newCount = newCount,
                )
            }
            .sortedWith(
                compareByDescending<Pair<Long, RailChannel>> { it.second.newCount > 0 }
                    .thenByDescending { it.first }
            )
            .map { it.second }

        // an empty feed (failed refresh) keeps the selection, a group without the channel drops it
        if (channels.isNotEmpty() && channels.none { it.id == viewModel.selectedRailChannel }) {
            viewModel.selectedRailChannel = null
        }
        railAdapter.selectedId = viewModel.selectedRailChannel
        compactRailAdapter.selectedId = viewModel.selectedRailChannel
        railAdapter.submitList(channels)
        compactRailAdapter.submitList(channels)

        binding.subsRailRow.isVisible = channels.isNotEmpty()
        binding.subsRailCompact.isVisible = channels.isNotEmpty()
        updateSummary(channels)
    }

    /** "3 channels · 5 new", or "Only <channel> · 2 new" while a rail channel is picked. */
    private fun updateSummary(channels: List<RailChannel>) {
        val binding = _binding ?: return
        val selected = channels.firstOrNull { it.id == viewModel.selectedRailChannel }

        // only the channel name may be shortened, never the new videos count after it
        val scope = selected?.let {
            getString(R.string.subs_only_channel, it.name.ellipsized(SUMMARY_NAME_MAX_LENGTH))
        }
            ?: resources.getQuantityString(
                R.plurals.subs_channel_count, channels.size, channels.size
            )
        val newTotal = selected?.newCount ?: channels.sumOf { it.newCount }

        binding.subsSummary.text = buildSpannedString {
            append(scope)
            append(SUMMARY_SEPARATOR)
            if (newTotal > 0) {
                val accent = ThemeHelper.getThemeColor(
                    requireContext(), androidx.appcompat.R.attr.colorPrimary
                )
                bold {
                    color(accent) {
                        append(
                            resources.getQuantityString(
                                R.plurals.subs_new_count, newTotal, newTotal
                            )
                        )
                    }
                }
            } else {
                append(getString(R.string.subs_up_to_date))
            }
        }
        binding.subsSummary.isVisible = channels.isNotEmpty()
    }

    private fun List<StreamItem>.sortedBySelectedOrder() = when (selectedSortOrder) {
        // "most recent" must actually sort: the piped repositories return the api order
        0 -> this.sortedByDescending { it.uploaded }
        1 -> this.sortedBy { it.uploaded }
        2 -> this.sortedBy { it.views }.reversed()
        3 -> this.sortedBy { it.views }
        4 -> this.sortedBy { it.uploaderName }
        5 -> this.sortedBy { it.uploaderName }.reversed()
        else -> this
    }

    private suspend fun showFeed(restoreScrollState: Boolean = true) {
        val binding = _binding ?: return
        val videoFeed = viewModel.videoFeed.value ?: return

        val groupFeed = videoFeed.filterByGroup(selectedFilterGroup)
        updateRail(groupFeed)

        val feed = groupFeed
            .filterBySelectedChannel()
            .let {
                DatabaseHelper.filterByStreamTypeAndWatchPosition(it, hideWatched, showUpcoming)
            }

        val sortedFeed = feed
            .sortedBySelectedOrder()
            .toMutableList()

        // add an "all caught up item"
        if (selectedSortOrder == 0) {
            val lastCheckedFeedTime = PreferenceHelper.getLastCheckedFeedTime(seenByUser = true)
            // the index must be looked up in the list that is actually displayed, otherwise
            // the separator lands at a wrong position for unsorted (piped) feeds
            val caughtUpIndex =
                sortedFeed.indexOfFirst { it.uploaded <= lastCheckedFeedTime && !it.isUpcoming }
            if (caughtUpIndex > 0 && !sortedFeed[caughtUpIndex - 1].isUpcoming) {
                sortedFeed.add(
                    caughtUpIndex,
                    StreamItem(type = VideoCardsAdapter.CAUGHT_UP_STREAM_TYPE)
                )
            }
        }

        binding.subProgress.isGone = true

        val notLoaded = viewModel.videoFeed.value.isNullOrEmpty()
        binding.subFeed.isGone = notLoaded
        binding.emptyFeed.isVisible = notLoaded

        binding.subRefresh.isRefreshing = false

        feedAdapter.submitList(sortedFeed) {
            if (restoreScrollState) {
                // manually restore the previous feed state
                binding.subFeed.layoutManager?.onRestoreInstanceState(viewModel.subFeedRecyclerViewState)
            } else {
                binding.subFeed.scrollToPosition(0)
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // manually restore the recyclerview state after rotation due to https://github.com/material-components/material-components-android/issues/3473
        binding.subFeed.layoutManager?.onRestoreInstanceState(viewModel.subFeedRecyclerViewState)
    }

    fun removeItem(videoId: String) {
        feedAdapter.removeItemById(videoId)
    }

    /** Gives a clickable layout the role of a button for screen readers. */
    private object ButtonRoleDelegate : AccessibilityDelegateCompat() {
        override fun onInitializeAccessibilityNodeInfo(
            host: View,
            info: AccessibilityNodeInfoCompat
        ) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.className = Button::class.java.name
        }
    }

    private fun String.ellipsized(maxLength: Int) =
        if (length <= maxLength) this else take(maxLength - 1).trimEnd() + ELLIPSIS

    private companion object {
        const val SUMMARY_SEPARATOR = " · "
        const val SUMMARY_NAME_MAX_LENGTH = 22
        const val ELLIPSIS = "…"

        // header fold: the full header is gone by 75 % of the fold, the compact bar arrives
        // over the last 45 %, so the two overlap a little instead of leaving a blank instant
        const val HEADER_FADE_START = 0.25f
        const val HEADER_FADE_SPAN = 0.5f
        const val COMPACT_FADE_START = 0.55f
        const val COMPACT_SLIDE_DP = 8f
    }
}
// endregion
