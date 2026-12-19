package com.naivety.zhicolor.xposed

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-JVM motion-driven light physics ported from iOS 26.6 LightSourceSupport and
 * QuartzCore global-light projection (strictly < iOS 27.0).
 */
internal object ContourHighlightMath {
    const val DEFAULT_AZIMUTH_DEG = -108.0f
    const val DEFAULT_ALTITUDE_DEG = 18.0f
    const val RESET_TIMEOUT_SMALL_SEC = 10.0f
    const val RESET_TIMEOUT_LARGE_SEC = 5.0f
    const val RESET_THRESHOLD_SMALL_DEG = 12.5f
    const val RESET_THRESHOLD_LARGE_DEG = 25.0f
    const val FADE_DURATION_SEC = 1.5f
    const val UPDATE_INTERVAL_MS = 33L
    const val UPDATE_INTERVAL_SEC = 1.0f / 30.0f
    const val MAX_DELTA_SEC = 0.2f
    const val NOISE_FLOOR = 0.001f
    const val SENSOR_ACTIVE_SAMPLING_PERIOD_US = 20_000
    const val SENSOR_STANDBY_SAMPLING_PERIOD_US = 66_667
    const val STATIONARY_SLEEP_AFTER_MS = 1_200L
    const val SENSOR_WAKE_DOT_EPSILON = 4.0e-5f
    const val MOTION_TILT_GAIN = 1.85f
    const val STYLE_MODE_COLOROS_DYNAMIC = 1.0f
    const val STYLE_MODE_IOS_LIQUID_GLASS = 2.0f
    const val IOS_KEY_BASE_SPREAD_RAD = 1.2217305f // 70.0 deg (DesignLibrary 0x18b7c4e40)
    const val IOS_FILL_BASE_SPREAD_RAD = 1.6580628f // 95.0 deg (DesignLibrary 0x18b7c4e48)
    const val IOS_CURVATURE = 0.90f // DesignLibrary 0x18b7b86a0
    const val IOS_KEY_AMOUNT = 0.56f
    const val IOS_FILL_AMOUNT = 0.42f
    const val IOS_KEY_PEAK_ALPHA = 0.92f
    const val IOS_FILL_PEAK_ALPHA = 0.38f

    val DEFAULT_AZIMUTH_RAD: Float = Math.toRadians(DEFAULT_AZIMUTH_DEG.toDouble()).toFloat()
    val DEFAULT_ALTITUDE_RAD: Float = Math.toRadians(DEFAULT_ALTITUDE_DEG.toDouble()).toFloat()
    val CRITICAL_TILT_SIN: Float = sin(Math.toRadians(18.0)).toFloat()

    data class Quat(val x: Float, val y: Float, val z: Float, val w: Float) {
        fun normalized(): Quat {
            val len = sqrt(x * x + y * y + z * z + w * w)
            if (len < 1e-6f) return IDENTITY
            val inv = 1.0f / len
            return Quat(x * inv, y * inv, z * inv, w * inv)
        }

        fun conjugate(): Quat = Quat(-x, -y, -z, w)

        operator fun times(o: Quat): Quat = Quat(
            w * o.x + x * o.w + y * o.z - z * o.y,
            w * o.y - x * o.z + y * o.w + z * o.x,
            w * o.z + x * o.y - y * o.x + z * o.w,
            w * o.w - x * o.x - y * o.y - z * o.z,
        )

        fun rotateVector(vx: Float, vy: Float, vz: Float): FloatArray {
            val uvX = y * vz - z * vy
            val uvY = z * vx - x * vz
            val uvZ = x * vy - y * vx
            val uuvX = y * uvZ - z * uvY
            val uuvY = z * uvX - x * uvZ
            val uuvZ = x * uvY - y * uvX
            return floatArrayOf(
                vx + 2.0f * (w * uvX + uuvX),
                vy + 2.0f * (w * uvY + uuvY),
                vz + 2.0f * (w * uvZ + uuvZ),
            )
        }

        fun angularDistanceRad(other: Quat): Float {
            val dot = abs(x * other.x + y * other.y + z * other.z + w * other.w).coerceIn(0.0f, 1.0f)
            return 2.0f * acos(dot)
        }

