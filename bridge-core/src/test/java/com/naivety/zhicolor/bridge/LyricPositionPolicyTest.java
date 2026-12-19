package com.naivety.zhicolor.bridge;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public final class LyricPositionPolicyTest {
    @Test
    public void appleTopInsetUsesTwelvePercentWithMinFloor() {
        assertEquals(0, LyricPositionPolicy.appleTopInsetPx(0, 156));
        assertEquals(180, LyricPositionPolicy.appleTopInsetPx(1500, 156));
        assertEquals(156, LyricPositionPolicy.appleTopInsetPx(900, 156));
        assertEquals(100, LyricPositionPolicy.appleTopInsetPx(300, 156));
    }

    @Test
    public void appleBottomInsetAllowsLastLineToReachTopAnchor() {
        assertEquals(1152, LyricPositionPolicy.appleBottomInsetPx(1500, 180, 168, 0));
        assertEquals(1200, LyricPositionPolicy.appleBottomInsetPx(1500, 180, 168, 1200));
        assertEquals(40, LyricPositionPolicy.appleBottomInsetPx(0, 180, 168, 40));
    }

    @Test
    public void desiredCenterSwitchesBetweenSystemAndAppleAnchoring() {
        assertEquals(222, LyricPositionPolicy.desiredCenterPx(true, 1500, 84, 180, 42f));
        assertEquals(180, LyricPositionPolicy.desiredCenterPx(true, 1500, 84, 180, -10f));
        assertEquals(834, LyricPositionPolicy.desiredCenterPx(false, 1500, 84, 180, 42f));

        // At targetIndex > 0 without RecyclerView top padding, offset = desiredCenter - 0 - anchor = topInset.
        int topInset = 180;
        int desiredCenter = LyricPositionPolicy.desiredCenterPx(true, 1500, 84, topInset, 42f);
        assertEquals(0, Math.round(desiredCenter - topInset - 42f));
    }

    @Test
    public void scrollerTopOffsetUsesZeroForFirstItemMarginAndTopInsetForFollowingItems() {
        int topInset = 180;
        int desiredCenter = LyricPositionPolicy.desiredCenterPx(true, 1500, 84, topInset, 42f);
        assertEquals(0, LyricPositionPolicy.scrollerTopOffsetPx(true, 0, desiredCenter, 0, 42f));
        assertEquals(topInset, LyricPositionPolicy.scrollerTopOffsetPx(true, 1, desiredCenter, 0, 42f));
        assertEquals(792, LyricPositionPolicy.scrollerTopOffsetPx(false, 0, 834, 0, 42f));
    }

    @Test
    public void inAppAppleTopInsetCapsTopFadeAndKeepsActiveLineClear() {
        // 868px home viewport @4x density with default 51.9dp (208px) fade request:
        // top fade caps at 16% (139px), leaving active line top at 147px (above old 224px).
        int topFade = InAppLyricViewportView.resolveInAppFadeLengthPx(868, true, true, true, 208);
        assertEquals(139, topFade);
        int topInset = InAppLyricViewportView.resolveInAppAppleTopInsetPx(868, topFade, 72, 8);
        assertEquals(147, topInset);

        // Bottom fade retains 36% cap and preserves requested 208px.
        int bottomFade = InAppLyricViewportView.resolveInAppFadeLengthPx(868, false, true, true, 208);
        assertEquals(208, bottomFade);

        // When vertical fade is disabled, anchor falls back to 12% proportional floor (104px).
        int disabledFade = InAppLyricViewportView.resolveInAppFadeLengthPx(868, true, true, false, 208);
        assertEquals(0, disabledFade);
        assertEquals(104, InAppLyricViewportView.resolveInAppAppleTopInsetPx(868, disabledFade, 72, 8));
    }

    @Test
    public void lastItemBottomMarginReservesFullImmersiveExpandSlackWithoutReflow() {
        // Apple mode with expand=0 matches appleBottomInsetPx
        assertEquals(
                LyricPositionPolicy.appleBottomInsetPx(1650, 220, 96, 0),
                LyricPositionPolicy.lastItemBottomMarginPx(true, 1650, 1650, 0, 220, 96));

        // Apple mode pre-reserves full expanded height even before immersive expansion begins
        assertEquals(2004, LyricPositionPolicy.lastItemBottomMarginPx(true, 1650, 1650, 670, 220, 96));

        // Already expanded height keeps identical margin (zero per-frame margin mutation)
        assertEquals(2004, LyricPositionPolicy.lastItemBottomMarginPx(true, 2320, 1650, 670, 220, 96));

        // System-centered mode reserves exact expand slack when immersive is active
        assertEquals(0, LyricPositionPolicy.lastItemBottomMarginPx(false, 1650, 1650, 0, 220, 96));
        assertEquals(670, LyricPositionPolicy.lastItemBottomMarginPx(false, 1650, 1650, 670, 220, 96));
    }
}
