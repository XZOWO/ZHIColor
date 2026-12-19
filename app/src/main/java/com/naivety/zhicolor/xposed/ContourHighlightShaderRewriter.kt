package com.naivety.zhicolor.xposed

import kotlin.math.ceil

/**
 * Pure-JVM AGSL RuntimeShader source rewriter supporting both:
 * - Scheme 1 (styleMode < 1.5): ColorOS native contour glow animated in real time at 30Hz by the gyroscope.
 * - Scheme 2 (styleMode >= 1.5): Authentic iOS 26.6 `sdf_key_fill_highlight` optical Liquid Glass rim.
 */
internal object ContourHighlightShaderRewriter {
    const val MARKER_UNIFORM = "u_zhiLight1"

    enum class BlendEdgeVariant {
        VEC4_BASIC,
        FLOAT4_GRADIENT,
        VOID_INOUT_HALF4,
        HALF4_POSTEFFECT,
        LAUNCHER_GRADIENT_STROKE,
        POSTEFFECT_BLUR_BASE_NO_STROKE,
        SHADOW_ONLY,
    }

    data class RewriteResult(
        val source: String,
        val variant: BlendEdgeVariant,
        val ySign: Float,
    )

    private val UNIFORM_DECL_REGEX = Regex("""(?m)^\s*uniform\s+""")
    private val LINE_NEAR_SDF_REGEX = Regex("""(?m)^\s*float\s+lineNearSdf\s*=\s*smoothstep\s*\(""")
    private val GRADIENT_RATIO_FN_REGEX = Regex("""(?m)\bhalf4\s+gradientStrokeColorWithRatio\s*\(""")
    private val GRADIENT_RATIO_ASSIGN_REGEX = Regex("""(?m)^(\s*float\s+ratio\s*=\s*)u_ratio(\s*;)""")
    private val U_EDGE_GATE_REGEX = Regex("""if\s*\(\s*u_edge\s*>\s*0\.5\s*\)""")
    private val U_EDGE_UNIFORM_REGEX = Regex("""\buniform\s+float\s+u_edge\b""")
    private val U_SHADOW_UNIFORM_REGEX = Regex("""\buniform\s+float\s+u_shadow\b""")
    private val HALF4_MAIN_DEF_REGEX = Regex("""(?m)^\s*half4\s+main\s*\(""")
    private val RETURN_OUTPUT_COL_SHAPE_REGEX = Regex("""(?m)^(\s*)return\s+outputCol\s*\*\s*shape\s*;""")
    private val Y_UP_COORD_REGEX = Regex(
        """u_commonArray\s*\[\s*1\s*]\s*(?:\*\s*2(?:\.0+)?\s*)?-\s*(?:fragCoord|position)\.y""",
    )
    private val BLEND_EDGE_DEF_REGEX = Regex(
        """(?m)\b(vec4|float4|half4|void)\s+blendEdge\s*\(\s*CommonDataRect\s+\w+\s*,\s*([^)]*)\)\s*\{""",
    )
    private val BLEND_SHADOW_DEF_REGEX = Regex(
        """(?m)\b(half4|float4|vec4)\s+blendShadowColor\s*\(([^)]*)\)\s*\{""",
    )

    private const val INJECTED_UNIFORMS =
        "uniform float4 u_zhiLight1;\n" +
            "uniform float4 u_zhiLight2;\n" +
            "uniform float4 u_zhiLight3;\n"

