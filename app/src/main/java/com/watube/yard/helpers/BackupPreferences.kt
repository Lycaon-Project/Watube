package com.watube.yard.helpers

import com.watube.yard.constants.PreferenceKeys
import com.watube.yard.enums.ContentFilter
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

// region Backup & Restore
/**
 * What a backup file may change in the preferences, and how.
 *
 * A backup is an untrusted file: only the keys listed in [TYPES] are imported, each in the very
 * type the app reads it with (SharedPreferences never converts: reading a value with another
 * getter throws, at every start for the keys read there).
 */
internal object BackupPreferences {
    private enum class StoredType { BOOLEAN, STRING, STRING_SET, INT, LONG }

    /**
     * Keys that are never restored from a backup file, and therefore never exported either
     * (see [com.watube.yard.ui.dialogs.BackupDialog]): identity, privacy state and device state.
     * They fall back to the app defaults after a restore.
     */
    val SENSITIVE_KEYS = setOf(
        PreferenceKeys.IMAGE_PROXY_URL,            // host used to proxy thumbnails
        PreferenceKeys.EXTERNAL_DOWNLOAD_PROVIDER, // app the video is handed over to
        // where downloads land in the clear: a folder access granted on this phone only, and
        // the switch that drops their encryption (off, the privacy preserving side)
        PreferenceKeys.DOWNLOAD_FOLDER,
        PreferenceKeys.DOWNLOAD_READABLE,
        // stamp of the proxy refresh above: keeping it would suppress the re-fetch of the
        // (blocked) image_proxy_url from the selected instance
        PreferenceKeys.LAST_PROXY_FETCH_INSTANCE,
        PreferenceKeys.LAST_PROXY_FETCH_TIME,
        // privacy controls, all defaulting to the privacy preserving side
        PreferenceKeys.PRIVACY_HARDENING,
        PreferenceKeys.PRIVACY_NEUTRAL_REGION,
        PreferenceKeys.PRIVACY_ROTATION_FREQUENCY,
        PreferenceKeys.RESET_SB_UUID_DAILY,
        // rotating identifiers, they are regenerated on the device instead
        PreferenceKeys.SB_USER_ID,
        PreferenceKeys.SB_USER_ID_CYCLE,
        // credentials live in auth.xml and must never land in the default preferences
        PreferenceKeys.TOKEN,
        PreferenceKeys.TOKEN_ORIGIN,
        PreferenceKeys.USERNAME,
        // crash logs may contain video ids and urls, they have their own preference file
        PreferenceKeys.ERROR_LOG,
        // videos already notified: they tell which channels are followed, and are only
        // useful on the phone that showed the notifications
        PreferenceKeys.NOTIFIED_VIDEO_IDS,
        // what is scheduled on this phone
        PreferenceKeys.NOTIFICATION_WORK_SPEC_VERSION,
    )

    /**
     * Settings of this phone. A backup never changes them, in either direction: they are neither
     * exported nor imported, and the restore keeps their current values.
     *
     * - The app lock, the private DNS and the screen protections: an old or crafted file can not
     *   switch them off.
     * - The server the app talks to, and whether it talks to one: a file can not point the app at
     *   another server, and the token of the Piped account, kept through a restore, is only ever
     *   sent to the instance it belongs to.
     */
    val DEVICE_KEYS = setOf(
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
        PreferenceKeys.LOCAL_STREAM_EXTRACTION,
        PreferenceKeys.LOCAL_FEED_EXTRACTION,
    )

    /** Switches a backup may turn to their protective value, never away from it. */
    private val PROTECTIVE_SWITCHES = mapOf(
        PreferenceKeys.TOURIST_MODE to true,
        PreferenceKeys.WATCH_HISTORY_TOGGLE to false,
        PreferenceKeys.SEARCH_HISTORY_TOGGLE to false,
        PreferenceKeys.SEARCH_SUGGESTIONS to false,
        PreferenceKeys.AUTOMATIC_UPDATE_CHECKS to false,
    )

