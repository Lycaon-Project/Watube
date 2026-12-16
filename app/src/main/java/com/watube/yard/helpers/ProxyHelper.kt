package com.watube.yard.helpers

import android.os.SystemClock
import android.util.Log
import com.watube.yard.api.PipedMediaServiceRepository
import com.watube.yard.api.RetrofitInstance
import com.watube.yard.constants.PreferenceKeys
import com.watube.yard.extensions.TAG
import com.watube.yard.util.LocalInstanceRouter
import com.watube.yard.util.PublicAddress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

// region Piped Instances
/**
 * Where YouTube media (thumbnails, avatars, banners, video segments) are requested from.
 *
 * - Full local mode: straight from YouTube, the Piped instance is never contacted (not even
 *   for its configuration), and a URL an instance proxied earlier goes back to YouTube.
 * - Piped modes: YouTube media only through the media proxy of the selected instance. While
 *   that proxy is unknown (not fetched yet, instance down, invalid answer) nothing is requested
 *   from Google: the image stays empty rather than revealing the IP address to Google.
 */
object ProxyHelper {
    /** Don't hit the instance config endpoint more than twice a day. */
    private const val PROXY_REFRESH_INTERVAL_MS = 12 * 60 * 60 * 1000L

    /** A failed fetch is retried at most once a minute, not once per image. */
    private const val RETRY_INTERVAL_MS = 60 * 1000L

    private const val HTTPS_PORT = 443

    /** Hosts YouTube serves its media from. */
    private val YOUTUBE_MEDIA_DOMAINS =
        listOf("ytimg.com", "ggpht.com", "googleusercontent.com", "googlevideo.com")

    private const val YOUTUBE_SITE = "youtube.com"

    /** Another name of [THUMBNAIL_HOST], which an instance proxy does not know. */
    private const val THUMBNAIL_ALIAS = "img.youtube.com"
    private const val THUMBNAIL_HOST = "i.ytimg.com"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val isFetching = AtomicBoolean(false)

    @Volatile
    private var lastAttempt = 0L

    private val usesInstance get() = !PlayerHelper.fullLocalMode

    /** Pure Piped mode: the videos too come from the instance, Google is never contacted. */
    val hidesFromGoogle get() = usesInstance && !PlayerHelper.localStreamExtraction

    /**
     * Refreshes the media proxy of the selected instance (Piped modes only). Throttled: skipped
     * when the proxy of this instance was fetched recently, unless [force]d after the instance
     * or the mode changed.
     */
    fun refreshProxyUrl(force: Boolean = false) {
        if (!usesInstance) return
        val apiUrl = PipedMediaServiceRepository.apiUrl
        val isFresh = !force && isProxyOf(apiUrl) && System.currentTimeMillis() -
            PreferenceHelper.getLong(PreferenceKeys.LAST_PROXY_FETCH_TIME, 0L) < PROXY_REFRESH_INTERVAL_MS
        if (isFresh || !isFetching.compareAndSet(false, true)) return
        lastAttempt = SystemClock.elapsedRealtime()

        scope.launch {
            runCatching {
                val proxy = RetrofitInstance.instanceConfigApi
                    .getInstanceConfig("${apiUrl.trimEnd('/')}/config")
                    .imageProxyUrl
                    ?.toHttpUrlOrNull()
                    ?.takeIf { isAcceptableProxy(it, apiUrl.toHttpUrlOrNull()) }
                // stored even when empty: the proxy of the previous instance must not survive
                PreferenceHelper.putString(PreferenceKeys.IMAGE_PROXY_URL, proxy?.toString().orEmpty())
                PreferenceHelper.putString(PreferenceKeys.LAST_PROXY_FETCH_INSTANCE, apiUrl)
                PreferenceHelper.putLong(PreferenceKeys.LAST_PROXY_FETCH_TIME, System.currentTimeMillis())
            }.onFailure {
                Log.d(TAG(), "Failed to fetch the instance config", it)
            }
            isFetching.set(false)
        }
    }

    /**
     * Over https only (plain http when the instance too runs on the device itself), never Google,
     * and on the public internet unless it is the very host of the instance the user chose: an
     * instance must not be able to point the app at another machine of the user's network.
     */
    internal fun isAcceptableProxy(url: HttpUrl, instance: HttpUrl?): Boolean {
        val reachable = when {
            // resolved here (Dispatchers.IO): a public looking name can point at the LAN
            url.isHttps -> url.host == instance?.host || PublicAddress.resolvesToPublic(url.host)
            // a remote instance must not open the way to another service of the phone
            else -> LocalInstanceRouter.isLocalInstance(url) &&
                instance != null && LocalInstanceRouter.isLocalInstance(instance)
        }
        return reachable && !isYouTubeMedia(url.host)
    }

    private fun isProxyOf(apiUrl: String) =
        PreferenceHelper.getString(PreferenceKeys.LAST_PROXY_FETCH_INSTANCE, "") == apiUrl

    /** The media proxy of the selected instance, null when unknown (a fetch is then started). */
    private fun currentProxy(): HttpUrl? {
        val proxy = PreferenceHelper.getString(PreferenceKeys.IMAGE_PROXY_URL, "")
            .takeIf { isProxyOf(PipedMediaServiceRepository.apiUrl) }
            ?.toHttpUrlOrNull()
        if (proxy == null && SystemClock.elapsedRealtime() - lastAttempt > RETRY_INTERVAL_MS) {
            refreshProxyUrl()
        }
        return proxy
    }