    private const val SHARED_CONTOUR_HELPERS_AGSL = """
float2 zhiOutwardNormal(float2 p, float2 b, float rIn, float weight) {
    float2 hb = max(b, float2(1.0));
    float minB = min(hb.x, hb.y);
    float rEff = (weight > 0.01 && weight < 1.99) ? minB : clamp(rIn, 0.0, minB);
    float2 q = abs(p) - (hb - float2(rEff));
    float2 sgn = float2(p.x >= 0.0 ? 1.0 : -1.0, p.y >= 0.0 ? 1.0 : -1.0);
    if (q.x > 0.0 && q.y > 0.0) {
        float2 qc = max(q, float2(1e-4));
        float power = clamp(weight, 2.0, 6.0);
        float2 g = (weight > 2.01)
            ? float2(pow(qc.x, power - 1.0), pow(qc.y, power - 1.0))
            : qc;
        float2 ns = g * sgn;
        float len = max(length(ns), 1e-4);
        return ns / len;
    }
    return (q.x > q.y) ? float2(sgn.x, 0.0) : float2(0.0, sgn.y);
}

float2 zhiIosRimHeights(float2 halfSize, float density) {
    float dens = clamp(density, 1.0, 4.5);
    float minDimDp = (min(halfSize.x, halfSize.y) * 2.0) / dens;
    float sizeT = clamp((minDimDp - 48.0) / 112.0, 0.0, 1.0);
    return float2(dens * mix(1.08, 1.66, sizeT), dens * mix(0.92, 1.36, sizeT));
}

float zhiHighlightLobe(
    float dist,
    float2 normal,
    float heightPx,
    float halfSpreadRad,
    float2 lightDir,
    float opacity,
    float kGain,
    float applyOuterAa
) {
    if (heightPx <= 0.05 || opacity <= 1e-4 || dist < -1.25 || dist > heightPx + 1.25) return 0.0;
    float outerAa = (applyOuterAa > 0.5) ? clamp(dist + 0.5, 0.0, 1.0) : 1.0;
    float u = clamp(max(dist, 0.0) / heightPx, 0.0, 1.0);
    float bevel = mix(1.0, 1.0 - u, 0.90);
    float innerAa = clamp((heightPx - dist) + 0.5, 0.0, 1.0);
    float rimEnv = outerAa * bevel * innerAa;
    if (rimEnv <= 1e-4) return 0.0;
    float cosTheta = clamp(dot(lightDir, normal), -0.99999, 0.99999);
    float theta = acos(cosTheta);
    float t = clamp(1.0 - theta / max(halfSpreadRad, 0.25), 0.0, 1.0);
    float angular = t * t * (3.0 - 2.0 * t);
    float raw = rimEnv * angular * opacity;
    if (raw <= 1e-4) return 0.0;
    return raw / max((1.0 - raw) * kGain + 1.0, 1e-4);
}

float2 zhiColorOsDynamicPoles(
    float2 pos,
    float2 halfSize,
    float d,
    float2 nearRange,
    float2 farRange,
    float2 poleAlphas,
    float4 fadeParams,
    float baseAngle,
    float dynDelta01,
    float ySign,
    float usePowPara,
    float para1,
    float para2,
    float gain
) {
    float nearEnd = max(nearRange.y, nearRange.x + 0.5);
    float farEnd = max(farRange.y, farRange.x + 0.5);
    if (d < -max(nearEnd, farEnd) - 0.5) return float2(0.0);
    float2 hs = max(halfSize, float2(1.0));
    float distanceAll = (hs.x + hs.y) * 2.0;
    float angle = fract(baseAngle - dynDelta01 * ySign);
    float ratio = fract(angle + hs.x / distanceAll * 0.5 + 0.5);
    float posLen = length(pos);
    float2 dirPos = (posLen > 1e-4) ? (pos / posLen) : float2(1.0, 0.0);
    float2 dirAbs = abs(dirPos);
    float2 sgnPos = float2(dirPos.x >= 0.0 ? 1.0 : -1.0, dirPos.y >= 0.0 ? 1.0 : -1.0);
    float2 posN = min((dirAbs.xy * hs.yx) / max(float2(0.001), dirAbs.yx), hs) * sgnPos;
    float2 hsSym = float2(-hs.y, hs.x);
    float flag = mix(-1.0, 1.0, step(ratio, 0.5)) * dot(hsSym, posN);
    float disPoint = distanceAll * min(ratio, 1.0 - ratio) * 2.0;
    float2 rectD = abs(posN - hs);
    float disPos = rectD.x + rectD.y;
    float distNear = mix(disPoint + disPos, abs(disPoint - disPos), step(0.0, flag));
    distNear = min(2.0 * distanceAll - distNear, distNear);
    float nearFadeEnd = max(fadeParams.y * distanceAll, fadeParams.x * distanceAll + 1.0);
    float farFadeEnd = max(fadeParams.w * distanceAll, fadeParams.z * distanceAll + 1.0);
    float nearA = poleAlphas.x * smoothstep(nearFadeEnd, fadeParams.x * distanceAll, distNear);
    float farA = poleAlphas.y * smoothstep(farFadeEnd, fadeParams.z * distanceAll, distanceAll - distNear);
    float nearSdf = smoothstep(-nearEnd, -nearRange.x, d);
    float farSdf = smoothstep(-farEnd, -farRange.x, d);
    if (usePowPara > 0.5) {
        if (para2 > 0.001) {
            float p1 = clamp(para1, 0.25, 8.0);
            nearSdf = pow(max(nearSdf, 1e-4), p1) * para2 + (1.0 - para2) * nearSdf;
            farSdf = pow(max(farSdf, 1e-4), p1) * para2 + (1.0 - para2) * farSdf;
        }
    } else if (para1 > 0.001) {
        float n3 = nearSdf * nearSdf * nearSdf;
        nearSdf = mix(nearSdf, n3 * n3, para1);
        float f3 = farSdf * farSdf * farSdf;
        farSdf = mix(farSdf, f3 * f3, para1);
    }
    return clamp(float2(nearA * nearSdf, farA * farSdf) * gain, float2(0.0), float2(1.0));
}

float zhiFlowingInnerGlowAlpha(
    float2 pos,
    float2 halfSize,
    float d,
    float fadeIn,
    float fadeInAlpha,
    float fadeFloorAlpha,
    float fadeInPara1,
    float fadeInPara2,
    float usePowPara,
    float baseAngle,
    float ySign,
    float4 light1,
    float4 light2,
    float4 light3
) {
    float floorA = clamp(fadeFloorAlpha, 0.0, 1.0);
    if (fadeInAlpha <= 0.001 || d > 1.0) return floorA;
    float2 hs = max(halfSize, float2(1.0));
    float minHalf = min(hs.x, hs.y);
    float dens = clamp(light3.y, 1.0, 4.5);
    float minDepth = min(minHalf * 0.24, dens * 6.0);
    float maxDepth = max(min(minHalf * 0.36, dens * 16.0), minDepth);
    float depthPx = clamp((fadeIn > 1.0) ? (fadeIn * 0.38) : (minHalf * 0.26), minDepth, maxDepth);
    if (d < -depthPx - 0.5) return floorA;

    float angular = 0.0;
    if (light3.x < 1.5) {
        float distanceAll = (hs.x + hs.y) * 2.0;
        float angle = fract(baseAngle - light3.z * ySign);
        float ratio = fract(angle + hs.x / distanceAll * 0.5 + 0.5);
        float posLen = length(pos);
        float2 dirPos = (posLen > 1e-4) ? (pos / posLen) : float2(1.0, 0.0);
        float2 dirAbs = abs(dirPos);
        float2 sgnPos = float2(dirPos.x >= 0.0 ? 1.0 : -1.0, dirPos.y >= 0.0 ? 1.0 : -1.0);
        float2 posN = min((dirAbs.xy * hs.yx) / max(float2(0.001), dirAbs.yx), hs) * sgnPos;
        float2 hsSym = float2(-hs.y, hs.x);
        float flag = mix(-1.0, 1.0, step(ratio, 0.5)) * dot(hsSym, posN);
        float disPoint = distanceAll * min(ratio, 1.0 - ratio) * 2.0;
        float2 rectD = abs(posN - hs);
        float disPos = rectD.x + rectD.y;
        float distNear = mix(disPoint + disPos, abs(disPoint - disPos), step(0.0, flag));
        distNear = min(2.0 * distanceAll - distNear, distNear);
        float nearA = smoothstep(0.40 * distanceAll, 0.0, distNear);
        float farA = 0.44 * smoothstep(0.34 * distanceAll, 0.0, distanceAll - distNear);
        angular = clamp((nearA * 0.92 + farA) * light3.w, 0.0, 1.0);
    } else {
        float2 sn = float2(pos.x / hs.x, (pos.y * ySign) / hs.y);
        float nl = length(sn);
        float2 u = (nl > 1e-4) ? (sn / nl) : float2(0.0, 1.0);
        float thK = acos(clamp(dot(u, light1.xy), -0.99999, 0.99999));
        float spK = clamp(light1.z * 0.92, 0.72, 2.25);
        float tK = clamp(1.0 - thK / spK, 0.0, 1.0);
        float angK = tK * tK * (3.0 - 2.0 * tK);
        float thF = acos(clamp(dot(u, light2.xy), -0.99999, 0.99999));
        float spF = clamp(light2.z * 0.85, 0.90, 2.55);
        float tF = clamp(1.0 - thF / spF, 0.0, 1.0);
        float angF = tF * tF * (3.0 - 2.0 * tF);
        angular = clamp(angK * 0.92 + angF * 0.44, 0.0, 1.0) * clamp(light1.w, 0.0, 1.0);
    }
    if (angular <= 0.001) return floorA;

    float effDepth = max(depthPx * (0.45 + 0.55 * angular), 2.0);
    float radial = smoothstep(-effDepth, 0.0, d);
    if (radial <= 0.001) return floorA;
    if (usePowPara > 0.5) {
        if (fadeInPara2 > 0.001) {
            float pe = clamp(fadeInPara1 * 0.72, 2.2, 3.6);
            radial = pow(max(radial, 1e-4), pe);
        } else {
            radial = radial * radial * (0.25 + 0.75 * radial);
        }
    } else {
        float r2 = radial * radial;
        float r4 = r2 * r2;
        radial = mix(r2 * radial, r4, clamp(fadeInPara1, 0.0, 1.0));
    }
    float alpha = radial * angular * 0.56;
    return clamp(alpha * (fadeInAlpha - fadeFloorAlpha) + fadeFloorAlpha, 0.0, 1.0);
}
"""

    private const val POSTEFFECT_BASE_HELPER_FN = """
half4 zhiPosteffectBaseRim(
    CommonDataRect rectData,
    half4 color,
    half4 rawColor,
    float d,
    float mix_c,
    float useCapsuleWeight
) {
    float zhiMc = clamp(mix_c, 0.0, 1.0);
    if (u_zhiLight3.x < 1.5) {
        float wPx = max(u_zhiLight3.y, 1.0) * 1.15;
        float2 poles = zhiColorOsDynamicPoles(
            rectData.pos,
            rectData.halfSize,
            d,
            float2(0.0, wPx),
            float2(0.0, wPx),
            float2(0.55, 0.34),
            float4(0.0, 0.38, 0.0, 0.32),
            -0.125,
            u_zhiLight3.z,
            -1.0,
            1.0,
            1.0,
            0.0,
            u_zhiLight3.w
        );
        float lineA = clamp(poles.x + poles.y, 0.0, 1.0);
        if (lineA <= 0.001) return color;
        float3 rawRgb = float3(rawColor.rgb);
        float gray = clamp(dot(float3(0.2126, 0.7152, 0.0722), rawRgb) * 1.2, 0.0, 1.0);
        float ei = (1.0 - gray);
        ei = ei * ei * ei * ei * 0.1;
        float3 rgba = clamp(rawRgb + float3(ei), 0.0, 1.0);
        float3 ov = clamp(rgba * 2.0, 0.0, 1.0);
        return half4(half3(mix(float3(color.rgb), ov, lineA * zhiMc)), color.a);
    }
    float dist = -d;
    float2 heights = zhiIosRimHeights(rectData.halfSize, u_zhiLight3.y);
    if (dist < -1.25 || dist > heights.x + 1.25) return color;
    float zhiNormWeight = (useCapsuleWeight > 0.5 || rectData.weight >= 1.99)
        ? rectData.weight
        : (2.0 + clamp(rectData.weight, 0.0, 1.0) * 1.5);
    float2 zhiNorm = zhiOutwardNormal(rectData.pos, rectData.halfSize, rectData.coner, zhiNormWeight);
    float2 screenNorm = float2(zhiNorm.x, -zhiNorm.y);
    float key = zhiHighlightLobe(dist, screenNorm, heights.x, u_zhiLight1.z, u_zhiLight1.xy, u_zhiLight1.w, -0.2142857, 0.0);
    float fill = zhiHighlightLobe(dist, screenNorm, heights.y, u_zhiLight2.z, u_zhiLight2.xy, u_zhiLight1.w, 0.3809524, 0.0);
    float hiA = clamp((key * 0.92 + fill * 0.38) * 0.88 * zhiMc, 0.0, 1.0);
    float3 rawRgb = float3(rawColor.rgb);
    float gray = clamp(dot(float3(0.2126, 0.7152, 0.0722), rawRgb), 0.0, 1.0);
    float3 spec = mix(float3(1.0), clamp(rawRgb + float3(0.42), 0.0, 1.0), gray * 0.28);
    return half4(half3(mix(float3(color.rgb), spec, hiA)), color.a);
}
"""