        companion object {
            val IDENTITY = Quat(0.0f, 0.0f, 0.0f, 1.0f)

            fun fromAxisAngleX(rad: Float): Quat {
                val half = rad * 0.5f
                return Quat(sin(half), 0.0f, 0.0f, cos(half))
            }

            fun fromAxisAngleY(rad: Float): Quat {
                val half = rad * 0.5f
                return Quat(0.0f, sin(half), 0.0f, cos(half))
            }

            fun fromAxisAngleZ(rad: Float): Quat {
                val half = rad * 0.5f
                return Quat(0.0f, 0.0f, sin(half), cos(half))
            }

            fun slerp(a: Quat, b: Quat, t: Float): Quat {
                val tc = t.coerceIn(0.0f, 1.0f)
                var dot = a.x * b.x + a.y * b.y + a.z * b.z + a.w * b.w
                var bx = b.x
                var by = b.y
                var bz = b.z
                var bw = b.w
                if (dot < 0.0f) {
                    dot = -dot
                    bx = -bx
                    by = -by
                    bz = -bz
                    bw = -bw
                }
                if (dot > 0.9995f) {
                    return Quat(
                        a.x + tc * (bx - a.x),
                        a.y + tc * (by - a.y),
                        a.z + tc * (bz - a.z),
                        a.w + tc * (bw - a.w),
                    ).normalized()
                }
                val theta0 = acos(dot.coerceIn(-1.0f, 1.0f))
                val sinTheta0 = sin(theta0)
                if (sinTheta0 < 1e-6f) return a.normalized()
                val theta = theta0 * tc
                val sinTheta = sin(theta)
                val s0 = cos(theta) - dot * sinTheta / sinTheta0
                val s1 = sinTheta / sinTheta0
                return Quat(
                    s0 * a.x + s1 * bx,
                    s0 * a.y + s1 * by,
                    s0 * a.z + s1 * bz,
                    s0 * a.w + s1 * bw,
                ).normalized()
            }
        }
    }

    data class GlobalLightParams(
        val angleRad: Float,
        val keyDirX: Float,
        val keyDirY: Float,
        val fillDirX: Float,
        val fillDirY: Float,
        val cosSpreadKey: Float,
        val cosSpreadFill: Float,
        val opacity: Float,
        val spreadRad: Float,
        val iosKeyHalfSpreadRad: Float = IOS_KEY_BASE_SPREAD_RAD,
        val iosFillHalfSpreadRad: Float = IOS_FILL_BASE_SPREAD_RAD,
        val dynamicPerimeterDelta01: Float = 0.0f,
        val nativeAlphaGain: Float = 1.0f,
        val localLightX: Float = DEFAULT_LIGHT_VEC[0],
        val localLightY: Float = DEFAULT_LIGHT_VEC[1],
        val localLightZ: Float = DEFAULT_LIGHT_VEC[2],
        val rawIntensity: Float = 1.0f,
    )

    private fun overheadExpandFactor(spreadRad: Float): Float {
        val quarterPi = PI.toFloat() / 4.0f
        val threeQuarterPi = 3.0f * PI.toFloat() / 4.0f
        return ((spreadRad - quarterPi) / threeQuarterPi).coerceIn(0.0f, 1.0f)
    }

    fun computeIosKeySpread(spreadRad: Float): Float {
        val expand = overheadExpandFactor(spreadRad)
        return IOS_KEY_BASE_SPREAD_RAD + expand * (PI.toFloat() - IOS_KEY_BASE_SPREAD_RAD)
    }

    fun computeIosFillSpread(spreadRad: Float): Float {
        val expand = overheadExpandFactor(spreadRad)
        return IOS_FILL_BASE_SPREAD_RAD + expand * (PI.toFloat() - IOS_FILL_BASE_SPREAD_RAD)
    }

    fun isEffectiveContourEnabled(
        settingEnabled: Boolean,
        disableInPowerSave: Boolean,
        powerSaveMode: Boolean,
    ): Boolean = settingEnabled && !(disableInPowerSave && powerSaveMode)

