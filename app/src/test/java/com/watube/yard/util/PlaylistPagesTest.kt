package com.watube.yard.util

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistPagesTest {
    private fun pagesRead(first: String?, next: (String) -> String?): List<String> = runBlocking {
        buildList {
            PlaylistPages.forEach(first) { token ->
                add(token)
                next(token)
            }
        }
    }

    @Test
    fun `every page is read once, up to the last one`() {
        assertEquals(emptyList<String>(), pagesRead(null) { it })
        assertEquals(listOf("1", "2", "3"), pagesRead("1") { page -> (page.toInt() + 1).takeIf { it <= 3 }?.toString() })
    }

    @Test
    fun `an endless list of pages is cut`() {
        assertEquals(listOf("a", "b"), pagesRead("a") { if (it == "a") "b" else "a" })
        assertEquals(PlaylistPages.MAX_PAGES, pagesRead("1") { (it.toInt() + 1).toString() }.size)
    }
}
