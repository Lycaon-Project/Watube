package com.watube.yard.ui.fragments

import android.content.res.Configuration
import android.os.Bundle
import android.os.Parcelable
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import androidx.paging.LoadState
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.watube.yard.R
import com.watube.yard.databinding.FragmentSearchResultBinding
import com.watube.yard.extensions.ceilHalf
import com.watube.yard.ui.activities.MainActivity
import com.watube.yard.ui.adapters.SearchResultsAdapter
import com.watube.yard.ui.base.BottomBarOverlay
import com.watube.yard.ui.base.DynamicLayoutManagerFragment
import com.watube.yard.ui.base.RunsUnderTopBar
import com.watube.yard.ui.extensions.setOnBackPressed
import com.watube.yard.ui.models.SearchResultViewModel
import com.watube.yard.ui.views.Efecto
import com.watube.yard.util.TextUtils.toTimeInSeconds
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

// region Search
class SearchResultFragment :
    DynamicLayoutManagerFragment(R.layout.fragment_search_result), RunsUnderTopBar {
    private var _binding: FragmentSearchResultBinding? = null
    private val binding get() = _binding!!
    private val args by navArgs<SearchResultFragmentArgs>()
    private val viewModel by viewModels<SearchResultViewModel>()

    private val mainActivity get() = activity as MainActivity
    private var recyclerViewState: Parcelable? = null

    /** Height of the app's top bar, which the header (and the results) run on under. */
    private var topBar = 0

    override fun setLayoutManagers(gridItems: Int) {
        _binding?.searchRecycler?.layoutManager = GridLayoutManager(context, gridItems.ceilHalf())
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentSearchResultBinding.bind(view)
        super.onViewCreated(view, savedInstanceState)

        // Persistent search bar: keeps the query visible, animates in, and re-opens the
        // editable search on tap (back to the search input, which still holds the query).
        binding.resultSearchText.text = args.query
        binding.resultSearchBar.setOnClickListener {
            val nav = findNavController()
            if (nav.previousBackStackEntry?.destination?.id == R.id.searchFragment) {
                nav.popBackStack()
            } else {
                nav.navigate(R.id.openSearch)
            }
        }
        if (savedInstanceState == null) {
            binding.resultSearchBar.apply {
                alpha = 0f
                translationY = -16f * resources.displayMetrics.density
                animate().alpha(1f).translationY(0f).setDuration(220L).start()
            }
        }

        // the results run on under the header, which shows them through Efecto's glass
        binding.searchHeader.addOnLayoutChangeListener { header, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) header.post { fitUnderHeader() }
        }
        fitUnderTopBar()

        // filter options
        binding.filterChipGroup.setOnCheckedStateChangeListener { _, _ ->
            viewModel.setFilter(
                when (
                    binding.filterChipGroup.checkedChipId
                ) {
                    R.id.chip_all -> "all"
                    R.id.chip_videos -> "videos"
                    R.id.chip_channels -> "channels"
                    R.id.chip_playlists -> "playlists"
                    R.id.chip_music_songs -> "music_songs"
                    R.id.chip_music_videos -> "music_videos"
                    R.id.chip_music_albums -> "music_albums"
                    R.id.chip_music_playlists -> "music_playlists"
                    R.id.chip_music_artists -> "music_artists"
                    else -> throw IllegalArgumentException("Filter out of range")
                }
            )
        }

        val timeStamp = args.query.toHttpUrlOrNull()?.queryParameter("t")?.toTimeInSeconds()
        val searchResultsAdapter = SearchResultsAdapter(timeStamp ?: 0)
        binding.searchRecycler.adapter = searchResultsAdapter

        binding.noSearchResultTitle.text =
            getString(R.string.watube_no_search_result_for, args.query)

        binding.searchRecycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                super.onScrollStateChanged(recyclerView, newState)
                recyclerViewState = recyclerView.layoutManager?.onSaveInstanceState()
            }
        })

        // mockup .noresult: reachable only when a refresh settled with no item.
        // item count and load state settle independently, so both signals update it.
        var refreshLoadState: LoadState? = null
        val updateNoResults = {
            binding.noSearchResult.isVisible =
                searchResultsAdapter.itemCount == 0 && refreshLoadState is LoadState.NotLoading
        }

        searchResultsAdapter.registerAdapterDataObserver(object :
            RecyclerView.AdapterDataObserver() {
            override fun onChanged() = updateNoResults()
            override fun onItemRangeInserted(positionStart: Int, itemCount: Int) =
                updateNoResults()

            override fun onItemRangeRemoved(positionStart: Int, itemCount: Int) =
                updateNoResults()

            override fun onItemRangeChanged(positionStart: Int, itemCount: Int) =
                updateNoResults()
        })

        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                searchResultsAdapter.loadStateFlow.collect {
                    val isLoading = it.source.refresh is LoadState.Loading
                    binding.progress.isVisible = isLoading
                    binding.searchResultsLayout.isGone = isLoading
                    refreshLoadState = it.source.refresh
                    updateNoResults()
                }
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.searchResultsFlow.collectLatest {
                    searchResultsAdapter.submitData(it)
                }
            }
        }

        viewModel.searchSuggestion.observe(viewLifecycleOwner) { suggestion ->
            binding.searchSuggestionContainer.isVisible = suggestion != null
            if (suggestion == null) return@observe

            val (suggestion, corrected) = suggestion
            binding.searchSuggestion.text = suggestion
            binding.searchSuggestionLabel.setText(
                if (corrected) R.string.showing_results_for else R.string.did_you_mean
            )
            // "did you mean" and "showing results for" both search the suggested spelling (its
            // own text in the search bar and the history), in place of the misspelled results
            // so that going back does not land on them again
            binding.searchSuggestionContainer.setOnClickListener {
                val main = mainActivity
                findNavController().popBackStack()
                main.openSearchResults(suggestion)
            }
        }

        setOnBackPressed {
            if (!findNavController().popBackStack(R.id.searchFragment, true)) {
                findNavController().popBackStack()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Efecto may have been switched in the settings meanwhile
        Efecto.applyToHeader(binding.searchHeader, binding.searchBackdrop)
    }

    /**
     * The page runs on under the top bar (brand, theme, bell, menu) as the home does: the
     * header's glass, or its plain fill with Efecto off, covers the bar and runs on down to the
     * filter chips. The loading circle stays centred on the part of the screen left visible.
     */
    override fun fitTopBar(height: Int) {
        topBar = height
        if (_binding != null) fitUnderTopBar()
    }

    private fun fitUnderTopBar() {
        if (binding.searchHeader.paddingTop != topBar) binding.searchHeader.updatePadding(top = topBar)
        BottomBarOverlay.centerBelow(binding.progress, topBar)
    }

    /** Gives the results, and the empty state, the room the header takes over them. */
    private fun fitUnderHeader() {
        val binding = _binding ?: return
        val room = binding.searchHeader.height
        Efecto.padUnder(binding.searchRecycler, room)
        binding.noSearchResult.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = room }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // manually restore the recyclerview state due to https://github.com/material-components/material-components-android/issues/3473
        binding.searchRecycler.layoutManager?.onRestoreInstanceState(recyclerViewState)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
// endregion
