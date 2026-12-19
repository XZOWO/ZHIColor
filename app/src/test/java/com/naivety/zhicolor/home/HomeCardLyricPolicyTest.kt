package com.naivety.zhicolor.home

import com.naivety.zhicolor.bridge.HomeCardLyricBridge
import com.naivety.zhicolor.bridge.LyricWaitingDotsPolicy
import com.naivety.zhicolor.bridge.render.LyricTimingMode
import com.naivety.zhicolor.bridge.render.WordLine
import com.naivety.zhicolor.bridge.render.WordLyricModel
import com.naivety.zhicolor.bridge.render.WordRange
import com.naivety.zhicolor.lyrics.LyriconPayloadEncoder
import com.naivety.zhicolor.ui.theme.AdaptiveAccentPolicy
import io.github.proify.lyricon.lyric.model.LyricWord
import io.github.proify.lyricon.lyric.model.RichLyricLine
import io.github.proify.lyricon.lyric.model.Song
import java.io.BufferedInputStream
import java.io.DataInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeCardLyricPolicyTest {
    @Test
    fun resolveCardAlignmentMatchesLockscreenRules() {
        assertEquals(
            HomeCardLyricBridge.ALIGN_START,
            HomeCardPolicy.resolveCardAlignment(
                HomeCardLyricBridge.ALIGN_DEFAULT,
                HomeCardLyricBridge.ALIGN_START,
            ),
        )
        assertEquals(
            HomeCardLyricBridge.ALIGN_END,
            HomeCardPolicy.resolveCardAlignment(
                HomeCardLyricBridge.ALIGN_DEFAULT,
                HomeCardLyricBridge.ALIGN_END,
            ),
        )
        assertEquals(
            HomeCardLyricBridge.ALIGN_CENTER,
            HomeCardPolicy.resolveCardAlignment(
                HomeCardLyricBridge.ALIGN_DEFAULT,
                HomeCardLyricBridge.ALIGN_CENTER,
            ),
        )
        assertEquals(
            HomeCardLyricBridge.ALIGN_START,
            HomeCardPolicy.resolveCardAlignment(
                HomeCardLyricBridge.ALIGN_START,
                HomeCardLyricBridge.ALIGN_END,
            ),
        )
        assertEquals(
            HomeCardLyricBridge.ALIGN_END,
            HomeCardPolicy.resolveCardAlignment(
                HomeCardLyricBridge.ALIGN_END,
                HomeCardLyricBridge.ALIGN_START,
            ),
        )
    }

    @Test
    fun cardFontSizingIsLockscreenParityInPortraitAndClampedInCompactLandscape() {
        assertEquals(180, HomeCardPolicy.computeCardMainFontTenthsSp(160, compactLandscape = false))
        assertEquals(240, HomeCardPolicy.computeCardMainFontTenthsSp(240, compactLandscape = false))
        assertEquals(280, HomeCardPolicy.computeCardMainFontTenthsSp(280, compactLandscape = false))
        assertEquals(280, HomeCardPolicy.computeCardMainFontTenthsSp(320, compactLandscape = false))

        val landscapeMin = HomeCardPolicy.computeCardMainFontTenthsSp(180, compactLandscape = true)
        val landscapeMax = HomeCardPolicy.computeCardMainFontTenthsSp(280, compactLandscape = true)
        assertTrue(landscapeMin in 150..210)
        assertTrue(landscapeMax in 150..210)
        assertTrue(landscapeMax > landscapeMin)
    }

    @Test
    fun lightModeContrastCalibratesTextAndSuppressesGlowBehindDarkInk() {
        val darkColors = HomeCardPolicy.resolveReadableLyricColors(
            primaryColorHex = "#FFFFFF",
            glowColorHex = "#FFD68A",
            isDark = true,
        )
        assertEquals(0xFFFFFFFF.toInt(), darkColors.primaryArgb)
        assertEquals(0xFFFFFFFF.toInt(), darkColors.baseArgb)
        assertEquals(0xFFFFD68A.toInt(), darkColors.glowArgb)
        assertTrue(darkColors.glowAllowed)

        val lightFromWhite = HomeCardPolicy.resolveReadableLyricColors(
            primaryColorHex = "#FFFFFF",
            glowColorHex = "#FFD68A",
            isDark = false,
        )
        val lightSurfaceRef = 0xFFECEEF3.toInt()
        assertTrue(
            AdaptiveAccentPolicy.contrastRatio(lightFromWhite.primaryArgb, lightSurfaceRef) >= 3.5f,
        )
        assertEquals(0xFF181B20.toInt(), lightFromWhite.baseArgb)
        assertFalse(lightFromWhite.glowAllowed)

        val lightFromPastelAccent = HomeCardPolicy.resolveReadableLyricColors(
            primaryColorHex = "#B8DCFF",
            glowColorHex = "#7CC4FF",
            isDark = false,
        )
        assertTrue(
            AdaptiveAccentPolicy.contrastRatio(lightFromPastelAccent.primaryArgb, lightSurfaceRef) >= 3.5f,
        )
        assertEquals(0xFF181B20.toInt(), lightFromPastelAccent.baseArgb)
        assertFalse(lightFromPastelAccent.glowAllowed)

        val lightCustomDarkInk = HomeCardPolicy.resolveReadableLyricColors(
            primaryColorHex = "#1B2430",
            glowColorHex = "#4C6A92",
            isDark = false,
            cardBackdropLuminance = 0.62f,
        )
        assertEquals(0xFF1B2430.toInt(), lightCustomDarkInk.primaryArgb)
        assertEquals(0xFF181B20.toInt(), lightCustomDarkInk.baseArgb)
        assertFalse(lightCustomDarkInk.glowAllowed)

        // Dark / saturated cover backdrops in System Light Mode promote isDark = true, unlocking crisp white lyrics + glow.
        val darkCardFromWhite = HomeCardPolicy.resolveReadableLyricColors(
            primaryColorHex = "#FFFFFF",
            glowColorHex = "#FFD68A",
            isDark = true,
            cardBackdropLuminance = 0.08f,
        )
        assertEquals(0xFFFFFFFF.toInt(), darkCardFromWhite.primaryArgb)
        assertEquals(0xFFFFFFFF.toInt(), darkCardFromWhite.baseArgb)
        assertTrue(darkCardFromWhite.glowAllowed)

        val saturatedCardFromWhite = HomeCardPolicy.resolveReadableLyricColors(
            primaryColorHex = "#FFFFFF",
            glowColorHex = "#6CB8FF",
            isDark = true,
            cardBackdropLuminance = 0.24f,
        )
        assertEquals(0xFFFFFFFF.toInt(), saturatedCardFromWhite.primaryArgb)
        assertEquals(0xFFFFFFFF.toInt(), saturatedCardFromWhite.baseArgb)
        assertTrue(saturatedCardFromWhite.glowAllowed)

        // If user set dark custom ink and plays a dark cover, lift primary so it stays legible against dark glass.
        val darkCardLiftedCustomInk = HomeCardPolicy.resolveReadableLyricColors(
            primaryColorHex = "#1B2430",
            glowColorHex = "#FFD68A",
            isDark = true,
            cardBackdropLuminance = 0.08f,
        )
        assertTrue(
            AdaptiveAccentPolicy.contrastRatio(
                darkCardLiftedCustomInk.primaryArgb,
                HomeCardPolicy.effectiveCardSurfaceArgb(isDark = true, cardBackdropLuminance = 0.08f),
            ) >= 3.5f,
        )
        assertEquals(0xFFFFFFFF.toInt(), darkCardLiftedCustomInk.baseArgb)
    }

    @Test
    fun cardConfigPreservesFullLockscreenMotionFadeAndTranslationSettings() {
        val base = HomeCardLyricBridge.CardConfig.defaults()
        assertTrue(base.applePosition)
        assertTrue(base.verticalFadeEnabled)
        assertTrue(base.inactiveRowFadeEnabled)

        val customized = base.withMotionAndFade(
            HomeCardLyricBridge.MOTION_REDUCED,
            true,
            720,
            false,
            75,
            HomeCardLyricBridge.TRANSLATION_CURRENT_ONLY,
        ).withAlignment(HomeCardLyricBridge.ALIGN_END)

        assertEquals(HomeCardLyricBridge.MOTION_REDUCED, customized.motionMode)
        assertTrue(customized.verticalFadeEnabled)
        assertEquals(720, customized.verticalFadeLengthTenthsDp)
        assertFalse(customized.inactiveRowFadeEnabled)
        assertEquals(75, customized.inactiveRowFadePercent)
        assertEquals(HomeCardLyricBridge.TRANSLATION_CURRENT_ONLY, customized.translationDisplayMode)
        assertEquals(HomeCardLyricBridge.ALIGN_END, customized.alignment)
    }

    @Test
    fun shapedCoverTiltImpulseAndSpringMotionBehaveDeterministically() {
        val fallback = HomeCardPolicy.computeShapedCoverDp(0, 0)
        assertEquals(96f, fallback.widthDp, 0.001f)
        assertEquals(96f, fallback.heightDp, 0.001f)

        val wide = HomeCardPolicy.computeShapedCoverDp(1920, 1080)
        assertEquals(108f, wide.widthDp, 0.001f)
        assertTrue(wide.heightDp < wide.widthDp && wide.heightDp >= 64f)

        val tall = HomeCardPolicy.computeShapedCoverDp(900, 1600)
        assertEquals(108f, tall.heightDp, 0.001f)
        assertTrue(tall.widthDp < tall.heightDp && tall.widthDp >= 64f)

        val topLeftTilt = HomeCardPolicy.computeCardTiltImpulse(0f, 0f, 300f, 400f, 3f)
        assertTrue(topLeftTilt.rotationXDeg > 0f)
        assertTrue(topLeftTilt.rotationYDeg < 0f)
        assertTrue(topLeftTilt.pressScale < 1f)

        val (stiffness, damping) = HomeCardPolicy.springCoefficients(0.45f, 0.86f)
        val mid = HomeCardPolicy.evaluateSpring1D(0f, 0f, 1f, stiffness, damping, 0.12f)
        val settled = HomeCardPolicy.evaluateSpring1D(0f, 0f, 1f, stiffness, damping, 6.0f)
        assertTrue(mid.position > 0f && mid.moving)
        assertEquals(1f, settled.position, 0.001f)
        assertFalse(settled.moving)
    }

    @Test
    fun cardBridgeInjectsChronologicalWaitingDotsIntoWordLyricModelAndOfficialLines() {
        val lineIntro = RichLyricLine(
            begin = 100L,
            end = 900L,
            text = "词：测试作词",
        )
        val line1 = RichLyricLine(
            begin = 1000L,
            end = 4000L,
            text = "First line",
            words = listOf(LyricWord(begin = 1000L, end = 4000L, text = "First line")),
        )
        val line2 = RichLyricLine(
            begin = 14500L,
            end = 18000L,
            text = "Second line",
            words = listOf(LyricWord(begin = 14500L, end = 18000L, text = "Second line")),
        )
        val line3 = RichLyricLine(
            begin = 18200L,
            end = 21000L,
            text = "Third line",
            words = listOf(LyricWord(begin = 18200L, end = 21000L, text = "Third line")),
        )
        val song = Song(
            id = "test-dots",
            name = "Test Song",
            artist = "Tester",
            lyrics = listOf(lineIntro, line1, line2, line3),
        )
        val encoded = LyriconPayloadEncoder.encode(song, "com.apple.android.music")!!
        val assembled = HomeCardLyricBridge.assembleCardModel(
            encoded,
            true,
            true,
            true,
        )
        val model = assembled.model!!
        val rows = assembled.rows
        assertTrue(rows.none { it.text.contains("测试作词") })
        assertEquals(model.lines.size, rows.size)
        assertEquals(model.lines.size, model.officialLines.size)

        val dotsIndex = rows.indexOfFirst { it.isWaitingDots }
        assertTrue(dotsIndex > 0)
        assertEquals(dotsIndex, model.indexOfLine(rows[dotsIndex]))
        assertSame(rows[dotsIndex], model.officialLines[dotsIndex])
        assertSame(rows[dotsIndex], LyricWaitingDotsPolicy.activeWaitingDotsLine(model, 7000L))
        assertEquals(dotsIndex, HomeCardLyricBridge.resolveFocusAnchorIndex(model, 7000L))

        val breakDotsFrame = HomeCardLyricBridge.previewDrawFrame(model, dotsIndex, 7000L)!!
        assertTrue(breakDotsFrame.focused)
        assertFalse(breakDotsFrame.active)

        val resumeIndex = rows.indexOfFirst { it.text == "Second line" }
        assertEquals(resumeIndex, HomeCardLyricBridge.resolveFocusAnchorIndex(model, 15000L))
        val resumeFrame = HomeCardLyricBridge.previewDrawFrame(model, resumeIndex, 15000L)!!
        assertTrue(resumeFrame.focused)
        assertTrue(resumeFrame.active)

        val dotsDisabled = HomeCardLyricBridge.assembleCardModel(
            encoded,
            true,
            true,
            true,
            false,
        )
        assertTrue(dotsDisabled.rows.none { it.isWaitingDots })
        assertTrue(dotsDisabled.model!!.officialLines.none { it.isWaitingDots })
    }

    @Test
    fun cardBridgePlacesIntroWaitingDotsAtIndexZeroBeforeProductionCredits() {
        val creditLyricist = RichLyricLine(
            begin = 0L,
            end = 1000L,
            text = "作词 : 林夕",
        )
        val creditComposer = RichLyricLine(
            begin = 1500L,
            end = 3000L,
            text = "作曲 : 陈辉阳",
        )
        val line1 = RichLyricLine(
            begin = 14000L,
            end = 18000L,
            text = "First sung line",
            words = listOf(LyricWord(begin = 14000L, end = 18000L, text = "First sung line")),
        )
        val song = Song(
            id = "test-intro-dots-before-credits",
            name = "Test Song",
            artist = "Tester",
            lyrics = listOf(creditLyricist, creditComposer, line1),
        )
        val encoded = LyriconPayloadEncoder.encode(song, "com.apple.android.music")!!
        val assembled = HomeCardLyricBridge.assembleCardModel(
            encoded,
            false,
            false,
            false,
            true,
        )
        val model = assembled.model!!
        val rows = assembled.rows
        assertEquals(4, rows.size)
        assertTrue(rows[0].isWaitingDots)
        assertEquals(0L, rows[0].timeMillis)
        assertEquals(14000L, rows[0].endTimeMillis)
        assertEquals("作词 : 林夕", rows[1].text)
        assertEquals("作曲 : 陈辉阳", rows[2].text)
        assertEquals("First sung line", rows[3].text)
        assertSame(rows[0], model.officialLines[0])
        assertEquals(0, HomeCardLyricBridge.resolveFocusAnchorIndex(model, 2000L))
    }

    @Test
    fun inAppDrawFrameMatchesLockscreenForPreSingAndDuetAlignment() {
        val w1 = WordLine(
            2000L,
            "Hello world",
            arrayListOf(WordRange(2000L, 0, 11, 5500L)),
            5500L,
            LyricTimingMode.WORD_TIMED,
        )
        w1.sourceAlignment = HomeCardLyricBridge.ALIGN_START
        w1.sourceAlignmentProvided = true

        val dots = WordLine.waitingDots(5500L, 14000L)
        dots.sourceAlignment = HomeCardLyricBridge.ALIGN_END
        dots.sourceAlignmentProvided = true

        val w2 = WordLine(
            14000L,
            "Reply duet",
            arrayListOf(WordRange(14000L, 0, 10, 18000L)),
            18000L,
            LyricTimingMode.WORD_TIMED,
        )
        w2.sourceAlignment = HomeCardLyricBridge.ALIGN_END
        w2.sourceAlignmentProvided = true

        val model = WordLyricModel().apply {
            lines.addAll(listOf(w1, dots, w2))
            officialLines.addAll(lines)
        }

        // Pre-sing before line 0: line 0 is visually focused while word progress is still inactive.
        assertEquals(0, HomeCardLyricBridge.resolveFocusAnchorIndex(model, 500L))
        val preSingFrame = HomeCardLyricBridge.previewDrawFrame(model, 0, 500L)
        assertNotNull(preSingFrame)
        assertTrue(preSingFrame!!.focused)
        assertFalse(preSingFrame.active)

        // Waiting dots inherit the upcoming duet alignment under ALIGN_DEFAULT.
        assertEquals(
            HomeCardLyricBridge.ALIGN_END,
            HomeCardPolicy.resolveCardAlignment(
                HomeCardLyricBridge.ALIGN_DEFAULT,
                model.lines[1].sourceAlignment,
            ),
        )
    }

    @Test
    fun inAppLyricClassesHaveZeroTransitiveReferencesToXposedOrSystemUiHooks() {
        val loader = HomeCardLyricBridge::class.java.classLoader!!
        val bridgePrefix = "com/naivety/zhicolor/bridge/"
        val forbiddenPrefixes = listOf(
            "com/naivety/zhicolor/bridge/LockscreenLyricsModule",
            "com/naivety/zhicolor/bridge/ZhiBridgeRuntime",
            "com/naivety/zhicolor/bridge/HookProceed",
            "io/github/libxposed/",
        )

        val queue = ArrayDeque<String>()
        queue.add("com/naivety/zhicolor/bridge/HomeCardLyricBridge")
        queue.add("com/naivety/zhicolor/bridge/InAppLyricViewportView")
        val visited = LinkedHashSet<String>()
        val violations = ArrayList<String>()

        while (queue.isNotEmpty()) {
            val internalName = queue.removeFirst()
            if (!visited.add(internalName)) continue
            val stream = loader.getResourceAsStream("$internalName.class")
                ?: error("Missing class resource on test classpath: $internalName.class")
            val (referencedClasses, allUtf8) = stream.use { input ->
                DataInputStream(BufferedInputStream(input)).use { data ->
                    val magic = data.readInt()
                    assertEquals("Invalid class magic for $internalName", 0xCAFEBABE.toInt(), magic)
                    data.readUnsignedShort() // minor
                    data.readUnsignedShort() // major
                    val cpCount = data.readUnsignedShort()
                    val utf8 = HashMap<Int, String>()
                    val classIndices = ArrayList<Int>()
                    var i = 1
                    while (i < cpCount) {
                        when (val tag = data.readUnsignedByte()) {
                            1 -> {
                                val bytes = ByteArray(data.readUnsignedShort())
                                data.readFully(bytes)
                                utf8[i] = String(bytes, Charsets.UTF_8)
                            }
                            7 -> classIndices += data.readUnsignedShort()
                            8, 16, 19, 20 -> data.readUnsignedShort()
                            3, 4, 9, 10, 11, 12, 17, 18 -> data.readInt()
                            5, 6 -> {
                                data.readLong()
                                i++
                            }
                            15 -> {
                                data.readByte()
                                data.readUnsignedShort()
                            }
                            else -> error("Unsupported constant pool tag $tag in $internalName")
                        }
                        i++
                    }
                    val classes = classIndices.mapNotNull { idx ->
                        val raw = utf8[idx]?.trimStart('[') ?: return@mapNotNull null
                        if (raw.startsWith("L") && raw.endsWith(";")) {
                            raw.substring(1, raw.length - 1)
                        } else {
                            raw
                        }
                    }
                    classes to utf8.values.toList()
                }
            }

            for (entry in allUtf8) {
                if (forbiddenPrefixes.any { entry.contains(it) }) {
                    violations += "$internalName utf8 -> $entry"
                }
            }
            for (ref in referencedClasses) {
                if (forbiddenPrefixes.any { ref.startsWith(it) }) {
                    violations += "$internalName class -> $ref"
                } else if (ref.startsWith(bridgePrefix) && !visited.contains(ref)) {
                    queue.add(ref)
                }
            }
        }

        assertTrue("Expected >= 50 reachable bridge classes, found ${visited.size}", visited.size >= 50)
        assertTrue("In-app lyric bytecode must not reference Xposed/SystemUI hooks: $violations", violations.isEmpty())
    }

    @Test
    fun seekBarGlowSpecMirrorsLockscreenGlowSettingsAndBrightness() {
        val warmGold = 0xFFFFD68A.toInt()
        val disabledByMedia = HomeCardPolicy.computeSeekBarGlowSpec(
            mediaEnabled = false,
            lyricGlowEnabled = true,
            glowIntensityPercent = 80,
            glowRadiusPercent = 18,
            paletteGlowArgb = warmGold,
            playing = true,
            dragging = false,
            isDark = true,
        )
        assertFalse(disabledByMedia.enabled)
        assertEquals(0, disabledByMedia.colorArgb)

        val disabledByToggle = HomeCardPolicy.computeSeekBarGlowSpec(
            mediaEnabled = true,
            lyricGlowEnabled = false,
            glowIntensityPercent = 80,
            glowRadiusPercent = 18,
            paletteGlowArgb = warmGold,
            playing = true,
            dragging = false,
            isDark = true,
        )
        assertFalse(disabledByToggle.enabled)

        val pausedDark = HomeCardPolicy.computeSeekBarGlowSpec(
            mediaEnabled = true,
            lyricGlowEnabled = true,
            glowIntensityPercent = 70,
            glowRadiusPercent = 16,
            paletteGlowArgb = warmGold,
            playing = false,
            dragging = false,
            isDark = true,
        )
        val playingDark = HomeCardPolicy.computeSeekBarGlowSpec(
            mediaEnabled = true,
            lyricGlowEnabled = true,
            glowIntensityPercent = 70,
            glowRadiusPercent = 16,
            paletteGlowArgb = warmGold,
            playing = true,
            dragging = false,
            isDark = true,
        )
        val draggingDark = HomeCardPolicy.computeSeekBarGlowSpec(
            mediaEnabled = true,
            lyricGlowEnabled = true,
            glowIntensityPercent = 70,
            glowRadiusPercent = 16,
            paletteGlowArgb = warmGold,
            playing = true,
            dragging = true,
            isDark = true,
        )
        assertTrue(pausedDark.enabled && playingDark.enabled && draggingDark.enabled)
        assertEquals(warmGold, playingDark.colorArgb)
        assertTrue(playingDark.alpha > pausedDark.alpha)
        assertTrue(draggingDark.alpha > playingDark.alpha)
        assertTrue(playingDark.radiusDp > pausedDark.radiusDp)
        assertTrue(draggingDark.radiusDp > playingDark.radiusDp)

        val largerRadiusDark = HomeCardPolicy.computeSeekBarGlowSpec(
            mediaEnabled = true,
            lyricGlowEnabled = true,
            glowIntensityPercent = 70,
            glowRadiusPercent = 24,
            paletteGlowArgb = warmGold,
            playing = true,
            dragging = false,
            isDark = true,
        )
        assertTrue(largerRadiusDark.radiusDp > playingDark.radiusDp)

        val dimLightCard = HomeCardPolicy.computeSeekBarGlowSpec(
            mediaEnabled = true,
            lyricGlowEnabled = true,
            glowIntensityPercent = 80,
            glowRadiusPercent = 18,
            paletteGlowArgb = warmGold,
            playing = true,
            dragging = false,
            isDark = false,
            cardBackdropLuminance = 0.25f,
        )
        val brightLightCard = HomeCardPolicy.computeSeekBarGlowSpec(
            mediaEnabled = true,
            lyricGlowEnabled = true,
            glowIntensityPercent = 80,
            glowRadiusPercent = 18,
            paletteGlowArgb = warmGold,
            playing = true,
            dragging = false,
            isDark = false,
            cardBackdropLuminance = 0.92f,
        )
        assertTrue(brightLightCard.alpha < dimLightCard.alpha)
        assertTrue(dimLightCard.alpha < playingDark.alpha)
    }

    @Test
    fun skipRelayStateTransitionsSeamlesslyBetweenRestingPairs() {
        val start = HomeCardPolicy.computeSkipRelayState(0f)
        assertEquals(-0.24f, start.advancingOffsetNorm, 1e-4f)
        assertEquals(0.24f, start.exitingOffsetNorm, 1e-4f)
        assertEquals(1f, start.exitingScale, 1e-4f)
        assertEquals(1f, start.exitingAlpha, 1e-4f)
        assertEquals(0f, start.emergingScale, 1e-4f)
        assertEquals(0f, start.emergingAlpha, 1e-4f)

        val mid = HomeCardPolicy.computeSkipRelayState(0.5f)
        assertEquals(0f, mid.advancingOffsetNorm, 1e-4f)
        assertTrue(mid.exitingAlpha <= 0.01f)
        assertTrue(mid.emergingAlpha > 0.8f)

        val end = HomeCardPolicy.computeSkipRelayState(1f)
        assertEquals(0.24f, end.advancingOffsetNorm, 1e-4f)
        assertEquals(-0.24f, end.emergingOffsetNorm, 1e-4f)
        assertEquals(1f, end.emergingScale, 1e-4f)
        assertEquals(1f, end.emergingAlpha, 1e-4f)
        assertEquals(0f, end.exitingScale, 1e-4f)
        assertEquals(0f, end.exitingAlpha, 1e-4f)

        val overshoot = HomeCardPolicy.computeSkipRelayState(1.073f)
        assertTrue(overshoot.advancingOffsetNorm > end.advancingOffsetNorm)
        assertTrue(overshoot.emergingOffsetNorm > end.emergingOffsetNorm)
        assertEquals(1f, overshoot.emergingScale, 1e-4f)
        assertEquals(1f, overshoot.emergingAlpha, 1e-4f)
    }

    @Test
    fun asyncTrackSwitchHoldsPreviousPositionUntilMatchingModelReady() {
        val keyA = HomeCardPolicy.resolveCardTrackKey(
            playerPackage = "com.apple.android.music",
            title = "Track A",
            artist = "Artist A",
            songId = "id-a",
            songName = "Track A",
        )
        val plainKeyB = HomeCardPolicy.resolveCardTrackKey(
            playerPackage = "com.apple.android.music",
            title = "Track B",
            artist = "Artist B",
            songId = null,
            songName = null,
        )
        assertTrue(keyA.isNotEmpty() && plainKeyB.isNotEmpty())
        assertFalse(keyA == plainKeyB)
        assertEquals(
            "",
            HomeCardPolicy.resolveCardTrackKey(
                playerPackage = "",
                title = null,
                artist = null,
                songId = null,
                songName = null,
            ),
        )

        // While the async model for B is still building, assembledTrackKey remains A -> hold position!
        assertTrue(
            HomeCardPolicy.shouldHoldPreviousViewportPosition(
                modelReady = false,
                assembledTrackKey = keyA,
                targetTrackKey = plainKeyB,
            ),
        )
        // Initial empty viewport has no prior song to hold.
        assertFalse(
            HomeCardPolicy.shouldHoldPreviousViewportPosition(
                modelReady = false,
                assembledTrackKey = "",
                targetTrackKey = keyA,
            ),
        )
        // Once model B arrives atomically with trackKey B, stop holding immediately.
        assertFalse(
            HomeCardPolicy.shouldHoldPreviousViewportPosition(
                modelReady = true,
                assembledTrackKey = plainKeyB,
                targetTrackKey = plainKeyB,
            ),
        )
    }

    @Test
    fun canonicalTrackKeyStaysStableAcrossSongIdAndStageShowsDotsBeforeTimeout() {
        val initialKey = HomeCardPolicy.resolveCardTrackKey(
            playerPackage = "com.apple.android.music",
            title = "去年夏天",
            artist = "王大毛",
            songId = null,
            songName = null,
        )
        val populatedKey = HomeCardPolicy.resolveCardTrackKey(
            playerPackage = "com.apple.android.music",
            title = "去年夏天",
            artist = "王大毛",
            songId = "am-123",
            songName = "去年夏天",
        )
        assertEquals(initialKey, populatedKey)

        // Initial Compose attach with already-available lyrics skips loading dots during the ~2ms build.
        val tabSwitchStage = HomeCardPolicy.resolveCardLyricStage(
            mediaAvailable = true,
            targetTrackKey = populatedKey,
            assembledTrackKey = "",
            assembledHasRows = false,
            hasCandidateInput = true,
            loadingTimedOut = false,
            initialBuildPending = true,
        )
        assertFalse(tabSwitchStage.showLoadingDots)
        assertFalse(tabSwitchStage.showNoLyricsNotice)
        assertFalse(tabSwitchStage.shouldBindAssembledModel)

        // Active track switch while awaiting Lyricon lyrics shows centered loading dots immediately.
        val loadingStage = HomeCardPolicy.resolveCardLyricStage(
            mediaAvailable = true,
            targetTrackKey = populatedKey,
            assembledTrackKey = "com.apple.android.music|old|artist",
            assembledHasRows = true,
            hasCandidateInput = false,
            loadingTimedOut = false,
            initialBuildPending = false,
        )
        assertTrue(loadingStage.showLoadingDots)
        assertFalse(loadingStage.showNoLyricsNotice)
        assertFalse(loadingStage.shouldBindAssembledModel)

        // After loading timeout with still no lyrics, reveal empty notice cleanly.
        val timedOutStage = HomeCardPolicy.resolveCardLyricStage(
            mediaAvailable = true,
            targetTrackKey = populatedKey,
            assembledTrackKey = "com.apple.android.music|old|artist",
            assembledHasRows = true,
            hasCandidateInput = false,
            loadingTimedOut = true,
            initialBuildPending = false,
        )
        assertFalse(timedOutStage.showLoadingDots)
        assertTrue(timedOutStage.showNoLyricsNotice)
        assertFalse(timedOutStage.shouldBindAssembledModel)

        // Once matching lyrics arrive (even after timeout), bind assembled model immediately.
        val readyStage = HomeCardPolicy.resolveCardLyricStage(
            mediaAvailable = true,
            targetTrackKey = populatedKey,
            assembledTrackKey = populatedKey,
            assembledHasRows = true,
            hasCandidateInput = true,
            loadingTimedOut = true,
            initialBuildPending = false,
        )
        assertFalse(readyStage.showLoadingDots)
        assertFalse(readyStage.showNoLyricsNotice)
        assertTrue(readyStage.shouldBindAssembledModel)
    }

    @Test
    fun resumeSyncingUsesCenteredLoadingDotsEvenWhenPriorModelIsCached() {
        val trackKey = HomeCardPolicy.resolveCardTrackKey(
            playerPackage = "com.apple.android.music",
            title = "Deadman",
            artist = "蔡徐坤",
            songId = "song-1",
            songName = "Deadman",
        )
        val resumingStage = HomeCardPolicy.resolveCardLyricStage(
            mediaAvailable = true,
            targetTrackKey = trackKey,
            assembledTrackKey = trackKey,
            assembledHasRows = true,
            hasCandidateInput = true,
            loadingTimedOut = false,
            initialBuildPending = false,
            resumeSyncing = true,
        )
        assertTrue(resumingStage.showLoadingDots)
        assertFalse(resumingStage.showNoLyricsNotice)
        assertFalse(resumingStage.shouldBindAssembledModel)

        // When no media is active, resumeSyncing never shows bogus loading dots.
        val idleStage = HomeCardPolicy.resolveCardLyricStage(
            mediaAvailable = false,
            targetTrackKey = "",
            assembledTrackKey = "",
            assembledHasRows = false,
            hasCandidateInput = false,
            loadingTimedOut = false,
            initialBuildPending = false,
            resumeSyncing = true,
        )
        assertFalse(idleStage.showLoadingDots)
        assertFalse(idleStage.showNoLyricsNotice)
        assertFalse(idleStage.shouldBindAssembledModel)
    }
}
