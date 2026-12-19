package com.naivety.zhicolor.home

import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundLoudnessCalibratorTest {
    private fun makePcm(bassAmp: Double, midAmp: Double, size: Int = 1024, sr: Int = 48000): FloatArray =
        FloatArray(size) { i ->
            val t = i.toDouble() / sr
            (bassAmp * sin(2.0 * PI * 90.0 * t) + midAmp * sin(2.0 * PI * 750.0 * t)).toFloat()
        }

    private fun simulatedNormalizedCapture(truePcm: FloatArray): Pair<WaveformSpectrum.Frame, Float> {
        val peak = truePcm.maxOf { kotlin.math.abs(it) }.coerceAtLeast(1e-6f)
        val normBytes = ByteArray(truePcm.size) { i ->
            (128 + ((truePcm[i] / peak) * 127f).toInt()).coerceIn(0, 255).toByte()
        }
        val frame = WaveformSpectrum().analyze(normBytes, 48_000_000)
        val trueRms = kotlin.math.sqrt(truePcm.map { it * it.toDouble() }.average()).toFloat()
        return frame to trueRms
    }

    private fun geometryScale(power: BackgroundAudioPower): Float {
        val weighted = 0.9f * power.low + 0.1f * power.mid
        return 1f + 0.33f * weighted * weighted
    }

    @Test
    fun softIntroVocalVerseAndKickChorusMaintainAppleMonotonicScaling() {
        val streamDb = -35f
        val atten = 10.0.pow(streamDb / 20.0).toFloat()
        val introPcm = makePcm(bassAmp = 0.04, midAmp = 0.04) // ~ -28 dBFS soft intro (piano/pad)
        val versePcm = makePcm(bassAmp = 0.14, midAmp = 0.16) // ~ -16 dBFS vocal + bass verse
        val chorusPcm = makePcm(bassAmp = 0.45, midAmp = 0.25) // ~ -8.6 dBFS kick + full band

        fun steadyScaleForSection(
            calibrator: BackgroundLoudnessCalibrator?,
            policy: BackgroundMotionPolicy,
            pcm: FloatArray,
            startTick: Int,
            ticks: Int,
        ): Float {
            val (cap, trueRms) = simulatedNormalizedCapture(pcm)
            val truePeak = pcm.maxOf { kotlin.math.abs(it) }
            var latest = BackgroundAudioFrame.SILENT
            var scale = 1f
            for (step in 0 until ticks) {
                val tick = startTick + step
                val now = (tick + 1L) * 16_666_667L
                if (step % 3 == 0) {
                    latest = calibrator?.calibrate(
                        rawFrame = cap.backgroundAudio,
                        capturedRms = cap.rms,
                        rawRms = trueRms * atten,
                        rawPeak = truePeak * atten,
                        elapsedSeconds = 0.05f,
                        outputVolume = 30,
                        streamVolumeDb = streamDb,
                        capturedAtNanos = now,
                    ) ?: cap.backgroundAudio.fromNormalizedCapture(trueRms * atten, cap.rms, now)
                }
                scale = geometryScale(policy.update(latest, 1f / 60f, now))
            }
            return scale
        }

        val normPolicy = BackgroundMotionPolicy()
        val normIntroScale = steadyScaleForSection(null, normPolicy, introPcm, startTick = 0, ticks = 180)
        val normVerseScale = steadyScaleForSection(null, normPolicy, versePcm, startTick = 180, ticks = 120)
        assertTrue("uncalibrated code 91 inverted: intro ($normIntroScale) > verse ($normVerseScale)", normIntroScale > normVerseScale)

        val calibrator = BackgroundLoudnessCalibrator()
        val policy = BackgroundMotionPolicy()
        val introScale = steadyScaleForSection(calibrator, policy, introPcm, startTick = 0, ticks = 180)
        val verseScale = steadyScaleForSection(calibrator, policy, versePcm, startTick = 180, ticks = 120)
        val chorusScale = steadyScaleForSection(calibrator, policy, chorusPcm, startTick = 300, ticks = 120)

        assertTrue("soft intro should remain calm, got $introScale", introScale < 1.03f)
        assertTrue("vocal verse ($verseScale) must exceed soft intro ($introScale)", verseScale > introScale + 0.005f)
        assertTrue("kick chorus ($chorusScale) must expand strongly above verse ($verseScale)", chorusScale > verseScale + 0.10f)
        assertTrue("kick chorus should reach strong expansion, got $chorusScale", chorusScale > 1.15f)
    }

    @Test
    fun streamVolumeChangesAndRebaseDoNotCreateFakeBeatsOrCollapse() {
        val pcm = makePcm(bassAmp = 0.28, midAmp = 0.12)
        val (cap, trueRms) = simulatedNormalizedCapture(pcm)
        val truePeak = pcm.maxOf { kotlin.math.abs(it) }

        fun levelAt(streamDb: Float, volumeIndex: Int, calibrator: BackgroundLoudnessCalibrator): Float {
            val atten = 10.0.pow(streamDb / 20.0).toFloat()
            return calibrator.calibrate(
                rawFrame = cap.backgroundAudio,
                capturedRms = cap.rms,
                rawRms = trueRms * atten,
                rawPeak = truePeak * atten,
                elapsedSeconds = 0.05f,
                outputVolume = volumeIndex,
                streamVolumeDb = streamDb,
                capturedAtNanos = 100_000_000L,
            ).level
        }

        val lowLevel = levelAt(-42f, 20, BackgroundLoudnessCalibrator())
        val midLevel = levelAt(-24f, 80, BackgroundLoudnessCalibrator())
        val highLevel = levelAt(-6f, 140, BackgroundLoudnessCalibrator())
        assertEquals(lowLevel, midLevel, lowLevel * 0.05f)
        assertEquals(midLevel, highLevel, midLevel * 0.05f)

        val shared = BackgroundLoudnessCalibrator()
        val beforeStep = shared.calibrate(
            cap.backgroundAudio, cap.rms, trueRms * 10.0.pow(-30.0 / 20.0).toFloat(),
            truePeak * 10.0.pow(-30.0 / 20.0).toFloat(), 0.05f, 40, -30f, 100_000_000L,
        ).level
        val afterStep = shared.calibrate(
            cap.backgroundAudio, cap.rms, trueRms * 10.0.pow(-12.0 / 20.0).toFloat(),
            truePeak * 10.0.pow(-12.0 / 20.0).toFloat(), 0.05f, 110, -12f, 150_000_000L,
        ).level
        assertEquals(beforeStep, afterStep, beforeStep * 0.05f)
    }

    @Test
    fun avrcpFullScalePeakClampsOverCompensationCleanly() {
        val pcm = makePcm(bassAmp = 0.45, midAmp = 0.15)
        val (cap, _) = simulatedNormalizedCapture(pcm)
        val calibrator = BackgroundLoudnessCalibrator()
        // Hardware BT volume: streamVolumeDb says -36dB, yet AudioFlinger meter sees unattenuated 0.65 peak.
        val out = calibrator.calibrate(
            rawFrame = cap.backgroundAudio,
            capturedRms = cap.rms,
            rawRms = 0.35f,
            rawPeak = 0.65f,
            elapsedSeconds = 0.05f,
            outputVolume = 30,
            streamVolumeDb = -36f,
            capturedAtNanos = 50_000_000L,
        )
        assertTrue(out.calibrated)
        assertTrue(out.level.isFinite())
        val scale = BackgroundMotionPolicy.normalize(out).low
        assertTrue("clamped gain should remain well-behaved in (0..1], was $scale", scale in 0.5f..1.0f)
    }

    @Test
    fun missingStreamDbAndMissingRawMeterFallBackCleanlyAndZeroMutesSilence() {
        val pcm = makePcm(bassAmp = 0.25, midAmp = 0.10)
        val (cap, _) = simulatedNormalizedCapture(pcm)

        // 1. Missing streamVolumeDb (null) still rescues heavily attenuated -50dB meter.
        val noDbCalibrator = BackgroundLoudnessCalibrator()
        val rescued = noDbCalibrator.calibrate(
            cap.backgroundAudio, cap.rms, 0.002f, 0.004f,
            0.05f, 40, null, 50_000_000L,
        )
        assertTrue(rescued.calibrated)
        assertTrue("missing streamDb should rescue attenuated stream level > 1000, was ${rescued.level}", rescued.level > 1_000f)

        // 2. Missing MeasurementPeakRms (rawRms == null) keeps uncalibrated fallback cleanly.
        val fallback = BackgroundLoudnessCalibrator().calibrate(
            cap.backgroundAudio, cap.rms, null, null,
            0.05f, 40, -24f, 60_000_000L,
        )
        assertFalse(fallback.calibrated)
        assertEquals(cap.backgroundAudio.level, fallback.level, 0f)

        // 3. Mute / zero / non-finite yields SILENT with fresh capture timestamp.
        val silentVol = BackgroundLoudnessCalibrator().calibrate(
            cap.backgroundAudio, cap.rms, 0.01f, 0.02f,
            0.05f, 0, -24f, 70_000_000L,
        )
        assertEquals(0f, silentVol.level, 0f)
        assertEquals(70_000_000L, silentVol.timestampNanos)

        val zeroRms = BackgroundLoudnessCalibrator().calibrate(
            cap.backgroundAudio, cap.rms, 0f, 0f,
            0.05f, 40, -24f, 80_000_000L,
        )
        assertEquals(0f, zeroRms.level, 0f)
        assertEquals(80_000_000L, zeroRms.timestampNanos)
    }

    @Test
    fun partialHalOverCompensationTrimsBackToNaturalDynamicContrastAcrossTracks() {
        // Simulates OEM partial-HAL / Bluetooth A2DP where streamVolumeDb reports -34 dB
        // (50x nominal gain) while AudioFlinger applies only -16 dB (0.158x), yielding
        // rawRms ~ 0.035 on a mastered chorus and ~ 0.006 on a soft bridge / next-track intro.
        val actualAtten = 10.0.pow(-16.0 / 20.0).toFloat()
        val reportedStreamDb = -34f
        val chorusPcm = makePcm(bassAmp = 0.28, midAmp = 0.14) // trueRms ~ 0.22
        val vocalMidPcm = makePcm(bassAmp = 0.12, midAmp = 0.22) // vocal-heavy mid section (trueRms ~ 0.18)
        val bridgePcm = makePcm(bassAmp = 0.04, midAmp = 0.04) // trueRms ~ 0.04 soft bridge / intro

        val (chorusCap, chorusRms) = simulatedNormalizedCapture(chorusPcm)
        val chorusPeak = chorusPcm.maxOf { kotlin.math.abs(it) }
        val (vocalCap, vocalRms) = simulatedNormalizedCapture(vocalMidPcm)
        val vocalPeak = vocalMidPcm.maxOf { kotlin.math.abs(it) }
        val (bridgeCap, bridgeRms) = simulatedNormalizedCapture(bridgePcm)
        val bridgePeak = bridgePcm.maxOf { kotlin.math.abs(it) }

        val calibrator = BackgroundLoudnessCalibrator()
        val policy = BackgroundMotionPolicy()
        var now = 0L
        var chorusScale = 1f
        var vocalMidPower = 0f

        // 1. Run chorus for 3 seconds so calibrator locks onto the partial-HAL offset.
        repeat(60) {
            now += 50_000_000L
            val frame = calibrator.calibrate(
                chorusCap.backgroundAudio, chorusCap.rms,
                chorusRms * actualAtten, chorusPeak * actualAtten,
                0.05f, 60, reportedStreamDb, now,
            )
            // Must NOT pin estimatedRms at 0.85 (~6.0e6 power at N=2048); should settle near ~6.6e5.
            assertTrue("partial-HAL chorus level should stay well below clipping ceiling, was ${frame.level}", frame.level < 1_500_000f)
            chorusScale = geometryScale(policy.update(frame, 0.05f, now))
        }

        // 2. Vocal-heavy section should not peg mid at 0.99+.
        repeat(40) {
            now += 50_000_000L
            val frame = calibrator.calibrate(
                vocalCap.backgroundAudio, vocalCap.rms,
                vocalRms * actualAtten, vocalPeak * actualAtten,
                0.05f, 60, reportedStreamDb, now,
            )
            vocalMidPower = policy.update(frame, 0.05f, now).mid
        }

        // 3. Drop into quiet bridge: must calm down sharply.
        var bridgeScale = 1f
        repeat(60) {
            now += 50_000_000L
            val frame = calibrator.calibrate(
                bridgeCap.backgroundAudio, bridgeCap.rms,
                bridgeRms * actualAtten, bridgePeak * actualAtten,
                0.05f, 60, reportedStreamDb, now,
            )
            bridgeScale = geometryScale(policy.update(frame, 0.05f, now))
        }

        // 4. 2-second inter-track silence followed by next song's quiet intro on same volume/route.
        repeat(40) {
            now += 50_000_000L
            val silent = calibrator.calibrate(
                bridgeCap.backgroundAudio, bridgeCap.rms,
                0f, 0f, 0.05f, 60, reportedStreamDb, now,
            )
            policy.update(silent, 0.05f, now)
        }
        var nextIntroScale = 1f
        repeat(40) {
            now += 50_000_000L
            val frame = calibrator.calibrate(
                bridgeCap.backgroundAudio, bridgeCap.rms,
                bridgeRms * actualAtten, bridgePeak * actualAtten,
                0.05f, 60, reportedStreamDb, now,
            )
            nextIntroScale = geometryScale(policy.update(frame, 0.05f, now))
        }

        assertTrue("chorus should expand strongly, got $chorusScale", chorusScale > 1.15f)
        assertTrue("vocal mid should stay responsive without ceiling peg, got $vocalMidPower", vocalMidPower in 0.50f..0.96f)
        assertTrue("quiet bridge ($bridgeScale) must stay much calmer than chorus ($chorusScale)", bridgeScale < 1.035f)
        assertTrue("next track soft intro ($nextIntroScale) should preserve learned HAL trim", nextIntroScale < 1.045f)
    }

    @Test
    fun visualizerCaptureSizeScalesIntoIos27TwoThousandFortyEightFftDomain() {
        val pcm1024 = makePcm(bassAmp = 0.22, midAmp = 0.0, size = 1024)
        val pcm2048 = makePcm(bassAmp = 0.22, midAmp = 0.0, size = 2048)
        val (cap, trueRms) = simulatedNormalizedCapture(pcm1024)
        val truePeak = pcm1024.maxOf { kotlin.math.abs(it) }
        val iosReference = RawBackgroundSpectrum().analyze(pcm2048, 48_000_000)

        val calibrated = BackgroundLoudnessCalibrator().calibrate(
            rawFrame = cap.backgroundAudio,
            capturedRms = cap.rms,
            rawRms = trueRms,
            rawPeak = truePeak,
            elapsedSeconds = 0.05f,
            outputVolume = 160,
            streamVolumeDb = 0f,
            capturedAtNanos = 50_000_000L,
            captureSize = 1024,
        )
        assertEquals(iosReference.level, calibrated.level, iosReference.level * 0.05f)
    }

    @Test
    fun highCrestFactorQuietPassageDoesNotCancelGainCeilingIntoConstantSpike() {
        val pcm = makePcm(bassAmp = 0.28, midAmp = 0.14)
        val (cap, _) = simulatedNormalizedCapture(pcm)
        val calibrator = BackgroundLoudnessCalibrator()
        var now = 0L

        // Warm up on a loud chorus with partial-HAL over-reporting (-34 dB nominal, ~ -16 dB actual).
        var chorusLevel = 0f
        repeat(40) {
            now += 50_000_000L
            chorusLevel = calibrator.calibrate(
                rawFrame = cap.backgroundAudio,
                capturedRms = cap.rms,
                rawRms = 0.033f,
                rawPeak = 0.065f,
                elapsedSeconds = 0.05f,
                outputVolume = 60,
                streamVolumeDb = -34f,
                capturedAtNanos = now,
            ).level
        }

        // Sharp-crest quiet passage (rawRms=0.0093, rawPeak=0.035) must stay well below chorus
        // rather than canceling peak * 0.42 * (0.92 / peak) into a constant ~1.25M spike.
        now += 50_000_000L
        val quietSpikeCheck = calibrator.calibrate(
            rawFrame = cap.backgroundAudio,
            capturedRms = cap.rms,
            rawRms = 0.00933f,
            rawPeak = 0.035f,
            elapsedSeconds = 0.05f,
            outputVolume = 60,
            streamVolumeDb = -34f,
            capturedAtNanos = now,
        ).level

        assertTrue("loud chorus should stay near iOS 27 N=2048 nominal power, was $chorusLevel", chorusLevel in 250_000f..750_000f)
        assertTrue(
            "quiet sharp-crest passage ($quietSpikeCheck) must stay far below chorus ($chorusLevel)",
            quietSpikeCheck < chorusLevel * 0.25f,
        )
    }

    @Test
    fun visualizerKickTransientDuringFiveHundredMsAveragedMeterProducesCrispBeatAccent() {
        val versePcm = makePcm(bassAmp = 0.14, midAmp = 0.30)
        val kickPcm = makePcm(bassAmp = 0.50, midAmp = 0.15)
        val (verseCap, _) = simulatedNormalizedCapture(versePcm)
        val (kickCap, _) = simulatedNormalizedCapture(kickPcm)
        val calibrator = BackgroundLoudnessCalibrator()
        val policy = BackgroundMotionPolicy()
        var now = 0L

        var verseLevel = 0f
        var verseScale = 1f
        repeat(30) {
            now += 50_000_000L
            val frame = calibrator.calibrate(
                rawFrame = verseCap.backgroundAudio,
                capturedRms = verseCap.rms,
                rawRms = 0.045f,
                rawPeak = 0.08f,
                elapsedSeconds = 0.05f,
                outputVolume = 60,
                streamVolumeDb = -20f,
                capturedAtNanos = now,
            )
            verseLevel = frame.level
            verseScale = geometryScale(policy.update(frame, 0.05f, now))
        }

        var kickLevel = 0f
        var kickScale = 1f
        repeat(2) {
            now += 50_000_000L
            val frame = calibrator.calibrate(
                rawFrame = kickCap.backgroundAudio,
                capturedRms = kickCap.rms,
                rawRms = 0.048f,
                rawPeak = 0.17f,
                elapsedSeconds = 0.05f,
                outputVolume = 60,
                streamVolumeDb = -20f,
                capturedAtNanos = now,
            )
            kickLevel = maxOf(kickLevel, frame.level)
            kickScale = maxOf(kickScale, geometryScale(policy.update(frame, 0.05f, now)))
        }

        var postKickScale = 1f
        repeat(20) {
            now += 50_000_000L
            val frame = calibrator.calibrate(
                rawFrame = verseCap.backgroundAudio,
                capturedRms = verseCap.rms,
                rawRms = 0.045f,
                rawPeak = 0.08f,
                elapsedSeconds = 0.05f,
                outputVolume = 60,
                streamVolumeDb = -20f,
                capturedAtNanos = now,
            )
            postKickScale = geometryScale(policy.update(frame, 0.05f, now))
        }

        assertTrue("kick level ($kickLevel) must recover above averaged verse level ($verseLevel)", kickLevel > verseLevel * 1.4f)
        assertTrue("kick scale ($kickScale) must pulse clearly above verse ($verseScale)", kickScale > verseScale + 0.08f)
        assertTrue("post-kick scale ($postKickScale) must recover below kick peak ($kickScale)", postKickScale < kickScale - 0.05f)
    }

    @Test
    fun volumeChangeNeverTriggersTransientBeatBoost() {
        val pcm = makePcm(bassAmp = 0.25, midAmp = 0.15)
        val (cap, _) = simulatedNormalizedCapture(pcm)
        val calibrator = BackgroundLoudnessCalibrator()
        var now = 0L

        var beforeLevel = 0f
        repeat(20) {
            now += 50_000_000L
            beforeLevel = calibrator.calibrate(
                rawFrame = cap.backgroundAudio,
                capturedRms = cap.rms,
                rawRms = 0.02f,
                rawPeak = 0.04f,
                elapsedSeconds = 0.05f,
                outputVolume = 40,
                streamVolumeDb = -30f,
                capturedAtNanos = now,
            ).level
        }

        val scaleRatio = 10.0.pow((-12.0 - (-30.0)) / 20.0).toFloat()
        now += 50_000_000L
        val afterLevel = calibrator.calibrate(
            rawFrame = cap.backgroundAudio,
            capturedRms = cap.rms,
            rawRms = 0.02f * scaleRatio,
            rawPeak = 0.04f * scaleRatio,
            elapsedSeconds = 0.05f,
            outputVolume = 110,
            streamVolumeDb = -12f,
            capturedAtNanos = now,
        ).level

        assertEquals(beforeLevel, afterLevel, beforeLevel * 0.15f)
    }
}
