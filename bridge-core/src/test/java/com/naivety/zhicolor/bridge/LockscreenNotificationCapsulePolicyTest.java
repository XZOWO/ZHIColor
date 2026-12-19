package com.naivety.zhicolor.bridge;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class LockscreenNotificationCapsulePolicyTest {

    @Test
    public void stateMachineGatesOnAllPreconditionsAndHandlesEmptyCount() {
        LockscreenNotificationCapsulePolicy.StateMachine sm =
                new LockscreenNotificationCapsulePolicy.StateMachine();

        assertTrue(sm.isFeatureEnabled());
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.HIDDEN_EMPTY, sm.currentMode());
        assertFalse(sm.isTextModeEligible());
        assertFalse(sm.isTextModeActive());

        sm.onCountChanged(3);
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.REVEALED_CAPSULE, sm.currentMode());
        assertFalse(sm.isTextModeEligible());

        sm.onLockscreenMusicActiveChanged(true);
        assertFalse(sm.isTextModeEligible());

        sm.onKeyguardLockedChanged(true);
        assertTrue(sm.isTextModeEligible());
        assertTrue(sm.isTextModeActive());
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.COLLAPSED_TEXT, sm.currentMode());

        // AOD retains collapsed single-line text mode while disabling touch interactivity;
        // blocking system conditions fall back to native capsule.
        sm.onAodChanged(true);
        assertTrue(sm.isTextModeEligible());
        assertTrue(sm.isTextModeActive());
        assertFalse(sm.isInteractiveTextMode());
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.COLLAPSED_TEXT, sm.currentMode());
        sm.onAodChanged(false);
        assertTrue(sm.isInteractiveTextMode());
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.COLLAPSED_TEXT, sm.currentMode());

        sm.onSystemUiSuppressedChanged(true);
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.REVEALED_CAPSULE, sm.currentMode());
        sm.onSystemUiSuppressedChanged(false);
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.COLLAPSED_TEXT, sm.currentMode());

        sm.onStackExpandedChanged(true);
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.REVEALED_CAPSULE, sm.currentMode());
        sm.onStackExpandedChanged(false);
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.COLLAPSED_TEXT, sm.currentMode());

        sm.onCapsuleContainerVisibleChanged(false);
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.HIDDEN_EMPTY, sm.currentMode());
        sm.onCapsuleContainerVisibleChanged(true);
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.COLLAPSED_TEXT, sm.currentMode());

        sm.onFeatureEnabledChanged(false);
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.REVEALED_CAPSULE, sm.currentMode());
        sm.onFeatureEnabledChanged(true);
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.COLLAPSED_TEXT, sm.currentMode());

        sm.onCountChanged(0);
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.HIDDEN_EMPTY, sm.currentMode());
    }

    @Test
    public void clickRevealsNativeCapsuleAndAllExitEventsAutoCollapseBackToText() {
        LockscreenNotificationCapsulePolicy.StateMachine sm = activeMachine(4);
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.COLLAPSED_TEXT, sm.currentMode());

        // Tap summary -> reveals native capsule
        assertTrue(sm.onSummaryClicked());
        assertFalse(sm.onSummaryClicked());
        assertTrue(sm.isUserRevealedCapsule());
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.REVEALED_CAPSULE, sm.currentMode());

        // Outside blank tap collapses back to text
        assertTrue(sm.onOutsideBlankTap());
        assertFalse(sm.onOutsideBlankTap());
        assertFalse(sm.isUserRevealedCapsule());
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.COLLAPSED_TEXT, sm.currentMode());

        // Immersive auto-hide settled resets revealed capsule
        assertTrue(sm.onSummaryClicked());
        assertTrue(sm.onImmersiveControlsSettledHidden());
        assertFalse(sm.isUserRevealedCapsule());
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.COLLAPSED_TEXT, sm.currentMode());

        // Stack expand resets revealed capsule
        assertTrue(sm.onSummaryClicked());
        sm.onStackExpandedChanged(true);
        assertFalse(sm.isUserRevealedCapsule());
        sm.onStackExpandedChanged(false);
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.COLLAPSED_TEXT, sm.currentMode());

        // Screen off & back on stays collapsed
        assertTrue(sm.onSummaryClicked());
        sm.onScreenOff();
        assertFalse(sm.isUserRevealedCapsule());
        sm.onScreenOn(true);
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.COLLAPSED_TEXT, sm.currentMode());

        // AOD resets
        assertTrue(sm.onSummaryClicked());
        sm.onAodChanged(true);
        assertFalse(sm.isUserRevealedCapsule());
        sm.onAodChanged(false);
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.COLLAPSED_TEXT, sm.currentMode());

        // Exit lockscreen music resets
        assertTrue(sm.onSummaryClicked());
        sm.onLockscreenMusicActiveChanged(false);
        assertFalse(sm.isUserRevealedCapsule());
        sm.onLockscreenMusicActiveChanged(true);
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.COLLAPSED_TEXT, sm.currentMode());

        // Unlock resets
        assertTrue(sm.onSummaryClicked());
        sm.onUserPresent();
        assertFalse(sm.isUserRevealedCapsule());
        sm.onKeyguardLockedChanged(true);
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.COLLAPSED_TEXT, sm.currentMode());

        // Empty notifications resets
        assertTrue(sm.onSummaryClicked());
        sm.onCountChanged(0);
        assertFalse(sm.isUserRevealedCapsule());
        sm.onCountChanged(2);
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.COLLAPSED_TEXT, sm.currentMode());
    }

    @Test
    public void aggregateCombinesRegularAndSeedingCountsCapsAt999AndDeduplicatesPackagesInOrder() {
        List<LockscreenNotificationCapsulePolicy.AppIdentity> regular = Arrays.asList(
                new LockscreenNotificationCapsulePolicy.AppIdentity("com.tencent.mm", 0),
                new LockscreenNotificationCapsulePolicy.AppIdentity("com.tencent.mm", 999),
                new LockscreenNotificationCapsulePolicy.AppIdentity("com.tencent.mobileqq", 0),
                new LockscreenNotificationCapsulePolicy.AppIdentity("  ", 0),
                new LockscreenNotificationCapsulePolicy.AppIdentity("com.sankuai.meituan", 0));
        List<LockscreenNotificationCapsulePolicy.AppIdentity> seeding = Collections.singletonList(
                new LockscreenNotificationCapsulePolicy.AppIdentity("com.sankuai.meituan", 0));

        LockscreenNotificationCapsulePolicy.SummarySnapshot snapshot =
                LockscreenNotificationCapsulePolicy.aggregate(5, regular, 1, seeding);
        assertEquals(6, snapshot.totalCount);
        assertEquals(3, snapshot.uniqueApps.size());
        // Seeding apps come first, then regular apps deduplicated by packageName.
        assertEquals("com.sankuai.meituan", snapshot.uniqueApps.get(0).packageName);
        assertEquals("com.tencent.mm", snapshot.uniqueApps.get(1).packageName);
        assertEquals("com.tencent.mobileqq", snapshot.uniqueApps.get(2).packageName);

        // Cap at 999
        LockscreenNotificationCapsulePolicy.SummarySnapshot capped =
                LockscreenNotificationCapsulePolicy.aggregate(998, regular, 5, seeding);
        assertEquals(999, capped.totalCount);

        // Zero / negative counts produce empty snapshot
        assertTrue(LockscreenNotificationCapsulePolicy.aggregate(0, regular, -1, seeding).isEmpty());
    }

    @Test
    public void formatCountTextAndLegibilityColorsMatchSpecification() {
        assertEquals("", LockscreenNotificationCapsulePolicy.formatCountText(0, true));
        assertEquals("", LockscreenNotificationCapsulePolicy.formatCountText(-2, false));
        assertEquals("1 条通知", LockscreenNotificationCapsulePolicy.formatCountText(1, true));
        assertEquals("6 条通知", LockscreenNotificationCapsulePolicy.formatCountText(6, true));
        assertEquals("999 条通知", LockscreenNotificationCapsulePolicy.formatCountText(1500, true));
        assertEquals("1 Notification", LockscreenNotificationCapsulePolicy.formatCountText(1, false));
        assertEquals("6 Notifications", LockscreenNotificationCapsulePolicy.formatCountText(6, false));

        assertEquals(
                LockscreenNotificationCapsulePolicy.LIGHT_TEXT_COLOR,
                LockscreenNotificationCapsulePolicy.resolveTextColor(false));
        assertEquals(
                LockscreenNotificationCapsulePolicy.LIGHT_TEXT_SHADOW_COLOR,
                LockscreenNotificationCapsulePolicy.resolveShadowColor(false));
        assertEquals(
                LockscreenNotificationCapsulePolicy.DARK_TEXT_COLOR,
                LockscreenNotificationCapsulePolicy.resolveTextColor(true));
        assertEquals(
                LockscreenNotificationCapsulePolicy.DARK_TEXT_SHADOW_COLOR,
                LockscreenNotificationCapsulePolicy.resolveShadowColor(true));
    }

    @Test
    public void computeVisibleIconCountShowsAllWhenFittingAndReservesOverflowBadgeSpace() {
        int icon = 48; // 16dp @ 3x
        int gap = 11;  // ~3.5dp @ 3x
        int badge = 56;

        // 6 icons full width = 6*48 + 5*11 = 343
        assertEquals(6, LockscreenNotificationCapsulePolicy.computeVisibleIconCount(
                6, 360, icon, gap, badge));

        // 7 icons full width = 7*48 + 6*11 = 402 > 360 -> reserve badge width (56) + gap (11)
        // 4 icons + badge = 4*48 + 4*11 + 56 = 292 <= 360
        // 5 icons + badge = 5*48 + 5*11 + 56 = 351 <= 360
        // 6 icons + badge = 6*48 + 6*11 + 56 = 410 > 360
        assertEquals(5, LockscreenNotificationCapsulePolicy.computeVisibleIconCount(
                7, 360, icon, gap, badge));

        // Extremely narrow container falls back to 0 (dot mode)
        assertEquals(0, LockscreenNotificationCapsulePolicy.computeVisibleIconCount(
                4, 60, icon, gap, badge));

        // Exceeds MAX_RENDERED_ICON_SLOTS (12) -> always leaves room for +k badge
        int hugeWidth = 5000;
        assertEquals(
                LockscreenNotificationCapsulePolicy.MAX_RENDERED_ICON_SLOTS,
                LockscreenNotificationCapsulePolicy.computeVisibleIconCount(
                        15, hugeWidth, icon, gap, badge));
    }

    @Test
    public void iosTouchAndSwitchSpringsConvergeAndReverseSmoothly() {
        LockscreenNotificationCapsulePolicy.DampedSpring1D touchSpring =
                LockscreenNotificationCapsulePolicy.DampedSpring1D.createTouchReleaseSpring();
        touchSpring.retarget(LockscreenNotificationCapsulePolicy.TOUCH_PRESSED_ALPHA, true);
        assertEquals(0.55, touchSpring.value(), 1e-6);

        touchSpring.retarget(1.0, false);
        for (int i = 0; i < 90; i++) {
            touchSpring.advance(1.0 / 60.0);
        }
        assertTrue(touchSpring.isSettled());
        assertEquals(1.0, touchSpring.value(), 1e-6);

        LockscreenNotificationCapsulePolicy.DampedSpring1D switchSpring =
                LockscreenNotificationCapsulePolicy.DampedSpring1D.createModeSwitchSpring();
        assertEquals(LockscreenImmersiveControlsPolicy.LAYOUT_SPRING_STIFFNESS,
                switchSpring.stiffness(), 1e-6);
        assertEquals(LockscreenImmersiveControlsPolicy.LAYOUT_SPRING_DAMPING,
                switchSpring.damping(), 1e-6);
        assertEquals(1.0, switchSpring.value(), 1e-6);
        switchSpring.retarget(0.0, true);
        switchSpring.retarget(1.0, false);
        for (int i = 0; i < 12; i++) {
            switchSpring.advance(1.0 / 60.0);
        }
        double midPos = switchSpring.value();
        double midVel = switchSpring.velocity();
        assertTrue(midPos > 0.2 && midPos < 1.0);
        assertTrue(midVel > 0.0);

        // Mid-flight reversal preserves C1 position continuity.
        switchSpring.retarget(0.0, false);
        assertEquals(midPos, switchSpring.value(), 1e-9);
        assertEquals(midVel, switchSpring.velocity(), 1e-9);

        for (int i = 0; i < 90; i++) {
            switchSpring.advance(1.0 / 60.0);
        }
        assertTrue(switchSpring.isSettled());
        assertEquals(0.0, switchSpring.value(), 1e-6);
    }

    @Test
    public void finalCapsuleAlphaPreservesWarmupAndRespectsAllFourSwitchCombinations() {
        // Crossfade text -> capsule warms up at 0.002f before becoming opaque
        assertEquals(
                LockscreenNotificationCapsulePolicy.CAPSULE_REVEAL_WARMUP_ALPHA,
                LockscreenNotificationCapsulePolicy.resolveFinalCapsuleAlpha(
                        1f, 0f, true, 1.0, 1f, false, false, 1.0),
                1e-6f);

        // Immersive reveal while in REVEALED_CAPSULE mode warms up at 0.002f
        assertEquals(
                LockscreenNotificationCapsulePolicy.CAPSULE_REVEAL_WARMUP_ALPHA,
                LockscreenNotificationCapsulePolicy.resolveFinalCapsuleAlpha(
                        1f, 1f, false, 1.0, 0f, true, true, 1.0),
                1e-6f);

        // Immersive reveal while still in COLLAPSED_TEXT mode stays strictly 0f (no capsule flash!)
        assertEquals(
                0f,
                LockscreenNotificationCapsulePolicy.resolveFinalCapsuleAlpha(
                        1f, 0f, false, 0.0, 0f, true, true, 1.0),
                1e-6f);

        // Combination 1: text=ON, hide=ON -> during immersive hide both capsule & text blocked
        assertTrue(LockscreenNotificationCapsulePolicy.shouldBlockNativeCapsuleTouch(true, false, true));
        // Combination 2: text=ON, hide=OFF -> text mode active blocks native capsule touch
        assertTrue(LockscreenNotificationCapsulePolicy.shouldBlockNativeCapsuleTouch(true, false, false));
        // Combination 3: text=OFF, hide=ON -> immersive hide blocks native capsule touch
        assertTrue(LockscreenNotificationCapsulePolicy.shouldBlockNativeCapsuleTouch(false, false, true));
        // Combination 4: text=OFF, hide=OFF -> native capsule completely untouched
        assertFalse(LockscreenNotificationCapsulePolicy.shouldBlockNativeCapsuleTouch(false, false, false));

        // Text fades out before capsule finishes fading in ([0.06, 0.88] curtain phase)
        assertEquals(1f, LockscreenNotificationCapsulePolicy.textCrossfadeOpacity(0.0), 1e-6f);
        assertEquals(0f, LockscreenNotificationCapsulePolicy.textCrossfadeOpacity(0.45), 1e-6f);
        assertEquals(0f, LockscreenNotificationCapsulePolicy.capsuleCrossfadeOpacity(0.06), 1e-6f);
        assertEquals(1f, LockscreenNotificationCapsulePolicy.capsuleCrossfadeOpacity(0.88), 1e-6f);
    }

    @Test
    public void switchSpatialAndScaleCurvesAreSymmetricConsistentWithCurtainAndWarmupSafe() {
        float density = 3f;

        // Endpoints: p = 0 (collapsed text) <-> p = 1 (revealed native capsule)
        assertEquals(0f, LockscreenNotificationCapsulePolicy.textSwitchTranslationYPx(0.0, density), 1e-6f);
        assertEquals(1f, LockscreenNotificationCapsulePolicy.textSwitchScale(0.0), 1e-6f);
        assertEquals(
                LockscreenNotificationCapsulePolicy.CAPSULE_SWITCH_TRANSLATION_Y_DP * density,
                LockscreenNotificationCapsulePolicy.capsuleSwitchTranslationYPx(0.0, density),
                1e-4f);
        assertEquals(
                LockscreenNotificationCapsulePolicy.CAPSULE_SWITCH_MIN_SCALE,
                LockscreenNotificationCapsulePolicy.capsuleSwitchScale(0.0),
                1e-6f);

        assertEquals(
                LockscreenNotificationCapsulePolicy.TEXT_SWITCH_TRANSLATION_Y_DP * density,
                LockscreenNotificationCapsulePolicy.textSwitchTranslationYPx(1.0, density),
                1e-4f);
        assertEquals(
                LockscreenNotificationCapsulePolicy.TEXT_SWITCH_MIN_SCALE,
                LockscreenNotificationCapsulePolicy.textSwitchScale(1.0),
                1e-6f);
        assertEquals(0f, LockscreenNotificationCapsulePolicy.capsuleSwitchTranslationYPx(1.0, density), 1e-6f);
        assertEquals(1f, LockscreenNotificationCapsulePolicy.capsuleSwitchScale(1.0), 1e-6f);

        // Strict monotonicity so collapse (1 -> 0) is the exact reverse of reveal (0 -> 1).
        double[] samples = new double[]{0.0, 0.15, 0.35, 0.65, 0.85, 1.0};
        for (int i = 1; i < samples.length; i++) {
            double prev = samples[i - 1];
            double curr = samples[i];
            assertTrue(LockscreenNotificationCapsulePolicy.textSwitchTranslationYPx(curr, density)
                    > LockscreenNotificationCapsulePolicy.textSwitchTranslationYPx(prev, density));
            assertTrue(LockscreenNotificationCapsulePolicy.textSwitchScale(curr)
                    < LockscreenNotificationCapsulePolicy.textSwitchScale(prev));
            assertTrue(LockscreenNotificationCapsulePolicy.capsuleSwitchTranslationYPx(curr, density)
                    < LockscreenNotificationCapsulePolicy.capsuleSwitchTranslationYPx(prev, density));
            assertTrue(LockscreenNotificationCapsulePolicy.capsuleSwitchScale(curr)
                    > LockscreenNotificationCapsulePolicy.capsuleSwitchScale(prev));
        }

        // Warm-up band [0, 0.06]: revealing preserves 0.002f for BlurTypePlatformStatic;
        // collapsing stays strictly 0f once crossfade opacity hits 0.
        float warmupCrossfade = LockscreenNotificationCapsulePolicy.capsuleCrossfadeOpacity(0.04);
        assertEquals(0f, warmupCrossfade, 1e-6f);
        assertEquals(
                LockscreenNotificationCapsulePolicy.CAPSULE_REVEAL_WARMUP_ALPHA,
                LockscreenNotificationCapsulePolicy.resolveFinalCapsuleAlpha(
                        1f, warmupCrossfade, true, 1.0, 1f, false, false, 1.0),
                1e-6f);
        assertEquals(
                0f,
                LockscreenNotificationCapsulePolicy.resolveFinalCapsuleAlpha(
                        1f, warmupCrossfade, false, 0.0, 1f, false, false, 1.0),
                1e-6f);
    }

    @Test
    public void shouldExcludeSeedingCapsuleFiltersActiveImmersiveMusicAndPreservesOtherFluidClouds() {
        String musicKey = "0|com.android.systemui|268452006|1797439749605|0";
        String deliveryKey = "0|com.sankuai.meituan|10001|1797439750000|0";

        // Active music fluid cloud excluded by ambient immersiveCard ref, tracked ref, key, row, or GONE
        assertTrue(LockscreenNotificationCapsulePolicy.shouldExcludeSeedingCapsule(
                true, false, deliveryKey, "", false, false));
        assertTrue(LockscreenNotificationCapsulePolicy.shouldExcludeSeedingCapsule(
                false, true, deliveryKey, "", false, false));
        assertTrue(LockscreenNotificationCapsulePolicy.shouldExcludeSeedingCapsule(
                false, false, " " + musicKey + " ", musicKey, false, false));
        assertTrue(LockscreenNotificationCapsulePolicy.shouldExcludeSeedingCapsule(
                false, false, deliveryKey, musicKey, true, false));
        assertTrue(LockscreenNotificationCapsulePolicy.shouldExcludeSeedingCapsule(
                false, false, deliveryKey, musicKey, false, true));

        // Legitimate non-music fluid clouds remain counted even when keys are empty/null or distinct
        assertFalse(LockscreenNotificationCapsulePolicy.shouldExcludeSeedingCapsule(
                false, false, deliveryKey, musicKey, false, false));
        assertFalse(LockscreenNotificationCapsulePolicy.shouldExcludeSeedingCapsule(
                false, false, "", "", false, false));
        assertFalse(LockscreenNotificationCapsulePolicy.shouldExcludeSeedingCapsule(
                false, false, null, null, false, false));

        // Excluding the sole active music fluid cloud with zero regular notifications yields EMPTY
        assertTrue(LockscreenNotificationCapsulePolicy.aggregate(
                0, Collections.emptyList(), 0, Collections.emptyList()).isEmpty());
    }

    @Test
    public void aodAndScreenOffRetainCollapsedTextAndSummaryEntranceCurveIsMonotonic() {
        LockscreenNotificationCapsulePolicy.StateMachine sm = activeMachine(3);
        assertTrue(sm.isInteractiveTextMode());
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.COLLAPSED_TEXT, sm.currentMode());

        // Entering AOD or turning screen off preserves single-line text mode (no revert to capsule)
        // while disabling touch interaction.
        sm.onAodChanged(true);
        assertTrue(sm.isTextModeEligible());
        assertFalse(sm.isInteractiveTextMode());
        assertFalse(sm.onSummaryClicked());
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.COLLAPSED_TEXT, sm.currentMode());

        sm.onScreenOff();
        assertTrue(sm.isTextModeEligible());
        assertFalse(sm.isInteractiveTextMode());
        assertFalse(sm.onSummaryClicked());
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.COLLAPSED_TEXT, sm.currentMode());

        // Waking up restores touch interaction cleanly.
        sm.onScreenOn(true);
        assertTrue(sm.isInteractiveTextMode());
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.COLLAPSED_TEXT, sm.currentMode());

        // Any previously revealed native capsule collapses back to text on AOD and screen-off.
        assertTrue(sm.onSummaryClicked());
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.REVEALED_CAPSULE, sm.currentMode());
        sm.onAodChanged(true);
        assertFalse(sm.isUserRevealedCapsule());
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.COLLAPSED_TEXT, sm.currentMode());

        sm.onAodChanged(false);
        assertTrue(sm.onSummaryClicked());
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.REVEALED_CAPSULE, sm.currentMode());
        sm.onScreenOff();
        assertFalse(sm.isUserRevealedCapsule());
        assertEquals(LockscreenNotificationCapsulePolicy.DisplayMode.COLLAPSED_TEXT, sm.currentMode());

        // Summary entrance spring shares Spring A and settles smoothly from 0 -> 1.
        LockscreenNotificationCapsulePolicy.DampedSpring1D entranceSpring =
                LockscreenNotificationCapsulePolicy.DampedSpring1D.createSummaryEntranceSpring();
        assertEquals(1.0, entranceSpring.value(), 1e-6);
        assertTrue(entranceSpring.isSettled());
        assertEquals(LockscreenImmersiveControlsPolicy.LAYOUT_SPRING_STIFFNESS,
                entranceSpring.stiffness(), 1e-6);
        assertEquals(LockscreenImmersiveControlsPolicy.LAYOUT_SPRING_DAMPING,
                entranceSpring.damping(), 1e-6);
        entranceSpring.retarget(0.0, true);
        entranceSpring.retarget(1.0, false);
        for (int i = 0; i < 90; i++) {
            entranceSpring.advance(1.0 / 60.0);
        }
        assertTrue(entranceSpring.isSettled());
        assertEquals(1.0, entranceSpring.value(), 1e-6);

        // Summary entrance opacity is strictly monotonic over [0, 0.85] -> [0, 1].
        assertEquals(0f, LockscreenNotificationCapsulePolicy.summaryEntranceOpacity(0.0), 1e-6f);
        assertEquals(1f, LockscreenNotificationCapsulePolicy.summaryEntranceOpacity(0.85), 1e-6f);
        assertEquals(1f, LockscreenNotificationCapsulePolicy.summaryEntranceOpacity(1.0), 1e-6f);
        double[] entranceSamples = new double[]{0.0, 0.2, 0.4, 0.6, 0.85};
        for (int i = 1; i < entranceSamples.length; i++) {
            assertTrue(LockscreenNotificationCapsulePolicy.summaryEntranceOpacity(entranceSamples[i])
                    > LockscreenNotificationCapsulePolicy.summaryEntranceOpacity(entranceSamples[i - 1]));
        }

        // Hidden capsule stays 0f even when baseAlpha < 1 (e.g. non-panoramic fade).
        assertEquals(
                0f,
                LockscreenNotificationCapsulePolicy.resolveFinalCapsuleAlpha(
                        0.7f, 0f, false, 0.0, 1f, false, false, 1.0),
                1e-6f);
    }

    @Test
    public void textNotificationLeavesImmersiveLyricMarginUnchangedAndDocksAboveHomeBar() {
        // Text notification mode never reserves extra immersive bottom margin; native capsule does.
        assertFalse(LockscreenNotificationCapsulePolicy.shouldReserveImmersiveBottomSpace(3, true, true));
        assertFalse(LockscreenNotificationCapsulePolicy.shouldReserveImmersiveBottomSpace(0, true, false));
        assertFalse(LockscreenNotificationCapsulePolicy.shouldReserveImmersiveBottomSpace(3, false, false));
        assertTrue(LockscreenNotificationCapsulePolicy.shouldReserveImmersiveBottomSpace(3, true, false));

        // AOD dock spring starts settled at 0.0 and converges cleanly to 1.0 using Spring A.
        LockscreenNotificationCapsulePolicy.DampedSpring1D aodSpring =
                LockscreenNotificationCapsulePolicy.DampedSpring1D.createAodDockSpring();
        assertEquals(0.0, aodSpring.value(), 1e-6);
        assertTrue(aodSpring.isSettled());
        assertEquals(LockscreenImmersiveControlsPolicy.LAYOUT_SPRING_STIFFNESS,
                aodSpring.stiffness(), 1e-6);
        assertEquals(LockscreenImmersiveControlsPolicy.LAYOUT_SPRING_DAMPING,
                aodSpring.damping(), 1e-6);
        aodSpring.retarget(1.0, false);
        for (int i = 0; i < 90; i++) {
            aodSpring.advance(1.0 / 60.0);
        }
        assertTrue(aodSpring.isSettled());
        assertEquals(1.0, aodSpring.value(), 1e-6);

        // Dock progress respects hideCapsuleEnabled and tracks max(immersive, aod).
        assertEquals(0f, LockscreenNotificationCapsulePolicy.resolveDockProgress(1.0, 1.0, true), 1e-6f);
        assertEquals(0f, LockscreenNotificationCapsulePolicy.resolveDockProgress(0.0, 0.0, false), 1e-6f);
        assertEquals(0.45f, LockscreenNotificationCapsulePolicy.resolveDockProgress(0.45, 0.1, false), 1e-6f);
        assertEquals(0.8f, LockscreenNotificationCapsulePolicy.resolveDockProgress(0.3, 0.8, false), 1e-6f);

        // PLK110 geometry: parentH=3168, density=4, navInset=64 (16dp), gap=2dp (8px),
        // contentH=64px -> targetBottom=3168-72=3096, targetCenter=3064; restingCenter=2920 -> +144px.
        assertEquals(
                144f,
                LockscreenNotificationCapsulePolicy.computeDockedTextOffsetYPx(
                        2920f, 3168, 64, 64f, 4f, 1.0),
                1e-4f);
        assertEquals(
                72f,
                LockscreenNotificationCapsulePolicy.computeDockedTextOffsetYPx(
                        2920f, 3168, 64, 64f, 4f, 0.5),
                1e-4f);
        assertEquals(
                0f,
                LockscreenNotificationCapsulePolicy.computeDockedTextOffsetYPx(
                        2920f, 3168, 64, 64f, 4f, 0.0),
                1e-6f);

        // Hidden navigation bar (inset=0) uses 10dp fallback: 3168 - 40 - 32 = 3096 -> +176px.
        assertEquals(
                176f,
                LockscreenNotificationCapsulePolicy.computeDockedTextOffsetYPx(
                        2920f, 3168, 0, 64f, 4f, 1.0),
                1e-4f);

        // Tall 3-button navbar whose targetCenter is already above restingCenter clamps >= 0 (never jumps up).
        assertEquals(
                0f,
                LockscreenNotificationCapsulePolicy.computeDockedTextOffsetYPx(
                        2920f, 3168, 240, 64f, 4f, 1.0),
                1e-6f);
    }

    private static LockscreenNotificationCapsulePolicy.StateMachine activeMachine(int count) {
        LockscreenNotificationCapsulePolicy.StateMachine sm =
                new LockscreenNotificationCapsulePolicy.StateMachine();
        sm.onFeatureEnabledChanged(true);
        sm.onLockscreenMusicActiveChanged(true);
        sm.onKeyguardLockedChanged(true);
        sm.onCapsuleContainerVisibleChanged(true);
        sm.onCountChanged(count);
        return sm;
    }
}