    fun detectVariant(signatureHeader: String): BlendEdgeVariant? {
        val trimmed = signatureHeader.trimStart()
        return when {
            trimmed.startsWith("vec4") -> BlendEdgeVariant.VEC4_BASIC
            trimmed.startsWith("float4") -> BlendEdgeVariant.FLOAT4_GRADIENT
            trimmed.startsWith("void") -> BlendEdgeVariant.VOID_INOUT_HALF4
            trimmed.startsWith("half4") -> BlendEdgeVariant.HALF4_POSTEFFECT
            else -> null
        }
    }

    fun detectYSign(source: String): Float =
        if (Y_UP_COORD_REGEX.containsMatchIn(source)) -1.0f else 1.0f

    fun rewriteIfContourStroke(source: String): String? =
        rewriteWithMetadata(source)?.source

    fun rewriteWithMetadata(source: String): RewriteResult? {
        if (source.contains(MARKER_UNIFORM)) return null
        if (source.contains("blendEdge(") &&
            source.contains("u_edgeArray") &&
            source.contains("CommonDataRect")
        ) {
            val blendMatch = BLEND_EDGE_DEF_REGEX.find(source) ?: return null
            val variant = detectVariant(blendMatch.value) ?: return null
            val ySign = detectYSign(source)
            val ySignLiteral = if (ySign < 0.0f) "-1.0" else "1.0"
            val hasUEdge = U_EDGE_UNIFORM_REGEX.containsMatchIn(source)
            val hasUShadow = U_SHADOW_UNIFORM_REGEX.containsMatchIn(source)
            val supportsCapsuleWeight = source.contains("smoothSDF_D")

            val uniformMatch = UNIFORM_DECL_REGEX.find(source)
            val uniformInsertPos = uniformMatch?.range?.first ?: 0
            val defStart = blendMatch.range.first
            val shadowDefStart = BLEND_SHADOW_DEF_REGEX.find(source)?.range?.first
            val helperInsertPos = if (shadowDefStart != null && shadowDefStart < defStart) {
                shadowDefStart.coerceAtLeast(uniformInsertPos)
            } else {
                defStart
            }
            val bodyInsertPos = blendMatch.range.last + 1
            val gateBlock = buildBlendEdgeGateBlock(
                variant,
                ySignLiteral,
                hasUEdge,
                supportsCapsuleWeight,
            )

            val tail = if (variant == BlendEdgeVariant.VEC4_BASIC && hasUEdge) {
                val replacement = if (hasUShadow) {
                    "if ((u_edge > 0.5) || (u_zhiLight2.w > 0.5 && u_shadow > 0.5))"
                } else {
                    "if (u_edge > 0.5 || u_zhiLight2.w > 0.5)"
                }
                U_EDGE_GATE_REGEX.replace(source.substring(bodyInsertPos), replacement)
            } else {
                source.substring(bodyInsertPos)
            }

            val assembled = buildString(source.length + SHARED_CONTOUR_HELPERS_AGSL.length + gateBlock.length + 192) {
                append(source, 0, uniformInsertPos)
                append(INJECTED_UNIFORMS)
                append(source, uniformInsertPos, helperInsertPos)
                append(SHARED_CONTOUR_HELPERS_AGSL)
                append(source, helperInsertPos, defStart)
                append(source, defStart, bodyInsertPos)
                append(gateBlock)
                append(tail)
            }
            val rewritten = patchBlendShadowColor(assembled, ySignLiteral, variant, hasUEdge)
            return RewriteResult(rewritten, variant, ySign)
        }
        rewriteLauncherGradientStrokeIfMatched(source)?.let { return it }
        rewritePosteffectBaseIfMatched(source)?.let { return it }
        return rewriteShadowOnlyIfMatched(source)
    }

    private fun rewriteLauncherGradientStrokeIfMatched(source: String): RewriteResult? {
        if (!source.contains("gradientStrokeColorWithRatio") ||
            !source.contains("nearLineFadeTowardsCenter") ||
            !source.contains("u_nearLineAlpha") ||
            !source.contains("u_farLineAlpha")
        ) {
            return null
        }
        val fnMatch = GRADIENT_RATIO_FN_REGEX.find(source) ?: return null
        val lineSdfMatch = LINE_NEAR_SDF_REGEX.find(source) ?: return null
        val uniformInsertPos = UNIFORM_DECL_REGEX.find(source)?.range?.first ?: 0
        val fnStart = fnMatch.range.first
        val gateInsertPos = lineSdfMatch.range.first
        if (gateInsertPos <= fnStart) return null

        val fnHeaderToGate = source.substring(fnStart, gateInsertPos)
        val hasRatioAssign = GRADIENT_RATIO_ASSIGN_REGEX.containsMatchIn(fnHeaderToGate)
        val patchedFnPrefix = if (hasRatioAssign) {
            GRADIENT_RATIO_ASSIGN_REGEX.replace(
                fnHeaderToGate,
                "$1((u_zhiLight2.w > 0.5 && u_zhiLight3.x < 1.5) ? fract(u_ratio - u_zhiLight3.z) : u_ratio)$2",
            )
        } else {
            fnHeaderToGate
        }
        val gateBlock = buildLauncherRatioGateBlock(hasPatchedRatio = hasRatioAssign)

        val rewritten = buildString(source.length + SHARED_CONTOUR_HELPERS_AGSL.length + gateBlock.length + 192) {
            append(source, 0, uniformInsertPos)
            append(INJECTED_UNIFORMS)
            append(source, uniformInsertPos, fnStart)
            append(SHARED_CONTOUR_HELPERS_AGSL)
            append(patchedFnPrefix)
            append(gateBlock)
            append(source, gateInsertPos, source.length)
        }
        return RewriteResult(rewritten, BlendEdgeVariant.LAUNCHER_GRADIENT_STROKE, 1.0f)
    }

    private fun rewritePosteffectBaseIfMatched(source: String): RewriteResult? {
        if (!source.contains("uniBDFBitmap") ||
            !source.contains("CommonDataRect") ||
            !source.contains("shapeResult.sdf") ||
            source.contains("blendEdge")
        ) {
            return null
        }
        val mainMatch = HALF4_MAIN_DEF_REGEX.find(source) ?: return null
        val returnMatch = RETURN_OUTPUT_COL_SHAPE_REGEX.find(source) ?: return null
        if (returnMatch.range.first <= mainMatch.range.last) return null

        val uniformInsertPos = UNIFORM_DECL_REGEX.find(source)?.range?.first ?: 0
        val mainStart = mainMatch.range.first
        val shadowDefStart = BLEND_SHADOW_DEF_REGEX.find(source)?.range?.first
        val helperInsertPos = if (shadowDefStart != null && shadowDefStart < mainStart) {
            shadowDefStart.coerceAtLeast(uniformInsertPos)
        } else {
            mainStart
        }
        val returnStart = returnMatch.range.first
        val indent = returnMatch.groupValues[1]
        val rawArg = if (source.contains("rawCol")) "rawCol" else "outputCol"
        val useCapsuleLiteral = if (source.contains("smoothSDF_D")) "1.0" else "0.0"
        val hookStmt =
            "${indent}if (u_zhiLight2.w > 0.5 && rectData.coner > 1.0) {\n" +
                "${indent}    outputCol = zhiPosteffectBaseRim(rectData, outputCol, $rawArg, shapeResult.sdf, shapeResult.mix_c, $useCapsuleLiteral);\n" +
                "${indent}}\n"

        val ySign = detectYSign(source)
        val ySignLiteral = if (ySign < 0.0f) "-1.0" else "1.0"
        val assembled = buildString(
            source.length + SHARED_CONTOUR_HELPERS_AGSL.length + POSTEFFECT_BASE_HELPER_FN.length + hookStmt.length + 128,
        ) {
            append(source, 0, uniformInsertPos)
            append(INJECTED_UNIFORMS)
            append(source, uniformInsertPos, helperInsertPos)
            append(SHARED_CONTOUR_HELPERS_AGSL)
            append(source, helperInsertPos, mainStart)
            append(POSTEFFECT_BASE_HELPER_FN)
            append(source, mainStart, returnStart)
            append(hookStmt)
            append(source, returnStart, source.length)
        }
        val rewritten = patchBlendShadowColor(assembled, ySignLiteral, BlendEdgeVariant.POSTEFFECT_BLUR_BASE_NO_STROKE, false)
        return RewriteResult(rewritten, BlendEdgeVariant.POSTEFFECT_BLUR_BASE_NO_STROKE, ySign)
    }

