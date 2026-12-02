package com.naivety.zhicolor.home

/** A single bounded repair attempt for a live effect that delivers only sustained digital silence. */
internal class SilentCapturePolicy {
    private var silentSeconds = 0f
    private var attempted = false
    private var hasSignal = false

    fun observe(waveRms: Float, rawRms: Float?, seconds: Float, volume: Int?): Boolean {
        if (attempted || hasSignal) return false
        val signalPresent = (waveRms.isFinite() && waveRms > SIGNAL_THRESHOLD) ||
            (rawRms != null && rawRms.isFinite() && rawRms > SIGNAL_THRESHOLD)
        if (signalPresent) {
            hasSignal = true
            attempted = true
            silentSeconds = 0f
            return false
        }
        if (!waveRms.isFinite() || (rawRms != null && !rawRms.isFinite()) || volume == 0) {
            silentSeconds = 0f
            return false
        }
        if (seconds.isFinite()) silentSeconds += seconds.coerceIn(0f, 0.25f)
        if (silentSeconds < SILENT_FALLBACK_THRESHOLD_SECONDS) return false
        attempted = true
        return true
    }

    private companion object {
        const val SIGNAL_THRESHOLD = 0.000001f
        const val SILENT_FALLBACK_THRESHOLD_SECONDS = 3.5f
    }
}