    fun computeDynamicPerimeterDelta01(
        angleRad: Float,
        restAngleRad: Float = DEFAULT_AZIMUTH_RAD,
    ): Float {
        val twoPi = (2.0 * PI).toFloat()
        val raw = (angleRad - restAngleRad) / twoPi
        val wrapped = raw - kotlin.math.floor(raw)
        return if (wrapped < 0.0f || wrapped >= 1.0f) 0.0f else wrapped
    }

    fun computeNativeAlphaGain(opacity: Float): Float =
        (0.66f + 0.40f * opacity.coerceIn(0.0f, 1.0f)).coerceIn(0.66f, 1.06f)

    /**
     * Pure-JVM mirror of AGSL `zhiFlowingInnerGlowAlpha` used to replace ColorOS's static
     * shifted-box bottom inner highlight with a perimeter-flowing liquid-glass glow for both
     * `动态流光` (`styleMode < 1.5`) and `iOS 流光` (`styleMode >= 1.5`).
     */
    fun computeFlowingInnerGlowAlpha(
        posX: Float,
        posY: Float,
        halfWidth: Float,
        halfHeight: Float,
        sdf: Float,
        fadeIn: Float,
        fadeInAlpha: Float,
        fadeFloorAlpha: Float,
        fadeInPara1: Float,
        fadeInPara2: Float,
        usePowPara: Boolean,
        baseAngle: Float,
        ySign: Float,
        keyDirX: Float,
        keyDirY: Float,
        keySpreadRad: Float,
        globalOpacity: Float,
        fillDirX: Float,
        fillDirY: Float,
        fillSpreadRad: Float,
        styleMode: Float,
        density: Float,
        dynDelta01: Float,
        nativeAlphaGain: Float,
    ): Float {
        val floor = fadeFloorAlpha.coerceIn(0.0f, 1.0f)
        if (fadeInAlpha <= 0.001f || sdf > 1.0f) {
            return floor
        }
        val hx = halfWidth.coerceAtLeast(1.0f)
        val hy = halfHeight.coerceAtLeast(1.0f)
        val minHalf = minOf(hx, hy)
        val dens = density.coerceIn(1.0f, 4.5f)
        val minDepth = minOf(minHalf * 0.24f, dens * 6.0f)
        val maxDepth = maxOf(minOf(minHalf * 0.36f, dens * 16.0f), minDepth)
        val depthPx = (if (fadeIn > 1.0f) fadeIn * 0.38f else minHalf * 0.26f).coerceIn(minDepth, maxDepth)
        if (sdf < -depthPx - 0.5f) {
            return floor
        }

        val angular = if (styleMode < 1.5f) {
            val distanceAll = (hx + hy) * 2.0f
            val angleRaw = baseAngle - dynDelta01 * ySign
            val angle = angleRaw - kotlin.math.floor(angleRaw)
            val ratioRaw = angle + (hx / distanceAll) * 0.5f + 0.5f
            val ratio = ratioRaw - kotlin.math.floor(ratioRaw)
            val posLen = hypot(posX, posY)
            val dx = if (posLen > 1e-4f) posX / posLen else 1.0f
            val dy = if (posLen > 1e-4f) posY / posLen else 0.0f
            val ax = abs(dx)
            val ay = abs(dy)
            val sx = if (dx >= 0.0f) 1.0f else -1.0f
            val sy = if (dy >= 0.0f) 1.0f else -1.0f
            val pnx = minOf((ax * hy) / maxOf(0.001f, ay), hx) * sx
            val pny = minOf((ay * hx) / maxOf(0.001f, ax), hy) * sy
            val flag = (if (ratio < 0.5f) -1.0f else 1.0f) * (-hy * pnx + hx * pny)
            val disPoint = distanceAll * minOf(ratio, 1.0f - ratio) * 2.0f
            val disPos = abs(pnx - hx) + abs(pny - hy)
            val distRaw = if (flag < 0.0f) disPoint + disPos else abs(disPoint - disPos)
            val distNear = minOf(2.0f * distanceAll - distRaw, distRaw)
            val tNear = ((0.40f * distanceAll - distNear) / maxOf(0.40f * distanceAll, 1.0f)).coerceIn(0.0f, 1.0f)
            val nearA = tNear * tNear * (3.0f - 2.0f * tNear)
            val tFar = ((0.34f * distanceAll - (distanceAll - distNear)) / maxOf(0.34f * distanceAll, 1.0f))
                .coerceIn(0.0f, 1.0f)
            val farA = 0.44f * tFar * tFar * (3.0f - 2.0f * tFar)
            ((nearA * 0.92f + farA) * nativeAlphaGain).coerceIn(0.0f, 1.0f)
        } else {
            val snx = posX / hx
            val sny = (posY * ySign) / hy
            val nl = hypot(snx, sny)
            val ux = if (nl > 1e-4f) snx / nl else 0.0f
            val uy = if (nl > 1e-4f) sny / nl else 1.0f
            val thK = acos((ux * keyDirX + uy * keyDirY).coerceIn(-0.99999f, 0.99999f))
            val spK = (keySpreadRad * 0.92f).coerceIn(0.72f, 2.25f)
            val tK = (1.0f - thK / spK).coerceIn(0.0f, 1.0f)
            val angK = tK * tK * (3.0f - 2.0f * tK)
            val thF = acos((ux * fillDirX + uy * fillDirY).coerceIn(-0.99999f, 0.99999f))
            val spF = (fillSpreadRad * 0.85f).coerceIn(0.90f, 2.55f)
            val tF = (1.0f - thF / spF).coerceIn(0.0f, 1.0f)
            val angF = tF * tF * (3.0f - 2.0f * tF)
            (angK * 0.92f + angF * 0.44f).coerceIn(0.0f, 1.0f) * globalOpacity.coerceIn(0.0f, 1.0f)
        }
        if (angular <= 0.001f) {
            return floor
        }

        val effDepth = maxOf(depthPx * (0.45f + 0.55f * angular), 2.0f)
        val rT = ((sdf + effDepth) / effDepth).coerceIn(0.0f, 1.0f)
        var radial = rT * rT * (3.0f - 2.0f * rT)
        if (radial <= 0.001f) {
            return floor
        }
        radial = if (usePowPara) {
            if (fadeInPara2 > 0.001f) {
                val pe = (fadeInPara1 * 0.72f).coerceIn(2.2f, 3.6f)
                radial.coerceAtLeast(1e-4f).pow(pe)
            } else {
                radial * radial * (0.25f + 0.75f * radial)
            }
        } else {
            val r2 = radial * radial
            val r4 = r2 * r2
            val pm = fadeInPara1.coerceIn(0.0f, 1.0f)
            r2 * radial * (1.0f - pm) + r4 * pm
        }
        val alpha = radial * angular * 0.56f
        return (alpha * (fadeInAlpha - fadeFloorAlpha) + fadeFloorAlpha).coerceIn(0.0f, 1.0f)
    }

