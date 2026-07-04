package com.groovecast.sdk.initializer

import android.content.Context
import androidx.startup.Initializer
import com.groovecast.sdk.GrooveCastSDK

/**
 * androidx.startup [Initializer] that bridges the [androidx.startup.InitializationProvider]
 * ContentProvider — which runs before [android.app.Application.onCreate] — to [GrooveCastSDK].
 *
 * ## What this initializer does NOT do
 * It does not supply the API key, user ID, or any other host-app configuration.
 * Those are provided separately via [com.groovecast.sdk.api.AudioMetrics.configure]
 * (Phase 2), which the host app calls once in its own startup flow.
 */
public class GrooveCastInitializer : Initializer<Unit> {

    /**
     * Executes synchronously on the main thread. Must not block.
     *
     * Returns [Unit] rather than [GrooveCastSDK] to avoid leaking the internal
     * singleton type through the public [Initializer] generic parameter.
     */
    override fun create(context: Context) {
        GrooveCastSDK.initializeInternal(context)
    }

    override fun dependencies(): List<Class<out Initializer<*>>> = emptyList()
}
