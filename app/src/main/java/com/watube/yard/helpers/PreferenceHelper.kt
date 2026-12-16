package com.watube.yard.helpers

import android.content.Context
import android.content.res.Configuration
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import com.watube.yard.WatubeApp
import com.watube.yard.R
import com.watube.yard.api.RetrofitInstance
import com.watube.yard.api.TrendingCategory
import com.watube.yard.constants.PreferenceKeys
import com.watube.yard.enums.ContentFilter
import com.watube.yard.enums.SbSkipOptions
import com.watube.yard.helpers.LocaleHelper.getDetectedCountry
import com.watube.yard.util.PrivateDns.Resolver
import com.watube.yard.util.UpdateCheckInterval
import java.io.File
import kotlin.math.roundToInt

// region Crash Reports
/**
 * Preference file holding the last crash log. It deliberately lives outside of the default
 * preferences so the backup rules (data_extraction_rules.xml) can exclude it from the
 * device-to-device transfer too: a stack trace may contain video ids and urls.
 */
private const val ERROR_LOG_PREF_FILE = "errors"
// endregion

object PreferenceHelper {
    // region Settings
    private val TAG = PreferenceHelper::class.simpleName
    // endregion

    // region New Video Notifications
    /**
     * Cache for ignorable notification channels to avoid repeated string splitting
     */
    private var ignorableChannelsCache: List<String>? = null

    /**
     * Get the list of ignorable notification channels.
     * Uses caching to avoid repeated string splitting.
     */
    fun getIgnorableNotificationChannels(): List<String> {
        ignorableChannelsCache?.let { return it }

        val channels = getString(PreferenceKeys.IGNORED_NOTIFICATION_CHANNELS, "")
            .split(",")
            .filter { it.isNotEmpty() }

        ignorableChannelsCache = channels
        return channels
    }

    fun isChannelNotificationIgnorable(channelId: String): Boolean {
        return getIgnorableNotificationChannels().any { it == channelId }
    }

    /**
     * Toggle whether a channel's notifications should be ignored.
     * Optimized to minimize allocations.
     */
    fun toggleIgnorableNotificationChannel(channelId: String) {
        val currentChannels = getString(PreferenceKeys.IGNORED_NOTIFICATION_CHANNELS, "")
        val channelsList = if (currentChannels.isEmpty()) {
            mutableListOf()
        } else {
            currentChannels.split(",").toMutableList()
        }

        if (channelsList.contains(channelId)) {
            channelsList.remove(channelId)
        } else {
            channelsList.add(channelId)
        }

        // through putString: the channels followed are stored encrypted
        putString(PreferenceKeys.IGNORED_NOTIFICATION_CHANNELS, channelsList.joinToString(","))

        // Invalidate cache
        ignorableChannelsCache = null
    }
    // endregion

