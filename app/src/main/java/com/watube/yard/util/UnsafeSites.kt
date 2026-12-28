package com.watube.yard.util

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// region Privacy
/**
 * Sites reported for fake downloads, scams, phishing or malware, checked on the phone when a link
 * is about to leave the app: nothing about the link is sent anywhere. The list ships with the app.
 */
object UnsafeSites {
    private const val LIST = "unsafe_sites.txt"

    suspend fun contains(context: Context, host: String): Boolean = withContext(Dispatchers.IO) {
        context.assets.open(LIST).bufferedReader().useLines { isListed(it, host) }
    }

    /** Whether [host] or a domain it belongs to is one of [sites]; read once, never kept. */
    internal fun isListed(sites: Sequence<String>, host: String): Boolean {
        val candidates = generateSequence(host) { it.substringAfter('.', "").ifEmpty { null } }.toSet()
        return sites.any { it in candidates }
    }
}
// endregion