    /** The type the app reads each importable key with. A key missing here is not imported. */
    private val TYPES: Map<String, StoredType> = buildMap {
        // SwitchPreferenceCompat rows and getBoolean call sites
        listOf(
            PreferenceKeys.ALTERNATIVE_PIP_CONTROLS,
            PreferenceKeys.AUDIO_ONLY_MODE,
            PreferenceKeys.AUTOMATIC_UPDATE_CHECKS,
            PreferenceKeys.AUTOPLAY,
            PreferenceKeys.AUTOPLAY_COUNTDOWN,
            PreferenceKeys.AUTO_FULLSCREEN,
            PreferenceKeys.AUTO_FULLSCREEN_SHORTS,
            PreferenceKeys.AUTO_PIP,
            PreferenceKeys.CONTRIBUTE_TO_DEARROW,
            PreferenceKeys.CONTRIBUTE_TO_SB,
            PreferenceKeys.DEARROW,
            PreferenceKeys.DOUBLE_TAP_TO_SEEK,
            PreferenceKeys.EFECTO_OFF,
            PreferenceKeys.FULLSCREEN_GESTURES,
            PreferenceKeys.HIDE_WATCHED_FROM_FEED,
            PreferenceKeys.INCLUDE_TIMESTAMP_IN_BACKUP_FILENAME,
            PreferenceKeys.LOCAL_RYD,
            PreferenceKeys.LONG_PRESS_FAST_FORWARD,
            PreferenceKeys.NEW_VIDEOS_BADGE,
            PreferenceKeys.NOTIFICATION_ENABLED,
            PreferenceKeys.NOTIFICATION_TIME_ENABLED,
            PreferenceKeys.PAUSE_ON_SCREEN_OFF,
            PreferenceKeys.PERSISTENT_SEARCH_BAR,
            PreferenceKeys.PLAYER_PINCH_CONTROL,
            PreferenceKeys.PLAYER_SWIPE_CONTROLS,
            PreferenceKeys.PLAY_AUTOMATICALLY,
            PreferenceKeys.PURE_THEME,
            PreferenceKeys.RELATED_STREAMS,
            PreferenceKeys.REST_MODE_SCHEDULE,
            PreferenceKeys.RICH_CAPTION_RENDERING,
            PreferenceKeys.SB_HIGHLIGHTS,
            PreferenceKeys.SEARCH_HISTORY_TOGGLE,
            PreferenceKeys.SEARCH_SUGGESTIONS,
            PreferenceKeys.SHARE_WITH_TIME_CODE,
            PreferenceKeys.SHORTS_NOTIFICATIONS,
            PreferenceKeys.SHOW_TIME_LEFT,
            PreferenceKeys.SHOW_UPCOMING_IN_FEED,
            PreferenceKeys.SKIP_SILENCE,
            PreferenceKeys.SLEEP_TIMER_ALL_VIDEOS,
            PreferenceKeys.STATS_FOR_NERDS,
            PreferenceKeys.SYSTEM_CAPTION_STYLE,
            PreferenceKeys.TOURIST_MODE,
            PreferenceKeys.UNLIMITED_SEARCH_HISTORY,
            PreferenceKeys.WATCH_HISTORY_TOGGLE,
            // rows declared with a literal key in sponsorblock_settings.xml
            "sb_enabled_key",
            "sb_notifications_key",
            "sb_enable_custom_colors",
            // last choices of DownloadDialog
            "download_audio_only",
            // last choices of DownloadPlaylistDialog
            "playlist_download_audio_only",
        ).forEach { put(it, StoredType.BOOLEAN) }

        // ListPreference / EditTextPreference rows and getString call sites
        listOf(
            PreferenceKeys.ACCENT_COLOR,
            PreferenceKeys.APP_FONT,
            PreferenceKeys.APP_ICON,
            PreferenceKeys.BUFFERING_GOAL,
            PreferenceKeys.CAPTIONS_SIZE,
            PreferenceKeys.CHECKING_FREQUENCY,
            PreferenceKeys.DATA_SAVER_MODE,
            PreferenceKeys.DEFAULT_RESOLUTION,
            PreferenceKeys.DEFAULT_RESOLUTION_MOBILE,
            PreferenceKeys.DEFAULT_SUBTITLE,
            PreferenceKeys.FEED_DENSITY,
            PreferenceKeys.FULLSCREEN_ORIENTATION,
            PreferenceKeys.GRID_COLUMNS_LANDSCAPE,
            PreferenceKeys.GRID_COLUMNS_PORTRAIT,
            PreferenceKeys.HISTORY_RETENTION_DAYS,
            PreferenceKeys.IGNORED_NOTIFICATION_CHANNELS,
            PreferenceKeys.LANGUAGE,
            PreferenceKeys.NAVBAR_ITEMS,
            PreferenceKeys.NEUTRAL_REGION_COUNTRY,
            PreferenceKeys.NOTIFICATION_END_TIME,
            PreferenceKeys.NOTIFICATION_START_TIME,
            PreferenceKeys.ORIENTATION,
            PreferenceKeys.PLAYBACK_SPEED,
            PreferenceKeys.PLAYER_AUDIO_QUALITY,
            PreferenceKeys.PLAYER_AUDIO_QUALITY_MOBILE,
            PreferenceKeys.PLAYLISTS_ORDER,
            PreferenceKeys.REGION,
            PreferenceKeys.REQUIRED_NETWORK,
            PreferenceKeys.SEEK_INCREMENT,
            PreferenceKeys.THEME_MODE,
            PreferenceKeys.TRENDING_CATEGORY,
            PreferenceKeys.UPDATE_CHECK_INTERVAL,
            PreferenceKeys.WATCH_POSITIONS,
            // ListPreference rows without a PreferenceKeys constant
            "default_res_no_fullscreen",
            "default_res_mobile_no_fullscreen",
            // last choices of DownloadDialog
            "video_download_quality",
            "video_download_format",
            "download_video_codec",
            "audio_download_quality",
            "audio_download_format",
            "download_audio_track",
            "subtitle_download_language",
            // last choices of DownloadPlaylistDialog
            "playlist_download_video_quality",
            "playlist_download_audio_quality",
            "playlist_download_audio_language",
            "playlist_download_caption_language",
        ).forEach { put(it, StoredType.STRING) }

        // written to the file as one comma separated string
        listOf(
            PreferenceKeys.HOME_TAB_CONTENT,
            PreferenceKeys.REST_MODE_DAYS,
            PreferenceKeys.SELECTED_FEED_FILTERS,
        ).forEach { put(it, StoredType.STRING_SET) }

        // getInt call sites and the SeekBarPreference row
        listOf(
            PreferenceKeys.FEED_SORT_ORDER,
            PreferenceKeys.FONT_SCALE,
            PreferenceKeys.LAST_SHOWN_INFO_MESSAGE_VERSION_CODE,
            PreferenceKeys.PLAYER_RESIZE_MODE,
            PreferenceKeys.PLAYLIST_SORT_ORDER,
            PreferenceKeys.PREFERENCE_VERSION,
            PreferenceKeys.REPEAT_MODE,
            PreferenceKeys.REST_MODE_END,
            PreferenceKeys.REST_MODE_START,
            PreferenceKeys.SELECTED_CHANNEL_GROUP,
            PreferenceKeys.SELECTED_DOWNLOAD_PLAYLIST_SORT_TYPE,
            PreferenceKeys.SELECTED_DOWNLOAD_SORT_TYPE,
            PreferenceKeys.SELECTED_HISTORY_STATUS_FILTER,
            PreferenceKeys.START_FRAGMENT,
        ).forEach { put(it, StoredType.INT) }

        // getLong call sites
        listOf(
            PreferenceKeys.LAST_LOCAL_FEED_REFRESH_TIMESTAMP_MILLIS,
            PreferenceKeys.LAST_REFRESHED_FEED_TIME,
            PreferenceKeys.LAST_UPDATE_CHECK_TIME,
            PreferenceKeys.LAST_USER_SEEN_FEED_TIME,
            PreferenceKeys.SLEEP_TIMER_MINUTES,
            // the totals of PrivacyStats
            "stats_sb_skipped",
            "stats_sb_saved_ms",
            "stats_trackers_removed",
            "stats_network_protections",
        ).forEach { put(it, StoredType.LONG) }
    }