    // region Settings
    /**
     * Migrations required to migrate the application to a newer preference version.
     * The version is automatically determined from the number of migrations available.
     */
    private val MIGRATIONS = arrayOf(
        PreferenceMigration(0, 1) {
            WatubeApp.instance.resources
                .getStringArray(R.array.sponsorBlockSegments)
                .forEach { category ->
                    val key = "${category}_category"
                    val stored = getString(key, "visible")
                    if (stored == "visible") {
                        putString(key, SbSkipOptions.MANUAL.name.lowercase())
                    }
                }
        },
        PreferenceMigration(1, 2) {
            // select a random category as the new value
            putString(PreferenceKeys.TRENDING_CATEGORY, TrendingCategory.LIVE.name)
        },
        PreferenceMigration(2, 3) {
            // git log -p -- app/src/main/java/com/git_hub/libretube/constants/PreferenceKeys.kt | rg "^-.*const val [A-Z_]+" | awk '{printf("%s,", $6);}' | sort | uniq
            // Batch removal in a single edit operation for better performance
            settings.edit(commit = true) {
                setOf(
                    "player_audio_format",
                    "lbry_hls",
                    "confirm_unsubscribing",
                    "legacy_subscriptions",
                    "legacy_subscriptions_columns",
                    "filter_history_type",
                    "use_hls",
                    "last_stream_video_id",
                    "last_watched_feed_time",
                    "last_feed_refresh_timestamp_millis",
                    "custom_playback_speed",
                    "background_playback_speed",
                    "player_resize_mode",
                    "alternative_videos_layout",
                    "clearCustomInstances",
                    "auth",
                    "image_proxy_url",
                    "dearrow",
                    "unlimited_search_history",
                    "sb_highlights",
                    "audio_only_mode",
                    "sb_contribute_key",
                    "dearrow_contribute_key",
                    "sb_user_id",
                    "fallback_piped_proxy",
                    "picture_in_picture",
                    "pause_on_quit",
                    "save_feed",
                    "filer_feed",
                    "max_concurrent_downloads",
                    "grid",
                    "sleep_timer_toggle",
                    "sleep_timer_delay",
                    "alternative_player_layout",
                    "auto_rotation",
                    "sb_show_markers",
                    "autoplay",
                    "sb_skip_manually_key",
                    "player_screen_brightness",
                    "selected_filer_feed",
                    "selected_feed_filer",
                    "feed_sort_oder",
                    "player_video_format",
                    "watch_position_toggle",
                    "break_reminder_toggle",
                    "break_reminder",
                    "notification_open_queue",
                    "data_saver_mode",
                    "import_from_yt",
                    "export_subs",
                    "show_open_with",
                    "player_swipe_control",
                    "progressive_loading_interval",
                    "limit_hls",
                    "nav_bar_items",
                    "trending_layout",
                    "default_tab",
                    "backup_settings",
                    "restore_settings",
                    "hide_trending_page",
                    "sb_skip_manually",
                    "download_location",
                    "download_folder",
                ).forEach { key -> remove(key) }
            }
        },
        PreferenceMigration(3, 4) {
            // Batch removal in a single edit operation
            settings.edit(commit = true) {
                listOf("video_codecs", "audio_codecs").forEach { remove(it) }
            }
        },
        PreferenceMigration(4, 5) {
            remove("remember_playback_speed")
        },
        PreferenceMigration(5, 6) {
            // not a number: the default speed applies
            val currentSpeed = getString(PreferenceKeys.PLAYBACK_SPEED, "").replace("F", "").toFloatOrNull()
                ?.takeIf { it.isFinite() } ?: return@PreferenceMigration remove(PreferenceKeys.PLAYBACK_SPEED)
            // round to the nearest .25 playback speed
            val speed = (currentSpeed * 4f).roundToInt() / 4f
            putString(PreferenceKeys.PLAYBACK_SPEED, speed.toString())
        },
        PreferenceMigration(6, 7) {
            remove("disable_video_image_proxy")
        },
        PreferenceMigration(7, 8) {
            // Batch removal in a single edit operation
            settings.edit(commit = true) {
                remove("image_cache_size")
                remove("max_parallel_downloads")
            }
        },
        PreferenceMigration(8, 9) {
            // Batch removal in a single edit operation
            settings.edit(commit = true) {
                remove("label_visibility")
                remove("playback_during_call")
                remove("behavior_when_minimized")
                remove("show_stream_thumbnails")
                remove("watch_history_size")
            }
        },
        PreferenceMigration(9, 10) {
            // Batch removal in a single edit operation
            settings.edit(commit = true) {
                remove("autoplay_playlists")
                remove("queue_insert_related_videos")
            }
        },
        PreferenceMigration(10, 11) {
            remove("skip_buttons")
        },
        PreferenceMigration(11, 12) {
            // Watube: the old "rotate SponsorBlock ID daily" boolean is replaced by a
            // shared rotation frequency (12h / 24h / manual) that also drives the
            // neutral region rotation. Preserve the previous choice of the user.
            val legacyDaily = getBoolean(PreferenceKeys.RESET_SB_UUID_DAILY, true)
            putString(
                PreferenceKeys.PRIVACY_ROTATION_FREQUENCY,
                if (legacyDaily) {
                    PrivacyHelper.RotationFrequency.EVERY_24_HOURS.value
                } else {
                    PrivacyHelper.RotationFrequency.MANUAL.value
                }
            )
            // the old per-day stamp format is superseded by the shared cycle stamp
            remove("sb_user_id_day")
        },
        PreferenceMigration(12, 13) {
            // Watube: only five accents remain (aqua/azur/corail/lavande/ambre).
            // Remap every retired value to the closest surviving hue.
            val legacyAccents = mapOf(
                "watube" to "aqua",
                "forest" to "aqua",
                "emeraude" to "aqua",
                "menthe" to "aqua",
                "lime" to "ambre",
                "citron" to "ambre",
                "graphite" to "azur",
                "neon" to "azur",
            )
            val stored = getString(PreferenceKeys.ACCENT_COLOR, "")
            legacyAccents[stored]?.let { putString(PreferenceKeys.ACCENT_COLOR, it) }
        },
        PreferenceMigration(13, 14) {
            // Watube: the neutral region is a fixed country now, the random one drawn per
            // user and its rotation stamp are dropped
            remove("privacy_neutral_region_active")
            remove("privacy_neutral_region_cycle")
        },
        PreferenceMigration(14, 15) {
            // Watube: the local stream and feed extraction of the Piped mode are off by default
            // now (YouTube contacted directly from the device). They have no effect in the full
            // local mode, so for its users they take the new defaults; a Piped user keeps them.
            if (getBoolean(PreferenceKeys.FULL_LOCAL_MODE, true)) {
                remove(PreferenceKeys.LOCAL_STREAM_EXTRACTION)
                remove(PreferenceKeys.LOCAL_FEED_EXTRACTION)
            }
        },
        PreferenceMigration(15, 16) {
            // Watube: the video grids follow the window by default now (GridColumns.AUTO). The
            // settings screen stored its default column counts as soon as it was opened, so a
            // value equal to this device's former default was not a choice: it goes back to
            // automatic. Any other number was picked by the user and stays
            val screenSize = WatubeApp.instance.resources.configuration.screenLayout and
                Configuration.SCREENLAYOUT_SIZE_MASK
            val (portrait, landscape) = when (screenSize) {
                Configuration.SCREENLAYOUT_SIZE_XLARGE -> "3" to "6"
                Configuration.SCREENLAYOUT_SIZE_LARGE -> "2" to "4"
                else -> "1" to "2"
            }
            if (getString(PreferenceKeys.GRID_COLUMNS_PORTRAIT, "") == portrait) {
                remove(PreferenceKeys.GRID_COLUMNS_PORTRAIT)
            }
            if (getString(PreferenceKeys.GRID_COLUMNS_LANDSCAPE, "") == landscape) {
                remove(PreferenceKeys.GRID_COLUMNS_LANDSCAPE)
            }
            // the home screen shows the subscriptions feed only until other sections are
            // picked; every section at once was the former default, stored the same way
            val allSections = WatubeApp.instance.resources
                .getStringArray(R.array.homeTabItemsValues).toSet()
            if (getStringSet(PreferenceKeys.HOME_TAB_CONTENT, emptySet()) == allSections) {
                remove(PreferenceKeys.HOME_TAB_CONTENT)
            }
        },
        PreferenceMigration(16, 17) {
            // Watube: the update checks are offered every launch, weekly, monthly, every 3 or
            // 6 months. The every 6 hours, 12 hours and daily choices are gone: they go back to
            // the default, every launch, the closest to such frequent checks
            val interval = getString(PreferenceKeys.UPDATE_CHECK_INTERVAL, "")
            if (UpdateCheckInterval.isRetired(interval)) {
                remove(PreferenceKeys.UPDATE_CHECK_INTERVAL)
            }
        },
        PreferenceMigration(17, 18) {
            // Watube: trending joins the home sections and Cloudflare replaces Quad9, as defaults
            // of new installations only. Whoever never chose keeps the former defaults, stored
            // now: an update (or a restored backup) must not change the DNS provider silently.
            // The resolver is stored in every case, so that a later restore does not change it
            if (!isNewInstallation && PreferenceKeys.HOME_TAB_CONTENT !in settings) {
                putStringSet(PreferenceKeys.HOME_TAB_CONTENT, setOf("featured"))
            }
            if (PreferenceKeys.PRIVATE_DNS_RESOLVER !in settings) {
                val resolver = if (isNewInstallation) Resolver.DEFAULT else Resolver.QUAD9
                putString(PreferenceKeys.PRIVATE_DNS_RESOLVER, resolver.key)
            }
            (settings.all[PreferenceKeys.SELECTED_FEED_FILTERS] as? String)?.let {
                remove(PreferenceKeys.SELECTED_FEED_FILTERS)
                putStringSet(PreferenceKeys.SELECTED_FEED_FILTERS, ContentFilter.namesOf(it))
            }
            // a session opened before: bound to its instance from now on, and the answers of the
            // instance (addresses holding the token) kept by former versions are deleted
            val token = getToken()
            if (token.isNotEmpty()) {
                setToken(token)
                File(WatubeApp.instance.cacheDir, RetrofitInstance.HTTP_CACHE_DIR).deleteRecursively()
            }
        }
    )