    private fun rewriteShadowOnlyIfMatched(source: String): RewriteResult? {
        if (!source.contains("blendShadowColor(") ||
            !source.contains("u_shadowArray") ||
            !source.contains("CommonDataRect")
        ) {
            return null
        }
        val shadowDef = BLEND_SHADOW_DEF_REGEX.find(source) ?: return null
        val bodyStart = shadowDef.range.last + 1
        val bodyHead = source.substring(bodyStart, minOf(source.length, bodyStart + 1200))
        if (!bodyHead.contains("u_shadowArray") || !bodyHead.contains("uFadeOffset") || !bodyHead.contains("uFadeIn")) {
            return null
        }
        val uniformInsertPos = UNIFORM_DECL_REGEX.find(source)?.range?.first ?: 0
        val shadowStart = shadowDef.range.first.coerceAtLeast(uniformInsertPos)
        val ySign = detectYSign(source)
        val ySignLiteral = if (ySign < 0.0f) "-1.0" else "1.0"
        val assembled = buildString(source.length + SHARED_CONTOUR_HELPERS_AGSL.length + 256) {
            append(source, 0, uniformInsertPos)
            append(INJECTED_UNIFORMS)
            append(source, uniformInsertPos, shadowStart)
            append(SHARED_CONTOUR_HELPERS_AGSL)
            append(source, shadowStart, source.length)
        }
        val patched = patchBlendShadowColor(assembled, ySignLiteral, BlendEdgeVariant.SHADOW_ONLY, false)
        return if (patched != assembled) {
            RewriteResult(patched, BlendEdgeVariant.SHADOW_ONLY, ySign)
        } else {
            null
        }
    }

    private fun patchBlendShadowColor(
        source: String,
        ySignLiteral: String,
        edgeVariant: BlendEdgeVariant?,
        hasUEdge: Boolean,
    ): String {
        val shadowDef = BLEND_SHADOW_DEF_REGEX.find(source) ?: return source
        val bodyStart = shadowDef.range.last + 1
        val bodyHead = source.substring(bodyStart, minOf(source.length, bodyStart + 1200))
        if (!bodyHead.contains("u_shadowArray") || !bodyHead.contains("uFadeOffset") || !bodyHead.contains("uFadeIn")) {
            return source
        }
        val retType = shadowDef.groupValues[1]
        val params = shadowDef.groupValues[2]
        val hasMixC = params.contains("mix_c")
        val isMultiLight = retType == "float4" && bodyHead.contains("uFadeInColor")
        val hasEdgeArray = source.contains("u_edgeArray")
        val baseAngleExpr = when {
            edgeVariant == BlendEdgeVariant.FLOAT4_GRADIENT && hasEdgeArray ->
                if (hasUEdge) "((u_edge > 0.5) ? u_edgeArray[16] : -0.125)" else "u_edgeArray[16]"
            edgeVariant == BlendEdgeVariant.VEC4_BASIC && hasEdgeArray ->
                if (hasUEdge) {
                    "((u_edge > 0.5 && max(u_edgeArray[7], u_edgeArray[8]) > 0.001) ? u_edgeArray[13] : -0.125)"
                } else {
                    "((max(u_edgeArray[7], u_edgeArray[8]) > 0.001) ? u_edgeArray[13] : -0.125)"
                }
            edgeVariant == BlendEdgeVariant.HALF4_POSTEFFECT && hasEdgeArray ->
                "((max(u_edgeArray[7], u_edgeArray[8]) > 0.001) ? u_edgeArray[13] : -0.125)"
            else -> "-0.125"
        }

        val gateBlock = when {
            isMultiLight -> """
    if (u_zhiLight2.w > 0.5) {
        float2 zhiFadeAlpha = float2(u_shadowArray[0], u_shadowArray[1]);
        float3 zhiInCol = float3(u_shadowArray[2], u_shadowArray[3], u_shadowArray[4]);
        float2 zhiFadeOff = float2(u_shadowArray[6], u_shadowArray[7]);
        float zhiMaxInCol = max(max(zhiInCol.r, zhiInCol.g), zhiInCol.b);
        if (zhiFadeAlpha.x > 0.001 && zhiMaxInCol > 0.05 && length(zhiFadeOff) > 0.5) {
            float zhiFadeIn = u_shadowArray[5];
            float zhiInPara = u_shadowArray[10];
            float3 zhiOutCol = float3(u_shadowArray[11], u_shadowArray[12], u_shadowArray[13]);
            float zhiFadeOut = u_shadowArray[14];
            float zhiOutPara = u_shadowArray[15];
            float zhiInA = zhiFlowingInnerGlowAlpha(
                rectData.pos, rectData.halfSize, d, zhiFadeIn, zhiFadeAlpha.x, 0.0,
                zhiInPara, 0.0, 0.0, $baseAngleExpr, $ySignLiteral,
                u_zhiLight1, u_zhiLight2, u_zhiLight3
            );
            float zhiOutA = 0.0;
            if (zhiFadeAlpha.y > 0.001) {
                float zhiOutSdf = smoothstep(-max(zhiFadeOut, 0.5), 0.0, d);
                float zhiOut6 = zhiOutSdf * zhiOutSdf * zhiOutSdf;
                zhiOut6 *= zhiOut6;
                zhiOutA = mix(zhiOutSdf, zhiOut6, clamp(zhiOutPara, 0.0, 1.0)) * zhiFadeAlpha.y;
            }
            float4 zhiCIn = float4(zhiInCol, zhiInA);
            zhiCIn.rgb *= zhiCIn.a;
            float4 zhiCOut = float4(zhiOutCol, zhiOutA);
            zhiCOut.rgb *= zhiCOut.a;
            float4 zhiFC = float4(
                zhiCIn.rgb * (1.0 - zhiCOut.a) + zhiCOut.rgb,
                zhiCIn.a * (1.0 - zhiCOut.a) + zhiCOut.a
            );
            return float4(
                clamp(color.rgb * (1.0 - zhiFC.a) + zhiFC.rgb, 0.0, 1.0),
                clamp(color.a * (1.0 - zhiFC.a) + zhiFC.a, 0.0, 1.0)
            );
        }
    }
"""

            retType == "half4" -> {
                val mixCExpr = if (hasMixC) "clamp(mix_c, 0.0, 1.0)" else "1.0"
                val alphaRetExpr = if (hasMixC) "half(1.0)" else "color.a"
                """
    if (u_zhiLight2.w > 0.5) {
        float3 zhiFadeCol = float3(u_shadowArray[0], u_shadowArray[1], u_shadowArray[2]);
        float3 zhiFadeAlpha = float3(u_shadowArray[3], u_shadowArray[4], u_shadowArray[5]);
        float2 zhiFadeOff = float2(u_shadowArray[7], u_shadowArray[8]);
        if (zhiFadeAlpha.x > 0.001 && length(zhiFadeOff) > 0.5) {
            float zhiGray = clamp((dot(float3(0.2126, 0.7152, 0.0722), float3(color.rgb)) - 0.6) * 1.6, 0.0, 1.0);
            float3 zhiAlphaVec = zhiFadeAlpha * (1.0 - zhiGray) * (1.0 - zhiGray);
            float zhiFA = zhiFlowingInnerGlowAlpha(
                rectData.pos, rectData.halfSize, d, u_shadowArray[6], zhiAlphaVec.x, zhiAlphaVec.y,
                u_shadowArray[11], u_shadowArray[12], 1.0, $baseAngleExpr, $ySignLiteral,
                u_zhiLight1, u_zhiLight2, u_zhiLight3
            );
            if (zhiAlphaVec.z > 0.001) {
                float zhiOutSdf = smoothstep(-max(u_shadowArray[13], 0.5), 0.0, d);
                if (u_shadowArray[15] > 0.001) {
                    float zhiOutPow = pow(max(zhiOutSdf, 1e-4), clamp(u_shadowArray[14], 0.25, 8.0));
                    float zhiOutPm = clamp(u_shadowArray[15], 0.0, 1.0);
                    zhiOutSdf = zhiOutPow * zhiOutPm + (1.0 - zhiOutPm) * zhiOutSdf;
                }
                zhiFA = mix(zhiFA, 1.0, zhiOutSdf * zhiAlphaVec.z);
            }
            float zhiFinalA = clamp(zhiFA * $mixCExpr, 0.0, 1.0);
            return half4(half3(clamp(float3(color.rgb) + zhiFadeCol * zhiFinalA, 0.0, 1.0)), $alphaRetExpr);
        }
    }
"""
            }

            else -> """
    if (u_zhiLight2.w > 0.5) {
        vec3 zhiFadeCol = vec3(u_shadowArray[0], u_shadowArray[1], u_shadowArray[2]);
        vec3 zhiFadeAlpha = vec3(u_shadowArray[3], u_shadowArray[4], u_shadowArray[5]);
        vec2 zhiFadeOff = vec2(u_shadowArray[7], u_shadowArray[8]);
        float zhiMaxCol = max(max(zhiFadeCol.r, zhiFadeCol.g), zhiFadeCol.b);
        if (zhiFadeAlpha.x > 0.001 && zhiMaxCol > 0.25 && length(zhiFadeOff) > 0.5) {
            float zhiFA = zhiFlowingInnerGlowAlpha(
                rectData.pos, rectData.halfSize, d, u_shadowArray[6], zhiFadeAlpha.x, zhiFadeAlpha.y,
                u_shadowArray[11], u_shadowArray[12], 1.0, $baseAngleExpr, $ySignLiteral,
                u_zhiLight1, u_zhiLight2, u_zhiLight3
            );
            if (zhiFadeAlpha.z > 0.001) {
                float zhiOutSdf = smoothstep(-max(u_shadowArray[13], 0.5), 0.0, d);
                if (u_shadowArray[15] > 0.001) {
                    float zhiOutPow = pow(max(zhiOutSdf, 1e-4), clamp(u_shadowArray[14], 0.25, 8.0));
                    float zhiOutPm = clamp(u_shadowArray[15], 0.0, 1.0);
                    zhiOutSdf = zhiOutPow * zhiOutPm + (1.0 - zhiOutPm) * zhiOutSdf;
                }
                zhiFA = mix(zhiFA, 1.0, zhiOutSdf * zhiFadeAlpha.z);
            }
            vec4 zhiFC = vec4(zhiFadeCol * zhiFA, zhiFA);
            return vec4(
                clamp(color.rgb * (1.0 - zhiFC.a) + zhiFC.rgb, 0.0, 1.0),
                clamp(color.a * (1.0 - zhiFC.a) + zhiFC.a, 0.0, 1.0)
            );
        }
    }
"""
        }

        return buildString(source.length + gateBlock.length) {
            append(source, 0, bodyStart)
            append(gateBlock)
            append(source, bodyStart, source.length)
        }
    }

