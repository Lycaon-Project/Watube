package com.watube.yard.util

import okhttp3.Call
import okhttp3.ConnectionSpec
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

// region Networking
/**
 * Sends each request through [client], which speaks https only, except the plain http requests
 * to an instance running on the phone itself (http://localhost, http://127.0.0.1,
 * http://[::1]): those go through a copy of [client] that speaks plain http and nothing else.
 *
 * The copy keeps the settings of [client] (interceptors, cache, timeouts, connection pool) but
 * follows no redirect: whatever the local service answers, the request cannot be led to another
 * machine, nor to another service of the phone. Every other request, a redirect included, stays
 * on [client] and is refused there if it is not https.
 *
 * The addresses a server chooses (images, videos) come with an [isAllowed] limited to the
 * instance itself: it must not reach another service of the phone, nor another machine of the
 * user's network (an address or a name that is not public, see [PublicAddress.isPublicHost]),
 * be it through a redirect.
 */
class LocalInstanceRouter(
    client: OkHttpClient,
    private val isAllowed: (HttpUrl) -> Boolean = { true }
) : Call.Factory {
    /** Refuses a redirect as soon as it is answered, before its target is contacted. */
    private val client: OkHttpClient = client.newBuilder()
        .addNetworkInterceptor { chain ->
            val response = chain.proceed(chain.request())
            val target = response.header("Location")?.takeIf { response.isRedirect }
                ?.let(response.request.url::resolve)
            if (target != null && isRefused(target)) {
                response.close()
                throw RefusedRequestException("Redirect to the local network")
            }
            response
        }
        .build()

    private val localClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectionSpecs(listOf(ConnectionSpec.CLEARTEXT))
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    /** Fails every request before any connection. */
    private val refusingClient: OkHttpClient by lazy {
        client.newBuilder()
            .addInterceptor { throw RefusedRequestException("Address of the local network") }
            .build()
    }

    override fun newCall(request: Request): Call = when {
        isRefused(request.url) -> refusingClient
        isLocalInstance(request.url) -> localClient
        else -> client
    }.newCall(request)

    private fun isRefused(url: HttpUrl) = !PublicAddress.isPublicHost(url.host) && !isAllowed(url)

    companion object {
        /** The names of the phone itself, the only hosts ever reached in plain http. */
        val LOOPBACK_HOSTS = setOf("localhost", "127.0.0.1", "::1")

        /** Whether [url] is a plain http address of the phone itself. */
        fun isLocalInstance(url: HttpUrl): Boolean = !url.isHttps && url.host in LOOPBACK_HOSTS
    }
}
// endregion
