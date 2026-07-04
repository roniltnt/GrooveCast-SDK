package com.groovecast.sdk.network

import com.google.gson.GsonBuilder
import com.groovecast.sdk.api.GrooveCastConfig
import com.groovecast.sdk.internal.utils.SdkLogger
import com.groovecast.sdk.network.interceptors.ApiKeyInterceptor
import com.groovecast.sdk.network.interceptors.RetryInterceptor
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

internal class RetrofitClient private constructor(
    internal val api: GrooveCastApi
) {

    internal companion object {

        internal fun create(config: GrooveCastConfig): RetrofitClient {
            // HeartbeatPayload contains nullable fields (albumArtUrl, genre).
            // Without serializeNulls() Gson omits null values from the JSON body,
            // which the backend schema validator may reject as missing required keys.
            val gson = GsonBuilder()
                .serializeNulls()
                .create()

            val okHttpClient = OkHttpClient.Builder()
                .addInterceptor(ApiKeyInterceptor(config.apiKey))
                .addInterceptor(RetryInterceptor())
                .apply {
                    if (config.enableLogging) {
                        val logging = HttpLoggingInterceptor { msg ->
                            SdkLogger.d("OkHttp", msg)
                        }.apply { level = HttpLoggingInterceptor.Level.BODY }
                        addInterceptor(logging)
                    }
                }
                .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .writeTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .build()

            // Retrofit requires the base URL to end with '/'.
            // trimEnd('/') + '/' normalises URLs with or without a trailing slash.
            val baseUrl = "${config.baseUrl.trimEnd('/')}/"

            val retrofit = Retrofit.Builder()
                .baseUrl(baseUrl)
                .client(okHttpClient)
                .addConverterFactory(GsonConverterFactory.create(gson))
                .build()

            SdkLogger.d("RetrofitClient", "Initialized — baseUrl=$baseUrl")

            return RetrofitClient(retrofit.create(GrooveCastApi::class.java))
        }

        private const val TIMEOUT_SECONDS = 30L
    }
}