    private fun buildLauncherRatioGateBlock(hasPatchedRatio: Boolean): String {
        val dynamicBranch = if (hasPatchedRatio) {
            """
        if (u_zhiLight3.x < 1.5) {
            lineNearAlpha *= u_zhiLight3.w;
            lineFarAlpha *= u_zhiLight3.w;
        } else {"""
        } else {
            """
        if (u_zhiLight3.x < 1.5) {
            float wPx = max(max(u_nearLineWidth, u_farLineWidth), 2.5);
            float2 poles = zhiColorOsDynamicPoles(
                pos,
                halfSize,
                rectSdf,
                float2(0.0, wPx),
                float2(0.0, wPx),
                float2(u_nearLineAlpha, u_farLineAlpha),
                float4(u_nearLineFadeToSides.x, u_nearLineFadeToSides.x + u_nearLineFadeToSides.y,
                       u_farLineFadeToSides.x, u_farLineFadeToSides.x + u_farLineFadeToSides.y),
                u_ratio,
                u_zhiLight3.z,
                1.0,
                1.0,
                1.0,
                0.0,
                u_zhiLight3.w
            );
            float dynA = clamp(poles.x + poles.y, 0.0, 1.0) * smoothstep(0.0, -1.5, rectSdf);
            return half4(half3(float3(u_color.rgb) * dynA), half(dynA));
        } else {"""
        }

        return """
    if (u_zhiLight2.w > 0.5) {
        float zhiBaseAlpha = max(u_nearLineAlpha, u_farLineAlpha);
        if (zhiBaseAlpha <= 0.001) return half4(0.0);
$dynamicBranch
            float zhiDist = -rectSdf;
            float2 zhiHeights = zhiIosRimHeights(halfSize, u_zhiLight3.y);
            if (zhiDist < -1.25 || zhiDist > zhiHeights.x + 1.25) return half4(0.0);
            float zhiNormWeight = (u_weight >= 1.99) ? u_weight : (2.0 + clamp(u_weight, 0.0, 1.0) * 1.5);
            float2 zhiNorm = zhiOutwardNormal(pos, halfSize, corner, zhiNormWeight);
            float zhiKey = zhiHighlightLobe(zhiDist, zhiNorm, zhiHeights.x, u_zhiLight1.z, u_zhiLight1.xy, u_zhiLight1.w, -0.2142857, 1.0);
            float zhiFill = zhiHighlightLobe(zhiDist, zhiNorm, zhiHeights.y, u_zhiLight2.z, u_zhiLight2.xy, u_zhiLight1.w, 0.3809524, 1.0);
            float zhiAlphaGain = clamp(zhiBaseAlpha * 1.65, 0.56, 1.0);
            float zhiHiA = clamp((zhiKey * 0.92 + zhiFill * 0.38) * zhiAlphaGain, 0.0, 1.0);
            float3 zhiSpecCol = mix(clamp(float3(u_color.rgb), 0.0, 1.0), float3(1.0), 0.85);
            return half4(half3(zhiSpecCol * zhiHiA), half(zhiHiA));
        }
    }
"""
    }

