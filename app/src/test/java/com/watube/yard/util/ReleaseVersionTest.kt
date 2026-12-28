package com.watube.yard.util

import com.watube.yard.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The versions written in the real tags and titles of the Watube releases on GitHub. */
class ReleaseVersionTest {
    @Test
    fun `the tag carries the version when the title does not`() {
        assertEquals(261100, ReleaseVersion.code("Watube2611", "Your update is ready"))
    }

    @Test
    fun `the most precise version wins`() {
        assertEquals(
            261004,
            ReleaseVersion.code(
                "Watube_26.10",
                "New features await you in this Watube update (version 26.10.4)"
            )
        )
        assertEquals(261003, ReleaseVersion.code("FIx_Watube", "Watube 26.10.3 Major Fix"))
        assertEquals(261001, ReleaseVersion.code("Watube-android", "Watube26.10.1.fix"))
    }

    @Test
    fun `the version code in brackets is not a version`() {
        // the 26.12 release: "6212" would read as year 62, month 12, newer than every real
        // version, so the installed 26.12 kept being offered itself as an update
        assertEquals(
            261200,
            ReleaseVersion.code("Watube_Android", "Your update is ready Watube 26.12 · Vireo (6212)")
        )
        assertNull(ReleaseVersion.code("Watube_Android", "Your update is ready (6212)"))
        assertNull(ReleaseVersion.code("6212"))
    }

    @Test
    fun `the app's own version name`() {
        assertEquals(261200, ReleaseVersion.code("26.12"))
        assertEquals(261101, ReleaseVersion.code("26.11.1"))
    }

    @Test
    fun `the thirteenth release of a year is a version too`() {
        // refused as "month 13": the update button of 26.13 only answered with an error
        assertEquals(261300, ReleaseVersion.code("26.13"))
        assertEquals(261300, ReleaseVersion.code("Watube2613"))
        assertTrue(ReleaseVersion.code("26.13")!! > ReleaseVersion.code("26.12.4")!!)
        assertTrue(ReleaseVersion.code("27.01")!! > ReleaseVersion.code("26.13")!!)
    }

    @Test
    fun `a year may open with a zero`() {
        assertEquals(270000, ReleaseVersion.code("27.0"))
        assertTrue(ReleaseVersion.code("27.0")!! > ReleaseVersion.code("26.13")!!)
        assertTrue(ReleaseVersion.code("27.0.1")!! > ReleaseVersion.code("27.0")!!)
        assertTrue(ReleaseVersion.code("27.1")!! > ReleaseVersion.code("27.0.1")!!)
    }

    @Test
    fun `the title of 27_0 is an update for 26_13 only`() {
        val title = "Watube 27.0 (26.14)"
        assertEquals(ReleaseVersion.code("27.0"), ReleaseVersion.code("Watube_27", title))
        // how 26.13, already installed, reads versions
        val readBy2613 = Regex("""(?<!\d)(?:(\d{2})\.(\d{2})|(?<=[A-Za-z_])(\d{2})(\d{2}))(?:\.(\d{1,3}))?(?!\d)""")
        assertEquals(listOf("26.14"), readBy2613.findAll("Watube_27 $title").map { it.value }.toList())
    }

    @Test
    fun `the version this app is built with can be read`() {
        assertNotNull(ReleaseVersion.code(BuildConfig.VERSION_NAME))
    }

    @Test
    fun `a newer month is a newer version`() {
        val installed = ReleaseVersion.code("26.12")!!
        assertTrue(ReleaseVersion.code("Watube2611")!! < installed)
        assertTrue(ReleaseVersion.code("v27.01")!! > installed)
    }

    @Test
    fun `no version, no number`() {
        assertNull(ReleaseVersion.code("android", "Your update is ready"))
        assertNull(ReleaseVersion.code(null, ""))
        // a lone number, a year inside a longer number
        assertNull(ReleaseVersion.code("Watube 2613", "build 202611"))
    }
}
