package com.naivety.zhicolor.ui.components.background

/** Paces artwork transitions and active audio motion at 60 FPS, and ambient drift or thermal fallback at 30 FPS. */
internal object ArtworkFramePacingPolicy {
    const val THERMAL_THROTTLE_MIN_STATUS = 2 // PowerManager.THERMAL_STATUS_MODERATE

    fun shouldThrottleForThermalStatus(thermalStatus: Int): Boolean =
        thermalStatus >= THERMAL_THROTTLE_MIN_STATUS

    fun frameDelayMillis(
        frameIndex: Long,
        transition: Float,
        activeAudioMotion: Boolean = false,
        thermalThrottle: Boolean = false,
    ): Long =
        if (!thermalThrottle && (transition < 1f || activeAudioMotion)) {
            if (frameIndex % 3L == 0L) 16L else 17L
        } else {
            if (frameIndex % 3L == 0L) 34L else 33L
        }

    fun shouldContinue(
        playing: Boolean,
        reducedMotion: Boolean,
        transition: Float,
        audioEnergyActive: Boolean = false,
    ): Boolean = (playing && !reducedMotion) || transition < 1f || (!reducedMotion && audioEnergyActive)
}