    private fun buildBlendEdgeGateBlock(
        variant: BlendEdgeVariant,
        ySignLiteral: String,
        hasUEdgeUniform: Boolean,
        supportsCapsuleWeight: Boolean,
    ): String {
        val colorAndArrayRead = when (variant) {
            BlendEdgeVariant.FLOAT4_GRADIENT -> """
        float3 zhiColStart = float3(u_edgeArray[0], u_edgeArray[1], u_edgeArray[2]);
        float3 zhiColEnd = float3(u_edgeArray[3], u_edgeArray[4], u_edgeArray[5]);
        float3 zhiLineCol = mix(zhiColStart, zhiColEnd, 0.5);
        float2 zhiRawNear = float2(u_edgeArray[6], u_edgeArray[7]);
        float2 zhiRawFar = float2(u_edgeArray[8], u_edgeArray[9]);
        float2 zhiNear = float2(zhiRawNear.x, zhiRawNear.x + zhiRawNear.y);
        float2 zhiFar = float2(zhiRawFar.x, zhiRawFar.x + zhiRawFar.y);
        float2 zhiAlpha = float2(u_edgeArray[10], u_edgeArray[11]);
        float4 zhiFade = float4(
            u_edgeArray[12],
            u_edgeArray[12] + u_edgeArray[13],
            u_edgeArray[14],
            u_edgeArray[14] + u_edgeArray[15]
        );
        float zhiBaseAngle = u_edgeArray[16];
        float zhiPara1 = u_edgeArray[17];
        float zhiPara2 = u_edgeArray[18];
        float zhiUsePowPara = 0.0;
"""

            BlendEdgeVariant.VOID_INOUT_HALF4 -> """
        float3 zhiColStart = float3(u_edgeArray[0], u_edgeArray[1], u_edgeArray[2]);
        float3 zhiColEnd = zhiColStart;
        float3 zhiLineCol = zhiColStart;
        float2 zhiRawNear = float2(u_edgeArray[3], u_edgeArray[4]);
        float2 zhiRawFar = float2(u_edgeArray[5], u_edgeArray[6]);
        float2 zhiNear = float2(zhiRawNear.x, zhiRawNear.x + zhiRawNear.y);
        float2 zhiFar = float2(zhiRawFar.x, zhiRawFar.x + zhiRawFar.y);
        float2 zhiAlpha = float2(u_edgeArray[7], u_edgeArray[8]);
        float4 zhiFade = float4(
            u_edgeArray[9],
            u_edgeArray[9] + u_edgeArray[10],
            u_edgeArray[11],
            u_edgeArray[11] + u_edgeArray[12]
        );
        float zhiBaseAngle = u_edgeArray[13];
        float zhiPara1 = u_edgeArray[14];
        float zhiPara2 = 0.0;
        float zhiUsePowPara = 0.0;
"""

            BlendEdgeVariant.VEC4_BASIC,
            BlendEdgeVariant.HALF4_POSTEFFECT,
            -> """
        float3 zhiColStart = float3(u_edgeArray[0], u_edgeArray[1], u_edgeArray[2]);
        float3 zhiColEnd = zhiColStart;
        float3 zhiLineCol = zhiColStart;
        float2 zhiNear = float2(u_edgeArray[3], u_edgeArray[4]);
        float2 zhiFar = float2(u_edgeArray[5], u_edgeArray[6]);
        float2 zhiAlpha = float2(u_edgeArray[7], u_edgeArray[8]);
        float4 zhiFade = float4(u_edgeArray[9], u_edgeArray[10], u_edgeArray[11], u_edgeArray[12]);
        float zhiBaseAngle = u_edgeArray[13];
        float zhiPara1 = u_edgeArray[14];
        float zhiPara2 = u_edgeArray[15];
        float zhiUsePowPara = 1.0;
"""

            BlendEdgeVariant.LAUNCHER_GRADIENT_STROKE,
            BlendEdgeVariant.POSTEFFECT_BLUR_BASE_NO_STROKE,
            BlendEdgeVariant.SHADOW_ONLY,
            -> error("$variant does not use buildBlendEdgeGateBlock()")
        }

        val fallbackSynthesisBlock = if (variant == BlendEdgeVariant.VEC4_BASIC) {
            val edgeCheck = if (hasUEdgeUniform) "(u_edge <= 0.5) || " else ""
            """
        if ($edgeCheck(max(zhiAlpha.x, zhiAlpha.y) <= 0.001)) {
            float zhiFallbackW = max(u_zhiLight3.y, 1.0) * 1.15;
            zhiColStart = float3(1.0);
            zhiColEnd = float3(1.0);
            zhiLineCol = float3(1.0);
            zhiNear = float2(0.0, zhiFallbackW);
            zhiFar = float2(0.0, zhiFallbackW);
            zhiAlpha = float2(0.48, 0.28);
            zhiFade = float4(0.0, 0.36, 0.0, 0.30);
            zhiBaseAngle = -0.125;
            zhiPara1 = 1.0;
            zhiPara2 = 0.0;
        }
"""
        } else {
            ""
        }

        val alphaAndEarlyReturn = when (variant) {
            BlendEdgeVariant.HALF4_POSTEFFECT -> """
        float zhiMixC = clamp(mix_c, 0.0, 1.0);
        float zhiBaseAlpha = max(zhiAlpha.x, zhiAlpha.y) * zhiMixC;
        if (zhiBaseAlpha <= 0.001) return color;
"""

            BlendEdgeVariant.VOID_INOUT_HALF4 -> """
        float zhiBaseAlpha = max(zhiAlpha.x, zhiAlpha.y);
        if (zhiBaseAlpha <= 0.001) return;
"""

            BlendEdgeVariant.VEC4_BASIC,
            BlendEdgeVariant.FLOAT4_GRADIENT,
            -> """
        float zhiBaseAlpha = max(zhiAlpha.x, zhiAlpha.y);
        if (zhiBaseAlpha <= 0.001) return color;
"""

            BlendEdgeVariant.LAUNCHER_GRADIENT_STROKE,
            BlendEdgeVariant.POSTEFFECT_BLUR_BASE_NO_STROKE,
            BlendEdgeVariant.SHADOW_ONLY,
            -> error("unreachable")
        }

        val mode1DynamicBlock = when (variant) {
            BlendEdgeVariant.HALF4_POSTEFFECT -> """
        if (u_zhiLight3.x < 1.5) {
            float2 poles = zhiColorOsDynamicPoles(
                rectData.pos,
                rectData.halfSize,
                d,
                zhiNear,
                zhiFar,
                zhiAlpha,
                zhiFade,
                zhiBaseAngle,
                u_zhiLight3.z,
                $ySignLiteral,
                zhiUsePowPara,
                zhiPara1,
                zhiPara2,
                u_zhiLight3.w
            );
            float lineAlpha = clamp(poles.x + poles.y, 0.0, 1.0);
            if (lineAlpha <= 0.001) return color;
            float3 rawRgb = float3(rawColor.rgb);
            float gray = clamp(dot(float3(0.2126, 0.7152, 0.0722), rawRgb) * 1.2, 0.0, 1.0);
            float edgeImprove = 1.0 - gray;
            edgeImprove = edgeImprove * edgeImprove * edgeImprove * edgeImprove * 0.1;
            float3 cRgba = clamp(rawRgb + float3(edgeImprove), 0.0, 1.0);
            cRgba = mix(2.0 * cRgba * zhiLineCol, 1.0 - 2.0 * (1.0 - cRgba) * (1.0 - zhiLineCol), step(zhiLineCol, float3(0.5)));
            return half4(half3(mix(float3(color.rgb), clamp(cRgba, 0.0, 1.0), lineAlpha * zhiMixC)), color.a);
        }
"""

            BlendEdgeVariant.VOID_INOUT_HALF4 -> """
        if (u_zhiLight3.x < 1.5) {
            float2 poles = zhiColorOsDynamicPoles(
                rectData.pos,
                rectData.halfSize,
                d,
                zhiNear,
                zhiFar,
                zhiAlpha,
                zhiFade,
                zhiBaseAngle,
                u_zhiLight3.z,
                $ySignLiteral,
                zhiUsePowPara,
                zhiPara1,
                zhiPara2,
                u_zhiLight3.w
            );
            float lineAlpha = clamp(poles.x + poles.y, 0.0, 1.0);
            color = half4(half3(clamp(zhiLineCol, 0.0, 1.0)), half(lineAlpha));
            return;
        }
"""

            BlendEdgeVariant.VEC4_BASIC -> """
        if (u_zhiLight3.x < 1.5) {
            float2 poles = zhiColorOsDynamicPoles(
                rectData.pos,
                rectData.halfSize,
                d,
                zhiNear,
                zhiFar,
                zhiAlpha,
                zhiFade,
                zhiBaseAngle,
                u_zhiLight3.z,
                $ySignLiteral,
                zhiUsePowPara,
                zhiPara1,
                zhiPara2,
                u_zhiLight3.w
            );
            float lineAlpha = clamp(poles.x + poles.y, 0.0, 1.0);
            vec4 rectLineColor = vec4(zhiLineCol * lineAlpha, lineAlpha);
            return vec4(
                clamp(color.rgb * (1.0 - rectLineColor.a) + rectLineColor.rgb, 0.0, 1.0),
                clamp(color.a * (1.0 - rectLineColor.a) + rectLineColor.a, 0.0, 1.0)
            );
        }
"""

            BlendEdgeVariant.FLOAT4_GRADIENT -> """
        if (u_zhiLight3.x < 1.5) {
            float2 poles = zhiColorOsDynamicPoles(
                rectData.pos,
                rectData.halfSize,
                d,
                zhiNear,
                zhiFar,
                zhiAlpha,
                zhiFade,
                zhiBaseAngle,
                u_zhiLight3.z,
                $ySignLiteral,
                zhiUsePowPara,
                zhiPara1,
                zhiPara2,
                u_zhiLight3.w
            );
            float sumPoles = poles.x + poles.y;
            float poleMix = (sumPoles > 1e-4) ? (poles.x / sumPoles) : 0.5;
            float lineAlpha = clamp(sumPoles, 0.0, 1.0);
            float3 dynCol = mix(zhiColEnd, zhiColStart, poleMix) * lineAlpha;
            return float4(
                clamp(color.rgb * (1.0 - lineAlpha) + dynCol, 0.0, 1.0),
                clamp(color.a * (1.0 - lineAlpha) + lineAlpha, 0.0, 1.0)
            );
        }
"""

            BlendEdgeVariant.LAUNCHER_GRADIENT_STROKE,
            BlendEdgeVariant.POSTEFFECT_BLUR_BASE_NO_STROKE,
            BlendEdgeVariant.SHADOW_ONLY,
            -> error("unreachable")
        }

        val mode2IosScale = if (variant == BlendEdgeVariant.HALF4_POSTEFFECT) {
            "clamp(max(zhiAlpha.x, zhiAlpha.y) * 1.65, 0.56, 1.0) * zhiMixC"
        } else {
            "clamp(zhiBaseAlpha * 1.65, 0.56, 1.0)"
        }

        val mode2ReturnStmt = when (variant) {
            BlendEdgeVariant.VEC4_BASIC ->
                "return vec4(clamp(color.rgb * (1.0 - zhiHiA * 0.20) + zhiHiRgb, 0.0, 1.0), " +
                    "clamp(color.a + zhiHiA * (1.0 - color.a), 0.0, 1.0));"

            BlendEdgeVariant.FLOAT4_GRADIENT ->
                "return float4(clamp(color.rgb * (1.0 - zhiHiA * 0.20) + zhiHiRgb, 0.0, 1.0), " +
                    "clamp(color.a + zhiHiA * (1.0 - color.a), 0.0, 1.0));"

            BlendEdgeVariant.VOID_INOUT_HALF4 ->
                "color = half4(half3(zhiSpecCol), half(zhiHiA));\n        return;"

            BlendEdgeVariant.HALF4_POSTEFFECT ->
                "float3 rawRgb = float3(rawColor.rgb);\n" +
                    "        float gray = clamp(dot(float3(0.2126, 0.7152, 0.0722), rawRgb), 0.0, 1.0);\n" +
                    "        float3 glassSpec = mix(zhiSpecCol, clamp(rawRgb + float3(0.42), 0.0, 1.0), gray * 0.28);\n" +
                    "        return half4(half3(mix(float3(color.rgb), glassSpec, zhiHiA)), color.a);"

            BlendEdgeVariant.LAUNCHER_GRADIENT_STROKE,
            BlendEdgeVariant.POSTEFFECT_BLUR_BASE_NO_STROKE,
            BlendEdgeVariant.SHADOW_ONLY,
            -> error("unreachable")
        }

        val mode2EarlyOutStmt = when (variant) {
            BlendEdgeVariant.VOID_INOUT_HALF4 -> "return;"
            BlendEdgeVariant.VEC4_BASIC,
            BlendEdgeVariant.FLOAT4_GRADIENT,
            BlendEdgeVariant.HALF4_POSTEFFECT,
            -> "return color;"

            BlendEdgeVariant.LAUNCHER_GRADIENT_STROKE,
            BlendEdgeVariant.POSTEFFECT_BLUR_BASE_NO_STROKE,
            BlendEdgeVariant.SHADOW_ONLY,
            -> error("unreachable")
        }

        val normalSetup = if (supportsCapsuleWeight) {
            "        float2 zhiNorm = zhiOutwardNormal(rectData.pos, rectData.halfSize, rectData.coner, rectData.weight);"
        } else {
            "        float zhiNormWeight = (rectData.weight >= 1.99) ? rectData.weight : (2.0 + clamp(rectData.weight, 0.0, 1.0) * 1.5);\n" +
                "        float2 zhiNorm = zhiOutwardNormal(rectData.pos, rectData.halfSize, rectData.coner, zhiNormWeight);"
        }

        return """
    if (u_zhiLight2.w > 0.5) {$colorAndArrayRead$fallbackSynthesisBlock$alphaAndEarlyReturn$mode1DynamicBlock
        float zhiDist = -d;
        float2 zhiHeights = zhiIosRimHeights(rectData.halfSize, u_zhiLight3.y);
        if (zhiDist < -1.25 || zhiDist > zhiHeights.x + 1.25) { $mode2EarlyOutStmt }
$normalSetup
        float2 zhiScreenNorm = float2(zhiNorm.x, zhiNorm.y * $ySignLiteral);
        float zhiKey = zhiHighlightLobe(zhiDist, zhiScreenNorm, zhiHeights.x, u_zhiLight1.z, u_zhiLight1.xy, u_zhiLight1.w, -0.2142857, 0.0);
        float zhiFill = zhiHighlightLobe(zhiDist, zhiScreenNorm, zhiHeights.y, u_zhiLight2.z, u_zhiLight2.xy, u_zhiLight1.w, 0.3809524, 0.0);
        float zhiHiA = clamp((zhiKey * 0.92 + fillGainSafe(zhiFill)) * $mode2IosScale, 0.0, 1.0);
        float3 zhiSpecCol = mix(clamp(zhiLineCol, 0.0, 1.0), float3(1.0), 0.85);
        float3 zhiHiRgb = zhiSpecCol * zhiHiA;
        $mode2ReturnStmt
    }
""".replace("fillGainSafe(zhiFill)", "zhiFill * 0.38")
    }

