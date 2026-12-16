package com.watube.yard

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class PrivacyPolicyTest {
    /** The policy shown in the app is a copy of the one of the repository: they must not diverge. */
    @Test
    fun `the bundled policy is the published one`() {
        val published = File("../PRIVACY_POLICY.md").readLines()
        val bundled = File("src/main/assets/privacy/PRIVACY_POLICY.md").readLines()

        assertEquals(published, bundled)
    }
}
