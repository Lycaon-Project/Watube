package com.watube.yard.api

import com.watube.yard.helpers.PrivacyHelper
import okhttp3.Interceptor
import okhttp3.Response

// region Networking
/**
 * Watube anti-fingerprinting: normalize the User-Agent of every outgoing request
 * that doesn't already carry a service-specific one. OkHttp otherwise appends its
 * own default UA (`okhttp/x.y.z`), which leaks the library version and lets
 * third parties single Watube traffic out from real browser traffic. This makes all
 * hardened users look identical (Mullvad/Tor "blend into the crowd" policy).
 *
 * Every OkHttpClient of the app (API, images, raw downloads) must install it, otherwise
 * the missing client is exactly the one that fingerprints the app.
 *
 * The language is the one the extractor declares, the same for every user and never the one of
 * the phone: a browser always sends one, so its absence set these requests apart.
 */
class GenericUserAgentInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val request = original.newBuilder()
        if (original.header("User-Agent") == null) request.header("User-Agent", PrivacyHelper.userAgent)
        if (original.header("Accept-Language") == null) request.header("Accept-Language", LANGUAGE)
        return chain.proceed(request.build())
    }

    private companion object {
        const val LANGUAGE = "en-GB, en;q=0.9"
    }
}
// endregion
