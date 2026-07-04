package com.groovecast.demo.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.groovecast.demo.ui.screens.PlayerScreen
import com.groovecast.demo.viewmodel.PlayerViewModel
import com.groovecast.sdk.api.AudioMetrics
import com.groovecast.sdk.api.GrooveCastConfig

class MainActivity : ComponentActivity() {

    private val viewModel: PlayerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        configureSDK()

        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color    = MaterialTheme.colorScheme.background
                ) {
                    PlayerScreen(viewModel = viewModel)
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        // Guard with isFinishing so we don't destroy the SDK on a config change
        // (screen rotation), which would require a full app restart to reinitialise.
        if (isFinishing) {
            AudioMetrics.shutdown()
        }
    }

    private fun configureSDK() {
        AudioMetrics.configure(
            GrooveCastConfig.Builder(
                apiKey = DEMO_API_KEY,
                userId = DEMO_USER_ID
            )
                .baseUrl(DEMO_BACKEND_URL)
                .enableLogging(true)
                .batchSize(6)
                .offlineSyncIntervalMinutes(15L)
                // Crash telemetry off for local development simplicity
                .enableCrashReporting(false)
                .build()
        )
    }

    private companion object {
        // http://10.0.2.2:8080 is the standard Android emulator alias for the
        // host machine's localhost — points to the Spring Boot backend on port 8080.
        const val DEMO_API_KEY    = "test-api-key-123"
        const val DEMO_USER_ID    = "user_roni_001"
        const val DEMO_BACKEND_URL = "http://10.100.102.6:8080"
    }
}
