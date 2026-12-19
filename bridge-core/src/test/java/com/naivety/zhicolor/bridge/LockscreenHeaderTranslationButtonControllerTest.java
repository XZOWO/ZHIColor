package com.naivety.zhicolor.bridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class LockscreenHeaderTranslationButtonControllerTest {

    @Test
    public void computeMirroredPlacementMatchesColorOs17TopRightCenterWithin49DpMargin() {
        float density = 3.0f;
        int refSizePx = Math.round(36 * density);
        int refMarginEndPx = Math.round(10 * density);
        int refTopMarginPx = Math.round(-6 * density);

        LockscreenHeaderTranslationButtonController.Placement placement =
                LockscreenHeaderTranslationButtonController.computeMirroredPlacement(
                        refSizePx, refSizePx, refMarginEndPx, refTopMarginPx, density);

        assertEquals(Math.round(40 * density), placement.widthPx);
        assertEquals(Math.round(40 * density), placement.heightPx);
        assertEquals(Math.round(8 * density), placement.marginStartPx);
        assertEquals(Math.round(-8 * density), placement.topMarginPx);
        assertEquals(Math.round(9 * density), placement.paddingPx);

        int rightEdge = placement.marginStartPx + placement.widthPx;
        assertTrue("Button must stay inside 49dp text margin", rightEdge <= Math.round(49 * density));

        int centerX = placement.marginStartPx + (placement.widthPx / 2);
        int refCenterFromEnd = refMarginEndPx + (refSizePx / 2);
        assertEquals(refCenterFromEnd, centerX);

        int paddingTop = Math.round(16 * density);
        int centerY = paddingTop + placement.topMarginPx + (placement.heightPx / 2);
        int refCenterY = paddingTop + refTopMarginPx + (refSizePx / 2);
        assertEquals(refCenterY, centerY);
    }

    @Test
    public void computeMirroredPlacementHandlesFallbacksAndClamping() {
        float density = 3.0f;
        LockscreenHeaderTranslationButtonController.Placement zeroSize =
                LockscreenHeaderTranslationButtonController.computeMirroredPlacement(
                        0, 0, Math.round(10 * density), Math.round(-6 * density), density);
        assertEquals(Math.round(40 * density), zeroSize.widthPx);
        assertEquals(Math.round(8 * density), zeroSize.marginStartPx);
        assertEquals(Math.round(-8 * density), zeroSize.topMarginPx);

        LockscreenHeaderTranslationButtonController.Placement clampedLeft =
                LockscreenHeaderTranslationButtonController.computeMirroredPlacement(
                        120, 120, 0, -18, 0f);
        assertEquals(0, clampedLeft.marginStartPx);
        assertTrue(clampedLeft.paddingPx >= 0);

        LockscreenHeaderTranslationButtonController.Placement largeRef =
                LockscreenHeaderTranslationButtonController.computeMirroredPlacement(
                        160, 160, 20, -10, density);
        assertEquals(160, largeRef.widthPx);
        assertEquals(160, largeRef.heightPx);
    }

    @Test
    public void albumArtBlocksTopLeftOnlyWhenVisibleSizedAndOpaque() {
        assertTrue(LockscreenHeaderTranslationButtonController.albumArtBlocksTopLeft(
                true, 132, 132, 1.0f));
        assertTrue(LockscreenHeaderTranslationButtonController.albumArtBlocksTopLeft(
                true, 132, 132, 0.36f));
        assertFalse(LockscreenHeaderTranslationButtonController.albumArtBlocksTopLeft(
                false, 132, 132, 1.0f));
        assertFalse(LockscreenHeaderTranslationButtonController.albumArtBlocksTopLeft(
                true, 0, 0, 1.0f));
        assertFalse(LockscreenHeaderTranslationButtonController.albumArtBlocksTopLeft(
                true, 132, 132, 0.0f));
        assertFalse(LockscreenHeaderTranslationButtonController.albumArtBlocksTopLeft(
                true, 132, 132, 0.35f));

        assertEquals(1f, LockscreenHeaderTranslationButtonController.computeRevealFactor(
                false, 132, 132, 1.0f), 0.0001f);
        assertEquals(1f, LockscreenHeaderTranslationButtonController.computeRevealFactor(
                true, 0, 0, 1.0f), 0.0001f);
        assertEquals(1f, LockscreenHeaderTranslationButtonController.computeRevealFactor(
                true, 132, 132, 0.0f), 0.0001f);
        assertEquals(0f, LockscreenHeaderTranslationButtonController.computeRevealFactor(
                true, 132, 132, 0.35f), 0.0001f);
        assertEquals(0.5f, LockscreenHeaderTranslationButtonController.computeRevealFactor(
                true, 132, 132, 0.175f), 0.001f);
    }

    @Test
    public void shouldShowHeaderButtonTruthTableCoversImmersiveAodCollapsedAndStatusBar() {
        // Immersive lockscreen awake
        assertTrue(LockscreenHeaderTranslationButtonController.shouldShowHeaderButton(
                true, true, true, false, true, true, true, 1.0f, false));
        // Immersive AOD dimmed alpha (0.2f > 0.01f)
        assertTrue(LockscreenHeaderTranslationButtonController.shouldShowHeaderButton(
                true, true, true, false, true, true, true, 0.2f, false));
        // Master / feature disabled
        assertFalse(LockscreenHeaderTranslationButtonController.shouldShowHeaderButton(
                false, true, true, false, true, true, true, 1.0f, false));
        // User turned off translation button
        assertFalse(LockscreenHeaderTranslationButtonController.shouldShowHeaderButton(
                true, false, true, false, true, true, true, 1.0f, false));
        // Current song has no translations
        assertFalse(LockscreenHeaderTranslationButtonController.shouldShowHeaderButton(
                true, true, false, false, true, true, true, 1.0f, false));
        // Notification shade / QS StatusBar card rejected
        assertFalse(LockscreenHeaderTranslationButtonController.shouldShowHeaderButton(
                true, true, true, true, true, true, true, 1.0f, false));
        // Off-screen / invisible pager card rejected
        assertFalse(LockscreenHeaderTranslationButtonController.shouldShowHeaderButton(
                true, true, true, false, false, true, true, 1.0f, false));
        // Top-right immersive icon hidden or not clickable (collapsed card)
        assertFalse(LockscreenHeaderTranslationButtonController.shouldShowHeaderButton(
                true, true, true, false, true, false, true, 1.0f, false));
        assertFalse(LockscreenHeaderTranslationButtonController.shouldShowHeaderButton(
                true, true, true, false, true, true, false, 1.0f, false));
        assertFalse(LockscreenHeaderTranslationButtonController.shouldShowHeaderButton(
                true, true, true, false, true, true, true, 0.0f, false));
        // Album art still occupies top-left slot
        assertFalse(LockscreenHeaderTranslationButtonController.shouldShowHeaderButton(
                true, true, true, false, true, true, true, 1.0f, true));
    }
}
