package com.naivety.zhicolor.home

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Rectangular real FFT for the original analyzer report; no display window or gain. */
internal class RawBackgroundSpectrum {
    private var real = DoubleArray(0)
    private var imaginary = DoubleArray(0)
    private var bitReversed = IntArray(0)
    private var twiddleReal = DoubleArray(0)
    private var twiddleImaginary = DoubleArray(0)
    private var mono = FloatArray(0)

    /** The original tap averages stereo PCM before the FFT, including phase cancellation. */
    fun analyzeStereo(left: FloatArray, right: FloatArray, samplingRateMilliHz: Int): BackgroundAudioFrame {
        if (left.size != right.size) return BackgroundAudioFrame.SILENT
        if (mono.size != left.size) mono = FloatArray(left.size)
        for (index in mono.indices) mono[index] = (left[index] + right[index]) * 0.5f
        return analyze(mono, samplingRateMilliHz)
    }

    fun analyze(pcm: FloatArray, samplingRateMilliHz: Int): BackgroundAudioFrame {
        val count = pcm.size
        if (count < 8 || count and (count - 1) != 0 || samplingRateMilliHz <= 0) return BackgroundAudioFrame.SILENT
        if (real.size != count) {
            real = DoubleArray(count)
            imaginary = DoubleArray(count)
            bitReversed = IntArray(count)
            var rev = 0
            for (index in 1 until count) {
                var bit = count shr 1
                while (rev and bit != 0) { rev = rev xor bit; bit = bit shr 1 }
                rev = rev xor bit
                bitReversed[index] = rev
            }
            val halfCount = count ushr 1
            twiddleReal = DoubleArray(halfCount) { k -> cos(-2.0 * PI * k / count) }
            twiddleImaginary = DoubleArray(halfCount) { k -> sin(-2.0 * PI * k / count) }
        }
        for (index in pcm.indices) {
            real[index] = if (pcm[index].isFinite()) pcm[index].toDouble() else 0.0
            imaginary[index] = 0.0
        }
        for (index in 1 until count) {
            val reversed = bitReversed[index]
            if (index < reversed) {
                val value = real[index]
                real[index] = real[reversed]
                real[reversed] = value
            }
        }
        var length = 2
        while (length <= count) {
            val half = length ushr 1
            val stride = count / length
            var start = 0
            while (start < count) {
                for (index in 0 until half) {
                    val twIdx = index * stride
                    val wr = twiddleReal[twIdx]
                    val wi = twiddleImaginary[twIdx]
                    val even = start + index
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
        var lowPower = 0.0
        var midPower = 0.0
        var highPower = 0.0
        var total = 0.0
        val binHz = samplingRateMilliHz / 1000.0 / count
        // vDSP_fft_zrip's forward real transform is twice a conventional DFT. Its packed
        // index zero contains DC in realp[0] and Nyquist in imagp[0]; both contribute to
        // total power but the packed index is labelled 0 Hz by the original band loop.
        for (bin in 0 until count / 2) {
            val power = 4.0 * if (bin == 0) real[0] * real[0] + real[count / 2] * real[count / 2]
                else real[bin] * real[bin] + imaginary[bin] * imaginary[bin]
            total += power
            val hz = bin * binHz
            when {
                hz > 20.0 && hz <= 300.0 -> lowPower += power
                hz > 300.0 && hz <= 3500.0 -> midPower += power
                hz > 3500.0 && hz <= 24000.0 -> highPower += power
            }
        }
        if (!total.isFinite() || total <= 0.0 || total > Float.MAX_VALUE) return BackgroundAudioFrame.SILENT
        return BackgroundAudioFrame((lowPower / total).toFloat(), (midPower / total).toFloat(),
            (highPower / total).toFloat(), total.toFloat(), 0L, true)
    }
}
