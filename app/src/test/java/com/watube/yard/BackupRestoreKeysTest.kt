package com.watube.yard

import com.watube.yard.constants.PreferenceKeys
import com.watube.yard.enums.ContentFilter
import com.watube.yard.helpers.BackupPreferences
import java.io.File
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

/** What a backup file, an untrusted file, may change in the settings (BackupPreferences). */
class BackupRestoreKeysTest {

    private val deviceSettings = listOf(
        PreferenceKeys.APP_LOCK,
        PreferenceKeys.APP_LOCK_DELAY,
        PreferenceKeys.PRIVATE_DNS,
        PreferenceKeys.PRIVATE_DNS_RESOLVER,
        PreferenceKeys.BLOCK_SCREENSHOTS,
        PreferenceKeys.HIDE_LOCKSCREEN_CONTENT,
        PreferenceKeys.HIDE_RECENTS_PREVIEW,
        PreferenceKeys.FETCH_INSTANCE,
        PreferenceKeys.AUTH_INSTANCE,
        PreferenceKeys.AUTH_INSTANCE_TOGGLE,
        PreferenceKeys.FULL_LOCAL_MODE,
    )

    @Test
    fun `the feed filters of an old version are restored by name`() {
        fun filters(stored: String) =
            BackupPreferences.decode(PreferenceKeys.SELECTED_FEED_FILTERS, JsonPrimitive(stored))

        assertEquals(setOf("VIDEOS", "LIVESTREAMS"), filters("0,2"))
        assertEquals(setOf("VIDEOS", "LIVESTREAMS"), filters("VIDEOS,LIVESTREAMS"))
    }

    @Test
    fun `a backup can not change the security settings nor the server of the phone`() {
        deviceSettings.forEach {
            assertFalse(it, BackupPreferences.isImportable(it))
            assertFalse(it, BackupPreferences.isExportable(it))
            assertNull(it, BackupPreferences.decode(it, JsonPrimitive("x")))
        }
        assertTrue(BackupPreferences.isImportable(PreferenceKeys.AUDIO_ONLY_MODE))
        assertTrue(BackupPreferences.isExportable(PreferenceKeys.AUDIO_ONLY_MODE))
    }

    @Test
    fun `the session is neither exported nor imported`() {
        listOf(PreferenceKeys.TOKEN, PreferenceKeys.TOKEN_ORIGIN, PreferenceKeys.USERNAME).forEach {
            assertFalse(it, BackupPreferences.isImportable(it))
            assertFalse(it, BackupPreferences.isExportable(it))
        }
    }

    @Test
    fun `the settings of the phone survive the restore as they are`() {
        val kept = mapOf(
            PreferenceKeys.APP_LOCK to true,
            PreferenceKeys.PRIVATE_DNS_RESOLVER to "quad9",
            PreferenceKeys.AUTH_INSTANCE to "https://piped.example.org",
        )
        val current = kept + (PreferenceKeys.AUDIO_ONLY_MODE to true)
        assertEquals(kept, BackupPreferences.deviceSettings(current))
    }

    @Test
    fun `an unknown key or a value of another type is refused`() {
        assertNull(BackupPreferences.decode("made_up_key", JsonPrimitive(true)))
        assertNull(BackupPreferences.decode(PreferenceKeys.AUDIO_ONLY_MODE, JsonPrimitive("true")))
        assertNull(BackupPreferences.decode(PreferenceKeys.FONT_SCALE, JsonPrimitive("100")))
        assertNull(BackupPreferences.decode(PreferenceKeys.FONT_SCALE, JsonPrimitive(5_000_000_000L)))
        assertNull(BackupPreferences.decode(PreferenceKeys.REGION, JsonPrimitive(3)))
    }