    /**
     * Exact iOS 26.6 LSSMotionBasedLightSource double-dip envelope:
     * `f(t) = 1 - (1 - (2t - 1)^2)^2` for `t in [0, 1]`.
     */
    fun resetDipEnvelope(t: Float): Float {
        val tc = t.coerceIn(0.0f, 1.0f)
        val s = 2.0f * tc - 1.0f
        val inner = 1.0f - s * s
        return (1.0f - inner * inner).coerceIn(0.0f, 1.0f)
    }

    /**
     * Converts a sensor-frame light direction `(lx, ly, * )` (X right, Y up) into
     * QuartzCore global light parameters (`angle = atan2(-ly, lx)` in screen Y-down coords).
     */
    fun makeCaLightParams(
        lx: Float,
        ly: Float,
        intensity: Float,
        fallbackAngleRad: Float = DEFAULT_AZIMUTH_RAD,
        lz: Float = DEFAULT_LIGHT_VEC[2],
    ): GlobalLightParams {
        val xy = hypot(lx, ly)
        val angle = if (xy < 1e-6f) fallbackAngleRad else atan2(-ly, lx)
        val u = (xy / CRITICAL_TILT_SIN).coerceIn(0.0f, 1.0f)
        val w = (1.0f - u) * (1.0f - u)
        val clampedIntensity = intensity.coerceIn(0.0f, 1.0f)
        val opacity = (clampedIntensity * (1.0f - w)).coerceIn(0.0f, 1.0f)
        val spread = (PI.toFloat() / 4.0f) + w * w * w * (3.0f * PI.toFloat() / 4.0f)
        val keyDirX = cos(angle)
        val keyDirY = sin(angle)
        val fillDirX = -keyDirX
        val fillDirY = -keyDirY
        val rawCosKey = cos(spread.coerceIn(0.55f, PI.toFloat()))
        val cosSpreadKey = if (rawCosKey <= -0.9999f) -1.01f else rawCosKey
        val rawCosFill = cos((spread * 1.35f).coerceIn(0.85f, PI.toFloat()))
        val cosSpreadFill = if (rawCosFill <= -0.9999f) -1.01f else rawCosFill
        val vecLen = sqrt(lx * lx + ly * ly + lz * lz).coerceAtLeast(1e-6f)
        return GlobalLightParams(
            angleRad = angle,
            keyDirX = keyDirX,
            keyDirY = keyDirY,
            fillDirX = fillDirX,
            fillDirY = fillDirY,
            cosSpreadKey = cosSpreadKey,
            cosSpreadFill = cosSpreadFill,
            opacity = opacity,
            spreadRad = spread,
            iosKeyHalfSpreadRad = computeIosKeySpread(spread),
            iosFillHalfSpreadRad = computeIosFillSpread(spread),
            dynamicPerimeterDelta01 = computeDynamicPerimeterDelta01(angle),
            nativeAlphaGain = computeNativeAlphaGain(opacity),
            localLightX = lx / vecLen,
            localLightY = ly / vecLen,
            localLightZ = lz / vecLen,
            rawIntensity = clampedIntensity,
        )
    }

