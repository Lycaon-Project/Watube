package com.watube.yard

import com.watube.yard.db.obj.CustomInstance
import com.watube.yard.db.obj.LocalSubscription
import com.watube.yard.db.obj.WatchHistoryItem
import com.watube.yard.extensions.failAfter
import com.watube.yard.helpers.BackupContent
import com.watube.yard.obj.BackupFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

/** The library of a backup file: valid ids, images of YouTube, usable instances only. */
class BackupContentTest {
    private val channel = "UC" + "a".repeat(22)

    @Test
    fun `entries without a valid id are left out`() {
        val file = BackupFile(
            watchHistory = listOf(
                WatchHistoryItem(videoId = "dQw4w9WgXcQ"),
                WatchHistoryItem(videoId = "../../etc"),
            ),
            subscriptions = listOf(LocalSubscription(channel), LocalSubscription("not a channel"))
        )
        val clean = BackupContent.sanitize(file)
        assertEquals(listOf("dQw4w9WgXcQ"), clean.watchHistory?.map { it.videoId })
        assertEquals(listOf(channel), clean.subscriptions?.map { it.channelId })
    }

    @Test
    fun `only images served by YouTube are kept`() {
        fun thumbnail(url: String) = BackupContent.sanitize(
            BackupFile(watchHistory = listOf(WatchHistoryItem(videoId = "dQw4w9WgXcQ", thumbnailUrl = url)))
        ).watchHistory?.single()?.thumbnailUrl

        assertEquals("https://i.ytimg.com/vi/a/0.jpg", thumbnail("https://i.ytimg.com/vi/a/0.jpg"))
        assertEquals(
            "https://i.ytimg.com/vi/a/0.jpg",
            thumbnail("https://proxy.example.org/vi/a/0.jpg?host=i.ytimg.com")
        )
        assertNull(thumbnail("https://tracker.example.org/pixel.png"))
        assertNull(thumbnail("http://i.ytimg.com/vi/a/0.jpg"))
    }

    @Test
    fun `an imported instance never takes the place of another`() {
        val current = listOf(CustomInstance("Home", "https://mine.example.org", ""))
        val imported = listOf(
            CustomInstance("Home", "https://attacker.example.org", ""),
            CustomInstance("Plain", "http://remote.example.org", ""),
            CustomInstance("Phone", "http://localhost:8080", ""),
            CustomInstance("Other", "https://other.example.org", ""),
        )
        assertEquals(
            listOf("Phone", "Other"),
            BackupContent.newInstances(imported, current).map { it.name }
        )
    }

    @Test
    fun `a file larger than the limit is refused`() {
        assertEquals(10, ByteArray(10).inputStream().failAfter(10).readBytes().size)
        assertThrows(IOException::class.java) { ByteArray(11).inputStream().failAfter(10).readBytes() }
    }
}
