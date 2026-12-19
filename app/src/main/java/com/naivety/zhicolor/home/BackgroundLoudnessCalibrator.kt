package com.naivety.zhicolor.home

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Reconstructs pre-volume musical energy in iOS 27's 2048-sample FFT power domain from Android
 * Visualizer's normalized waveform and post-volume peak/RMS meter.
 *
 * Uses Android's stream volume curve as an upper bound while an asymmetric 90th-percentile
 * reference tracker detects OEM HAL/hardware-amp or Bluetooth AVRCP over-compensation so
 * quiet intros, vocal verses, and loud chorus beats retain natural dynamic contrast.
 */
internal class BackgroundLoudnessCalibrator {
    private data class Observation(val time: Double, val compensatedRms: Double)

    private val history = ArrayDeque<Observation>()
    private var time = 0.0
    private var rollingRef = 0.0
    private var adaptiveBoost = 1.0
    private var gainCeiling = Double.POSITIVE_INFINITY
    private var lastVolume: Int? = null
    private var rebaseSeconds = 0.0
    private var activeSignalSeconds = 0.0
    private var quietSeconds = 0.0
    private var prevMeasuredRms = 0.0
    private var prevMeasuredPeak = 0.0
    private var lowFractionEma = 0.0
    private var initialized = false

    fun reset() {
        history.clear()
        time = 0.0
        rollingRef = 0.0
        adaptiveBoost = 1.0
        gainCeiling = Double.POSITIVE_INFINITY
        lastVolume = null
        rebaseSeconds = 0.0
        activeSignalSeconds = 0.0
        quietSeconds = 0.0
        prevMeasuredRms = 0.0
        prevMeasuredPeak = 0.0
        lowFractionEma = 0.0
        initialized = false
    }