    /**
     * Couples Compose 3D card tilt (`rotationX`, `rotationY` in degrees) into the live light vector
     * using rigid-body coordinate transform: pressing an edge tilts it into -Z and shifts the
     * highlight peak toward the physically raised opposite edge.
     */
    fun applyCardTiltToLight(
        base: GlobalLightParams,
        rotationXDeg: Float,
        rotationYDeg: Float,
        cardTiltGain: Float = MOTION_TILT_GAIN,
    ): GlobalLightParams {
        if (abs(rotationXDeg) < 0.01f && abs(rotationYDeg) < 0.01f) {
            return base
        }
        val rxRad = Math.toRadians((rotationXDeg * cardTiltGain).toDouble()).toFloat()
        val ryRad = Math.toRadians((rotationYDeg * cardTiltGain).toDouble()).toFloat()
        val qCard = (Quat.fromAxisAngleY(ryRad) * Quat.fromAxisAngleX(-rxRad)).normalized()
        val coupledLight = qCard.conjugate().rotateVector(
            base.localLightX,
            base.localLightY,
            base.localLightZ,
        )
        return makeCaLightParams(
            lx = coupledLight[0],
            ly = coupledLight[1],
            intensity = base.rawIntensity,
            fallbackAngleRad = base.angleRad,
            lz = coupledLight[2],
        )
    }

    /**
     * Smoothstep-interpolates between two [GlobalLightParams] over normalized light vectors so
     * transitioning from a static/frozen pause back to live gyro motion avoids wraparound jumps.
     */
    fun blendLightParams(
        from: GlobalLightParams,
        to: GlobalLightParams,
        t: Float,
    ): GlobalLightParams {
        val u = t.coerceIn(0.0f, 1.0f)
        if (u <= 0.0f) return from
        if (u >= 1.0f) return to
        val s = u * u * (3.0f - 2.0f * u)
        val lx = from.localLightX + (to.localLightX - from.localLightX) * s
        val ly = from.localLightY + (to.localLightY - from.localLightY) * s
        val lz = from.localLightZ + (to.localLightZ - from.localLightZ) * s
        val len = sqrt(lx * lx + ly * ly + lz * lz)
        val nx: Float
        val ny: Float
        val nz: Float
        if (len < 1e-5f) {
            nx = to.localLightX
            ny = to.localLightY
            nz = to.localLightZ
        } else {
            val inv = 1.0f / len
            nx = lx * inv
            ny = ly * inv
            nz = lz * inv
        }
        val intensity = from.rawIntensity + (to.rawIntensity - from.rawIntensity) * s
        return makeCaLightParams(
            lx = nx,
            ly = ny,
            intensity = intensity,
            fallbackAngleRad = to.angleRad,
            lz = nz,
        )
    }