    @Test
    fun `values come back in the type the app reads them with`() {
        assertEquals(true, BackupPreferences.decode(PreferenceKeys.AUDIO_ONLY_MODE, JsonPrimitive(true)))
        assertEquals(110, BackupPreferences.decode(PreferenceKeys.FONT_SCALE, JsonPrimitive(110)))
        assertEquals(30L, BackupPreferences.decode(PreferenceKeys.SLEEP_TIMER_MINUTES, JsonPrimitive(30)))
        assertEquals(setOf("1", "2"), BackupPreferences.decode(PreferenceKeys.REST_MODE_DAYS, JsonPrimitive("1,2")))
        assertEquals(-65536, BackupPreferences.decode("sponsor_color", JsonPrimitive(-65536)))
    }

    /** A setting added to the app without a decision here would be lost by a restore, silently. */
    @Test
    fun `every preference key is either restored or refused on purpose`() {
        val undecided = PreferenceKeys::class.java.declaredFields
            .filter { Modifier.isStatic(it.modifiers) && it.type == String::class.java }
            .map { it.get(null) as String }
            .filter { BackupPreferences.isExportable(it) && !BackupPreferences.isImportable(it) }
        assertEquals(NO_VALUE_OF_THEIR_OWN, undecided.toSet())
    }

    /** Same check for the rows of the settings screens, whose key is sometimes only in the XML. */
    @Test
    fun `every row that stores a value is either restored or refused on purpose`() {
        val undecided = File("src/main/res/xml").listFiles().orEmpty()
            .flatMap { ROW.findAll(it.readText()) }
            .filter { it.groupValues[1] !in setOf("Preference", "PreferenceCategory", "PreferenceScreen") }
            .mapNotNull { KEY.find(it.groupValues[2])?.groupValues?.get(1) }
            .also { assertTrue("no row found", it.size > 50) }
            .filter { BackupPreferences.isExportable(it) && !BackupPreferences.isImportable(it) }
        assertEquals(emptyList<String>(), undecided)
    }

    @Test
    fun `a backup tightens the privacy settings but never loosens them`() {
        val current = mapOf(
            PreferenceKeys.TOURIST_MODE to true,
            PreferenceKeys.WATCH_HISTORY_TOGGLE to false,
            PreferenceKeys.HISTORY_RETENTION_DAYS to "30",
        )
        val file = mapOf(
            PreferenceKeys.TOURIST_MODE to false,
            PreferenceKeys.WATCH_HISTORY_TOGGLE to true,
            PreferenceKeys.SEARCH_SUGGESTIONS to false,
            PreferenceKeys.HISTORY_RETENTION_DAYS to "1",
        )
        assertEquals(
            current + (PreferenceKeys.SEARCH_SUGGESTIONS to false),
            BackupPreferences.keepProtections(current, file, hasHistory = true)
        )
        assertEquals(file, BackupPreferences.keepProtections(emptyMap<String, Any>(), file, hasHistory = false))
        // a limit never chosen on this phone: its history must not be purged by the one of the file
        assertEquals(
            file + (PreferenceKeys.HISTORY_RETENTION_DAYS to "0"),
            BackupPreferences.keepProtections(emptyMap<String, Any>(), file, hasHistory = true)
        )
    }

    @Test
    fun `feed filters of old versions are converted`() {
        assertEquals(
            setOf(ContentFilter.VIDEOS.name, ContentFilter.LIVESTREAMS.name),
            ContentFilter.namesOf("0,2,9,x")
        )
    }

    private companion object {
        /** Rows that open something, and the files themselves: nothing is stored under them. */
        val NO_VALUE_OF_THEIR_OWN = setOf(
            "login_register", "logout", "delete_account", "auth", "customInstance",
            "reset_settings", "clear_search_history", "clear_watch_positions",
            "clear_watch_history", "clear_bookmarks", "caption_settings", "sleep_timer",
        )
        val ROW = Regex("<([\\w.]*Preference\\w*)\\s([^>]*)>")
        val KEY = Regex("(?:android|app):key=\"([^\"]+)\"")
    }
}
