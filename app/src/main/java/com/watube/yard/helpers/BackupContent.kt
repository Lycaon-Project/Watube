package com.watube.yard.helpers

import com.watube.yard.db.obj.CustomInstance
import com.watube.yard.db.obj.LocalPlaylistWithVideos
import com.watube.yard.obj.BackupFile
import com.watube.yard.util.LocalInstanceRouter
import com.watube.yard.util.MediaIds
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

// region Backup & Restore
/** The library of a backup file (an untrusted file), reduced to what the app can use. */
internal object BackupContent {
    /**
     * Entries without a valid id are left out. Their images are kept only when YouTube serves
     * them: a list must not contact a server chosen by the author of the file.
     */
    fun sanitize(file: BackupFile): BackupFile = file.copy(
        watchHistory = file.watchHistory?.filter { MediaIds.videoId(it.videoId) != null }?.map {
            it.copy(
                thumbnailUrl = youtubeImage(it.thumbnailUrl),
                uploaderAvatar = youtubeImage(it.uploaderAvatar)
            )
        },
        watchPositions = file.watchPositions?.filter { MediaIds.videoId(it.videoId) != null },
        subscriptions = file.subscriptions?.filter { MediaIds.channelId(it.channelId) != null }
            ?.map { it.copy(avatar = youtubeImage(it.avatar)) },
        groups = file.groups?.map { group ->
            group.copy(channels = group.channels.filter { MediaIds.channelId(it) != null })
        },
        playlistBookmarks = file.playlistBookmarks
            ?.filter { MediaIds.playlistId(it.playlistId) != null }
            ?.map {
                it.copy(
                    thumbnailUrl = youtubeImage(it.thumbnailUrl),
                    uploaderAvatar = youtubeImage(it.uploaderAvatar)
                )
            },
        localPlaylists = file.localPlaylists?.map { (playlist, videos) ->
            LocalPlaylistWithVideos(
                playlist.copy(thumbnailUrl = youtubeImage(playlist.thumbnailUrl).orEmpty()),
                videos.filter { MediaIds.videoId(it.videoId) != null }.map {
                    it.copy(
                        thumbnailUrl = youtubeImage(it.thumbnailUrl),
                        uploaderAvatar = youtubeImage(it.uploaderAvatar)
                    )
                }
            )
        }
    )

    /**
     * The instances of the file that can be added: a usable address, and never in place of an
     * instance of this phone that has the same name but another address.
     */
    fun newInstances(
        imported: List<CustomInstance>,
        current: List<CustomInstance>
    ): List<CustomInstance> {
        val taken = current.map { it.name }.toSet()
        return imported.filter {
            it.name.isNotBlank() && it.name !in taken && isInstanceUrl(it.apiUrl) &&
                (it.frontendUrl.isEmpty() || isInstanceUrl(it.frontendUrl))
        }
    }

    private fun isInstanceUrl(url: String) = url.toHttpUrlOrNull()?.let(::isInstanceUrl) == true

    /** https, or plain http for an instance running on the phone itself: the rest is refused. */
    private fun isInstanceUrl(url: HttpUrl) = url.isHttps || LocalInstanceRouter.isLocalInstance(url)

    /** The image at [url] on YouTube's own servers, null when they do not serve it. */
    private fun youtubeImage(url: String?): String? =
        url?.let(ProxyHelper::unwrapUrl)?.takeIf(ProxyHelper::isYouTubeImage)
}
// endregion
