package com.watube.yard

import com.watube.yard.player.SabrSessionRenewals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SabrSessionRenewalsTest {
    @Before
    fun setUp() = SabrSessionRenewals.start("a")

    @Test
    fun `a flagged session is replaced for a long video, not for a short one`() {
        assertTrue(SabrSessionRenewals.shouldRenewFlagged("a", 600_000L))
        assertFalse(SabrSessionRenewals.shouldRenewFlagged("a", 30_000L))
    }

    @Test
    fun `an unknown duration counts as a long video`() {
        assertTrue(SabrSessionRenewals.shouldRenewFlagged("a", 0L))
    }

    @Test
    fun `only the video being played may renew, three times`() {
        assertFalse(SabrSessionRenewals.shouldRenewFlagged("b", 600_000L))

        assertEquals(listOf(1, 2, 3, 0), List(4) { SabrSessionRenewals.consume("a") })
        assertFalse(SabrSessionRenewals.shouldRenewFlagged("a", 600_000L))
    }
}
