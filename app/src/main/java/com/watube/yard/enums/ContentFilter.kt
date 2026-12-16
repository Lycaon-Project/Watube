package com.watube.yard.enums

import com.watube.yard.constants.PreferenceKeys.SELECTED_FEED_FILTERS
import com.watube.yard.helpers.PreferenceHelper

// region Feed
enum class ContentFilter {
    VIDEOS,
    SHORTS,
    LIVESTREAMS;

    var isEnabled
        get() = name in enabledFiltersSet
        set(enabled) {
            val newFilters = enabledFiltersSet
                .apply { if (enabled) add(name) else remove(name) }

            PreferenceHelper.putStringSet(SELECTED_FEED_FILTERS, newFilters)
        }

    companion object {
        private val enabledFiltersSet: MutableSet<String>
            get() = PreferenceHelper
                .getStringSet(SELECTED_FEED_FILTERS, entries.mapTo(mutableSetOf()) { it.name })
                .toMutableSet()

        /** The names of the filters stored by old versions as positions ("0,2"). */
        fun namesOf(positions: String): Set<String> = positions.split(',')
            .mapNotNull { it.trim().toIntOrNull()?.let(entries::getOrNull)?.name }
            .toSet()
    }
}
// endregion