    fun almostEqual(a: GlobalLightParams, b: GlobalLightParams, epsilon: Float = NOISE_FLOOR): Boolean {
        val deltaRaw = abs(a.dynamicPerimeterDelta01 - b.dynamicPerimeterDelta01)
        val deltaWrapped = minOf(deltaRaw, 1.0f - deltaRaw)
        return abs(a.keyDirX - b.keyDirX) < epsilon &&
            abs(a.keyDirY - b.keyDirY) < epsilon &&
            abs(a.cosSpreadKey - b.cosSpreadKey) < epsilon &&
            abs(a.iosKeyHalfSpreadRad - b.iosKeyHalfSpreadRad) < epsilon &&
            abs(a.opacity - b.opacity) < epsilon &&
            deltaWrapped < epsilon
    }

    /**
     * Allocation-free quaternion wake check used on the background sensor thread while the frame
     * loop is parked in stationary standby.
     */
    fun shouldWakeFromParkedQuat(
        parkedX: Float,
        parkedY: Float,
        parkedZ: Float,
        parkedW: Float,
        sampleX: Float,
        sampleY: Float,
        sampleZ: Float,
        sampleW: Float,
        dotEpsilon: Float = SENSOR_WAKE_DOT_EPSILON,
    ): Boolean {
        val pNorm = sqrt(parkedX * parkedX + parkedY * parkedY + parkedZ * parkedZ + parkedW * parkedW)
        val sNorm = sqrt(sampleX * sampleX + sampleY * sampleY + sampleZ * sampleZ + sampleW * sampleW)
        if (pNorm < 1e-6f || sNorm < 1e-6f) return false
        val dot = abs(parkedX * sampleX + parkedY * sampleY + parkedZ * sampleZ + parkedW * sampleW) / (pNorm * sNorm)
        return (1.0f - dot.coerceIn(0.0f, 1.0f)) > dotEpsilon
    }

    /**
     * Exact `CA::Render::Updater::prepare_layer` 2x2 upper inverse transform:
     * multiplies `(dirX, dirY)` by `M^{-1}_{2x2}` where `M = [a b; c d]` and renormalizes.
     */
    fun transformLightDirectionToLocal(
        dirX: Float,
        dirY: Float,
        a: Float,
        b: Float,
        c: Float,
        d: Float,
    ): FloatArray {
        val det = a * d - b * c
        if (abs(det) < 1e-6f) return floatArrayOf(dirX, dirY)
        val invDet = 1.0f / det
        val lx = (d * dirX - b * dirY) * invDet
        val ly = (-c * dirX + a * dirY) * invDet
        val len = hypot(lx, ly)
        if (len < 1e-6f) return floatArrayOf(dirX, dirY)
        return floatArrayOf(lx / len, ly / len)
    }

    fun transformLightDirectionForRotation(
        dirX: Float,
        dirY: Float,
        rotationDeg: Float,
    ): FloatArray {
        if (abs(rotationDeg) < 0.01f) return floatArrayOf(dirX, dirY)
        val rad = Math.toRadians(rotationDeg.toDouble()).toFloat()
        val c = cos(rad)
        val s = sin(rad)
        return transformLightDirectionToLocal(dirX, dirY, c, -s, s, c)
    }

    fun remapQuaternionForDisplayRotation(q: Quat, surfaceRotation: Int): Quat {
        val zAngleDeg = when (surfaceRotation) {
            1 -> -90.0f
            2 -> 180.0f
            3 -> 90.0f
            else -> 0.0f
        }
        if (zAngleDeg == 0.0f) return q.normalized()
        val zRad = Math.toRadians(zAngleDeg.toDouble()).toFloat()
        return (q.normalized() * Quat.fromAxisAngleZ(zRad)).normalized()
    }

