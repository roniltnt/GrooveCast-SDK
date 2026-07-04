package com.groovecast.sdk.playback

/**
 * All callbacks are delivered on the thread that the AudioManager uses
 * (typically the main thread). Implementations must be non-blocking.
 */
internal interface AudioFocusListener {

    /**
     * Audio focus has been (re-)acquired.
     *
     * @param resumePlayback True when the gain follows an [AudioManager.AUDIOFOCUS_LOSS_TRANSIENT]
     *   event — the player should automatically resume. False after a duck event,
     *   where the player was never paused (only volume was lowered).
     */
    fun onFocusGained(resumePlayback: Boolean)

    /** Permanent focus loss — stop playback; do not auto-resume. */
    fun onFocusLostPermanent()

    /** Transient focus loss — pause silently; auto-resume when focus returns. */
    fun onFocusLostTransient()

    /** Brief interruption — lower volume instead of pausing. */
    fun onVolumeDuck()

    fun onVolumeRestore()
}
