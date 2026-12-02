package com.naivety.zhicolor.home

import kotlin.math.max

/**
 * MediaCoreUI's four audio reports and render-side envelope, recovered from the iOS 27 binary.
 * Audio callbacks append one report per FFT window; render ticks never insert duplicate reports.
 * Behind lyrics on ProMotion displays, CompositeRenderer ticks once per 120 Hz draw while
 * standard 60 Hz panels tick at 60 Hz; sub-frame interpolation keeps both smooth at any render FPS.
 */
internal class AmBackgroundEnvelope(
    private val ticksPerSecond: Double = DEFAULT_TICKS_PER_SECOND,
) {
    private val recent = Array(4) { FloatArray(3) }
    private val target = FloatArray(3)
    private val power = FloatArray(3)
    private var ticks = 0.0

    fun submit(value: BackgroundAudioPower) {
        for (index in 0..2) recent[index + 1].copyInto(recent[index])
        recent[3][0] = finite(value.low)
        recent[3][1] = finite(value.mid)
        recent[3][2] = finite(value.high)
    }

    fun advance(elapsedSeconds: Float): BackgroundAudioPower {
        if (elapsedSeconds.isFinite() && elapsedSeconds > 0f) {
            ticks += elapsedSeconds.toDouble().coerceAtMost(0.25) * ticksPerSecond
            while (ticks + 0.000001 >= 1.0) {
                ticks -= 1.0
                for (band in 0..2) {
                    var weighted = 0f
                    for (index in 0..3) weighted += recent[index][band] * WEIGHTS[index]
                    target[band] = max(weighted, target[band] - target[band] / DIVISORS[band])
                    power[band] += 0.5f * (target[band] - power[band])
                }
            }
            if (ticks < 0.0) ticks = 0.0
        }
        val frac = ticks
        if (frac <= 1e-5) {
            return BackgroundAudioPower(curve(power[0]), curve(power[1]), curve(power[2]))
        }
        val out = FloatArray(3)
        for (band in 0..2) {
            var weighted = 0f
            for (index in 0..3) weighted += recent[index][band] * WEIGHTS[index]
            val nextTarget = max(weighted, target[band] - target[band] / DIVISORS[band])
            val nextPower = power[band] + 0.5f * (nextTarget - power[band])
            out[band] = curve(power[band] + frac.toFloat() * (nextPower - power[band]))
        }
        return BackgroundAudioPower(out[0], out[1], out[2])
    }

    fun reset() {
        recent.forEach { it.fill(0f) }
        target.fill(0f)
        power.fill(0f)
        ticks = 0.0
    }

    companion object {
        const val DEFAULT_TICKS_PER_SECOND = 60.0
        const val PROMOTION_TICKS_PER_SECOND = 120.0
        private val WEIGHTS = floatArrayOf(0.1f, 0.2f, 0.3f, 0.4f)
        private val DIVISORS = floatArrayOf(50f, 100f, 1000f)
        private fun finite(value: Float) = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
        internal fun curve(value: Float): Float {
            val p = finite(value).toDouble()
            return (p * p * p * (p * (6.0 * p - 15.0) + 10.0)).coerceIn(0.0, 1.0).toFloat()
        }
    }
}