    fun scaleQuaternionAngle(q: Quat, factor: Float): Quat {
        val nq = q.normalized()
        var qw = nq.w
        var qx = nq.x
        var qy = nq.y
        var qz = nq.z
        if (qw < 0.0f) {
            qw = -qw
            qx = -qx
            qy = -qy
            qz = -qz
        }
        val halfAngle = acos(qw.coerceIn(-1.0f, 1.0f))
        val sinHalf = sqrt((1.0f - qw * qw).coerceAtLeast(0.0f))
        if (sinHalf < 1e-6f || halfAngle < 1e-6f) return Quat.IDENTITY
        val scaledHalf = (halfAngle * factor).coerceIn(0.0f, (PI.toFloat() * 0.49f))
        val scale = sin(scaledHalf) / sinHalf
        return Quat(qx * scale, qy * scale, qz * scale, cos(scaledHalf)).normalized()
    }

    private val DEFAULT_LIGHT_VEC: FloatArray = run {
        val az = DEFAULT_AZIMUTH_RAD
        val alt = DEFAULT_ALTITUDE_RAD
        val sinAlt = sin(alt)
        // Sensor frame has +Y pointing up while screen space has +Y pointing down.
        floatArrayOf(sinAlt * cos(az), -sinAlt * sin(az), cos(alt))
    }

    fun defaultGlobalLightParams(): GlobalLightParams =
        makeCaLightParams(DEFAULT_LIGHT_VEC[0], DEFAULT_LIGHT_VEC[1], 1.0f)

