package com.example.data.api

import com.example.BuildConfig
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.io.IOException
import java.lang.reflect.Type
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import retrofit2.Converter
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.GET
import retrofit2.http.Headers

interface VpnFeedApiService {

    @Headers("Cache-Control: no-cache")
    @GET("https://raw.githubusercontent.com/khalil4ever/VeyraVPN/main/feed/vpn_feed.json")
    suspend fun getVpnFeed(): VpnFeedResponse

    @Headers("Cache-Control: no-cache")
    @GET("aeDtNMIX")
    suspend fun getAppUpdate(): AppUpdateResponse

    @Headers("Cache-Control: no-cache")
    @GET("vZyEYr7U")
    suspend fun getSubscriptions(): SubscriptionFeedResponse

    companion object {
        private const val BASE_URL = "https://post-get.zedstreamxky.workers.dev/"

        fun createMoshi(): Moshi = Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()

        fun create(
            moshi: Moshi = createMoshi(),
            baseUrl: String = BASE_URL,
            decryptionKeyBase64: String = BuildConfig.PASTE_DECRYPTION_KEY,
            socketFactory: SocketFactory? = null,
            dns: Dns? = null
        ): VpnFeedApiService {
            val clientBuilder = OkHttpClient.Builder()
                .cache(null)
                .addInterceptor { chain ->
                    val request = chain.request()
                    val bustedUrl = request.url.newBuilder()
                        .setQueryParameter("_t", System.currentTimeMillis().toString())
                        .build()
                    val bustedRequest = request.newBuilder()
                        .url(bustedUrl)
                        .header("Cache-Control", "no-cache, no-store, max-age=0")
                        .header("Pragma", "no-cache")
                        .build()
                    chain.proceed(bustedRequest)
                }
                .connectTimeout(8L, TimeUnit.SECONDS)
                .readTimeout(10L, TimeUnit.SECONDS)
                .writeTimeout(10L, TimeUnit.SECONDS)

            if (socketFactory != null) {
                clientBuilder.socketFactory(socketFactory)
            }
            if (dns != null) {
                clientBuilder.dns(dns)
            }

            return Retrofit.Builder()
                .baseUrl(baseUrl)
                .client(clientBuilder.build())
                .addConverterFactory(EncryptedPasteConverterFactory(moshi, decryptionKeyBase64))
                .addConverterFactory(MoshiConverterFactory.create(moshi))
                .build()
                .create(VpnFeedApiService::class.java)
        }
    }
}

private class EncryptedPasteConverterFactory(
    private val moshi: Moshi,
    private val decryptionKeyBase64: String
) : Converter.Factory() {

    override fun responseBodyConverter(
        type: Type,
        annotations: Array<out Annotation>,
        retrofit: Retrofit
    ): Converter<ResponseBody, *>? {
        val adapter = when (type) {
            VpnFeedResponse::class.java -> moshi.adapter(VpnFeedResponse::class.java)
            AppUpdateResponse::class.java -> moshi.adapter(AppUpdateResponse::class.java)
            SubscriptionFeedResponse::class.java -> moshi.adapter(SubscriptionFeedResponse::class.java)
            else -> return null
        }

        return Converter<ResponseBody, Any> { body ->
            val rawPayload = body.use { it.string() }.trim()
            if (rawPayload.isEmpty()) {
                throw IOException("Empty encrypted response.")
            }
            // VPN feed is plain JSON from Khalil's GitHub repo; app-update and
            // subscription endpoints remain encrypted paste payloads.
            val json = if (rawPayload.startsWith("{")) {
                rawPayload
            } else {
                PasteDecryptor.decryptAes256GcmToUtf8(rawPayload, decryptionKeyBase64)
            }
            adapter.fromJson(json)
                ?: throw IOException("Decrypted JSON payload is empty.")
        }
    }
}