    /** The preference version of this app, once every migration ran. */
    internal val latestVersion get() = MIGRATIONS.size

    /** Whether nothing was ever migrated on this phone: first start, read by the migrations. */
    private var isNewInstallation = false

    /**
     * Preference migration from [fromVersion] to [toVersion].
     */
    private class PreferenceMigration(
        val fromVersion: Int, val toVersion: Int, val onMigration: () -> Unit
    )

    /**
     * for normal preferences
     */
    lateinit var settings: SharedPreferences

    /**
     * set the context that is being used to access the shared preferences
     */
    fun initialize(context: Context) {
        settings = getDefaultSharedPreferences(context)
        authSettings = getAuthenticationPreferences(context)
    }

    /**
     * Migrate preference to a new version.
     */
    fun migrate() {
        isNewInstallation = PreferenceKeys.PREFERENCE_VERSION !in settings
        var currentPrefVersion = getInt(PreferenceKeys.PREFERENCE_VERSION, 0).coerceAtLeast(0)

        while (currentPrefVersion < MIGRATIONS.count()) {
            val next = currentPrefVersion + 1

            val migration =
                MIGRATIONS.find { it.fromVersion == currentPrefVersion && it.toVersion == next }
            Log.i(TAG, "Performing migration from $currentPrefVersion to $next")
            migration?.onMigration?.invoke()

            currentPrefVersion++
            // mark as successfully migrated
            putInt(PreferenceKeys.PREFERENCE_VERSION, currentPrefVersion)
        }
    }

