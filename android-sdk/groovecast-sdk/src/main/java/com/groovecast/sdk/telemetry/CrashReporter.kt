package com.groovecast.sdk.telemetry

import com.groovecast.sdk.api.GrooveCastConfig
import com.groovecast.sdk.internal.utils.SdkLogger
import com.groovecast.sdk.network.NetworkBatchSender

// The SDK must NEVER crash the host app — the original UncaughtExceptionHandler
// is always invoked after our reporting logic, so the host app's own crash
// handling (e.g. Firebase Crashlytics) is not disrupted.
internal class CrashReporter(
    private val networkBatchSender: NetworkBatchSender,
    @Suppress("UNUSED_PARAMETER") private val config: GrooveCastConfig
) {

    internal fun install() {
        SdkLogger.d(TAG, "CrashReporter installed (full telemetry implementation pending)")
    }

    private companion object {
        const val TAG = "CrashReporter"
    }
}
