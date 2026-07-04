package com.groovecast.sdk.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import androidx.annotation.RequiresApi
import com.groovecast.sdk.internal.utils.SdkLogger

/**
 * Manages Android audio focus on behalf of the GrooveCast SDK player.
 *
 * ## Focus event → action mapping
 * ```
 * AUDIOFOCUS_GAIN
 *   ├─ after TRANSIENT loss  → restore volume + resume playback
 *   └─ after DUCK            → restore volume only (was never paused)
 *
 * AUDIOFOCUS_LOSS              → stop playback permanently (phone call answered, etc.)
 * AUDIOFOCUS_LOSS_TRANSIENT    → pause playback (incoming call ring, voice assistant)
 * AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK → lower volume to 20% (short notification sound)
 * ```
 *
 * ## API compatibility
 * - API ≥ 26 (Oreo): uses [AudioFocusRequest] with `setAcceptsDelayedFocusGain(true)`
 *   so the SDK supports delayed focus grant (focus becomes available later).
 * - API < 26: uses the deprecated `AudioManager.requestAudioFocus()` overload.
 */
internal class AudioFocusHandler(
    context: Context,
    private val listener: AudioFocusListener
) {

    private val audioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    /**
     * Tracks the reason for the current focus loss so [onFocusGained] knows
     * whether to resume playback or only restore volume.
     *
     * @Volatile because [abandonFocus] may be called from a different thread
     * (e.g. SDK shutdown on the main thread while a callback is pending on the
     * AudioManager thread).
     */
    @Volatile
    private var lossReason: FocusLossReason = FocusLossReason.NONE

    private enum class FocusLossReason {
        NONE,       // No active loss; focus is held or was never requested
        TRANSIENT,  // Short-term loss; playback should auto-resume on re-gain
        DUCK        // Volume-duck interruption; playback was never paused
    }

    // Lazy so the object is only allocated on API 26+ devices. The @RequiresApi
    // annotation satisfies the compiler; the Build.VERSION check in
    // requestFocus/abandonFocus guarantees it is never called on API < 26.
    @get:RequiresApi(Build.VERSION_CODES.O)
    private val focusRequest: AudioFocusRequest by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            // Accept delayed grant: when another app holds focus (e.g. navigation),
            // the system will call our listener with AUDIOFOCUS_GAIN once it's free.
            .setAcceptsDelayedFocusGain(true)
            // We manage ducking ourselves with a volume reduction so we receive
            // AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK instead of being paused by the system.
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener(onFocusChangeListener)
            .build()
    }

    private val onFocusChangeListener =
        AudioManager.OnAudioFocusChangeListener { focusChange ->
            SdkLogger.d(TAG, "onAudioFocusChange: code=$focusChange prior=$lossReason")
            when (focusChange) {
                AudioManager.AUDIOFOCUS_GAIN -> {
                    val shouldResume = (lossReason == FocusLossReason.TRANSIENT)
                    val wasDucking   = (lossReason == FocusLossReason.DUCK)
                    lossReason = FocusLossReason.NONE
                    if (wasDucking) listener.onVolumeRestore()
                    listener.onFocusGained(resumePlayback = shouldResume)
                }

                AudioManager.AUDIOFOCUS_LOSS -> {
                    // Another app has taken focus indefinitely (e.g. phone call connected).
                    // Do not auto-resume when focus eventually returns.
                    lossReason = FocusLossReason.NONE
                    listener.onFocusLostPermanent()
                }

                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                    // Short interruption (call ringing, voice assistant activation).
                    // We will auto-resume once AUDIOFOCUS_GAIN is received.
                    lossReason = FocusLossReason.TRANSIENT
                    listener.onFocusLostTransient()
                }

                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                    // Very brief audio from another source (notification chime, GPS prompt).
                    // Lower volume instead of pausing; user shouldn't notice the interruption.
                    lossReason = FocusLossReason.DUCK
                    listener.onVolumeDuck()
                }
            }
        }

    /**
     * Requests audio focus for music-stream playback.
     *
     * @return [AudioManager.AUDIOFOCUS_REQUEST_GRANTED]  — focus acquired immediately.
     *         [AudioManager.AUDIOFOCUS_REQUEST_DELAYED]   — focus will arrive later via callback.
     *         [AudioManager.AUDIOFOCUS_REQUEST_FAILED]    — focus unavailable; do not play.
     */
    internal fun requestFocus(): Int {
        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioManager.requestAudioFocus(focusRequest)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                onFocusChangeListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN
            )
        }
        SdkLogger.d(TAG, "requestFocus → result=$result")
        return result
    }

    /**
     * Abandons audio focus, allowing other apps to acquire it.
     *
     * Must be called when playback ends naturally, when the host app calls stop(),
     * or when the SDK shuts down. Safe to call multiple times; subsequent calls
     * are no-ops from the AudioManager's perspective.
     */
    internal fun abandonFocus() {
        lossReason = FocusLossReason.NONE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioManager.abandonAudioFocusRequest(focusRequest)
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(onFocusChangeListener)
        }
        SdkLogger.d(TAG, "abandonFocus — audio focus released")
    }

    private companion object {
        private const val TAG = "AudioFocusHandler"
    }
}
