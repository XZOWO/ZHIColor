package com.naivety.zhicolor.bridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class TranslationActionPresentationPolicyTest {
    @Test
    public void enabledMatchesFullMediaControlBrightness() {
        assertEquals("com.naivety.zhicolor",
                TranslationActionPresentationPolicy.CANONICAL_ICON_PACKAGE);
        assertEquals(255, TranslationActionPresentationPolicy.imageAlpha(true));
        boolean zh = TranslationActionPresentationPolicy.isZhLocale();
        assertEquals(zh ? "翻译：开启" : "Translation: On",
                TranslationActionPresentationPolicy.contentDescription(true));
        assertEquals("翻译：开启",
                TranslationActionPresentationPolicy.contentDescription(true, true));
        assertEquals("Translation: On",
                TranslationActionPresentationPolicy.contentDescription(true, false));
    }

    @Test
    public void disabledUsesDimmedIconAndExplicitAccessibilityState() {
        assertEquals(135, TranslationActionPresentationPolicy.imageAlpha(false));
        boolean zh = TranslationActionPresentationPolicy.isZhLocale();
        assertEquals(zh ? "翻译：关闭" : "Translation: Off",
                TranslationActionPresentationPolicy.contentDescription(false));
        assertEquals("翻译：关闭",
                TranslationActionPresentationPolicy.contentDescription(false, true));
        assertEquals("Translation: Off",
                TranslationActionPresentationPolicy.contentDescription(false, false));
    }

    @Test
    public void recognizesBothChineseAndEnglishDescriptions() {
        for (boolean zh : new boolean[]{true, false}) {
            assertTrue(TranslationActionPresentationPolicy.isDescription(
                    TranslationActionPresentationPolicy.contentDescription(true, zh)));
            assertTrue(TranslationActionPresentationPolicy.isDescription(
                    TranslationActionPresentationPolicy.contentDescription(false, zh)));
            assertTrue(TranslationActionPresentationPolicy.isDescription(
                    TranslationActionPresentationPolicy.description(
                            LyricAuxiliaryMode.ROMANIZATION, LyricAuxiliaryMode.OFF, zh)));
            assertTrue(TranslationActionPresentationPolicy.isDescription(
                    TranslationActionPresentationPolicy.description(
                            LyricAuxiliaryMode.ROMANIZATION, LyricAuxiliaryMode.ROMANIZATION, zh)));
            for (LyricAuxiliaryMode mode : new LyricAuxiliaryMode[]{
                    LyricAuxiliaryMode.TRANSLATION,
                    LyricAuxiliaryMode.ROMANIZATION,
                    LyricAuxiliaryMode.BOTH
            }) {
                assertTrue(TranslationActionPresentationPolicy.isDescription(
                        TranslationActionPresentationPolicy.description(
                                LyricAuxiliaryMode.BOTH, mode, zh)));
            }
        }
        assertFalse(TranslationActionPresentationPolicy.isDescription("Favorite"));
        assertFalse(TranslationActionPresentationPolicy.isDescription("收藏"));
    }

    @Test
    public void immediateReplacementKeepsSlotButInsetsGlyphToSixtyFivePercent() {
        assertEquals(0.175f,
                TranslationActionPresentationPolicy.ACTION_ICON_INSET_FRACTION,
                0.0001f);
        assertEquals(0.65f,
                1f - 2f * TranslationActionPresentationPolicy.ACTION_ICON_INSET_FRACTION,
                0.0001f);
    }
}
