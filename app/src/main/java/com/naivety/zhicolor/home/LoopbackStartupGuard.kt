package com.naivety.zhicolor.home

/**
 * Guards primary UID playback loopback startup so an uncapturable (e.g. ALLOW_CAPTURE_BY_NONE)
 * or DIRECT/OFFLOAD stream that produces sustained non-muted silence falls back promptly to Visualizer.
 */
internal class LoopbackStartupGuard {
    enum class Result {
        WAITING,
        ACTIVE,
        FALLBACK_TO_VISUALIZER,
    }

    private var active = false
    private var silentSeconds = 0f
    private var fellBack = false

    fun observe(rms: Float, seconds: Float, volume: Int?): Result {
        if (fellBack) return Result.FALLBACK_TO_VISUALIZER
        if (active) return Result.ACTIVE
        if (rms.isFinite() && rms > SIGNAL_THRESHOLD) {
            active = true
            silentSeconds = 0f
            return Result.ACTIVE
        }
        if (!rms.isFinite() || volume == 0) {
            silentSeconds = 0f
            return Result.WAITING
        }
        if (seconds.isFinite() && seconds > 0f) {
            silentSeconds += seconds.coerceIn(0f, 0.25f)
        }
        if (silentSeconds >= SILENT_FALLBACK_SECONDS) {
            fellBack = true
            return Result.FALLBACK_TO_VISUALIZER
        }
        return Result.WAITING
    }

    fun reset() {
        active = false
        silentSeconds = 0f
        fellBack = false
    }

    private companion object {
        const val SIGNAL_THRESHOLD = 0.000001f
        const val SILENT_FALLBACK_SECONDS = 2.5f
    }
}