    /**
     * Write a string value to preferences.
     * Uses apply() for async write to avoid blocking the UI thread.
     */
    fun putString(key: String, value: String) {
        if (key !in ENCRYPTED_KEYS) {
            settings.edit { putString(key, value) }
            return
        }
        val stored = storedForm(key, value)
        synchronized(encryptedWrites) {
            // encryption unavailable: no value rather than a clear one, the default applies
            settings.edit { if (stored == null) remove(key) else putString(key, stored) }
        }
    }

    /**
     * Write a boolean value to preferences.
     * Uses apply() for async write to avoid blocking the UI thread.
     */
    fun putBoolean(key: String, value: Boolean) {
        settings.edit { putBoolean(key, value) }
    }

    /**
     * Write an int value to preferences.
     * Uses apply() for async write to avoid blocking the UI thread.
     */
    fun putInt(key: String, value: Int) {
        settings.edit { putInt(key, value) }
    }

    /**
     * Write a long value to preferences.
     * Uses apply() for async write to avoid blocking the UI thread.
     */
    fun putLong(key: String, value: Long) {
        settings.edit { putLong(key, value) }
    }

    /**
     * Write a string set to preferences.
     * Uses apply() for async write to avoid blocking the UI thread.
     */
    fun putStringSet(key: String, value: Set<String>) {
        settings.edit { putStringSet(key, value) }
    }