    /** Whether [url], on the phone itself or its network, is the selected instance or its proxy. */
    fun isOwnLocalServer(url: HttpUrl): Boolean =
        isOwnLocalServer(url, PipedMediaServiceRepository.apiUrl.toHttpUrlOrNull(), currentProxy())

    /** [isOwnLocalServer] with the instance and its proxy given: the names of the phone are equal. */
    internal fun isOwnLocalServer(url: HttpUrl, instance: HttpUrl?, proxy: HttpUrl?): Boolean =
        listOfNotNull(instance, proxy).any {
            val isSameHost = if (LocalInstanceRouter.isLocalInstance(url)) {
                LocalInstanceRouter.isLocalInstance(it)
            } else {
                it.isHttps && it.host == url.host
            }
            isSameHost && it.port == url.port
        }

    private fun isYouTubeMedia(host: String) =
        YOUTUBE_MEDIA_DOMAINS.any { host == it || host.endsWith(".$it") }

    /**
     * Whether the cast relay may fetch [url] (after [streamUrl]): YouTube's media and subtitle
     * hosts over https on port 443, or the very host and port of the selected instance or of its
     * media proxy. Nothing else, so that a playlist sent by a hostile instance cannot make the
     * phone, with its real address, contact a host of its choosing.
     */
    fun isRelayTarget(url: HttpUrl): Boolean =
        if (usesInstance) {
            isRelayTarget(url, PipedMediaServiceRepository.apiUrl.toHttpUrlOrNull(), currentProxy())
        } else {
            isRelayTarget(url, null, null)
        }

    /** [isRelayTarget] with the instance and its proxy given (null in full local mode). */
    internal fun isRelayTarget(url: HttpUrl, instance: HttpUrl?, proxy: HttpUrl?): Boolean {
        if (!url.isHttps) return false
        if (url.port == HTTPS_PORT && (isYouTubeMedia(url.host) || isYouTubePage(url.host))) return true
        return listOfNotNull(instance, proxy).any { it.isHttps && it.host == url.host && it.port == url.port }
    }

    /** Subtitles are served by youtube.com itself (/api/timedtext). */
    private fun isYouTubePage(host: String) = host == YOUTUBE_SITE || host.endsWith(".$YOUTUBE_SITE")

    /**
     * The URL an image is loaded from, null when it must not be loaded (Piped modes while the
     * proxy of the instance is unknown).
     */
    fun imageUrl(url: String): String? =
        if (usesInstance) throughProxy(url) else unwrapUrl(url)

    /**
     * The URL a video / audio segment is loaded from, null when it must not be loaded. Only the
     * pure Piped mode routes them through the instance: locally extracted URLs are bound to the
     * device's IP address and could not be fetched by the proxy.
     */
    fun streamUrl(url: String): String? =
        if (hidesFromGoogle) streamThroughProxy(url, ::currentProxy) else url

    /**
     * [throughProxy] for the media of a video: the subtitles of youtube.com, which no instance
     * proxy relays, are held back.
     */
    internal fun streamThroughProxy(url: String, proxyOf: () -> HttpUrl?): String? =
        if (url.toHttpUrlOrNull()?.let { isYouTubePage(it.host) } == true) null else throughProxy(url, proxyOf)

    /**
     * YouTube media through the proxy of the selected instance. Anything else (a URL already
     * served by an instance proxy, which may carry its signature, DeArrow thumbnails...) is
     * left untouched: it does not reach Google.
     */
    private fun throughProxy(url: String): String? = throughProxy(url, ::currentProxy)

    /** [throughProxy] with the proxy given: only asked for when the URL is YouTube media. */
    internal fun throughProxy(url: String, proxyOf: () -> HttpUrl?): String? {
        val parsed = url.toHttpUrlOrNull()?.let(::canonicalThumbnail) ?: return url
        if (!isYouTubeMedia(parsed.host)) return url
        val proxy = proxyOf() ?: return null

        return parsed.newBuilder()
            .scheme(proxy.scheme)
            .host(proxy.host)
            .port(proxy.port)
            .setQueryParameter("host", parsed.host)
            .build()
            .toString()
    }

    /**
     * Applies [imageUrl] to every request of the image loader, so that no image path (lists,
     * notifications, seek bar previews, downloads) can bypass it. A blocked image fails.
     */
    class ImageInterceptor : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            val url = request.url.toString()
            val target = imageUrl(url) ?: throw IOException("YouTube media held back: no instance proxy")
            if (target == url) return chain.proceed(request)

            return chain.proceed(request.newBuilder().url(target).build())
        }
    }

    private fun canonicalThumbnail(url: HttpUrl): HttpUrl =
        if (url.host == THUMBNAIL_ALIAS) url.newBuilder().host(THUMBNAIL_HOST).build() else url

    /** Whether [url] is an image YouTube itself serves, over https. */
    internal fun isYouTubeImage(url: String): Boolean =
        url.toHttpUrlOrNull()?.let { it.isHttps && isYouTubeMedia(it.host) } == true

    /**
     * Convert a proxied Piped url to a YouTube url that's not proxied
     */
    fun unwrapUrl(url: String): String {
        val parsedUrl = url.toHttpUrlOrNull() ?: return url
        if (parsedUrl.host == THUMBNAIL_ALIAS) return canonicalThumbnail(parsedUrl).toString()

        // without a YouTube host to go back to, the URL is not a proxied one
        val host = parsedUrl.queryParameter("host")?.takeIf(::isYouTubeMedia) ?: return url

        return parsedUrl.newBuilder()
            .scheme("https")
            .host(host)
            .port(HTTPS_PORT)
            .removeAllQueryParameters("host")
            .removeAllQueryParameters("qhash")
            .build()
            .toString()
    }
}
// endregion