    /**
     * Standalone AGSL RuntimeShader used to render dual-scheme (Dynamic Native ColorOS or
     * iOS 26.6 Liquid Glass Key+Fill) rim highlights on Engine B HWUI views and unstroked AutoBlur cards.
     */
    const val OVERLAY_AGSL_SHADER = """
uniform float2 uResolution;
uniform float4 uCornerParams; // (radiusPx, weight, edgeType, lineWidthPx)
uniform float4 uLight1;       // (keyDir.x, keyDir.y, iosKeyHalfSpreadRad, globalOpacity)
uniform float4 uLight2;       // (fillDir.x, fillDir.y, iosFillHalfSpreadRad, lineAlpha)
uniform float4 uLight3;       // (styleMode, density, dynDelta01, nativeAlphaGain)
uniform float4 uLineColor;    // (r, g, b, enabled)
uniform float4 uShadowParams; // (fadeInAlpha, fadeWidthScale, baseAngle, enabled)

$SHARED_CONTOUR_HELPERS_AGSL

float zhiOvSmoothAbs(float x, float k) {
    return sqrt(x * x + k * k);
}

float zhiOvSmoothMaxSqrt(float a, float b, float k) {
    float diff = a - b;
    return 0.5 * (a + b + sqrt(diff * diff + k * k));
}

float zhiOvPowFast(float x, float n) {
    float xc = max(x, 1e-8);
    return exp2(log2(xc) * n);
}

float zhiOvLpNorm(float2 v, float n) {
    float2 av = abs(v);
    float m = max(av.x, av.y);
    if (m < 1e-8) return 0.0;
    float2 u = av / m;
    float s = zhiOvPowFast(u.x, n) + zhiOvPowFast(u.y, n);
    return m * exp2(log2(max(s, 1e-6)) / n);
}

float zhiOvCapsule(float2 pLocal, float2 halfSize) {
    bool isVertical = halfSize.x < halfSize.y;
    float2 hs = isVertical ? halfSize.yx : halfSize;
    float2 pl = isVertical ? pLocal.yx : pLocal;
    float2 q = float2(zhiOvSmoothAbs(pl.x, 1.0), zhiOvSmoothAbs(pl.y, 1.0));
    float r = hs.y;
    float a = max(hs.x - r, 0.0);
    float scale = r * 0.0125;
    float kMaxEff = 26.6 * scale;
    float xBandEff = 70.0 * scale;
    float yBandEff = 60.0 * scale;
    float s = q.x - a;
    float xHard = max(s, 0.0);
    float xSoft = (kMaxEff > 0.0) ? zhiOvSmoothMaxSqrt(s, 0.0, kMaxEff) : xHard;
    float wx = 1.0 - smoothstep(0.0, max(xBandEff, 1e-3), abs(s));
    float wy = smoothstep(r - max(yBandEff, 1e-3), r, q.y);
    float w = clamp(wx * wy, 0.0, 1.0);
    float x = mix(xHard, xSoft, w);
    return length(float2(x, q.y)) - r;
}

float zhiOvRoundRect(float2 p, float2 halfSize, float r, float n) {
    float rr = clamp(r, 0.0, min(halfSize.x, halfSize.y));
    float2 q = abs(p) - halfSize + float2(rr);
    if (q.x > 0.0 && q.y > 0.0) {
        float nc = max(n, 2.0);
        return zhiOvLpNorm(q, nc) - rr;
    }
    return max(q.x, q.y) - rr;
}

float zhiOvEvalSdf(float2 p, float2 halfSize) {
    float r = uCornerParams.x;
    float weight = uCornerParams.y;
    float edgeType = uCornerParams.z;
    if (edgeType > 1.5 && edgeType < 2.5) {
        return length(p) - min(halfSize.x, halfSize.y);
    }
    if (weight > 0.01 && weight < 2.0) {
        if (weight > 1.005) {
            float t = smoothstep(2.0, 1.0, weight);
            return mix(zhiOvRoundRect(p, halfSize, r, 2.0), zhiOvCapsule(p, halfSize), t);
        }
        return zhiOvCapsule(p, halfSize);
    }
    if (weight <= 0.01 && r <= 0.5) {
        return zhiOvCapsule(p, halfSize);
    }
    return zhiOvRoundRect(p, halfSize, r, max(weight, 2.0));
}

half4 main(float2 fragCoord) {
    if (uLineColor.a < 0.5) return half4(0.0);
    float lineAlpha = uLight2.w;
    float shadowAlphaParam = uShadowParams.x;
    float hasEdge = (lineAlpha > 0.001) ? 1.0 : 0.0;
    float hasShadow = (uShadowParams.w > 0.5 && shadowAlphaParam > 0.001) ? 1.0 : 0.0;
    if (hasEdge < 0.5 && hasShadow < 0.5) return half4(0.0);
    float2 halfSize = max(uResolution * 0.5, float2(1.0));
    float2 p = fragCoord - halfSize;
    float d = zhiOvEvalSdf(p, halfSize);
    float dist = -d;
    float outerAa = clamp(dist + 0.5, 0.0, 1.0);
    if (outerAa <= 0.001) return half4(0.0);
    float densOv = clamp(uLight3.y, 1.0, 4.5);
    float minHalfOv = min(halfSize.x, halfSize.y);
    float maxEdgeBand = (hasEdge > 0.5)
        ? ((uLight3.x < 1.5) ? (max(uCornerParams.w, densOv * 1.15) + 1.5) : (zhiIosRimHeights(halfSize, densOv).x + 1.5))
        : 0.0;
    float maxShadowBand = (hasShadow > 0.5)
        ? (max(min(minHalfOv * 0.36, densOv * 16.0), min(minHalfOv * 0.24, densOv * 6.0)) + 1.5)
        : 0.0;
    if (dist > max(maxEdgeBand, maxShadowBand)) return half4(0.0);

    float shadowA = 0.0;
    if (hasShadow > 0.5) {
        float shadowDepth = clamp(minHalfOv * max(uShadowParams.y, 0.55), densOv * 16.0, max(minHalfOv * 0.95, densOv * 16.0));
        shadowA = zhiFlowingInnerGlowAlpha(
            p,
            halfSize,
            d,
            shadowDepth,
            clamp(shadowAlphaParam, 0.0, 0.55),
            0.0,
            3.6,
            0.88,
            1.0,
            uShadowParams.z,
            1.0,
            uLight1,
            float4(uLight2.xyz, 1.0),
            uLight3
        ) * outerAa;
    }

    float3 edgeRgb = float3(0.0);
    float edgeA = 0.0;
    if (hasEdge > 0.5) {
        if (uLight3.x < 1.5) {
            float wPx = max(uCornerParams.w, max(uLight3.y, 1.0) * 1.15);
            float2 poles = zhiColorOsDynamicPoles(
                p,
                halfSize,
                d,
                float2(0.0, wPx),
                float2(0.0, wPx),
                float2(lineAlpha, lineAlpha * 0.58),
                float4(0.0, 0.36, 0.0, 0.30),
                -0.125,
                uLight3.z,
                1.0,
                1.0,
                1.0,
                0.0,
                uLight3.w
            );
            edgeA = clamp(poles.x + poles.y, 0.0, 1.0) * outerAa;
            edgeRgb = float3(uLineColor.rgb) * edgeA;
        } else {
            float2 heights = zhiIosRimHeights(halfSize, uLight3.y);
            if (dist <= heights.x + 1.25) {
                float edgeType = uCornerParams.z;
                float2 norm;
                if (edgeType > 1.5 && edgeType < 2.5) {
                    float len = length(p);
                    norm = (len > 1e-4) ? (p / len) : float2(0.0, -1.0);
                } else {
                    float weight = uCornerParams.y;
                    float rEff = (weight < 1.99 && (weight > 0.01 || uCornerParams.x <= 0.5)) ? 0.0 : uCornerParams.x;
                    float wEff = (weight < 1.99 && (weight > 0.01 || uCornerParams.x <= 0.5)) ? 1.0 : weight;
                    norm = zhiOutwardNormal(p, halfSize, rEff, wEff);
                }
                float key = zhiHighlightLobe(dist, norm, heights.x, uLight1.z, uLight1.xy, uLight1.w, -0.2142857, 1.0);
                float fill = zhiHighlightLobe(dist, norm, heights.y, uLight2.z, uLight2.xy, uLight1.w, 0.3809524, 1.0);
                edgeA = clamp((key * 0.92 + fill * 0.38) * clamp(lineAlpha * 1.45, 0.52, 1.0), 0.0, 1.0);
                float3 specCol = mix(clamp(float3(uLineColor.rgb), 0.0, 1.0), float3(1.0), 0.85);
                edgeRgb = specCol * edgeA;
            }
        }
    }

    float3 shadowRgb = float3(uLineColor.rgb) * shadowA;
    float3 outRgb = clamp(shadowRgb * (1.0 - edgeA) + edgeRgb, 0.0, 1.0);
    float outA = clamp(shadowA * (1.0 - edgeA) + edgeA, 0.0, 1.0);
    return half4(half3(outRgb), half(outA));
}
"""