    /**
     * The SponsorBlock keys are built as "&lt;category&gt;_category" / "&lt;category&gt;_color"
     * (SbSpinnerPreference persists a String, ColorPreference an Int).
     */
    private fun typeOf(key: String): StoredType? = TYPES[key] ?: when {
        key.endsWith("_category") -> StoredType.STRING
        key.endsWith("_color") -> StoredType.INT
        else -> null
    }

    /** Whether a preference read from a backup file may be imported. */
    fun isImportable(key: String): Boolean = isExportable(key) && typeOf(key) != null

    /** Whether a preference of this phone may be written to a backup file. */
    fun isExportable(key: String): Boolean = key !in SENSITIVE_KEYS && key !in DEVICE_KEYS

    /** The settings of this phone among the [current] preferences, kept through a restore. */
    fun deviceSettings(current: Map<String, *>): Map<String, Any?> =
        current.filterKeys { it in DEVICE_KEYS }

    /**
     * The value to store for [key], in the type the app reads it with: Boolean, String,
     * Set&lt;String&gt;, Int or Long. Null when the file can not set it: key unknown or not
     * importable, value of another type.
     */
    fun decode(key: String, value: JsonPrimitive): Any? {
        if (!isImportable(key)) return null
        return when (typeOf(key)) {
            StoredType.BOOLEAN -> value.takeUnless { it.isString }?.booleanOrNull
            StoredType.INT -> value.takeUnless { it.isString }?.intOrNull
            StoredType.LONG -> value.takeUnless { it.isString }?.longOrNull
            StoredType.STRING -> value.content.takeIf { value.isString }
            StoredType.STRING_SET -> value.takeIf { it.isString }?.content?.let { content ->
                // the feed filters of an old version are positions: read as names, none would match
                ContentFilter.namesOf(content).takeIf { key == PreferenceKeys.SELECTED_FEED_FILTERS && it.isNotEmpty() }
                    ?: content.split(",").filter(String::isNotEmpty).toSet()
            }
            null -> null
        }
    }

    /**
     * The settings to apply once the file is [restored]: what limits the traces kept on this
     * phone, or its connections, is only ever tightened by a backup, never loosened.
     * [hasHistory] tells whether this phone had a watch history before the restore.
     */
    fun keepProtections(
        current: Map<String, *>,
        restored: Map<String, Any>,
        hasHistory: Boolean
    ): Map<String, Any> {
        val switches = PROTECTIVE_SWITCHES.filter { (key, protective) -> current[key] == protective }
        // how long the history is kept: the choice made on this phone wins both ways, since a
        // shorter limit brought by a file would delete the history already there. Never chosen,
        // it is the default: no limit
        val retention = (current[PreferenceKeys.HISTORY_RETENTION_DAYS] as? String ?: "0".takeIf { hasHistory })
            ?.let { mapOf(PreferenceKeys.HISTORY_RETENTION_DAYS to it) }.orEmpty()
        return restored + switches + retention
    }
}
// endregion
