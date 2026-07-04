package com.groovecast.sdk.network.interceptors

import okhttp3.Interceptor
import okhttp3.Response

// Placed in the application-interceptor chain (not network-interceptor) so it
// also fires for cached responses and is only added once, regardless of how many
// redirects OkHttp follows.
internal class ApiKeyInterceptor(private val apiKey: String) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request().newBuilder()
            .header(HEADER_API_KEY,    apiKey)
            .header(HEADER_ACCEPT,     "application/json")
            // x-groovecast-client: server-side fingerprinting; useful for filtering
            // SDK traffic from portal/curl traffic in backend dashboards.
            .header(HEADER_SDK_CLIENT, SDK_CLIENT_VALUE)
            .build()

        return chain.proceed(request)
    }

    private companion object {
        const val HEADER_API_KEY    = "x-api-key"
        const val HEADER_ACCEPT     = "Accept"
        const val HEADER_SDK_CLIENT = "x-groovecast-client"
        const val SDK_CLIENT_VALUE  = "android-sdk"
    }
}