    /**
     * Computes a safe interior rectangle [left, top, right, bottom] to exclude via
     * `Canvas.clipOutRect` before issuing a full-bounds `OVERLAY_AGSL_SHADER` draw call.
     * Guarantees every point inside the excluded core lies strictly deeper than the active
     * edge/inner-shadow band across rounded rects, superellipses, circles, and capsules.
     */
    fun computeOverlayHollowClipInsets(
        width: Float,
        height: Float,
        cornerRadiusPx: Float,
        cornerWeight: Float,
        edgeType: Int,
        lineWidthPx: Float,
        density: Float,
        shadowEnabled: Boolean,
        outLTRB: FloatArray,
    ): Boolean {
        if (outLTRB.size < 4 || width <= 1.0f || height <= 1.0f) return false
        val minHalf = minOf(width, height) * 0.5f
        val dens = density.coerceIn(1.0f, 4.5f)
        val edgeBand = maxOf(lineWidthPx, dens * 1.75f) + 2.5f
        val shadowBand = if (shadowEnabled) {
            maxOf(minOf(minHalf * 0.36f, dens * 16.0f), minOf(minHalf * 0.24f, dens * 6.0f)) + 2.5f
        } else {
            0.0f
        }
        val rimBand = maxOf(edgeBand, shadowBand)
        val isCircle = edgeType == 2
        val isCapsule = !isCircle && cornerWeight < 1.99f && (cornerWeight > 0.01f || cornerRadiusPx <= 0.5f)
        if (isCapsule && rimBand > 0.30f * minHalf) {
            return false
        }
        val effRadius = if (isCircle || isCapsule) {
            minHalf
        } else {
            cornerRadiusPx.coerceIn(0.0f, minHalf)
        }
        val inset = ceil((rimBand + effRadius * 0.36f).toDouble()).toFloat()
        val innerW = width - 2.0f * inset
        val innerH = height - 2.0f * inset
        if (innerW < 24.0f || innerH < 24.0f) return false
        if (innerW * innerH < 0.25f * width * height) return false
        outLTRB[0] = inset
        outLTRB[1] = inset
        outLTRB[2] = width - inset
        outLTRB[3] = height - inset
        return true
    }
}