    /**
     * Remove a preference key.
     * Uses apply() for async write to avoid blocking the UI thread.
     */
    fun remove(key: String) {
        settings.edit { remove(key) }
    }

    /**
     * Get a string value from preferences.
     * @param key the preference key (must not be null)
     * @param defValue the default value to return if the key is not found
     */
    fun getString(key: String?, defValue: String): String {
        if (key == null) return defValue
        if (key in ENCRYPTED_KEYS) return readEncrypted(settings, key)?.ifEmpty { null } ?: defValue
        return readTyped(key, defValue) { settings.getString(key, defValue) ?: defValue }
    }

    /**
     * Reads a value. One stored under another type (a backup restored by an older version of the
     * app) is dropped and the default applies: the read would throw again at every start.
     */
    private inline fun <T> readTyped(key: String, defValue: T, read: () -> T): T = try {
        read()
    } catch (_: ClassCastException) {
        remove(key)
        defValue
    }

    // region Privacy
    /**
     * Values that tell about the user (where they watch from, their identifiers, the channels
     * they follow and were notified about): kept encrypted by [ValueCipher], transparently
     * for the callers of [getString] and [putString].
     */
    internal val ENCRYPTED_KEYS = setOf(
        PreferenceKeys.FETCH_INSTANCE,
        PreferenceKeys.AUTH_INSTANCE,
        PreferenceKeys.IMAGE_PROXY_URL,
        PreferenceKeys.LAST_PROXY_FETCH_INSTANCE,
        PreferenceKeys.SB_USER_ID,
        PreferenceKeys.IGNORED_NOTIFICATION_CHANNELS,
        PreferenceKeys.NOTIFIED_VIDEO_IDS,
    )

    /** The form [value] takes in the preferences under [key], null when it cannot be encrypted. */
    fun storedForm(key: String?, value: String): String? {
        if (key !in ENCRYPTED_KEYS || value.isEmpty()) return value
        return ValueCipher.encrypt(value).takeIf(ValueCipher::isEncrypted)
    }

    /** The readable form of a value stored under [key], for a backup file. */
    fun readableForm(key: String, value: Any?): Any? =
        if (key in ENCRYPTED_KEYS && value is String) ValueCipher.decrypt(value) else value

    /** Writes of encrypted values: an in-place encryption must never overwrite a newer value. */
    private val encryptedWrites = Any()

    /**
     * Encrypts the values still in clear text, written by a version without the encryption.
     * Run in the background at every start; once done it only reads the values.
     */
    fun encryptStoredValues() {
        val files = listOf(
            settings to ENCRYPTED_KEYS,
            authPreferences() to setOf(
                PreferenceKeys.TOKEN, PreferenceKeys.TOKEN_ORIGIN, PreferenceKeys.USERNAME
            ),
            errorLogPreferences() to setOf(PreferenceKeys.ERROR_LOG)
        )
        // copied from another phone (device transfer): encrypted with a key that stayed there,
        // they can never be read here, the defaults apply
        if (ValueCipher.isKeyMissing()) {
            files.forEach { (prefs, keys) ->
                val unreadable = keys.filter { ValueCipher.isEncrypted(prefs.getString(it, null).orEmpty()) }
                if (unreadable.isNotEmpty()) prefs.edit(commit = true) { unreadable.forEach(::remove) }
            }
        }
        files.forEach { (prefs, keys) -> keys.forEach { encryptInPlace(prefs, it) } }
    }

    /**
     * Reads an encrypted value of [prefs]. One still in clear text is returned as is:
     * [encryptStoredValues] encrypts it, off the main thread.
     */
    private fun readEncrypted(prefs: SharedPreferences, key: String): String? =
        prefs.getString(key, null)?.let(ValueCipher::decrypt)

    private fun encryptInPlace(prefs: SharedPreferences, key: String) {
        val clear = prefs.getString(key, null)
        if (clear.isNullOrEmpty() || ValueCipher.isEncrypted(clear)) return
        val encrypted = ValueCipher.encrypt(clear).takeIf(ValueCipher::isEncrypted) ?: return
        synchronized(encryptedWrites) {
            // written meanwhile: the newer value stays
            if (prefs.getString(key, null) == clear) {
                prefs.edit(commit = true) { putString(key, encrypted) }
            }
        }
    }
    // endregion