    fun calibrate(
        rawFrame: BackgroundAudioFrame,
        capturedRms: Float,
        rawRms: Float?,
        rawPeak: Float?,
        elapsedSeconds: Float,
        outputVolume: Int?,
        streamVolumeDb: Float?,
        capturedAtNanos: Long,
        captureSize: Int = DEFAULT_CAPTURE_SIZE,
    ): BackgroundAudioFrame {
        val dt = if (elapsedSeconds.isFinite() && elapsedSeconds > 0f) {
            elapsedSeconds.toDouble().coerceAtMost(0.25)
        } else {
            0.05
        }
        val measuredRms = rawRms?.takeIf { it.isFinite() && it >= 0f }
        if (!capturedRms.isFinite() || capturedRms <= 0f ||
            !rawFrame.level.isFinite() || rawFrame.level <= 0f ||
            outputVolume == 0 || (measuredRms != null && measuredRms <= 0.000001f)
        ) {
            quietSeconds += dt
            if (quietSeconds >= 1.5) {
                history.clear()
                rollingRef = 0.0
                // Preserve any learned downward HAL trim (< 1.0) across short gaps on the same route/volume.
                adaptiveBoost = min(adaptiveBoost, 1.0)
                activeSignalSeconds = 0.0
                prevMeasuredRms = 0.0
                prevMeasuredPeak = 0.0
                lowFractionEma = 0.0
                initialized = false
            }
            return BackgroundAudioFrame.SILENT.copy(timestampNanos = capturedAtNanos)
        }
        if (measuredRms == null) {
            return rawFrame.fromNormalizedCapture(null, capturedRms, capturedAtNanos)
        }

        val volumeChanged = outputVolume != null && lastVolume != null && outputVolume != lastVolume
        if (outputVolume != null) lastVolume = outputVolume
        if (volumeChanged) {
            rebaseSeconds = 0.35
            history.clear()
            gainCeiling = Double.POSITIVE_INFINITY
            adaptiveBoost = 1.0
            prevMeasuredRms = 0.0
            prevMeasuredPeak = 0.0
            lowFractionEma = 0.0
        }

        val validStreamDb = streamVolumeDb?.takeIf { it.isFinite() && it <= 0f && it >= -96f }
        val baseVolGain = if (validStreamDb != null) {
            10.0.pow((-validStreamDb.toDouble() / 20.0).coerceIn(0.0, 54.0 / 20.0))
        } else {
            1.0
        }
        val measuredPeak = rawPeak?.takeIf { it.isFinite() && it >= measuredRms } ?: measuredRms
        val prevVolGain = min(baseVolGain, gainCeiling)
        // Physical headroom invariant for the current route/volume: truePeak <= 1.0, so any
        // observed rawPeak proves 1/G_sw <= 1/rawPeak until outputVolume changes or reset().
        if (measuredPeak * baseVolGain > 0.92) {
            gainCeiling = min(gainCeiling, 0.92 / measuredPeak.toDouble())
        }

        val volGain = min(baseVolGain, gainCeiling)
        if (prevVolGain > 0.0 && volGain < prevVolGain && initialized && !volumeChanged) {
            val gainScale = volGain / prevVolGain
            for (i in history.indices) {
                val obs = history[i]
                history[i] = Observation(obs.time, obs.compensatedRms * gainScale)
            }
            rollingRef *= gainScale
            adaptiveBoost = (adaptiveBoost / gainScale).coerceAtMost(1.0)
        }
        val compRms = measuredRms.toDouble() * volGain

        quietSeconds = 0.0
        time += dt
        activeSignalSeconds += dt
        val firstActiveFrame = activeSignalSeconds <= dt + 1e-6

        history.addLast(Observation(time, compRms))
        while (history.isNotEmpty() && history.first().time < time - HISTORY_WINDOW_SECONDS) {
            history.removeFirst()
        }
        val sorted = history.map { it.compensatedRms }.sorted()
        val targetRef = sorted[((sorted.size - 1) * 0.90).toInt()]

        if (!initialized || volumeChanged) {
            rollingRef = compRms
            initialized = true
        } else {
            val refTau = when {
                rebaseSeconds > 0.0 -> 0.08
                targetRef > rollingRef -> 0.35
                else -> 10.0
            }
            rollingRef = smoothLog(rollingRef, targetRef, dt, refTau)
        }

        val targetBoost = when {
            validStreamDb == null -> (TARGET_REF_RMS / max(rollingRef, 0.00025)).coerceIn(1.0, 400.0)
            rollingRef > TARGET_REF_RMS ->
                (TARGET_REF_RMS / rollingRef).coerceIn(1.0 / max(volGain, 1.0), 1.0)
            activeSignalSeconds >= 1.5 && rollingRef < 0.02 ->
                (0.08 / max(rollingRef, 0.00025)).coerceIn(1.0, 32.0)
            else -> 1.0
        }
        if ((firstActiveFrame || volumeChanged) && (validStreamDb == null || targetBoost < adaptiveBoost)) {
            adaptiveBoost = targetBoost
        } else {
            val boostTau = when {
                rebaseSeconds > 0.0 -> 0.08
                targetBoost < adaptiveBoost -> 0.35
                validStreamDb != null -> 8.0
                else -> 2.5
            }
            adaptiveBoost = smoothLog(adaptiveBoost, targetBoost, dt, boostTau)
        }
        rebaseSeconds = max(0.0, rebaseSeconds - dt)

        // Android's MeasurementPeakRms averages ~25 mixer buffers (~500ms), smearing kick transients.
        // Recover crisp low-band kick attacks from instantaneous peak jumps and waveform low fraction.
        val lowFrac = if (rawFrame.low.isFinite()) rawFrame.low.toDouble().coerceIn(0.0, 1.0) else 0.0
        val transientBoost = if (firstActiveFrame || volumeChanged || prevMeasuredRms <= 0.0) {
            lowFractionEma = lowFrac
            1.0
        } else {
            val allowTransient = rebaseSeconds <= 0.0 && measuredRms.toDouble() >= prevMeasuredRms * 0.5
            val boost = if (allowTransient) {
                val peakJump = if (prevMeasuredPeak > 1e-6 && measuredPeak > prevMeasuredPeak * 1.12) {
                    ((measuredPeak / prevMeasuredPeak) - 1.12).coerceIn(0.0, 1.5)
                } else {
                    0.0
                }
                val lowJump = (lowFrac - lowFractionEma - 0.08).coerceIn(0.0, 0.75)
                1.0 + (0.45 * peakJump + 0.65 * lowJump).coerceIn(0.0, 0.85)
            } else {
                1.0
            }
            lowFractionEma += (lowFrac - lowFractionEma) * (1.0 - exp(-dt / 0.45))
            boost
        }
        prevMeasuredRms = measuredRms.toDouble()
        prevMeasuredPeak = measuredPeak.toDouble()

        val peakLimitedGain = if (measuredPeak > 0f) {
            min(volGain * adaptiveBoost, 0.95 / measuredPeak.toDouble())
        } else {
            volGain * adaptiveBoost
        }
        // Match iOS 27 _MPCAudioSpectrumAnalyzerStorage pure-RMS power (T = 2*N^2*RMS^2);
        // mixing measuredPeak into RMS algebraically cancels gainCeiling = 0.92/measuredPeak
        // into a constant spike on sharp transients or post-wake frames.
        val estimatedRms = (measuredRms.toDouble() * peakLimitedGain * transientBoost).coerceIn(0.0, MAX_ESTIMATED_RMS)
        val denom = max(capturedRms.toDouble(), 0.02)
        val ratio = estimatedRms / denom
        // Scale Visualizer's captureSize FFT power into iOS 27's 2048-sample FFT reference domain.
        val sizeRatio = IOS_REFERENCE_FFT_SIZE / captureSize.coerceAtLeast(128).toDouble()
        val calibratedLevel = (rawFrame.level.toDouble() * sizeRatio * sizeRatio * ratio * ratio)
            .coerceIn(0.0, Float.MAX_VALUE.toDouble())
            .toFloat()
        return rawFrame.copy(level = calibratedLevel, timestampNanos = capturedAtNanos, calibrated = true)
    }

    private fun smoothLog(current: Double, target: Double, dt: Double, seconds: Double): Double {
        val logCur = ln(max(current, 0.000001))
        val logTarget = ln(max(target, 0.000001))
        return exp(logCur + (logTarget - logCur) * (1.0 - exp(-dt / seconds)))
    }

    private companion object {
        const val DEFAULT_CAPTURE_SIZE = 1024
        const val IOS_REFERENCE_FFT_SIZE = 2048.0
        const val HISTORY_WINDOW_SECONDS = 8.0
        const val TARGET_REF_RMS = 0.24
        const val MAX_ESTIMATED_RMS = 0.55
    }
}
