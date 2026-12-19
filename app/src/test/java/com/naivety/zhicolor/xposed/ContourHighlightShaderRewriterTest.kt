package com.naivety.zhicolor.xposed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContourHighlightShaderRewriterTest {
    private val sampleVariant1 = """
        uniform int u_conerType;
        uniform float u_commonArray[12];
        uniform float u_shadow;
        uniform float u_edge;
        uniform float u_edgeArray[16];
        struct CommonDataRect{
            vec2 halfResolution;
            vec2 pos;
            vec2 halfSize;
            float coner;
            float weight;
            float preCalcMinC;
        };
        vec4 blendEdge(CommonDataRect rectData, vec4 color, float d){
            vec3 uRectLineColor = vec3(u_edgeArray[0], u_edgeArray[1], u_edgeArray[2]);
            return color;
        }
        vec4 main(vec2 fragCoord) {
            CommonDataRect rectData;
            rectData.halfResolution = vec2(u_commonArray[0], u_commonArray[1])*0.5;
            rectData.pos = vec2(fragCoord.x, u_commonArray[1]-fragCoord.y) - vec2(u_commonArray[2], u_commonArray[3]) - rectData.halfResolution;
            vec4 color = vec4(0.0);
            if(u_edge>0.5){
                color = blendEdge(rectData, color, 0.0);
            }
            return color;
        }
    """.trimIndent()

    private val sampleVariant2 = """
        uniform int u_cornerType;
        uniform float u_commonArray[12];
        uniform float u_edgeArray[20];
        struct CommonDataRect { float2 halfResolution; float2 pos; float2 halfSize; float coner; float weight; float preCalcMinC; };
        float4 blendEdge(CommonDataRect rectData, float4 color, float d) {
            return color;
        }
        half4 main(float2 fragCoord) {
            CommonDataRect rectData;
            rectData.pos = fragCoord - float2(u_commonArray[2], u_commonArray[3]) - rectData.halfResolution;
            return half4(blendEdge(rectData, float4(0.0), 0.0));
        }
    """.trimIndent()

    private val sampleVariant3 = """
        uniform float2 u_resolution;
        uniform float u_commonArray[12];
        uniform float u_edgeArray[20];
        struct CommonDataRect { float2 halfResolution; float2 pos; float2 halfSize; float coner; float weight; };
        void blendEdge(CommonDataRect rectData, inout half4 color, float d) {
            color = color;
        }
        half4 main(float2 fragCoord) {
            CommonDataRect rectData;
            rectData.pos = fragCoord.xy - float2(u_commonArray[2], u_commonArray[3]) - rectData.halfResolution;
            half4 col = half4(0.0);
            blendEdge(rectData, col, 0.0);
            return col;
        }
    """.trimIndent()

    private val sampleVariant4 = """
        uniform shader uniBDFBitmap;
        uniform float u_commonArray[8];
        uniform float u_edgeArray[16];
        struct CommonDataRect{
            float2 halfResolution;
            float2 pos;
            float2 halfSize;
            float coner;
            float weight;
        };
        half4 blendEdge(CommonDataRect rectData, half4 color, half4 rawColor, float d, float mix_c) {
            return color;
        }
        half4 main(float2 position) {
            CommonDataRect rectData;
            float2 coords = float2(position.x, u_commonArray[1]*2.0-position.y);
            rectData.pos = coords.xy - float2(u_commonArray[2], u_commonArray[3]);
            return blendEdge(rectData, half4(0.0), half4(0.0), 0.0, 1.0);
        }
    """.trimIndent()

    @Test fun rewritesAllFourColorOsVariantsWithValidAgslAndFallbackGate() {
        val r1 = ContourHighlightShaderRewriter.rewriteIfContourStroke(sampleVariant1)
        val r2 = ContourHighlightShaderRewriter.rewriteIfContourStroke(sampleVariant2)
        val r3 = ContourHighlightShaderRewriter.rewriteIfContourStroke(sampleVariant3)
        val r4 = ContourHighlightShaderRewriter.rewriteIfContourStroke(sampleVariant4)

        assertNotNull(r1)
        assertNotNull(r2)
        assertNotNull(r3)
        assertNotNull(r4)

        for (rewritten in listOf(r1!!, r2!!, r3!!, r4!!)) {
            assertTrue(rewritten.contains("uniform float4 u_zhiLight1;"))
            assertTrue(rewritten.contains("uniform float4 u_zhiLight2;"))
            assertTrue(rewritten.contains("uniform float4 u_zhiLight3;"))
            assertTrue(rewritten.contains("float2 zhiOutwardNormal("))
            assertTrue(rewritten.contains("float2 zhiIosRimHeights("))
            assertTrue(rewritten.contains("float zhiHighlightLobe("))
            assertTrue(rewritten.contains("float2 zhiColorOsDynamicPoles("))
            assertTrue(rewritten.contains("if (u_zhiLight2.w > 0.5) {"))
            assertTrue(rewritten.contains("if (u_zhiLight3.x < 1.5) {"))
            assertFalse(rewritten.contains("fwidth"))
            assertFalse(rewritten.contains("dFdx"))
            assertFalse(rewritten.contains("dFdy"))
            assertFalse(rewritten.contains("discard"))
            assertFalse(rewritten.contains("0.0h"))
            // Rewriting an already rewritten shader must be idempotent/no-op
            assertNull(ContourHighlightShaderRewriter.rewriteIfContourStroke(rewritten))
        }

        // Variant 1 promotes shadow-only u_edge gate, synthesizes fallback stroke params, and normalizes squircle weight
        assertTrue(r1.contains("if ((u_edge > 0.5) || (u_zhiLight2.w > 0.5 && u_shadow > 0.5))"))
        assertTrue(r1.contains("float zhiFallbackW = max(u_zhiLight3.y, 1.0) * 1.15;"))
        assertTrue(r1.contains("float zhiNormWeight = (rectData.weight >= 1.99)"))

        // Variants 1 & 4 flip Y (Y-up coords), Variants 2 & 3 preserve Y-down
        assertEquals(-1.0f, ContourHighlightShaderRewriter.detectYSign(sampleVariant1), 1e-4f)
        assertEquals(1.0f, ContourHighlightShaderRewriter.detectYSign(sampleVariant2), 1e-4f)
        assertEquals(1.0f, ContourHighlightShaderRewriter.detectYSign(sampleVariant3), 1e-4f)
        assertEquals(-1.0f, ContourHighlightShaderRewriter.detectYSign(sampleVariant4), 1e-4f)
        assertTrue(r1.contains("zhiNorm.y * -1.0"))
        assertTrue(r4.contains("zhiNorm.y * -1.0"))
        assertTrue(r2.contains("zhiNorm.y * 1.0"))
        assertTrue(r3.contains("zhiNorm.y * 1.0"))

        // Variant 2 reads width+offset u_edgeArray[10..11], Variant 3 outputs straight alpha, Variant 4 blends additively/spec
        assertTrue(r2.contains("float2(u_edgeArray[10], u_edgeArray[11])"))
        assertTrue(r2.contains("float2 zhiNear = float2(zhiRawNear.x, zhiRawNear.x + zhiRawNear.y);"))
        assertTrue(r3.contains("color = half4(half3(zhiSpecCol), half(zhiHiA));"))
        assertTrue(r4.contains("max(zhiAlpha.x, zhiAlpha.y) * zhiMixC"))
        assertTrue(r4.contains("float3 glassSpec = mix(zhiSpecCol, clamp(rawRgb + float3(0.42), 0.0, 1.0), gray * 0.28);"))
    }

    @Test fun ignoresNonContourShadersAndExposesDualSchemeOverlayShader() {
        assertNull(ContourHighlightShaderRewriter.rewriteIfContourStroke("half4 main(float2 c){return half4(0.0);}"))
        val overlay = ContourHighlightShaderRewriter.OVERLAY_AGSL_SHADER
        assertTrue(overlay.contains("uniform float2 uResolution;"))
        assertTrue(overlay.contains("uniform float4 uCornerParams;"))
        assertTrue(overlay.contains("uniform float4 uLight1;"))
        assertTrue(overlay.contains("uniform float4 uLight2;"))
        assertTrue(overlay.contains("uniform float4 uLight3;"))
        assertTrue(overlay.contains("uniform float4 uLineColor;"))
        assertTrue(overlay.contains("if (uLight3.x < 1.5)"))
        assertTrue(overlay.contains("zhiIosRimHeights("))
        assertTrue(overlay.contains("half4 main(float2 fragCoord)"))
        assertFalse(overlay.contains("fwidth"))
        assertFalse(overlay.contains("0.0h"))
    }

    @Test fun rewritesLauncherGradientStrokeColorWithRatioVariant() {
        val launcherSample = """
            layout(color) uniform half4 u_color;
            uniform float u_width;
            uniform float u_corner;
            uniform float u_weight;
            uniform float u_ratio;
            uniform float2 u_size;
            uniform float2 u_padding;
            uniform float u_nearLineWidth;
            uniform float u_farLineWidth;
            uniform float u_nearLineAlpha;
            uniform float u_farLineAlpha;
            uniform float2 u_nearLineFadeToSides;
            uniform float2 u_farLineFadeToSides;
            uniform float2 u_nearLineFadeTowardsCenter;
            uniform float2 u_farLineFadeTowardsCenter;
            half4 gradientStrokeColorWithRatio(float2 fragCoord) {
                float ratio = u_ratio;
                float2 rectSize = u_size - u_padding * 2.0;
                float2 halfSize = rectSize / 2.0;
                float2 pos = fragCoord - u_size / 2.0;
                float corner = min(u_corner, min(halfSize.x, halfSize.y));
                float rectSdf = 0.0;
                float lineNearAlpha = u_nearLineAlpha;
                float lineFarAlpha = u_farLineAlpha;
                float3 nearLineFadeTowardsCenter = float3(0.0);
                float3 farLineFadeTowardsCenter = float3(0.0);
                float lineNearSdf = smoothstep(0., nearLineFadeTowardsCenter.x, rectSdf);
                float lineFarSdf = smoothstep(0., farLineFadeTowardsCenter.x, rectSdf);
                float lineAlpha = clamp(lineNearAlpha + lineFarAlpha, 0.0, 1.0) * smoothstep(0.0, -1.5, rectSdf);
                return half4(u_color.xyz * lineAlpha, lineAlpha);
            }
            half4 main(float2 fragCoord) {
                return gradientStrokeColorWithRatio(fragCoord);
            }
        """.trimIndent()

        val result = ContourHighlightShaderRewriter.rewriteWithMetadata(launcherSample)
        assertNotNull(result)
        assertEquals(ContourHighlightShaderRewriter.BlendEdgeVariant.LAUNCHER_GRADIENT_STROKE, result!!.variant)
        assertEquals(1.0f, result.ySign, 1e-4f)
        val rewritten = result.source
        assertTrue(rewritten.contains("uniform float4 u_zhiLight1;"))
        assertTrue(rewritten.contains("uniform float4 u_zhiLight2;"))
        assertTrue(rewritten.contains("uniform float4 u_zhiLight3;"))
        assertTrue(rewritten.contains("fract(u_ratio - u_zhiLight3.z)"))
        assertTrue(rewritten.contains("if (u_zhiLight3.x < 1.5)"))
        assertTrue(rewritten.contains("zhiIosRimHeights("))
        assertTrue(rewritten.contains("float zhiNormWeight = (u_weight >= 1.99) ? u_weight : (2.0 + clamp(u_weight, 0.0, 1.0) * 1.5);"))
        assertTrue(rewritten.contains("zhiOutwardNormal(pos, halfSize, corner, zhiNormWeight)"))
        assertTrue(rewritten.contains("return half4(half3(zhiSpecCol * zhiHiA), half(zhiHiA));"))
        assertFalse(rewritten.contains("fwidth"))
        assertFalse(rewritten.contains("discard"))
        assertFalse(rewritten.contains("0.0h"))
        assertNull(ContourHighlightShaderRewriter.rewriteIfContourStroke(rewritten))
    }

    @Test fun rewritesPosteffectBlurBaseWithoutStrokeVariantWithRoundedCornerGuard() {
        val baseBlurSample = """
            uniform shader uniBDFBitmap;
            uniform float u_commonArray[8];
            struct CommonDataRect {
                float2 halfResolution;
                float2 pos;
                float2 halfSize;
                float coner;
                float weight;
            };
            struct ShapeResult { float sdf; float mix_c; };
            half4 main(float2 position) {
                half4 outputCol = uniBDFBitmap.eval(position);
                half4 rawCol = outputCol;
                float2 coords = float2(position.x, u_commonArray[1]*2.0-position.y);
                CommonDataRect rectData;
                rectData.pos = coords.xy - float2(u_commonArray[2], u_commonArray[3]);
                rectData.halfSize = float2(u_commonArray[4], u_commonArray[5]);
                rectData.coner = u_commonArray[6];
                rectData.weight = u_commonArray[7];
                ShapeResult shapeResult = ShapeResult(-1.0, 1.0);
                float shape = smoothstep(0.0, -1.5, shapeResult.sdf) * shapeResult.mix_c;
                if (shape < 1e-6) {
                    return half4(0.0);
                }
                return outputCol*shape;
            }
        """.trimIndent()

        val result = ContourHighlightShaderRewriter.rewriteWithMetadata(baseBlurSample)
        assertNotNull(result)
        assertEquals(
            ContourHighlightShaderRewriter.BlendEdgeVariant.POSTEFFECT_BLUR_BASE_NO_STROKE,
            result!!.variant,
        )
        assertEquals(-1.0f, result.ySign, 1e-4f)
        val rewritten = result.source
        assertTrue(rewritten.contains("uniform float4 u_zhiLight1;"))
        assertTrue(rewritten.contains("uniform float4 u_zhiLight2;"))
        assertTrue(rewritten.contains("uniform float4 u_zhiLight3;"))
        assertTrue(rewritten.contains("half4 zhiPosteffectBaseRim("))
        assertTrue(rewritten.contains("float zhiNormWeight = (useCapsuleWeight > 0.5 || rectData.weight >= 1.99)"))
        assertTrue(rewritten.contains("if (u_zhiLight2.w > 0.5 && rectData.coner > 1.0)"))
        assertTrue(rewritten.contains("outputCol = zhiPosteffectBaseRim(rectData, outputCol, rawCol, shapeResult.sdf, shapeResult.mix_c, 0.0);"))
        assertFalse(rewritten.contains("fwidth"))
        assertFalse(rewritten.contains("dFdx"))
        assertFalse(rewritten.contains("dFdy"))
        assertFalse(rewritten.contains("discard"))
        assertFalse(rewritten.contains("0.0h"))
        assertNull(ContourHighlightShaderRewriter.rewriteIfContourStroke(rewritten))
    }

    @Test fun preservesRawCapsuleWeightOnlyWhenSmoothSdfIsPresent() {
        val capsuleSample = sampleVariant1 + "\nfloat smoothSDF_D(vec2 p) { return 0.0; }"
        val rewritten = ContourHighlightShaderRewriter.rewriteIfContourStroke(capsuleSample)
        assertNotNull(rewritten)
        assertFalse(rewritten!!.contains("zhiNormWeight"))
        assertTrue(rewritten.contains("zhiOutwardNormal(rectData.pos, rectData.halfSize, rectData.coner, rectData.weight)"))
    }

    @Test fun rewritesBlendShadowColorBeforeBlendEdgeAndMainAcrossAllFamilies() {
        val multiLightWithShadow = """
            uniform float u_commonArray[12];
            uniform float u_edgeArray[20];
            uniform float u_shadowArray[16];
            struct CommonDataRect { float2 halfResolution; float2 pos; float2 halfSize; float coner; float weight; float preCalcMinC; };
            float4 blendShadowColor(CommonDataRect rectData, float4 color, float d, float2 fragCoord) {
                float2 uFadeAlpha = float2(u_shadowArray[0], u_shadowArray[1]);
                float3 uFadeInColor = float3(u_shadowArray[2], u_shadowArray[3], u_shadowArray[4]);
                float uFadeIn = u_shadowArray[5];
                float2 uFadeOffset = float2(u_shadowArray[6], u_shadowArray[7]);
                float2 uFadeScale = float2(u_shadowArray[8], u_shadowArray[9]);
                return color;
            }
            float4 blendEdge(CommonDataRect rectData, float4 color, float d) {
                return color;
            }
            half4 main(float2 fragCoord) {
                CommonDataRect rectData;
                rectData.pos = fragCoord - float2(u_commonArray[2], u_commonArray[3]) - rectData.halfResolution;
                return half4(blendEdge(rectData, blendShadowColor(rectData, float4(0.0), 0.0, fragCoord), 0.0));
            }
        """.trimIndent()

        val posteffectWithShadowNoEdge = """
            uniform shader uniBDFBitmap;
            uniform float u_commonArray[8];
            uniform float u_shadowArray[16];
            struct CommonDataRect { float2 halfResolution; float2 pos; float2 halfSize; float coner; float weight; };
            struct ShapeResult { float sdf; float mix_c; };
            half4 blendShadowColor(float2 coords, CommonDataRect rectData, half4 color, float d, float mix_c) {
                float uFadeIn = u_shadowArray[6];
                float2 uFadeOffset = float2(u_shadowArray[7], u_shadowArray[8]);
                float2 uFadeScale = float2(u_shadowArray[9], u_shadowArray[10]);
                return color;
            }
            half4 main(float2 position) {
                half4 outputCol = uniBDFBitmap.eval(position);
                float2 coords = float2(position.x, u_commonArray[1]*2.0-position.y);
                CommonDataRect rectData;
                rectData.pos = coords.xy - float2(u_commonArray[2], u_commonArray[3]);
                rectData.halfSize = float2(u_commonArray[4], u_commonArray[5]);
                rectData.coner = u_commonArray[6];
                rectData.weight = u_commonArray[7];
                ShapeResult shapeResult = ShapeResult(-1.0, 1.0);
                float shape = 1.0;
                outputCol = blendShadowColor(coords, rectData, outputCol, shapeResult.sdf, shapeResult.mix_c);
                return outputCol*shape;
            }
        """.trimIndent()

        val shadowEdgeWithShadow = """
            uniform float u_commonArray[12];
            uniform float u_edge;
            uniform float u_shadow;
            uniform float u_edgeArray[16];
            uniform float u_shadowArray[16];
            struct CommonDataRect { vec2 halfResolution; vec2 pos; vec2 halfSize; float coner; float weight; };
            vec4 blendShadowColor(CommonDataRect rectData, vec4 color, float d, vec2 fragCoord){
                float uFadeIn = u_shadowArray[6];
                vec2 uFadeOffset = vec2(u_shadowArray[7], u_shadowArray[8]);
                vec2 uFadeScale = vec2(u_shadowArray[9], u_shadowArray[10]);
                return color;
            }
            vec4 blendEdge(CommonDataRect rectData, vec4 color, float d){
                return color;
            }
            vec4 main(vec2 fragCoord) {
                CommonDataRect rectData;
                rectData.pos = vec2(fragCoord.x, u_commonArray[1]-fragCoord.y) - vec2(u_commonArray[2], u_commonArray[3]);
                vec4 color = vec4(0.0);
                if(u_shadow>0.5){ color = blendShadowColor(rectData, color, 0.0, fragCoord); }
                if(u_edge>0.5){ color = blendEdge(rectData, color, 0.0); }
                return color;
            }
        """.trimIndent()

        val standaloneShadowOnly = """
            uniform float u_commonArray[8];
            uniform float u_shadowArray[16];
            struct CommonDataRect { float2 pos; float2 halfSize; float coner; float weight; };
            half4 blendShadowColor(CommonDataRect rectData, half4 color, float d, float2 fragCoord) {
                float uFadeIn = u_shadowArray[6];
                float2 uFadeOffset = float2(u_shadowArray[7], u_shadowArray[8]);
                float2 uFadeScale = float2(u_shadowArray[9], u_shadowArray[10]);
                return color;
            }
            half4 main(float2 fragCoord) {
                CommonDataRect rectData;
                return blendShadowColor(rectData, half4(0.0), 0.0, fragCoord);
            }
        """.trimIndent()

        val rMulti = ContourHighlightShaderRewriter.rewriteWithMetadata(multiLightWithShadow)!!
        val rPost = ContourHighlightShaderRewriter.rewriteWithMetadata(posteffectWithShadowNoEdge)!!
        val rEdge = ContourHighlightShaderRewriter.rewriteWithMetadata(shadowEdgeWithShadow)!!
        val rShadowOnly = ContourHighlightShaderRewriter.rewriteWithMetadata(standaloneShadowOnly)!!

        assertEquals(ContourHighlightShaderRewriter.BlendEdgeVariant.FLOAT4_GRADIENT, rMulti.variant)
        assertEquals(1.0f, rMulti.ySign, 1e-4f)
        assertEquals(ContourHighlightShaderRewriter.BlendEdgeVariant.POSTEFFECT_BLUR_BASE_NO_STROKE, rPost.variant)
        assertEquals(-1.0f, rPost.ySign, 1e-4f)
        assertEquals(ContourHighlightShaderRewriter.BlendEdgeVariant.VEC4_BASIC, rEdge.variant)
        assertEquals(-1.0f, rEdge.ySign, 1e-4f)
        assertEquals(ContourHighlightShaderRewriter.BlendEdgeVariant.SHADOW_ONLY, rShadowOnly.variant)
        assertEquals(1.0f, rShadowOnly.ySign, 1e-4f)

        for ((res, expectedYSign) in listOf(rMulti to "1.0", rPost to "-1.0", rEdge to "-1.0", rShadowOnly to "1.0")) {
            val s = res.source
            val helperIdx = s.indexOf("float zhiFlowingInnerGlowAlpha(")
            val shadowFnIdx = s.indexOf("blendShadowColor(")
            assertTrue("Helper must precede blendShadowColor", helperIdx in 0 until shadowFnIdx)
            assertTrue(s.contains("zhiFlowingInnerGlowAlpha("))
            assertTrue(s.contains("$expectedYSign,"))
            assertFalse(s.contains("fwidth"))
            assertFalse(s.contains("dFdx"))
            assertFalse(s.contains("dFdy"))
            assertFalse(s.contains("discard"))
            assertFalse(s.contains("0.0h"))
            assertNull(ContourHighlightShaderRewriter.rewriteIfContourStroke(s))
        }
        // MultiLight uses 0.0 pow flag and u_edgeArray[16]; PostEffect & SHADOW_ONLY omit undeclared u_edgeArray
        assertTrue(rMulti.source.contains("0.0, u_edgeArray[16], 1.0,"))
        assertTrue(rMulti.source.contains("float3(u_shadowArray[2], u_shadowArray[3], u_shadowArray[4])"))
        assertFalse(rPost.source.contains("u_edgeArray"))
        assertTrue(rPost.source.contains("clamp(mix_c, 0.0, 1.0)"))
        assertFalse(rShadowOnly.source.contains("u_edgeArray"))
        assertTrue(rEdge.source.contains("((u_edge > 0.5 && max(u_edgeArray[7], u_edgeArray[8]) > 0.001) ? u_edgeArray[13] : -0.125)"))
        // Engine B overlay shader supports uShadowParams flowing inner glow cleanly
        val ov = ContourHighlightShaderRewriter.OVERLAY_AGSL_SHADER
        assertTrue(ov.contains("uniform float4 uShadowParams;"))
        assertTrue(ov.contains("zhiFlowingInnerGlowAlpha("))
        assertFalse(ov.contains("0.0h"))
    }

    @Test fun rewrittenAndOverlayShadersContainEarlyInteriorBailoutsAndSafeHollowClipInsets() {
        val r4 = ContourHighlightShaderRewriter.rewriteIfContourStroke(sampleVariant4)!!
        assertTrue(r4.contains("if (lineAlpha <= 0.001) return color;"))
        val earlyOutIdx = r4.indexOf("if (zhiDist < -1.25 || zhiDist > zhiHeights.x + 1.25)")
        val normalIdx = r4.indexOf("zhiOutwardNormal(", startIndex = r4.indexOf("blendEdge("))
        assertTrue("Style 1 distance guard must precede zhiOutwardNormal", earlyOutIdx in 0 until normalIdx)

        val ov = ContourHighlightShaderRewriter.OVERLAY_AGSL_SHADER
        val roundRectBody = ov.substring(ov.indexOf("float zhiOvRoundRect("), ov.indexOf("float zhiOvEvalSdf("))
        val qCheckIdx = roundRectBody.indexOf("if (q.x > 0.0 && q.y > 0.0)")
        val lpCallIdx = roundRectBody.indexOf("zhiOvLpNorm(")
        assertTrue("zhiOvLpNorm must be guarded inside corner quadrant", qCheckIdx in 0 until lpCallIdx)
        assertTrue(ov.contains("if (dist > max(maxEdgeBand, maxShadowBand)) return half4(0.0);"))

        val out = FloatArray(4)
        // Tiny pill returns false (hollowing not worthwhile).
        assertFalse(
            ContourHighlightShaderRewriter.computeOverlayHollowClipInsets(
                width = 48f,
                height = 48f,
                cornerRadiusPx = 24f,
                cornerWeight = 2f,
                edgeType = 2,
                lineWidthPx = 4f,
                density = 3f,
                shadowEnabled = false,
                outLTRB = out,
            ),
        )

        // Validate every sampled perimeter point on the clip-out box is deeper than active rim depth.
        fun smoothAbs(x: Float) = kotlin.math.sqrt(x * x + 1.0f)
        fun smoothMax(a: Float, b: Float, k: Float): Float {
            val d = a - b
            return 0.5f * (a + b + kotlin.math.sqrt(d * d + k * k))
        }
        fun evalOvSdf(
            px: Float,
            py: Float,
            w: Float,
            h: Float,
            r: Float,
            weight: Float,
            edgeType: Int,
        ): Float {
            val hx = w * 0.5f
            val hy = h * 0.5f
            if (edgeType == 2) {
                return kotlin.math.hypot(px, py) - minOf(hx, hy)
            }
            if (weight < 1.99f && (weight > 0.01f || r <= 0.5f)) {
                val vertical = hx < hy
                val hsX = if (vertical) hy else hx
                val hsY = if (vertical) hx else hy
                val plX = if (vertical) py else px
                val plY = if (vertical) px else py
                val qx = smoothAbs(plX)
                val qy = smoothAbs(plY)
                val a = maxOf(hsX - hsY, 0.0f)
                val scale = hsY * 0.0125f
                val kMax = 26.6f * scale
                val xBand = 70.0f * scale
                val yBand = 60.0f * scale
                val s = qx - a
                val xHard = maxOf(s, 0.0f)
                val xSoft = if (kMax > 0.0f) smoothMax(s, 0.0f, kMax) else xHard
                val tX = (kotlin.math.abs(s) / maxOf(xBand, 1e-3f)).coerceIn(0.0f, 1.0f)
                val wx = 1.0f - tX * tX * (3.0f - 2.0f * tX)
                val tY = ((qy - (hsY - maxOf(yBand, 1e-3f))) / maxOf(yBand, 1e-3f)).coerceIn(0.0f, 1.0f)
                val wy = tY * tY * (3.0f - 2.0f * tY)
                val wMix = (wx * wy).coerceIn(0.0f, 1.0f)
                val x = xHard + (xSoft - xHard) * wMix
                return kotlin.math.hypot(x, qy) - hsY
            }
            val rr = r.coerceIn(0.0f, minOf(hx, hy))
            val qx = kotlin.math.abs(px) - hx + rr
            val qy = kotlin.math.abs(py) - hy + rr
            return if (qx > 0.0f && qy > 0.0f) {
                val n = maxOf(weight, 2.0f).toDouble()
                val m = maxOf(qx, qy)
                if (m < 1e-6f) -rr else {
                    val ux = (qx / m).toDouble()
                    val uy = (qy / m).toDouble()
                    (m * Math.pow(Math.pow(ux, n) + Math.pow(uy, n), 1.0 / n)).toFloat() - rr
                }
            } else {
                maxOf(qx, qy) - rr
            }
        }

        data class ShapeCase(val w: Float, val h: Float, val r: Float, val weight: Float, val edgeType: Int, val shadow: Boolean)
        val cases = listOf(
            ShapeCase(1000f, 600f, 60f, 2.0f, 0, false),
            ShapeCase(1000f, 600f, 60f, 2.0f, 0, true),
            ShapeCase(960f, 420f, 72f, 3.2f, 0, true),
            ShapeCase(240f, 240f, 0f, 2.0f, 2, false),
            ShapeCase(720f, 140f, 0f, 1.0f, 1, false),
            ShapeCase(140f, 720f, 0f, 1.0f, 1, false),
        )
        val density = 3.0f
        val lineW = 4.0f
        for (c in cases) {
            assertTrue(
                "Expected hollow clip enabled for $c",
                ContourHighlightShaderRewriter.computeOverlayHollowClipInsets(
                    c.w, c.h, c.r, c.weight, c.edgeType, lineW, density, c.shadow, out,
                ),
            )
            val minHalf = minOf(c.w, c.h) * 0.5f
            val requiredBand = if (c.shadow) {
                maxOf(minOf(minHalf * 0.36f, density * 16.0f), minOf(minHalf * 0.24f, density * 6.0f)) + 1.5f
            } else {
                maxOf(lineW, density * 1.75f) + 1.5f
            }
            val steps = 40
            for (i in 0..steps) {
                val frac = i.toFloat() / steps.toFloat()
                val x = out[0] + (out[2] - out[0]) * frac
                val y = out[1] + (out[3] - out[1]) * frac
                val borderPoints = listOf(
                    x - c.w * 0.5f to out[1] - c.h * 0.5f,
                    x - c.w * 0.5f to out[3] - c.h * 0.5f,
                    out[0] - c.w * 0.5f to y - c.h * 0.5f,
                    out[2] - c.w * 0.5f to y - c.h * 0.5f,
                )
                for ((px, py) in borderPoints) {
                    val sdf = evalOvSdf(px, py, c.w, c.h, c.r, c.weight, c.edgeType)
                    assertTrue(
                        "Case $c clip boundary ($px,$py) had -sdf=${-sdf} < $requiredBand",
                        -sdf >= requiredBand,
                    )
                }
            }
        }
    }
}
