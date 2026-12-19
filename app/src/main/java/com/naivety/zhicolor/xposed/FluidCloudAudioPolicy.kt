package com.naivety.zhicolor.xposed

import com.naivety.zhicolor.ui.components.AlbumSpectrumMotion
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sqrt

/** Pure geometry, voiceprint detection, and adaptive peak-headroom smoothing for Fluid Cloud bars. */
internal object FluidCloudAudioPolicy {
    const val BAR_COUNT = 6

    // Exact normalized X/width/min-height geometry extracted from ColorOS SystemUIPlugin voiceprint JSON;
    // max height 46/72 keeps native visual proportions while letting real peaks visibly fill the capsule.
    val BAR_CENTER_X = floatArrayOf(
        9.831f / 72f,
        20.008f / 72f,
        30.435f / 72f,
        40.737f / 72f,
        51.633f / 72f,
        62.018f / 72f,
    )
    const val BAR_CENTER_Y = 35.806f / 72f
    const val BAR_WIDTH = 6f / 72f
    const val BAR_MIN_HEIGHT = 6f / 72f
    const val BAR_MAX_HEIGHT = 46f / 72f

    private val BAND_RANGES_48 = arrayOf(
        0..5,
        6..11,
        12..18,
        19..26,
        27..35,
        36..47,
    )

    private val TILT_WEIGHTS = floatArrayOf(1.00f, 1.03f, 1.08f, 1.16f, 1.26f, 1.38f)

    private const val DEFAULT_PEAK_REF = 0.58f
    private const val MIN_PEAK_REF = 0.45f
    private const val PEAK_HEADROOM_RATIO = 1.02f
    private const val PEAK_RISE_TAU = 0.30f
    private const val PEAK_DECAY_TAU = 3.0f
    private const val DISPLAY_GAMMA = 0.78f

    fun isVoiceprintLottie(json: String?): Boolean {
        if (json == null || json.length !in 1000..65536) return false
        if (json.contains("音频动画json") ||
            json.contains("voice_print", ignoreCase = true) ||
            json.contains("voiceprint", ignoreCase = true)
        ) {
            return true
        }
        return json.contains("\"w\":72") &&
            json.contains("\"h\":72") &&
            json.contains("Shape Layer 7") &&
            json.contains("Shape Layer 12")
    }

    const val TRANSIENT_STOP_GRACE_MS = 280L
    const val PLAYBACK_LOSS_GRACE_MS = 280L

    fun shouldResetImmediatelyOnStop(interactive: Boolean, hasVisibleTargets: Boolean): Boolean =
        !interactive || !hasVisibleTargets

    fun isNativePlaying(shouldPlayCount: Int, blocked: Boolean, visible: Boolean): Boolean =
        visible && !blocked && shouldPlayCount != 0

    fun shouldCapture(enabled: Boolean, interactive: Boolean, anyViewActiveAndPlaying: Boolean): Boolean =
        enabled && interactive && anyViewActiveAndPlaying

    fun barHeightFraction(level: Float): Float {
        val clamped = if (level.isFinite()) level.coerceIn(0f, 1f) else 0f
        return BAR_MIN_HEIGHT + (BAR_MAX_HEIGHT - BAR_MIN_HEIGHT) * clamped
    }

    private fun computeTiltedSlices(bands: List<Float>, outSlices: FloatArray): Float {
        val n = bands.size
        var framePeak = 0f
        for (bar in 0 until BAR_COUNT) {
            val start = if (n == 48) BAND_RANGES_48[bar].first else (bar * n) / BAR_COUNT
            val end = if (n == 48) BAND_RANGES_48[bar].last else (((bar + 1) * n) / BAR_COUNT - 1).coerceAtLeast(start)
            var sumSq = 0f
            var peak = 0f
            var count = 0
            for (idx in start..end) {
                if (idx !in 0 until n) continue
                val value = AlbumSpectrumMotion.spectrumStrength(bands[idx])
                sumSq += value * value
                if (value > peak) peak = value
                count++
            }
            val rms = if (count > 0) sqrt(sumSq / count) else 0f
            val slice = (0.90f * peak + 0.10f * rms).coerceIn(0f, 1f)
            val tilted = (slice * TILT_WEIGHTS[bar]).coerceIn(0f, 1f)
            outSlices[bar] = tilted
            if (tilted > framePeak) framePeak = tilted
        }
        return framePeak
    }

    private fun applyAdaptiveCurve(
        tiltedSlices: FloatArray,
        safeLoudness: Float,
        peakReference: Float,
        out: FloatArray,
    ) {
        val safeRef = if (peakReference.isFinite()) peakReference else DEFAULT_PEAK_REF
        val scaleRef = maxOf(safeRef * PEAK_HEADROOM_RATIO, MIN_PEAK_REF)
        val floor = 0.03f * safeLoudness.pow(0.6f)
        for (i in 0 until BAR_COUNT) {
            val norm = (tiltedSlices[i] / scaleRef).coerceIn(0f, 1f)
            out[i] = (floor + (1f - floor) * norm.pow(DISPLAY_GAMMA)).coerceIn(0f, 1f)
        }
    }

