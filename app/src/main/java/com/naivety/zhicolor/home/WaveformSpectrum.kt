package com.naivety.zhicolor.home

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/** Float FFT of the SAME normalized capture used for RMS.
 * Visualizer's packed FFT quantizes small high-frequency coefficients back to eight bits;
 * working from its waveform avoids that second quantization and callback skew. Hann windowing
 * suppresses frame-edge leakage. Sub-bin display positions interpolate the measured spectrum;
 * they are not independently resolved tones and never receive independent gain.
 */
internal class WaveformSpectrum {
    data class Frame(val bands: List<Float>, val rms: Float,
                     val backgroundAudio: BackgroundAudioFrame = BackgroundAudioFrame.SILENT)
    private var byteScratch = FloatArray(0)
    private var real = DoubleArray(0)
    private var imaginary = DoubleArray(0)
    private var window = DoubleArray(0)
    private var windowSum = 0.0
    private var bitReversed = IntArray(0)
    private var twiddleReal = DoubleArray(0)
    private var twiddleImaginary = DoubleArray(0)
    private val peaks = FloatArray(SpectrumBands.COUNT)
    private val populated = BooleanArray(SpectrumBands.COUNT)
    private var magnitudes = FloatArray(0)
    private val backgroundSpectrum = RawBackgroundSpectrum()

    @JvmOverloads
    fun analyze(waveform: ByteArray, samplingRateMilliHz: Int, computeBands: Boolean = true): Frame {
        if (byteScratch.size != waveform.size) byteScratch = FloatArray(waveform.size)
        for (i in waveform.indices) {
            byteScratch[i] = ((waveform[i].toInt() and 0xff) - 128) / 128f
        }
        return analyze(byteScratch, samplingRateMilliHz, computeBands)
    }

    /** PCM loopback keeps its native precision rather than requantizing to Visualizer bytes. */
    @JvmOverloads
    fun analyze(waveform: FloatArray, samplingRateMilliHz: Int, computeBands: Boolean = true): Frame {
        val count = waveform.size
        if (count < 8 || (count and (count - 1)) != 0 || samplingRateMilliHz <= 80_000)
            return Frame(ZERO_BANDS, 0f)
        var mean = 0.0
        for (sample in waveform) mean += if (sample.isFinite()) sample else 0f
        mean /= count
        if (!computeBands) {
            var squareSum = 0.0
            for (i in waveform.indices) {
                val sample = (if (waveform[i].isFinite()) waveform[i].toDouble() else 0.0) - mean
                squareSum += sample * sample
            }
            val rms = sqrt(squareSum / count).toFloat()
            val background = backgroundSpectrum.analyze(waveform, samplingRateMilliHz)
            return Frame(ZERO_BANDS, rms, background)
        }
        if (real.size != count) {
            real = DoubleArray(count)
            imaginary = DoubleArray(count)
            window = DoubleArray(count) { .5 - .5 * cos(2.0 * PI * it / (count - 1)) }
            windowSum = window.sum()
            val halfCount = count ushr 1
            magnitudes = FloatArray(halfCount)
            bitReversed = IntArray(count)
            var rev = 0
            for (i in 1 until count) {
                var bit = count shr 1
                while ((rev and bit) != 0) { rev = rev xor bit; bit = bit shr 1 }
                rev = rev xor bit
                bitReversed[i] = rev
            }
            twiddleReal = DoubleArray(halfCount) { k -> cos(-2.0 * PI * k / count) }
            twiddleImaginary = DoubleArray(halfCount) { k -> sin(-2.0 * PI * k / count) }
        }
        var squareSum = 0.0
        for (i in waveform.indices) {
            val sample = (if (waveform[i].isFinite()) waveform[i].toDouble() else 0.0) - mean
            squareSum += sample * sample
            real[i] = sample * window[i]
            imaginary[i] = 0.0
        }
        val rms = sqrt(squareSum / count).toFloat()
        if (rms <= 0f) return Frame(ZERO_BANDS, 0f,
            backgroundSpectrum.analyze(waveform, samplingRateMilliHz))
        for (i in 1 until count) {
            val reversed = bitReversed[i]
            if (i < reversed) {
                val swap = real[i]; real[i] = real[reversed]; real[reversed] = swap
            }
        }
        var length = 2
        while (length <= count) {
            val half = length ushr 1
            val stride = count / length
            var start = 0
            while (start < count) {
                for (j in 0 until half) {
                    val twIdx = j * stride
                    val wr = twiddleReal[twIdx]
                    val wi = twiddleImaginary[twIdx]
                    val even = start + j
                    val odd = even + half
                    val oddReal = real[odd] * wr - imaginary[odd] * wi
                    val oddImaginary = real[odd] * wi + imaginary[odd] * wr
                    real[odd] = real[even] - oddReal
                    imaginary[odd] = imaginary[even] - oddImaginary
                    real[even] += oddReal
                    imaginary[even] += oddImaginary
                }
                start += length
            }
            length = length shl 1
        }
        peaks.fill(0f)
        populated.fill(false)
        val binHz = samplingRateMilliHz / 1000.0 / count
        for (bin in 1 until count / 2) {
            val hz = bin * binHz
            val amplitude = (2.0 * hypot(real[bin], imaginary[bin]) / windowSum).toFloat().coerceIn(0f, 1f)
            magnitudes[bin] = amplitude
            if (hz < 40.0 || hz >= 16_000.0) continue
            val band = floor(ln(hz / 40.0) / ln(400.0) * SpectrumBands.COUNT).toInt()
            populated[band] = true
            peaks[band] = maxOf(peaks[band], amplitude)
        }
        for (band in peaks.indices) {
            if (populated[band]) continue
            val center = 40.0 * exp(ln(400.0) * (band + 0.5) / SpectrumBands.COUNT) / binHz
            val lower = floor(center).toInt()
            if (lower < 1 || lower + 1 >= magnitudes.size) continue
            val fraction = (center - lower).toFloat()
            peaks[band] = magnitudes[lower] * (1f - fraction) + magnitudes[lower + 1] * fraction
        }
        val background = backgroundSpectrum.analyze(waveform, samplingRateMilliHz)
        return Frame(peaks.toList(), rms, background)
    }

    companion object {
        val ZERO_BANDS: List<Float> = List(SpectrumBands.COUNT) { 0f }
    }
}