    /**
     * Get a boolean value from preferences.
     * @param key the preference key (must not be null)
     * @param defValue the default value to return if the key is not found
     */
    fun getBoolean(key: String?, defValue: Boolean): Boolean {
        if (key == null) return defValue
        return readTyped(key, defValue) { settings.getBoolean(key, defValue) }
    }

    /**
     * Get an int value from preferences.
     * Handles migration from Long to Int gracefully.
     * @param key the preference key (must not be null)
     * @param defValue the default value to return if the key is not found
     */
    fun getInt(key: String?, defValue: Int): Int {
        if (key == null) return defValue
        return try {
            settings.getInt(key, defValue)
        } catch (_: ClassCastException) {
            // stored again as an Int: a settings row reads it without this conversion
            readTyped(key, defValue) { settings.getLong(key, defValue.toLong()).toInt() }
                .also { putInt(key, it) }
        }
    }

    /**
     * Get a long value from preferences.
     * @param key the preference key (must not be null)
     * @param defValue the default value to return if the key is not found
     */
    fun getLong(key: String?, defValue: Long): Long {
        if (key == null) return defValue
        return try {
            settings.getLong(key, defValue)
        } catch (_: ClassCastException) {
            readTyped(key, defValue) { settings.getInt(key, defValue.toInt()).toLong() }
        }
    }

    /**
     * Get a string set from preferences.
     * @param key the preference key (must not be null)
     * @param defValue the default value to return if the key is not found
     */
    fun getStringSet(key: String?, defValue: Set<String>): Set<String> {
        if (key == null) return defValue
        return readTyped(key, defValue) { settings.getStringSet(key, defValue).orEmpty() }
    }

    fun clearPreferences() {
        settings.edit { clear() }
        ignorableChannelsCache = null
    }

    private fun getDefaultSharedPreferences(context: Context): SharedPreferences {
        return PreferenceManager.getDefaultSharedPreferences(context)
    }
    // endregion

    // region Piped Account
    /**
     * For sensitive data (like token)
     */
    private lateinit var authSettings: SharedPreferences

    /**
     * The session token, empty when logged out. One given by another instance than the current
     * one is never returned: it would be sent to a server it does not belong to.
     */
    fun getToken(): String {
        val origin = readEncrypted(authPreferences(), PreferenceKeys.TOKEN_ORIGIN)
        if (origin != null && origin != RetrofitInstance.authUrl) return ""
        return readEncrypted(authPreferences(), PreferenceKeys.TOKEN).orEmpty()
    }

    /** Stores the session token given by the current authentication instance. */
    fun setToken(newValue: String) {
        authPreferences().edit {
            putString(PreferenceKeys.TOKEN, ValueCipher.encrypt(newValue))
            putString(PreferenceKeys.TOKEN_ORIGIN, ValueCipher.encrypt(RetrofitInstance.authUrl))
        }
    }

    /** Logs out: the token, the instance it came from and the user name are forgotten. */
    fun clearSession() {
        authPreferences().edit {
            remove(PreferenceKeys.TOKEN)
            remove(PreferenceKeys.TOKEN_ORIGIN)
            remove(PreferenceKeys.USERNAME)
        }
    }

    fun getUsername(): String = readEncrypted(authPreferences(), PreferenceKeys.USERNAME).orEmpty()

    fun setUsername(newValue: String) {
        authPreferences().edit {
            putString(PreferenceKeys.USERNAME, ValueCipher.encrypt(newValue))
        }
    }

    /**
     * The auth preferences are opened lazily so that accessing them before [initialize]
     * (or from a context that got torn down) can never crash the caller.
     */
    private fun authPreferences(): SharedPreferences {
        if (!::authSettings.isInitialized) {
            authSettings = getAuthenticationPreferences(WatubeApp.instance)
        }
        return authSettings
    }