    /**
     * Stateful 30Hz SLERP + reference-realignment light tracker mirroring `LSSMotionBasedLightSource`.
     */
    class LssMotionLightModel(
        private val tiltGain: Float = MOTION_TILT_GAIN,
    ) {
        private enum class ResetState { IDLE, FADING_OUT, FADING_IN }

        private var hasReference = false
        private var smoothedQuat = Quat.IDENTITY
        private var referenceQuat = Quat.IDENTITY
        private var holdTimerSmallSec = 0.0f
        private var holdTimerLargeSec = 0.0f
        private var holdSmallStartMs = -1L
        private var holdLargeStartMs = -1L
        private var resetState = ResetState.IDLE
        private var fadeElapsedSec = 0.0f
        private var lastAngleRad = DEFAULT_AZIMUTH_RAD

        fun isResetFading(): Boolean = resetState != ResetState.IDLE

        fun reset() {
            hasReference = false
            smoothedQuat = Quat.IDENTITY
            referenceQuat = Quat.IDENTITY
            holdTimerSmallSec = 0.0f
            holdTimerLargeSec = 0.0f
            holdSmallStartMs = -1L
            holdLargeStartMs = -1L
            resetState = ResetState.IDLE
            fadeElapsedSec = 0.0f
            lastAngleRad = DEFAULT_AZIMUTH_RAD
        }

        fun remainingResetDelayMs(nowMs: Long): Long {
            if (!hasReference || resetState != ResetState.IDLE || nowMs < 0L) return -1L
            var bestRemainingMs = -1L
            if (holdLargeStartMs >= 0L) {
                val timeoutMs = (RESET_TIMEOUT_LARGE_SEC * 1000.0f).toLong()
                val rem = (timeoutMs - (nowMs - holdLargeStartMs).coerceAtLeast(0L)).coerceAtLeast(0L)
                bestRemainingMs = if (bestRemainingMs < 0L || rem < bestRemainingMs) rem else bestRemainingMs
            }
            if (holdSmallStartMs >= 0L) {
                val timeoutMs = (RESET_TIMEOUT_SMALL_SEC * 1000.0f).toLong()
                val rem = (timeoutMs - (nowMs - holdSmallStartMs).coerceAtLeast(0L)).coerceAtLeast(0L)
                bestRemainingMs = if (bestRemainingMs < 0L || rem < bestRemainingMs) rem else bestRemainingMs
            }
            return bestRemainingMs
        }

        fun step(
            rawQuat: Quat,
            surfaceRotation: Int,
            dtSec: Float,
            nowMs: Long = -1L,
        ): GlobalLightParams {
            val dt = dtSec.coerceIn(0.001f, MAX_DELTA_SEC)
            val remapped = remapQuaternionForDisplayRotation(rawQuat, surfaceRotation)
            if (!hasReference) {
                smoothedQuat = remapped
                referenceQuat = remapped
                hasReference = true
                holdTimerSmallSec = 0.0f
                holdTimerLargeSec = 0.0f
                holdSmallStartMs = -1L
                holdLargeStartMs = -1L
                resetState = ResetState.IDLE
                fadeElapsedSec = 0.0f
            } else {
                val smoothAlpha = 1.0f - exp(-dt / 0.085f)
                smoothedQuat = Quat.slerp(smoothedQuat, remapped, smoothAlpha)
            }

            val devDeg = Math.toDegrees(smoothedQuat.angularDistanceRad(referenceQuat).toDouble()).toFloat()
            val intensity = when (resetState) {
                ResetState.IDLE -> {
                    if (nowMs >= 0L) {
                        if (devDeg > RESET_THRESHOLD_SMALL_DEG) {
                            if (holdSmallStartMs < 0L || nowMs < holdSmallStartMs) {
                                holdSmallStartMs = nowMs
                            }
                            holdTimerSmallSec = (nowMs - holdSmallStartMs) / 1000.0f
                        } else {
                            holdSmallStartMs = -1L
                            holdTimerSmallSec = 0.0f
                        }
                        if (devDeg > RESET_THRESHOLD_LARGE_DEG) {
                            if (holdLargeStartMs < 0L || nowMs < holdLargeStartMs) {
                                holdLargeStartMs = nowMs
                            }
                            holdTimerLargeSec = (nowMs - holdLargeStartMs) / 1000.0f
                        } else {
                            holdLargeStartMs = -1L
                            holdTimerLargeSec = 0.0f
                        }
                    } else {
                        holdTimerSmallSec = if (devDeg > RESET_THRESHOLD_SMALL_DEG) {
                            holdTimerSmallSec + dt
                        } else {
                            0.0f
                        }
                        holdTimerLargeSec = if (devDeg > RESET_THRESHOLD_LARGE_DEG) {
                            holdTimerLargeSec + dt
                        } else {
                            0.0f
                        }
                        holdSmallStartMs = -1L
                        holdLargeStartMs = -1L
                    }
                    if (holdTimerLargeSec >= RESET_TIMEOUT_LARGE_SEC ||
                        holdTimerSmallSec >= RESET_TIMEOUT_SMALL_SEC
                    ) {
                        resetState = ResetState.FADING_OUT
                        fadeElapsedSec = 0.0f
                        holdTimerSmallSec = 0.0f
                        holdTimerLargeSec = 0.0f
                        holdSmallStartMs = -1L
                        holdLargeStartMs = -1L
                    }
                    1.0f
                }

                ResetState.FADING_OUT -> {
                    fadeElapsedSec += dt
                    val t = (fadeElapsedSec / FADE_DURATION_SEC).coerceIn(0.0f, 1.0f)
                    if (t >= 0.5f) {
                        referenceQuat = smoothedQuat
                        resetState = if (t >= 1.0f) ResetState.IDLE else ResetState.FADING_IN
                    }
                    resetDipEnvelope(t)
                }

                ResetState.FADING_IN -> {
                    fadeElapsedSec += dt
                    val t = (fadeElapsedSec / FADE_DURATION_SEC).coerceIn(0.0f, 1.0f)
                    if (t >= 1.0f) {
                        resetState = ResetState.IDLE
                    }
                    resetDipEnvelope(t)
                }
            }

            val worldToLocalDelta = smoothedQuat.conjugate() * referenceQuat
            val gainedDelta = scaleQuaternionAngle(worldToLocalDelta, tiltGain)
            val localLight = gainedDelta.rotateVector(
                DEFAULT_LIGHT_VEC[0],
                DEFAULT_LIGHT_VEC[1],
                DEFAULT_LIGHT_VEC[2],
            )
            val params = makeCaLightParams(
                lx = localLight[0],
                ly = localLight[1],
                intensity = intensity,
                fallbackAngleRad = lastAngleRad,
                lz = localLight[2],
            )
            lastAngleRad = params.angleRad
            return params
        }
    }

    fun shouldInterceptContourRuntime(enabled: Boolean, hasTrackedTargets: Boolean): Boolean =
        enabled || hasTrackedTargets

    fun shouldRewriteRuntimeShader(enabled: Boolean, internalConstruct: Boolean): Boolean =
        enabled && !internalConstruct
}
