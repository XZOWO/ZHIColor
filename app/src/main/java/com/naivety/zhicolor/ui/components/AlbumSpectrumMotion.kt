package com.naivety.zhicolor.ui.components

import kotlin.math.exp

/** Shared spectrum amplitude sanitization and attack/release bar smoothing. */
internal object AlbumSpectrumMotion {
    const val BAND_COUNT = 48

    /** Preserve the upstream amplitude exactly; this only rejects invalid or out-of-range input. */
    fun spectrumStrength(energy: Float): Float =
        if (energy.isFinite()) energy.coerceIn(0f, 1f) else 0f

    fun stepBand(current: Float, target: Float, seconds: Float): Float =
        step(current, target, seconds, 0.012f, 0.105f)

    private fun step(current: Float, target: Float, seconds: Float, attack: Float, release: Float): Float {
        val from = spectrumStrength(current)
        val to = spectrumStrength(target)
        if (!seconds.isFinite() || seconds <= 0f) return from
        val timeConstant = if (to > from) attack else release
        return from + (to - from) * (1f - exp(-seconds / timeConstant))
    }
}