    private fun getAuthenticationPreferences(context: Context): SharedPreferences {
        return context.getSharedPreferences(PreferenceKeys.AUTH_PREF_FILE, Context.MODE_PRIVATE)
    }
    // endregion

    // region Privacy
    /**
     * Watube: no browsing trace (watch history, searches, playback positions) may be
     * written to the device while this is enabled.
     */
    fun isTouristModeEnabled(): Boolean = getBoolean(PreferenceKeys.TOURIST_MODE, false)
    // endregion

    // region Watch History
    /**
     * Watube: automatic retention of the watch history in days, 0 keeps it forever.
     */
    fun getHistoryRetentionDays(): Int =
        getString(PreferenceKeys.HISTORY_RETENTION_DAYS, "0").toIntOrNull()?.coerceAtLeast(0) ?: 0
    // endregion

    // region Feed
    fun updateLastFeedWatchedTime(time: Long, seenByUser: Boolean) {
        // only update the time if the time is newer
        // this avoids cases, where the user last saw an older video, which had already been seen,
        // causing all following video to be incorrectly marked as unseen again
        if (getLastCheckedFeedTime(false) < time)
            putLong(PreferenceKeys.LAST_REFRESHED_FEED_TIME, time)

        // this value holds the last time the user opened the subscriptions feed
        // whereas [LAST_REFRESHED_FEED_TIME] considers the last time the feed was loaded,
        // which could also be possible in the background (e.g. via notifications)
        if (seenByUser && getLastCheckedFeedTime(true) < time)
            putLong(PreferenceKeys.LAST_USER_SEEN_FEED_TIME, time)
    }

    fun getLastCheckedFeedTime(seenByUser: Boolean): Long {
        val key =
            if (seenByUser) PreferenceKeys.LAST_USER_SEEN_FEED_TIME else PreferenceKeys.LAST_REFRESHED_FEED_TIME
        return getLong(key, 0)
    }
    // endregion

    // region Crash Reports
    fun saveErrorLog(log: String) {
        // stored encrypted in its own preference file, which every backup rule excludes, so
        // the stack trace (it can contain video ids and urls) is never readable outside the
        // app nor uploaded to the cloud.
        // commit() instead of apply(): this runs in the uncaught exception handler and the
        // process is about to die, an async write would simply be dropped
        errorLogPreferences()
            .edit(commit = true) { putString(PreferenceKeys.ERROR_LOG, ValueCipher.encrypt(log)) }
    }

    fun getErrorLog(): String =
        readEncrypted(errorLogPreferences(), PreferenceKeys.ERROR_LOG).orEmpty()

    private fun errorLogPreferences(): SharedPreferences =
        WatubeApp.instance.getSharedPreferences(ERROR_LOG_PREF_FILE, Context.MODE_PRIVATE)

    fun deleteErrorLog() {
        WatubeApp.instance.deleteSharedPreferences(ERROR_LOG_PREF_FILE)
    }
    // endregion

    // region SponsorBlock
    /**
     * Get or generate a SponsorBlock user ID.
     *
     * Watube hardening: the id is generated with [SecureRandom] via [PrivacyHelper] and,
     * when daily rotation is enabled (default), it is replaced by a fresh random value
     * every day so that submitted segments cannot be correlated over time.
     */
    fun getSponsorBlockUserID(): String {
        PrivacyHelper.getValidSponsorBlockUserId()?.let { return it }

        // generate a new user id to use for submitting SponsorBlock segments
        val newUuid = PrivacyHelper.generateSponsorBlockUserId()
        PrivacyHelper.storeSponsorBlockUserId(newUuid)
        return newUuid
    }
    // endregion

    // region Trends
    fun getTrendingRegion(context: Context): String {
        val regionPref = getString(PreferenceKeys.REGION, "sys")

        // get the system default country if auto region selected
        return if (regionPref == "sys") {
            // Watube anti-fingerprinting: a neutral country instead of the device one
            if (PrivacyHelper.isNeutralRegionEnabled()) {
                PrivacyHelper.neutralRegion()
            } else {
                getDetectedCountry(context).uppercase()
            }
        } else {
            regionPref
        }
    }
    // endregion
}