    fun mapBandsToSixBars(
        bands: List<Float>,
        loudness: Float,
        out: FloatArray,
        peakReference: Float = DEFAULT_PEAK_REF,
    ) {
        require(out.size >= BAR_COUNT) { "Expected at least $BAR_COUNT bars" }
        val safeLoudness = AlbumSpectrumMotion.spectrumStrength(loudness)
        if (bands.isEmpty()) {
            for (i in 0 until BAR_COUNT) out[i] = 0f
            return
        }
        val tilted = FloatArray(BAR_COUNT)
        val framePeak = computeTiltedSlices(bands, tilted)
        if (framePeak <= 0f && safeLoudness <= 0f) {
            for (i in 0 until BAR_COUNT) out[i] = 0f
            return
        }
        applyAdaptiveCurve(tilted, safeLoudness, peakReference, out)
    }

    internal class FluidCloudBarAnimator {
        val levels = FloatArray(BAR_COUNT)
        private val targets = FloatArray(BAR_COUNT)
        private val scratchSlices = FloatArray(BAR_COUNT)
        private var adaptivePeakRef = DEFAULT_PEAK_REF
        private var elapsedSinceTarget = 0f
        private var lastTargetTimeMs = -1L

        var lastStepChanged: Boolean = false
            private set

        fun setTarget(bands: List<Float>, loudness: Float, nowMs: Long = -1L) {
            val safeLoudness = AlbumSpectrumMotion.spectrumStrength(loudness)
            if (bands.isEmpty()) {
                targets.fill(0f)
                if (nowMs >= 0L) lastTargetTimeMs = nowMs
                return
            }
            val framePeak = computeTiltedSlices(bands, scratchSlices)
            if (framePeak <= 0f && safeLoudness <= 0f) {
                targets.fill(0f)
                if (nowMs >= 0L) lastTargetTimeMs = nowMs
                return
            }
            val dt = if (nowMs >= 0L && lastTargetTimeMs >= 0L && nowMs >= lastTargetTimeMs) {
                ((nowMs - lastTargetTimeMs) / 1000f).coerceIn(0.02f, 0.25f)
            } else if (elapsedSinceTarget > 0f) {
                elapsedSinceTarget.coerceIn(0.02f, 0.25f)
            } else {
                0.05f
            }
            if (nowMs >= 0L) lastTargetTimeMs = nowMs
            elapsedSinceTarget = 0f
            adaptivePeakRef += if (framePeak > adaptivePeakRef) {
                (framePeak - adaptivePeakRef) * (1f - exp(-dt / PEAK_RISE_TAU))
            } else {
                (maxOf(framePeak, MIN_PEAK_REF) - adaptivePeakRef) * (1f - exp(-dt / PEAK_DECAY_TAU))
            }
            applyAdaptiveCurve(scratchSlices, safeLoudness, adaptivePeakRef, targets)
        }

        fun clearTarget() {
            targets.fill(0f)
        }

        fun resetImmediate() {
            targets.fill(0f)
            levels.fill(0f)
            adaptivePeakRef = DEFAULT_PEAK_REF
            elapsedSinceTarget = 0f
            lastTargetTimeMs = -1L
            lastStepChanged = false
        }

        fun isZero(): Boolean = levels.all { it == 0f } && targets.all { it == 0f }

        fun needsAnimation(): Boolean {
            for (i in 0 until BAR_COUNT) {
                if (levels[i] != targets[i].coerceIn(0f, 1f)) return true
            }
            return false
        }

        /** Advances one frame; returns true while still animating toward targets. */
        fun step(dtSeconds: Float): Boolean {
            val dt = if (dtSeconds.isFinite()) dtSeconds.coerceIn(0f, 0.1f) else 0f
            elapsedSinceTarget = (elapsedSinceTarget + dt).coerceAtMost(0.25f)
            var changed = false
            var moving = false
            for (i in 0 until BAR_COUNT) {
                val target = targets[i].coerceIn(0f, 1f)
                val current = levels[i]
                if (dt > 0f) {
                    var next = AlbumSpectrumMotion.stepBand(current, target, dt).coerceIn(0f, 1f)
                    if (abs(next - target) < SETTLE_EPSILON) {
                        next = target
                    }
                    if (next != current) {
                        levels[i] = next
                        changed = true
                    }
                }
                val finalLevel = levels[i]
                if (abs(finalLevel - target) >= SETTLE_EPSILON || finalLevel != target) {
                    moving = true
                }
            }
            lastStepChanged = changed
            return moving
        }

        private companion object {
            const val SETTLE_EPSILON = 0.002f
        }
    }
}
