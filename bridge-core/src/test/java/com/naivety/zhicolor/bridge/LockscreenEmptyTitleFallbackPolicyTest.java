package com.naivety.zhicolor.bridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class LockscreenEmptyTitleFallbackPolicyTest {
    @Test
    public void nonBlankLiveLyricOrTitlePassesThroughUntouched() {
        assertFalse(LockscreenEmptyTitleFallbackPolicy.isBlankTitle("故事的小黄花"));
        assertNull(LockscreenEmptyTitleFallbackPolicy.resolveFallbackTitle(
                "故事的小黄花",
                "晴天 - 周杰伦",
                "晴天",
                "周杰伦",
                "晴天",
                "周杰伦"));
    }

    @Test
    public void blankTitleDetectsEmptyWhitespaceAndZeroWidthPlaceholders() {
        assertTrue(LockscreenEmptyTitleFallbackPolicy.isBlankTitle(null));
        assertTrue(LockscreenEmptyTitleFallbackPolicy.isBlankTitle(""));
        assertTrue(LockscreenEmptyTitleFallbackPolicy.isBlankTitle("   \t\n "));
        assertTrue(LockscreenEmptyTitleFallbackPolicy.isBlankTitle("\u200B\uFEFF\u3000"));
    }

    @Test
    public void blankTitleFallsBackToProviderTitleWhenArtistCompositeMatchesEitherOrder() {
        assertEquals(
                "晴天",
                LockscreenEmptyTitleFallbackPolicy.resolveFallbackTitle(
                        "",
                        "晴天-周杰伦",
                        "晴天",
                        "周杰伦",
                        null,
                        null));
        assertEquals(
                "晴天",
                LockscreenEmptyTitleFallbackPolicy.resolveFallbackTitle(
                        "   ",
                        "周杰伦 - 晴天",
                        "晴天",
                        "周杰伦",
                        null,
                        null));
        assertEquals(
                "晴天",
                LockscreenEmptyTitleFallbackPolicy.resolveFallbackTitle(
                        "\u200B",
                        "周杰伦",
                        "晴天",
                        "周杰伦",
                        null,
                        null));
    }

    @Test
    public void blankTitleOnNoLyricTrackExtractsSongNameFromCompositeSubtitleWithoutProvider() {
        assertEquals(
                "稻香",
                LockscreenEmptyTitleFallbackPolicy.resolveFallbackTitle(
                        "",
                        "稻香 - 周杰伦",
                        null,
                        null,
                        null,
                        null));
        assertEquals(
                "稻香",
                LockscreenEmptyTitleFallbackPolicy.resolveFallbackTitle(
                        "",
                        "稻香-周杰伦",
                        null,
                        null,
                        null,
                        null));
        assertEquals(
                "晴天",
                LockscreenEmptyTitleFallbackPolicy.resolveFallbackTitle(
                        "",
                        "周杰伦 - 晴天",
                        null,
                        null,
                        "晴天",
                        "周杰伦"));
    }

    @Test
    public void blankTitleDoesNotLeakStaleProviderTitleFromDifferentSong() {
        assertEquals(
                "夜曲",
                LockscreenEmptyTitleFallbackPolicy.resolveFallbackTitle(
                        "",
                        "夜曲 - 周杰伦",
                        "晴天",
                        "周杰伦",
                        "晴天",
                        "周杰伦"));
        assertNull(LockscreenEmptyTitleFallbackPolicy.resolveFallbackTitle(
                "",
                "林俊杰",
                "晴天",
                "周杰伦",
                "晴天",
                "周杰伦"));
    }

    @Test
    public void blankTitleResolvesSongNameWhenArtistCarriesTitleOrTitleAlbum() {
        assertEquals(
                "读心术",
                LockscreenEmptyTitleFallbackPolicy.resolveFallbackTitle(
                        "",
                        "读心术",
                        "读心术",
                        "卓文萱",
                        null,
                        null));
        assertEquals(
                "读心术",
                LockscreenEmptyTitleFallbackPolicy.resolveFallbackTitle(
                        "   ",
                        "读心术 - 幸福氧气",
                        null,
                        null,
                        "读心术",
                        "卓文萱"));
    }
}
