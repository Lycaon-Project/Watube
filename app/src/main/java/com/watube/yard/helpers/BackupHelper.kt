package com.watube.yard.helpers

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.Log
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import androidx.room.withTransaction
import androidx.work.ExistingPeriodicWorkPolicy
import com.watube.yard.BuildConfig
import com.watube.yard.R
import com.watube.yard.api.JsonHelper
import com.watube.yard.constants.PreferenceKeys
import com.watube.yard.db.DatabaseHelper
import com.watube.yard.db.DatabaseHolder.Database
import com.watube.yard.extensions.TAG
import com.watube.yard.extensions.readAtMost
import com.watube.yard.extensions.toastFromMainDispatcher
import com.watube.yard.obj.BackupFile
import com.watube.yard.obj.PreferenceItem
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// region Backup & Restore
/**
 * Backup and restore the preferences
 */
object BackupHelper {
    /** Larger than any real library: a bigger file is not read into memory. */
    private const val MAX_BACKUP_BYTES = 64 * 1024 * 1024

    /**
     * Write a [BackupFile] containing the database content as well as the preferences,
     * always encrypted (see [BackupCrypto]) with [secret], which is cleared afterwards.
     */
    suspend fun createAdvancedBackup(
        context: Context,
        uri: Uri,
        backupFile: BackupFile,
        secret: CharArray,
        kind: BackupCrypto.SecretKind
    ) {
        try {
            val json = JsonHelper.json.encodeToString(backupFile).toByteArray()
            val encrypted = try {
                BackupCrypto.encrypt(json, secret, kind)
            } finally {
                json.fill(0)
            }
            // "wt": a file chosen again is truncated, old trailing bytes would break the tag
            val output = context.contentResolver.openOutputStream(uri, "wt")
                ?: throw IOException("backup destination unavailable")
            output.use { it.write(encrypted) }
            context.toastFromMainDispatcher(R.string.backup_creation_success)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG(), "Error while writing backup: $e")
            context.toastFromMainDispatcher(R.string.backup_creation_failed)
        } catch (e: OutOfMemoryError) {
            // the key derivation and the copies of a large library did not fit in this phone
            Log.e(TAG(), "Not enough memory to write the backup")
            context.toastFromMainDispatcher(R.string.backup_creation_failed)
        } finally {
            secret.fill(Char.MIN_VALUE)
        }
    }

    /** The backup file at [uri]: encrypted, or a clear one written by an older version. */
    suspend fun readBackupFile(context: Context, uri: Uri): ByteArray = withContext(Dispatchers.IO) {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("backup file unavailable")
        input.use {
            val bytes = it.readAtMost(MAX_BACKUP_BYTES + 1)
            if (bytes.size > MAX_BACKUP_BYTES) throw IOException("backup file too large")
            bytes
        }
    }

    /**
     * Restore data from a [BackupFile], given as its JSON (the decrypted content of the file,
     * or a clear file of an older version)
     */
    suspend fun restoreAdvancedBackup(context: Context, json: ByteArray) = withContext(Dispatchers.IO) {
        val backupFile = BackupContent.sanitize(
            JsonHelper.json.decodeFromString<BackupFile>(json.decodeToString())
        )

        val hadHistory = Database.watchHistoryDao().getSize() > 0
        // everything or nothing: a failure half way leaves the library as it was
        Database.withTransaction { restoreLibrary(backupFile) }
        restorePreferences(context, backupFile.preferences, hadHistory)
    }

    private suspend fun restoreLibrary(backupFile: BackupFile) {
        // tourist mode keeps browsing data off the device, even while restoring a backup, be it on
        // already or turned on by this very file;
        // entries without a watch time are stamped so the retention purge can age them
        val turnsTouristModeOn = backupFile.preferences.orEmpty().any { (key, value) ->
            key == PreferenceKeys.TOURIST_MODE && BackupPreferences.decode(key, value) == true
        }
        if (!turnsTouristModeOn && !PreferenceHelper.isTouristModeEnabled()) {
            val restoredAt = System.currentTimeMillis()
            Database.watchHistoryDao().insertAll(
                backupFile.watchHistory.orEmpty().map { item ->
                    if (item.watchedAt > 0) item else item.copy(watchedAt = restoredAt)
                }
            )
            Database.searchHistoryDao().insertAll(backupFile.searchHistory.orEmpty())
            DatabaseHelper.saveWatchPositions(backupFile.watchPositions.orEmpty())
        }
        Database.localSubscriptionDao().insertAll(backupFile.subscriptions.orEmpty())
        val instances = Database.customInstanceDao()
        instances.insertAll(
            BackupContent.newInstances(backupFile.customInstances.orEmpty(), instances.getAll())
        )
        Database.playlistBookmarkDao().insertAll(backupFile.playlistBookmarks.orEmpty())
        Database.subscriptionGroupsDao().insertAll(backupFile.groups.orEmpty())

        backupFile.localPlaylists?.forEach {
            // the playlist will be created with an id of 0, so that Room will auto generate a
            // new playlist id to avoid conflicts with existing local playlists
            val playlistId = Database.localPlaylistsDao().createPlaylist(it.playlist.copy(id = 0))
            it.videos.forEach { playlistItem ->
                playlistItem.playlistId = playlistId.toInt()
                Database.localPlaylistsDao().addPlaylistVideo(playlistItem.copy(id = 0))
            }
        }
    }

    /**
     * Restore the shared preferences from a backup file (see [BackupPreferences] for what it
     * may change)
     */
    private fun restorePreferences(context: Context, preferences: List<PreferenceItem>?, hadHistory: Boolean) {
        if (preferences == null) return

        val settings = PreferenceManager.getDefaultSharedPreferences(context)
        val current = settings.all
        val restored = preferences.mapNotNull { (key, jsonValue) ->
            key?.let { BackupPreferences.decode(it, jsonValue) }?.let { key to it }
        }.toMap()

        settings.edit(commit = true) {
            clear()
            BackupPreferences.keepProtections(current, restored, hadHistory).forEach { (key, value) ->
                // encrypted again on this phone (see PreferenceHelper.storedForm)
                val stored = if (value is String) PreferenceHelper.storedForm(key, value) else value
                putStored(key, stored)
            }
            // a version this app does not know would skip the next migrations, or never end them;
            // none at all would replay them all, as on a new installation
            val version = restored[PreferenceKeys.PREFERENCE_VERSION] as? Int
            putInt(
                PreferenceKeys.PREFERENCE_VERSION,
                version?.coerceIn(0, PreferenceHelper.latestVersion) ?: PreferenceHelper.latestVersion
            )
            // the settings of this phone, exactly as they were before the restore
            BackupPreferences.deviceSettings(current).forEach { (key, stored) -> putStored(key, stored) }
        }

        if (BuildConfig.DEBUG && restored.size < preferences.size) {
            Log.d(TAG(), "restorePreferences: ${preferences.size - restored.size} entries left out")
        }

        // re-schedule the notification worker as some settings related to it might have changed
        NotificationHelper.enqueueWork(context, ExistingPeriodicWorkPolicy.UPDATE)
    }

    /** Write a value in its own type. */
    private fun SharedPreferences.Editor.putStored(key: String, stored: Any?) {
        when (stored) {
            is Boolean -> putBoolean(key, stored)
            is Int -> putInt(key, stored)
            is Long -> putLong(key, stored)
            is Float -> putFloat(key, stored)
            is String -> putString(key, stored)
            is Set<*> -> putStringSet(key, stored.filterIsInstance<String>().toSet())
        }
    }
}
// endregion
