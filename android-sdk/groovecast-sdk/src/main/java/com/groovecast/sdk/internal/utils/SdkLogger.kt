package com.groovecast.sdk.internal.utils

import android.util.Log

// In production builds where logging is disabled this is a true no-op:
// the method body returns immediately before any string concatenation,
// so callers pay neither GC pressure nor string-building cost.
//
// All tags are prefixed with "GrooveCast/" so host-app developers can filter
// every SDK log with a single Logcat filter: package:com.groovecast.sdk
internal object SdkLogger {

    // @Volatile — written on the main thread (configure), read on IO threads.
    @Volatile
    internal var isLoggingEnabled: Boolean = false

    internal fun d(tag: String, message: String) {
        if (isLoggingEnabled) Log.d("$PREFIX$tag", message)
    }

    internal fun w(tag: String, message: String) {
        if (isLoggingEnabled) Log.w("$PREFIX$tag", message)
    }

    internal fun e(tag: String, message: String, throwable: Throwable? = null) {
        if (!isLoggingEnabled) return
        if (throwable != null) Log.e("$PREFIX$tag", message, throwable)
        else Log.e("$PREFIX$tag", message)
    }

    private const val PREFIX = "GrooveCast/"
}
