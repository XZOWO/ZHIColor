package com.naivety.zhicolor.xposed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class ContourHighlightMathTest {
    @Test fun restParametersMatchIos26Defaults() {
        val params = ContourHighlightMath.defaultGlobalLightParams()
        val expectedAngle = Math.toRadians(-108.0).toFloat()
        assertEquals(expectedAngle, params.angleRad, 1e-4f)
        assertEquals(1.0f, params.opacity, 1e-4f)
        assertEquals((PI / 4.0).toFloat(), params.spreadRad, 1e-4f)
        assertEquals(cos(expectedAngle), params.keyDirX, 1e-4f)
        assertEquals(sin(expectedAngle), params.keyDirY, 1e-4f)
        assertEquals(-params.keyDirX, params.fillDirX, 1e-4f)
        assertEquals(-params.keyDirY, params.fillDirY, 1e-4f)
    }

    @Test fun overheadDimOutAndMidpointTiltMatchLssCaParamsMake() {
        val overhead = ContourHighlightMath.makeCaLightParams(0.0f, 0.0f, 1.0f)
        assertEquals(0.0f, overhead.opacity, 1e-5f)
        assertEquals(PI.toFloat(), overhead.spreadRad, 1e-4f)

        val midTilt = ContourHighlightMath.CRITICAL_TILT_SIN * 0.5f
        val mid = ContourHighlightMath.makeCaLightParams(midTilt, 0.0f, 1.0f)
        assertEquals(0.0f, mid.angleRad, 1e-5f)
        assertEquals(0.75f, mid.opacity, 1e-4f)
        val expectedSpread = (PI / 4.0).toFloat() + 0.25f * 0.25f * 0.25f * (3.0 * PI / 4.0).toFloat()
        assertEquals(expectedSpread, mid.spreadRad, 1e-4f)
    }

    @Test fun resetDipEnvelopeMatchesDoubleDipFormula() {
        assertEquals(1.0f, ContourHighlightMath.resetDipEnvelope(0.0f), 1e-5f)
        assertEquals(0.0f, ContourHighlightMath.resetDipEnvelope(0.5f), 1e-5f)
        assertEquals(1.0f, ContourHighlightMath.resetDipEnvelope(1.0f), 1e-5f)
        // t = 0.25 -> s = -0.5 -> 1 - (1 - 0.25)^2 = 1 - 9/16 = 7/16 = 0.4375
        assertEquals(0.4375f, ContourHighlightMath.resetDipEnvelope(0.25f), 1e-5f)
        assertEquals(0.4375f, ContourHighlightMath.resetDipEnvelope(0.75f), 1e-5f)
    }

    @Test fun slerpTakesShortestArcEvenAcrossAntipodalSigns() {
        val a = ContourHighlightMath.Quat(0.0f, 0.0f, 0.0f, 1.0f)
        val negB = ContourHighlightMath.Quat(0.0f, 0.0f, -sin(0.2f), -cos(0.2f))
        val mid = ContourHighlightMath.Quat.slerp(a, negB, 0.5f)
        assertTrue(a.angularDistanceRad(mid) < 0.25f)
    }

    @Test fun motionModelRealignsReferenceAfterLargeHoldTimeout() {
        val model = ContourHighlightMath.LssMotionLightModel()
        val initial = model.step(ContourHighlightMath.Quat.IDENTITY, 0, 0.033f)
        assertEquals(1.0f, initial.opacity, 1e-4f)

        val halfAngleRad = Math.toRadians(35.0 / 2.0).toFloat()
        val tilted = ContourHighlightMath.Quat(sin(halfAngleRad), 0.0f, 0.0f, cos(halfAngleRad))
        var minOpacity = 1.0f
        var finalOpacity = 0.0f
        // Step 6.6s at 30Hz (triggers 5.0s large hold reset + 1.5s fade window)
        for (i in 0 until 210) {
            val out = model.step(tilted, 0, ContourHighlightMath.UPDATE_INTERVAL_SEC)
            if (out.opacity < minOpacity) minOpacity = out.opacity
            finalOpacity = out.opacity
        }
        assertTrue("Expected dip below 0.2 during reset, got $minOpacity", minOpacity < 0.2f)
        assertEquals(1.0f, finalOpacity, 0.02f)
    }

    @Test fun noiseFloorDetectsStationaryParams() {
        val a = ContourHighlightMath.defaultGlobalLightParams()
        val tinyDelta = ContourHighlightMath.makeCaLightParams(
            -0.0955f + 1e-5f,
            0.294f,
            1.0f,
        )
        val rotated = ContourHighlightMath.makeCaLightParams(0.3f, 0.0f, 1.0f)
        assertTrue(ContourHighlightMath.almostEqual(a, tinyDelta))
        assertFalse(ContourHighlightMath.almostEqual(a, rotated))
    }

    @Test fun localLayerTransformInvertsViewRotation2x2() {
        // Light pointing right (1, 0) in screen coords inside a view rotated +90 deg clockwise
        val local = ContourHighlightMath.transformLightDirectionForRotation(1.0f, 0.0f, 90.0f)
        assertEquals(0.0f, local[0], 1e-4f)
        assertEquals(-1.0f, local[1], 1e-4f)
        assertEquals(1.0f, hypot(local[0], local[1]), 1e-4f)

        // General 2x2 matrix [[2, 0], [0, 2]] preserves unit direction cleanly
        val scaled = ContourHighlightMath.transformLightDirectionToLocal(0.6f, 0.8f, 2f, 0f, 0f, 2f)
        assertEquals(0.6f, scaled[0], 1e-4f)
        assertEquals(0.8f, scaled[1], 1e-4f)
    }

    @Test fun displayRotationRemappingProducesExpectedZRotation() {
        val remapped90 = ContourHighlightMath.remapQuaternionForDisplayRotation(
            ContourHighlightMath.Quat.IDENTITY,
            1,
        )
        val rotatedX = remapped90.rotateVector(1.0f, 0.0f, 0.0f)
        assertEquals(0.0f, rotatedX[0], 1e-4f)
        assertEquals(-1.0f, rotatedX[1], 1e-4f)
    }

    @Test fun iosSpreadConstantsAndDynamicPerimeterHelpersMatchSpec() {
        val rest = ContourHighlightMath.defaultGlobalLightParams()
        assertEquals(ContourHighlightMath.IOS_KEY_BASE_SPREAD_RAD, rest.iosKeyHalfSpreadRad, 1e-4f)
        assertEquals(ContourHighlightMath.IOS_FILL_BASE_SPREAD_RAD, rest.iosFillHalfSpreadRad, 1e-4f)
        assertEquals(0.0f, rest.dynamicPerimeterDelta01, 1e-5f)
        assertEquals(1.06f, rest.nativeAlphaGain, 1e-4f)

        val flat = ContourHighlightMath.makeCaLightParams(0.0f, 0.0f, 1.0f)
        assertEquals(PI.toFloat(), flat.iosKeyHalfSpreadRad, 1e-4f)
        assertEquals(PI.toFloat(), flat.iosFillHalfSpreadRad, 1e-4f)
        assertEquals(0.66f, flat.nativeAlphaGain, 1e-4f)

        // Clockwise +90 deg from default -108 deg (-18 deg) maps to +0.25 of full perimeter
        val qTurn = ContourHighlightMath.computeDynamicPerimeterDelta01(
            Math.toRadians(-18.0).toFloat(),
        )
        assertEquals(0.25f, qTurn, 1e-4f)

        // Wraparound across -180/+180 stays continuous in [0, 1)
        val plus179 = ContourHighlightMath.computeDynamicPerimeterDelta01(Math.toRadians(179.0).toFloat())
        val minus179 = ContourHighlightMath.computeDynamicPerimeterDelta01(Math.toRadians(-179.0).toFloat())
        assertTrue(plus179 in 0.0f..1.0f && minus179 in 0.0f..1.0f)
        assertTrue(minus179 - plus179 in 0.004f..0.008f)
    }

    @Test fun flowingInnerGlowFlowsAlongPerimeterWithoutUniformSideLighting() {
        val hx = 500.0f
        val hy = 120.0f
        val bottomY = -114.0f
        val sdf = -6.0f

        fun iosAt(deg: Double, x: Float, depthSdf: Float = sdf, floor: Float = 0.0f, opacity: Float = 1.0f): Float {
            val rad = Math.toRadians(deg).toFloat()
            val kx = cos(rad)
            val ky = sin(rad)
            return ContourHighlightMath.computeFlowingInnerGlowAlpha(
                posX = x,
                posY = bottomY,
                halfWidth = hx,
                halfHeight = hy,
                sdf = depthSdf,
                fadeIn = 120.0f,
                fadeInAlpha = 0.30f,
                fadeFloorAlpha = floor,
                fadeInPara1 = 4.0f,
                fadeInPara2 = 0.9f,
                usePowPara = true,
                baseAngle = -0.125f,
                ySign = -1.0f,
                keyDirX = kx,
                keyDirY = ky,
                keySpreadRad = ContourHighlightMath.IOS_KEY_BASE_SPREAD_RAD,
                globalOpacity = opacity,
                fillDirX = -kx,
                fillDirY = -ky,
                fillSpreadRad = ContourHighlightMath.IOS_FILL_BASE_SPREAD_RAD,
                styleMode = ContourHighlightMath.STYLE_MODE_IOS_LIQUID_GLASS,
                density = 3.0f,
                dynDelta01 = 0.0f,
                nativeAlphaGain = 1.0f,
            )
        }

        // At +45 deg, right side of bottom edge glows softly while left side is nearly off
        val right45 = iosAt(45.0, 420.0f)
        val center45 = iosAt(45.0, 0.0f)
        val left45 = iosAt(45.0, -420.0f)
        assertTrue(right45 in 0.05f..0.16f)
        assertTrue(right45 > center45 * 3.0f)
        assertTrue(left45 < 0.01f)

        // At +90 deg, crest flows smoothly into center of bottom edge
        val center90 = iosAt(90.0, 0.0f)
        val side90 = iosAt(90.0, 420.0f)
        assertTrue(center90 in 0.05f..0.16f)
        assertTrue(center90 > side90 * 2.0f)

        // At +135 deg, crest flows onto left side while right side fades off
        val left135 = iosAt(135.0, -420.0f)
        val right135 = iosAt(135.0, 420.0f)
        assertTrue(left135 in 0.05f..0.16f)
        assertTrue(right135 < 0.01f)

        // Compact inward height: 15dp (45px at 3x density) inside the card drops cleanly below 0.002
        val midInterior = iosAt(90.0, 0.0f, depthSdf = -45.0f)
        assertTrue(midInterior < 0.002f)

        // ColorOS Dynamic style shifts its localized arc crest across the bottom edge as dynDelta01 advances
        fun dynamicAt(d01: Float, x: Float): Float =
            ContourHighlightMath.computeFlowingInnerGlowAlpha(
                posX = x,
                posY = bottomY,
                halfWidth = hx,
                halfHeight = hy,
                sdf = sdf,
                fadeIn = 120.0f,
                fadeInAlpha = 0.30f,
                fadeFloorAlpha = 0.0f,
                fadeInPara1 = 4.0f,
                fadeInPara2 = 0.9f,
                usePowPara = true,
                baseAngle = -0.125f,
                ySign = -1.0f,
                keyDirX = 0.0f,
                keyDirY = 1.0f,
                keySpreadRad = ContourHighlightMath.IOS_KEY_BASE_SPREAD_RAD,
                globalOpacity = 1.0f,
                fillDirX = 0.0f,
                fillDirY = -1.0f,
                fillSpreadRad = ContourHighlightMath.IOS_FILL_BASE_SPREAD_RAD,
                styleMode = ContourHighlightMath.STYLE_MODE_COLOROS_DYNAMIC,
                density = 3.0f,
                dynDelta01 = d01,
                nativeAlphaGain = 1.0f,
            )

        val dynRightPeak = dynamicAt(0.50f, 420.0f)
        val dynRightMid = dynamicAt(0.50f, 0.0f)
        assertTrue(dynRightPeak in 0.05f..0.16f && dynRightMid < 0.01f)
        val dynCenterPeak = dynamicAt(0.75f, 0.0f)
        val dynCenterRight = dynamicAt(0.75f, 420.0f)
        assertTrue(dynCenterPeak in 0.05f..0.16f && dynCenterRight < 0.01f)

        // Deep interior, zero opacity, and disabled fadeInAlpha preserve floor
        assertEquals(0.05f, iosAt(90.0, 0.0f, floor = 0.05f, opacity = 0.0f), 1e-5f)
        val deepInterior = ContourHighlightMath.computeFlowingInnerGlowAlpha(
            0.0f, 0.0f, hx, hy, -300.0f, 120.0f, 0.30f, 0.04f,
            4.0f, 0.9f, true, -0.125f, -1.0f, 0.0f, 1.0f, 1.2f, 1.0f,
            0.0f, -1.0f, 1.6f, ContourHighlightMath.STYLE_MODE_IOS_LIQUID_GLASS, 3.0f, 0.0f, 1.0f,
        )
        assertEquals(0.04f, deepInterior, 1e-5f)
    }

    @Test
    fun powerSaveGateAndCardTiltOpticalCouplingFollowPhysicalGeometry() {
        assertFalse(ContourHighlightMath.isEffectiveContourEnabled(false, disableInPowerSave = false, powerSaveMode = false))
        assertTrue(ContourHighlightMath.isEffectiveContourEnabled(true, disableInPowerSave = false, powerSaveMode = true))
        assertFalse(ContourHighlightMath.isEffectiveContourEnabled(true, disableInPowerSave = true, powerSaveMode = true))
        assertTrue(ContourHighlightMath.isEffectiveContourEnabled(true, disableInPowerSave = true, powerSaveMode = false))

        // Overhead normal light straight out along +Z
        val overhead = ContourHighlightMath.makeCaLightParams(lx = 0.0f, ly = 0.0f, intensity = 1.0f, lz = 1.0f)
        val unperturbed = ContourHighlightMath.applyCardTiltToLight(overhead, 0.0f, 0.0f)
        assertEquals(overhead, unperturbed)

        // Pressing right edge (+rotationY) raises the left edge toward light -> negative keyDirX
        val pressRight = ContourHighlightMath.applyCardTiltToLight(overhead, rotationXDeg = 0.0f, rotationYDeg = 10.0f)
        assertTrue(pressRight.keyDirX < -0.9f)
        assertTrue(pressRight.opacity > 0.5f)

        // Pressing left edge (-rotationY) raises the right edge toward light -> positive keyDirX
        val pressLeft = ContourHighlightMath.applyCardTiltToLight(overhead, rotationXDeg = 0.0f, rotationYDeg = -10.0f)
        assertTrue(pressLeft.keyDirX > 0.9f)

        // Pressing top edge (+rotationX) raises the bottom edge toward light -> positive screen-Y (+keyDirY)
        val pressTop = ContourHighlightMath.applyCardTiltToLight(overhead, rotationXDeg = 10.0f, rotationYDeg = 0.0f)
        assertTrue(pressTop.keyDirY > 0.9f)

        // Pressing bottom edge (-rotationX) raises the top edge toward light -> negative screen-Y (-keyDirY)
        val pressBottom = ContourHighlightMath.applyCardTiltToLight(overhead, rotationXDeg = -10.0f, rotationYDeg = 0.0f)
        assertTrue(pressBottom.keyDirY < -0.9f)
    }

    @Test
    fun blendLightParamsInterpolatesSmoothlyWithoutAngleWraparound() {
        val altRad = Math.toRadians(18.0).toFloat()
        val sinAlt = sin(altRad)
        val cosAlt = cos(altRad)

        fun lightAtScreenAngleDeg(deg: Double, intensity: Float = 1.0f): ContourHighlightMath.GlobalLightParams {
            val rad = Math.toRadians(deg).toFloat()
            // makeCaLightParams maps angle = atan2(-ly, lx)
            return ContourHighlightMath.makeCaLightParams(
                lx = sinAlt * cos(rad),
                ly = -sinAlt * sin(rad),
                intensity = intensity,
                lz = cosAlt,
            )
        }

        val from = lightAtScreenAngleDeg(-60.0, intensity = 0.4f)
        val to = lightAtScreenAngleDeg(60.0, intensity = 1.0f)

        assertEquals(from, ContourHighlightMath.blendLightParams(from, to, -0.5f))
        assertEquals(from, ContourHighlightMath.blendLightParams(from, to, 0.0f))
        assertEquals(to, ContourHighlightMath.blendLightParams(from, to, 1.0f))
        assertEquals(to, ContourHighlightMath.blendLightParams(from, to, 1.5f))

        val q1 = ContourHighlightMath.blendLightParams(from, to, 0.25f)
        val mid = ContourHighlightMath.blendLightParams(from, to, 0.5f)
        val q3 = ContourHighlightMath.blendLightParams(from, to, 0.75f)
        assertTrue(from.keyDirY < q1.keyDirY && q1.keyDirY < mid.keyDirY)
        assertTrue(mid.keyDirY < q3.keyDirY && q3.keyDirY < to.keyDirY)
        assertTrue(mid.rawIntensity in 0.69f..0.71f)
        assertTrue(q1.rawIntensity - from.rawIntensity < mid.rawIntensity - q1.rawIntensity)

        // Across -170 deg .. +170 deg seam, shortest-arc vector blend stays near -180 deg (-X)
        val seamA = lightAtScreenAngleDeg(-170.0)
        val seamB = lightAtScreenAngleDeg(170.0)
        val seamMid = ContourHighlightMath.blendLightParams(seamA, seamB, 0.5f)
        assertTrue(seamMid.keyDirX < -0.95f)
        assertEquals(0.0f, seamMid.keyDirY, 1e-4f)
    }

    @Test
    fun motionModelExposesResetFadingAndParkedQuatWakeThresholdWorks() {
        val model = ContourHighlightMath.LssMotionLightModel()
        model.step(ContourHighlightMath.Quat.IDENTITY, 0, 0.033f)
        assertFalse(model.isResetFading())

        val halfAngleRad = Math.toRadians(35.0 / 2.0).toFloat()
        val tilted = ContourHighlightMath.Quat(sin(halfAngleRad), 0.0f, 0.0f, cos(halfAngleRad))
        var sawFading = false
        for (i in 0 until 210) {
            model.step(tilted, 0, ContourHighlightMath.UPDATE_INTERVAL_SEC)
            if (model.isResetFading()) sawFading = true
        }
        assertTrue(sawFading)
        assertFalse(model.isResetFading())

        // Sub-threshold noise & antipodal sign flip do not wake; >= 2 deg wakes.
        assertFalse(ContourHighlightMath.shouldWakeFromParkedQuat(0f, 0f, 0f, 1f, 0f, 0f, 0f, -1f))
        val smallHalf = Math.toRadians(0.1).toFloat()
        assertFalse(
            ContourHighlightMath.shouldWakeFromParkedQuat(
                0f, 0f, 0f, 1f, sin(smallHalf), 0f, 0f, cos(smallHalf),
            ),
        )
        val wakeHalf = Math.toRadians(1.0).toFloat()
        assertTrue(
            ContourHighlightMath.shouldWakeFromParkedQuat(
                0f, 0f, 0f, 1f, sin(wakeHalf), 0f, 0f, cos(wakeHalf),
            ),
        )
    }

    @Test
    fun stationarySleepJumpAutoRecentersWithMonotonicClockAndResetsWhenReturningFlat() {
        for (caseDeg in listOf(16.0 to 10_000L, 35.0 to 5_000L)) {
            val angleDeg = caseDeg.first
            val expectedTimeoutMs = caseDeg.second
            val model = ContourHighlightMath.LssMotionLightModel()
            var nowMs = 1_000L
            model.step(ContourHighlightMath.Quat.IDENTITY, 0, ContourHighlightMath.UPDATE_INTERVAL_SEC, nowMs)

            val halfRad = Math.toRadians(angleDeg / 2.0).toFloat()
            val tilted = ContourHighlightMath.Quat(sin(halfRad), 0f, 0f, cos(halfRad))
            for (i in 0 until 45) {
                nowMs += 33L
                model.step(tilted, 0, ContourHighlightMath.UPDATE_INTERVAL_SEC, nowMs)
            }
            assertFalse(model.isResetFading())
            val remMs = model.remainingResetDelayMs(nowMs)
            val expectedRemainingWindow = (expectedTimeoutMs - 1_500L)
            assertTrue(
                "angleDeg=$angleDeg remMs=$remMs expectedNear=$expectedRemainingWindow",
                remMs in (expectedRemainingWindow - 400L)..(expectedRemainingWindow + 400L),
            )

            // Jump straight to timeout with zero intermediate frames during sleep.
            nowMs += remMs + 5L
            model.step(tilted, 0, ContourHighlightMath.UPDATE_INTERVAL_SEC, nowMs)
            assertTrue("angleDeg=$angleDeg should enter fade on wake", model.isResetFading())

            for (i in 0 until 60) {
                nowMs += 33L
                model.step(tilted, 0, ContourHighlightMath.UPDATE_INTERVAL_SEC, nowMs)
            }
            assertFalse(model.isResetFading())
            assertEquals(-1L, model.remainingResetDelayMs(nowMs))
        }

        // Returning to the flat reference clears pending auto-recenter delay.
        val flatResetModel = ContourHighlightMath.LssMotionLightModel()
        var nowMs = 5_000L
        flatResetModel.step(ContourHighlightMath.Quat.IDENTITY, 0, ContourHighlightMath.UPDATE_INTERVAL_SEC, nowMs)
        val half20 = Math.toRadians(10.0).toFloat()
        val tilted20 = ContourHighlightMath.Quat(sin(half20), 0f, 0f, cos(half20))
        for (i in 0 until 45) {
            nowMs += 33L
            flatResetModel.step(tilted20, 0, ContourHighlightMath.UPDATE_INTERVAL_SEC, nowMs)
        }
        assertTrue(flatResetModel.remainingResetDelayMs(nowMs) > 0L)
        for (i in 0 until 45) {
            nowMs += 33L
            flatResetModel.step(ContourHighlightMath.Quat.IDENTITY, 0, ContourHighlightMath.UPDATE_INTERVAL_SEC, nowMs)
        }
        assertEquals(-1L, flatResetModel.remainingResetDelayMs(nowMs))
    }

    @Test
    fun disabledContourRuntimeSkipsShaderRewriteAndAllowsCleanupOnlyForTrackedTargets() {
        assertFalse(ContourHighlightMath.shouldRewriteRuntimeShader(enabled = false, internalConstruct = false))
        assertFalse(ContourHighlightMath.shouldRewriteRuntimeShader(enabled = false, internalConstruct = true))
        assertFalse(ContourHighlightMath.shouldRewriteRuntimeShader(enabled = true, internalConstruct = true))
        assertTrue(ContourHighlightMath.shouldRewriteRuntimeShader(enabled = true, internalConstruct = false))

        assertFalse(ContourHighlightMath.shouldInterceptContourRuntime(enabled = false, hasTrackedTargets = false))
        assertTrue(ContourHighlightMath.shouldInterceptContourRuntime(enabled = false, hasTrackedTargets = true))
        assertTrue(ContourHighlightMath.shouldInterceptContourRuntime(enabled = true, hasTrackedTargets = false))
        assertTrue(ContourHighlightMath.shouldInterceptContourRuntime(enabled = true, hasTrackedTargets = true))
    }
}
