package com.watube.yard.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MissionPageTest {
    private fun page(language: String) =
        File("src/main/assets/${MissionPage.fileFor(language)}").readText()

    @Test
    fun `every translation has the sections of the English page and no script`() {
        val sections = MissionPage.parse(page("en")).sections.size

        listOf("en", "de", "es", "fr", "nl").forEach { language ->
            val html = page(language)
            val parsed = MissionPage.parse(html)
            assertTrue(language, "<html lang=\"$language\">" in html)
            assertFalse(language, "<script" in html)
            assertTrue(language, parsed.intro.isNotBlank())
            assertEquals(language, sections, parsed.sections.size)
            assertTrue(language, parsed.sections.all { it.title.isNotBlank() && it.body.isNotBlank() })
        }
    }

    @Test
    fun `a language without a translation gets the English page`() {
        assertEquals("mission/mission_en.html", MissionPage.fileFor("ja"))
    }
}
