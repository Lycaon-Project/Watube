package com.watube.yard.util

// region Playlists
/** Reads the pages that follow the first one of a playlist. */
object PlaylistPages {
    /** 100 videos a page: twice the 5,000 videos a YouTube playlist can hold. */
    const val MAX_PAGES = 100

    /**
     * Calls [load] with each page token, starting at [first]: it returns the token of the page
     * after. Stops at the last page, at a token already seen and after [MAX_PAGES]: an instance
     * that always announces another page would fill the memory or the library.
     */
    suspend fun forEach(first: String?, load: suspend (token: String) -> String?) {
        val seen = mutableSetOf<String>()
        var token = first
        while (token != null && seen.size < MAX_PAGES && seen.add(token)) token = load(token)
    }
}
// endregion
