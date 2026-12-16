package com.watube.yard.api

import com.watube.yard.BuildConfig
import com.watube.yard.WatubeApp
import com.watube.yard.constants.PreferenceKeys
import com.watube.yard.helpers.PreferenceHelper
import com.watube.yard.helpers.PrivacyHelper
import com.watube.yard.util.LocalInstanceRouter
import com.watube.yard.util.SharedHttpClient
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.create
import java.io.File

object RetrofitInstance {
    // region Networking
    val apiLazyMgr = resettableManager()
    val kotlinxConverterFactory = JsonHelper.json
        .asConverterFactory("application/json".toMediaType())

    private val cacheLock = Any()

    @Volatile
    private var httpCache: Cache? = null

    @Volatile
    private var httpClientInstance: OkHttpClient? = null
    // endregion

    // region Piped Account
    val authApi by resettableLazy(apiLazyMgr) {
        buildRetrofitInstance<PipedAuthApi>(authUrl)
    }

    val authUrl
        get() = if (
            PreferenceHelper.getBoolean(
                PreferenceKeys.AUTH_INSTANCE_TOGGLE,
                false
            )
        ) {
           PreferenceHelper.getString(
                PreferenceKeys.AUTH_INSTANCE,
                PIPED_API_URL
            )
        } else {
            PipedMediaServiceRepository.apiUrl
        }
    // endregion

    // region Networking
    // the url provided here isn't actually used anywhere in the external api
    // SponsorBlock, DeArrow, Return YouTube Dislike and GitHub: TLS 1.3 only
    val externalApi by resettableLazy(apiLazyMgr) {
        buildRetrofitInstance<ExternalApi>(PIPED_API_URL, knownHostsClient())
    }

    /**
     * [ExternalApi.getInstanceConfig] only: a Piped instance can be self-hosted behind a server
     * without TLS 1.3, it keeps the shared TLS 1.2 / 1.3 client.
     */
    val instanceConfigApi by resettableLazy(apiLazyMgr) {
        buildRetrofitInstance<ExternalApi>(PIPED_API_URL)
    }

    /** Shared http cache: avoids re-downloading trending feeds, configs, suggestions, ... */
    const val HTTP_CACHE_DIR = "http_cache"
    private const val HTTP_CACHE_MAX_BYTES = 20L * 1024 * 1024

    val httpClient: OkHttpClient
        get() = httpClientInstance ?: synchronized(cacheLock) {
            httpClientInstance ?: buildClient().also { httpClientInstance = it }
        }

    private val cacheDirectory: File
        get() = File(WatubeApp.instance.cacheDir, HTTP_CACHE_DIR)

    private fun httpCache(): Cache = httpCache ?: synchronized(cacheLock) {
        httpCache ?: Cache(cacheDirectory, HTTP_CACHE_MAX_BYTES).also { httpCache = it }
    }

    /**
     * Deletes the shared http cache and rebuilds every client / service that was created
     * with the now closed [Cache] instance.
     */
    fun clearHttpCache() {
        synchronized(cacheLock) {
            runCatching { httpCache?.delete() }
                .onFailure { it.printStackTrace() }
            httpCache = null

            // the old cache instance is closed: drop the client and every retrofit service
            // that captured it so that the next call builds a fresh one
            httpClientInstance = null
            cacheDirectory.mkdirs()
            apiLazyMgr.reset()
        }
        // the SponsorBlock answers kept in memory go too: "clear cache" and "new identity"
        // must leave no recent video prefix behind
        NewPipeMediaServiceRepository.invalidateSegmentCache()
        SponsorBlockLabelHelper.clearCache()
    }

    /**
     * Watube anti-fingerprinting: see [GenericUserAgentInterceptor], installed on every
     * client of the app (API, images, raw downloads) so no request ever leaks
     * `okhttp/x.y.z`.
     */
    private fun buildClient(): OkHttpClient {
        val httpClient = SharedHttpClient.base.newBuilder()
            .cache(httpCache())
            .addInterceptor(GenericUserAgentInterceptor())
            .addInterceptor(::keepOffDisk)
            .addNetworkInterceptor(::hideNoStore)

        if (BuildConfig.DEBUG) {
            val loggingInterceptor = HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.BASIC
            }

            httpClient.addInterceptor(loggingInterceptor)
        }

        return httpClient.build()
    }

    /**
     * What belongs to the account (its token is in the address of the feed) is never written to
     * the disk cache, nor is anything in tourist mode.
     */
    private fun keepOffDisk(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val isPrivate = request.header("Authorization") != null ||
            request.url.queryParameter("authToken") != null ||
            PreferenceHelper.isTouristModeEnabled()
        if (!isPrivate) return chain.proceed(request)
        return chain.proceed(request.newBuilder().cacheControl(NO_STORE).build())
    }

    /** The instruction is for the cache of the app: a server must not recognise the mode by it. */
    private fun hideNoStore(chain: Interceptor.Chain): Response =
        chain.proceed(chain.request().newBuilder().removeHeader("Cache-Control").build())

    private val NO_STORE = CacheControl.Builder().noStore().build()

    /** [httpClient] restricted to TLS 1.3: same cache, pool and interceptors. */
    private fun knownHostsClient(): OkHttpClient = httpClient.newBuilder()
        .connectionSpecs(listOf(SharedHttpClient.TLS_1_3_ONLY))
        .build()

    inline fun <reified T: Any> buildRetrofitInstance(
        apiUrl: String,
        client: OkHttpClient = httpClient,
    ): T = Retrofit.Builder()
        .baseUrl(apiUrl)
        // a self-hosted instance running on the phone itself is reached in plain http
        .callFactory(LocalInstanceRouter(client))
        .addConverterFactory(kotlinxConverterFactory)
        .build()
        .create<T>()
    // endregion

    // region Piped Instances
    const val PIPED_API_URL = "https://pipedapi.kavin.rocks"
    // endregion
}
