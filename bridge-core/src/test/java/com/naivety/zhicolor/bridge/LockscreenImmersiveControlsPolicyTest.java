package com.naivety.zhicolor.bridge;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class LockscreenImmersiveControlsPolicyTest {

    @Test
    public void clampIdleDelayMsBoundsOutOfRangeAndNonPositiveToDefaultsOrEdges() {
        assertEquals(4000L, LockscreenImmersiveControlsPolicy.clampIdleDelayMs(0L));
        assertEquals(4000L, LockscreenImmersiveControlsPolicy.clampIdleDelayMs(-500L));
        assertEquals(2000L, LockscreenImmersiveControlsPolicy.clampIdleDelayMs(500L));
        assertEquals(2000L, LockscreenImmersiveControlsPolicy.clampIdleDelayMs(2000L));
        assertEquals(8500L, LockscreenImmersiveControlsPolicy.clampIdleDelayMs(8500L));
        assertEquals(15000L, LockscreenImmersiveControlsPolicy.clampIdleDelayMs(15000L));
        assertEquals(15000L, LockscreenImmersiveControlsPolicy.clampIdleDelayMs(30000L));
    }

    @Test
    public void disabledUnlockedPausedOrNonTimedLyricsNeverAutoHides() {
        LockscreenImmersiveControlsPolicy.StateMachine sm =
                new LockscreenImmersiveControlsPolicy.StateMachine();

        // Feature disabled
        sm.onSettingsChanged(false, false, false, 4, 1000L);
        LockscreenImmersiveControlsPolicy.Transition t =
                sm.onLyricModeChanged(true, true, true, true, false, 1000L);
        assertFalse(t.controlsHidden);
        assertFalse(t.hasTimer());
        assertFalse(sm.canAutoHide());

        // Enable feature, but unlocked -> hard restore, no timer
        sm.onSettingsChanged(true, false, false, 4, 1100L);
        t = sm.onLyricModeChanged(true, false, true, true, false, 1100L);
        assertFalse(t.controlsHidden);
        assertFalse(t.hasTimer());

        // Locked, but paused -> visible, no timer
        t = sm.onEnvironmentStateChanged(true, false, true, false, 1200L);
        assertFalse(t.controlsHidden);
        assertFalse(t.hasTimer());

        // Playing, but no timed lyrics -> visible, no timer
        t = sm.onEnvironmentStateChanged(true, true, false, false, 1300L);
        assertFalse(t.controlsHidden);
        assertFalse(t.hasTimer());

        // Accessibility touch exploration enabled -> visible, no timer
        t = sm.onEnvironmentStateChanged(true, true, true, true, 1400L);
        assertFalse(t.controlsHidden);
        assertFalse(t.hasTimer());

        // Accessibility turned off -> arms 4000ms timer
        t = sm.onEnvironmentStateChanged(true, true, true, false, 1500L);
        assertFalse(t.controlsHidden);
        assertTrue(t.hasTimer());
        assertEquals(4000L, t.nextTimerDelayMs);
    }

    @Test
    public void idleTimerHidesAfterDelayAndWakeTapRevealsWithFreshCountdown() {
        LockscreenImmersiveControlsPolicy.StateMachine sm = armedMachine(4, false, false, 1000L);
        assertFalse(sm.areControlsHidden());
        assertTrue(sm.isTimerArmed());

        // Slightly early fire leaves controls visible
        LockscreenImmersiveControlsPolicy.Transition early = sm.onIdleTimerFired(4999L);
        assertFalse(early.controlsHidden);
        assertEquals(1L, early.nextTimerDelayMs);

        // At deadline -> hides smoothly
        LockscreenImmersiveControlsPolicy.Transition hide = sm.onIdleTimerFired(5000L);
        assertTrue(hide.controlsHidden);
        assertTrue(hide.stateChanged);
        assertFalse(hide.immediate);
        assertFalse(hide.hasTimer());
        assertTrue(sm.areControlsHidden());

        // Wake tap -> reveals smoothly and restarts countdown
        LockscreenImmersiveControlsPolicy.Transition wake = sm.onWakeTap(6000L);
        assertFalse(wake.controlsHidden);
        assertTrue(wake.stateChanged);
        assertFalse(wake.immediate);
        assertEquals(4000L, wake.nextTimerDelayMs);
    }

    @Test
    public void pointerDownPausesCountdownAndUserInteractionResetsOnlyWhenVisible() {
        LockscreenImmersiveControlsPolicy.StateMachine sm = armedMachine(5, false, false, 1000L);

        // Pointer down cancels active timer
        LockscreenImmersiveControlsPolicy.Transition down = sm.onPointerDown(2500L);
        assertFalse(down.controlsHidden);
        assertFalse(down.hasTimer());
        assertFalse(sm.isTimerArmed());

        // Even after old deadline passes, pointerDown holds controls visible
        LockscreenImmersiveControlsPolicy.Transition stuck = sm.onIdleTimerFired(20000L);
        assertFalse(stuck.controlsHidden);

        // Pointer up starts a fresh 5s timer
        LockscreenImmersiveControlsPolicy.Transition up = sm.onPointerUp(20500L);
        assertFalse(up.controlsHidden);
        assertEquals(5000L, up.nextTimerDelayMs);

        // User interaction while visible resets timer to full 5s
        LockscreenImmersiveControlsPolicy.Transition interact = sm.onUserInteraction(23000L);
        assertFalse(interact.controlsHidden);
        assertEquals(5000L, interact.nextTimerDelayMs);

        // Advance to hidden
        LockscreenImmersiveControlsPolicy.Transition hide = sm.onIdleTimerFired(28000L);
        assertTrue(hide.controlsHidden);

        // Arbitrary user interaction (e.g. scrolling lyrics elsewhere) does NOT wake hidden card
        LockscreenImmersiveControlsPolicy.Transition stillHidden = sm.onUserInteraction(29000L);
        assertTrue(stillHidden.controlsHidden);
        assertFalse(stillHidden.stateChanged);
    }

    @Test
    public void scrubbingAndEnvironmentLossRevealHiddenControls() {
        LockscreenImmersiveControlsPolicy.StateMachine sm = armedMachine(4, false, false, 1000L);
        sm.onIdleTimerFired(5000L);
        assertTrue(sm.areControlsHidden());

        // Scrubbing while hidden reveals card and cancels timer
        LockscreenImmersiveControlsPolicy.Transition scrubStart = sm.onScrubbingChanged(true, 6000L);
        assertFalse(scrubStart.controlsHidden);
        assertTrue(scrubStart.stateChanged);
        assertFalse(scrubStart.hasTimer());

        // Releasing scrub re-arms idle timer
        LockscreenImmersiveControlsPolicy.Transition scrubStop = sm.onScrubbingChanged(false, 7000L);
        assertFalse(scrubStop.controlsHidden);
        assertEquals(4000L, scrubStop.nextTimerDelayMs);

        // Hide again, then pause playback -> reveals card
        sm.onIdleTimerFired(11000L);
        assertTrue(sm.areControlsHidden());
        LockscreenImmersiveControlsPolicy.Transition paused =
                sm.onEnvironmentStateChanged(true, false, true, false, 12000L);
        assertFalse(paused.controlsHidden);
        assertTrue(paused.stateChanged);
        assertFalse(paused.hasTimer());
    }

    @Test
    public void gestureArbiterOnlyConsumesClicksWhenHiddenOrHiding() {
        assertTrue(LockscreenImmersiveControlsPolicy.shouldInterceptGestureName(true, "CLICK"));
        assertTrue(LockscreenImmersiveControlsPolicy.shouldInterceptGestureName(
                true, "IMMER_TO_IMMER_CLICK"));
        assertFalse(LockscreenImmersiveControlsPolicy.shouldInterceptGestureName(true, "SWIPE_DOWN"));
        assertFalse(LockscreenImmersiveControlsPolicy.shouldInterceptGestureName(true, "SWIPE_LEFT"));
        assertFalse(LockscreenImmersiveControlsPolicy.shouldInterceptGestureName(true, "SWIPE_RIGHT"));
        assertFalse(LockscreenImmersiveControlsPolicy.shouldInterceptGestureName(true, "NONE"));
        assertFalse(LockscreenImmersiveControlsPolicy.shouldInterceptGestureName(true, null));
        assertFalse(LockscreenImmersiveControlsPolicy.shouldInterceptGestureName(false, "CLICK"));
    }

    @Test
    public void screenOnTrackChangeRespectsRevealSwitch() {
        // revealOnTrackChange = false
        LockscreenImmersiveControlsPolicy.StateMachine sm = armedMachine(4, false, false, 1000L);
        sm.onTrackChanged("song-a", 1000L);
        sm.onIdleTimerFired(5000L);
        assertTrue(sm.areControlsHidden());

        LockscreenImmersiveControlsPolicy.Transition unchanged = sm.onTrackChanged("song-b", 6000L);
        assertTrue(unchanged.controlsHidden);
        assertFalse(unchanged.stateChanged);

        // Turn revealOnTrackChange ON -> next track reveals and arms fresh timer
        sm.onSettingsChanged(true, true, false, 4, 7000L);
        assertTrue(sm.areControlsHidden()); // toggling switch while hidden preserves hidden until track change
        LockscreenImmersiveControlsPolicy.Transition revealed = sm.onTrackChanged("song-c", 8000L);
        assertFalse(revealed.controlsHidden);
        assertTrue(revealed.stateChanged);
        assertEquals(4000L, revealed.nextTimerDelayMs);

        // Duplicate notification for the same track does not disturb countdown
        LockscreenImmersiveControlsPolicy.Transition same = sm.onTrackChanged("song-c", 9000L);
        assertFalse(same.controlsHidden);
        assertEquals(3000L, same.nextTimerDelayMs);
    }

    @Test
    public void screenOffAodAndScreenOffTrackChangeTransitionsWorkEndToEnd() {
        // Case 1: revealOnTrackChange=true, revealOnScreenOffTrackChange=false
        LockscreenImmersiveControlsPolicy.StateMachine sm = armedMachine(4, true, false, 1000L);
        sm.onTrackChanged("track-1", 1000L);
        sm.onIdleTimerFired(5000L);
        assertTrue(sm.areControlsHidden());

        sm.onScreenOff(6000L);
        assertTrue(sm.wasHiddenBeforeScreenOff());
        assertTrue(sm.areControlsHidden());

        // Entering AOD keeps controls hidden while preserving wasHiddenBeforeScreenOff
        LockscreenImmersiveControlsPolicy.Transition aodOn = sm.onAodChanged(true, 6200L);
        assertTrue(aodOn.controlsHidden);
        assertTrue(sm.wasHiddenBeforeScreenOff());

        // Periodic playback updates during AOD keep controls hidden
        LockscreenImmersiveControlsPolicy.Transition aodEnvTick =
                sm.onEnvironmentStateChanged(true, true, true, false, 6500L);
        assertTrue(aodEnvTick.controlsHidden);

        // Track changes while screen is off / AOD
        sm.onTrackChanged("track-2", 7000L);
        assertTrue(sm.hasTrackChangedWhileScreenOff());

        // Waking screen with screen-off reveal switch OFF -> stays immediately hidden
        LockscreenImmersiveControlsPolicy.Transition wakeStayHidden = sm.onScreenOn(true, 8000L);
        assertTrue(wakeStayHidden.controlsHidden);
        assertTrue(wakeStayHidden.immediate);

        // Case 2: revealOnTrackChange=false, revealOnScreenOffTrackChange=true -> master gate OFF so stays hidden
        sm.onSettingsChanged(true, false, true, 4, 9000L);
        sm.onScreenOff(9100L);
        sm.onTrackChanged("track-3", 9200L);
        LockscreenImmersiveControlsPolicy.Transition wakeMasterOff = sm.onScreenOn(true, 9500L);
        assertTrue(wakeMasterOff.controlsHidden);
        assertTrue(wakeMasterOff.immediate);

        // Case 3: both switches ON + track changed during screen off -> wakes with animated reveal + timer
        sm.onSettingsChanged(true, true, true, 6, 10000L);
        sm.onScreenOff(10100L);
        sm.onAodChanged(true, 10200L);
        assertTrue(sm.areControlsHidden());
        sm.onTrackChanged("track-4", 10500L);
        LockscreenImmersiveControlsPolicy.Transition wakeReveal = sm.onScreenOn(true, 11000L);
        assertFalse(wakeReveal.controlsHidden);
        assertFalse(wakeReveal.immediate);
        assertEquals(6000L, wakeReveal.nextTimerDelayMs);

        // Case 4: both switches ON, NO track change during screen off -> stays hidden on wake
        sm.onIdleTimerFired(17000L);
        assertTrue(sm.areControlsHidden());
        sm.onScreenOff(18000L);
        LockscreenImmersiveControlsPolicy.Transition wakeSameTrack = sm.onScreenOn(true, 19000L);
        assertTrue(wakeSameTrack.controlsHidden);
        assertTrue(wakeSameTrack.immediate);

        // Unlock hard-restores immediately
        LockscreenImmersiveControlsPolicy.Transition unlock = sm.onUserPresent(20000L);
        assertFalse(unlock.controlsHidden);
        assertTrue(unlock.immediate);
        assertFalse(unlock.hasTimer());
    }

    @Test
    public void aodStartingBeforeScreenOffKeepsControlsHiddenThroughAodAndAfterWake() {
        LockscreenImmersiveControlsPolicy.StateMachine sm = armedMachine(4, true, false, 1000L);
        sm.onIdleTimerFired(5000L);
        assertTrue(sm.areControlsHidden());

        // ColorOS setAodModeStyle(true) may fire synchronously before ACTION_SCREEN_OFF
        LockscreenImmersiveControlsPolicy.Transition aodFirst = sm.onAodChanged(true, 6000L);
        assertTrue(aodFirst.controlsHidden);
        assertTrue(sm.wasHiddenBeforeScreenOff());

        LockscreenImmersiveControlsPolicy.Transition screenOffAfter = sm.onScreenOff(6050L);
        assertTrue(screenOffAfter.controlsHidden);
        assertTrue(sm.wasHiddenBeforeScreenOff());

        LockscreenImmersiveControlsPolicy.Transition envTick =
                sm.onEnvironmentStateChanged(true, true, true, false, 7000L);
        assertTrue(envTick.controlsHidden);

        LockscreenImmersiveControlsPolicy.Transition screenOn = sm.onScreenOn(true, 8000L);
        assertTrue(screenOn.controlsHidden);
        assertTrue(screenOn.immediate);

        LockscreenImmersiveControlsPolicy.Transition aodOff = sm.onAodChanged(false, 8050L);
        assertTrue(aodOff.controlsHidden);
    }

    @Test
    public void aodOnlyCycleWithoutScreenOffBroadcastKeepsControlsHidden() {
        // Hidden before AOD-only cycle -> remains hidden after AOD exit
        LockscreenImmersiveControlsPolicy.StateMachine hiddenSm = armedMachine(4, false, false, 1000L);
        hiddenSm.onIdleTimerFired(5000L);
        assertTrue(hiddenSm.areControlsHidden());

        assertTrue(hiddenSm.onAodChanged(true, 6000L).controlsHidden);
        assertTrue(hiddenSm.wasHiddenBeforeScreenOff());
        LockscreenImmersiveControlsPolicy.Transition exitHidden = hiddenSm.onAodChanged(false, 7000L);
        assertTrue(exitHidden.controlsHidden);
        assertTrue(exitHidden.immediate);

        // Visible before AOD-only cycle -> stays visible on AOD and starts fresh timer after AOD exit
        LockscreenImmersiveControlsPolicy.StateMachine visibleSm = armedMachine(4, false, false, 1000L);
        LockscreenImmersiveControlsPolicy.Transition enterVisible = visibleSm.onAodChanged(true, 2000L);
        assertFalse(enterVisible.controlsHidden);
        assertFalse(enterVisible.hasTimer());
        LockscreenImmersiveControlsPolicy.Transition exitVisible = visibleSm.onAodChanged(false, 3500L);
        assertFalse(exitVisible.controlsHidden);
        assertEquals(4000L, exitVisible.nextTimerDelayMs);
    }

    @Test
    public void transientRecyclerHideDuringAodStillPreservesHiddenStateAfterWake() {
        LockscreenImmersiveControlsPolicy.StateMachine sm = armedMachine(4, false, false, 1000L);
        sm.onIdleTimerFired(5000L);
        assertTrue(sm.areControlsHidden());

        assertTrue(sm.onAodChanged(true, 6000L).controlsHidden);
        assertTrue(sm.onScreenOff(6020L).controlsHidden);

        // Surface transiently detaches/hides during AOD (hidden callers pass locked=false)
        LockscreenImmersiveControlsPolicy.Transition detached =
                sm.onLyricModeChanged(false, false, false, false, false, 6200L);
        assertFalse(detached.controlsHidden);
        assertTrue(sm.wasHiddenBeforeScreenOff());

        // Wakes before recycler reattaches, then recycler reattaches visible -> restored hidden
        LockscreenImmersiveControlsPolicy.Transition wakePending = sm.onScreenOn(true, 7000L);
        assertFalse(wakePending.controlsHidden);
        LockscreenImmersiveControlsPolicy.Transition reattached =
                sm.onLyricModeChanged(true, true, true, true, false, 7080L);
        assertTrue(reattached.controlsHidden);
        assertTrue(reattached.immediate);
    }

    @Test
    public void springPhysicsMatchAnalyticEquationsMaintainContinuityAndFastFadeExceedsLayout() {
        LockscreenImmersiveControlsPolicy.Spring1D layout =
                new LockscreenImmersiveControlsPolicy.Spring1D(0.0);
        LockscreenImmersiveControlsPolicy.Spring1D opacity =
                new LockscreenImmersiveControlsPolicy.Spring1D(1.0);

        layout.retarget(1.0, false, false);
        opacity.retarget(0.0, true, false);

        // Step 80ms in two 16ms/24ms steps -> test exact analytical formula
        layout.advance(0.05);
        layout.advance(0.03);
        double t = 0.08;
        double expectedLayout = 1.0 - ((30.0 * Math.exp(-10.0 * t) - 10.0 * Math.exp(-30.0 * t)) / 20.0);
        assertEquals(expectedLayout, layout.value(), 1e-6);

        opacity.advance(0.08);
        double expectedOpacity = Math.exp(-31.0 * t) * (Math.cos(5.0 * t) + (31.0 / 5.0) * Math.sin(5.0 * t));
        assertEquals(expectedOpacity, opacity.value(), 1e-6);

        // Fast fade-out spring drops controls well before layout reaches halfway out
        assertTrue(opacity.value() < 0.35);
        assertTrue((1.0 - layout.value()) > opacity.value());

        // C1 continuity on mid-flight reversal
        double posBefore = layout.value();
        double velBefore = layout.velocity();
        layout.retarget(0.0, false, false);
        assertEquals(posBefore, layout.value(), 1e-9);
        assertEquals(velBefore, layout.velocity(), 1e-9);
        assertFalse(layout.isSettled());

        // Step until settled
        for (int i = 0; i < 90 && !layout.isSettled(); i++) {
            layout.advance(1.0 / 60.0);
        }
        assertTrue(layout.isSettled());
        assertEquals(0.0, layout.value(), 1e-6);

        // Immediate mode snaps immediately
        opacity.retarget(1.0, false, true);
        assertTrue(opacity.isSettled());
        assertEquals(1.0, opacity.value(), 1e-9);
    }

    @Test
    public void visualMathAndTranslationButtonRevealCurveMatchSpecification() {
        assertEquals(0f, LockscreenImmersiveControlsPolicy.cardOpacity(-0.2), 1e-5f);
        assertEquals(1f, LockscreenImmersiveControlsPolicy.cardOpacity(1.5), 1e-5f);
        assertEquals(96f, LockscreenImmersiveControlsPolicy.cardTranslationYPx(1.0, 3f), 1e-4f);
        assertEquals(1f, LockscreenImmersiveControlsPolicy.cardScale(0.0), 1e-5f);
        assertEquals(LockscreenImmersiveControlsPolicy.CARD_HIDE_MIN_SCALE,
                LockscreenImmersiveControlsPolicy.cardScale(1.0), 1e-5f);
        assertEquals(120, LockscreenImmersiveControlsPolicy.extraBottomPx(0.5, 240));
        assertTrue(LockscreenImmersiveControlsPolicy.isCardHitBlocked(0.005f));
        assertFalse(LockscreenImmersiveControlsPolicy.isCardHitBlocked(0.05f));

        // Header translation button stays hidden during first 150ms of reveal, then eases out over 220ms
        assertEquals(1f, LockscreenImmersiveControlsPolicy.translationButtonRevealAlpha(false, 10L), 1e-5f);
        assertEquals(0f, LockscreenImmersiveControlsPolicy.translationButtonRevealAlpha(true, 0L), 1e-5f);
        assertEquals(0f, LockscreenImmersiveControlsPolicy.translationButtonRevealAlpha(true, 149L), 1e-5f);
        float mid = LockscreenImmersiveControlsPolicy.translationButtonRevealAlpha(true, 260L);
        assertTrue(mid > 0.8f && mid < 1f);
        assertEquals(1f, LockscreenImmersiveControlsPolicy.translationButtonRevealAlpha(true, 370L), 1e-5f);
        assertEquals(1f, LockscreenImmersiveControlsPolicy.translationButtonRevealAlpha(true, 1000L), 1e-5f);
    }

    @Test
    public void pointerDownUpAndReleasedScrubAlwaysRearmAutoHideCountdown() {
        LockscreenImmersiveControlsPolicy.StateMachine sm = armedMachine(4, false, false, 1000L);
        sm.onTrackChanged("song-1", 1000L);

        // Simulate tapping Next Track while controls are visible & active
        LockscreenImmersiveControlsPolicy.Transition down = sm.onPointerDown(2500L);
        assertFalse(down.hasTimer());
        assertTrue(sm.isPointerDown());

        // Scrubbing stuck active during drag must also clear cleanly on pointer up
        sm.onScrubbingChanged(true, 2550L);
        assertTrue(sm.isScrubbing());

        sm.onTrackChanged("song-2", 2600L);
        LockscreenImmersiveControlsPolicy.Transition up = sm.onPointerUp(2700L);
        assertFalse(sm.isPointerDown());
        assertFalse(sm.isScrubbing());
        assertFalse(up.controlsHidden);
        assertEquals(4000L, up.nextTimerDelayMs);

        // After full delay, timer hides controls properly
        LockscreenImmersiveControlsPolicy.Transition hide = sm.onIdleTimerFired(6700L);
        assertTrue(hide.controlsHidden);
        assertTrue(hide.stateChanged);
    }

    @Test
    public void bottomShortcutsDefaultHiddenWithControlsToggleAndExpandMath() {
        LockscreenImmersiveControlsPolicy.StateMachine sm =
                new LockscreenImmersiveControlsPolicy.StateMachine();
        assertTrue(sm.isHideBottomShortcuts());
        assertFalse(sm.areBottomShortcutsHidden());

        // Enable immersive controls with default hideBottomShortcuts=true (6-arg overload)
        sm.onSettingsChanged(true, true, false, false, 4, 1000L);
        sm.onLyricModeChanged(true, true, true, true, false, 1000L);
        sm.onIdleTimerFired(5000L);
        assertTrue(sm.areControlsHidden());
        assertTrue(sm.areBottomShortcutsHidden());

        // Toggling bottom shortcuts OFF while already hidden reveals only bottom shortcuts immediately
        LockscreenImmersiveControlsPolicy.Transition disableShortcuts =
                sm.onSettingsChanged(true, false, false, false, 4, 6000L);
        assertTrue(disableShortcuts.controlsHidden);
        assertFalse(sm.isHideBottomShortcuts());
        assertFalse(sm.areBottomShortcutsHidden());

        // Toggling back ON marks bottom shortcuts hidden alongside controls
        LockscreenImmersiveControlsPolicy.Transition enableShortcuts =
                sm.onSettingsChanged(true, true, false, false, 4, 7000L);
        assertTrue(enableShortcuts.controlsHidden);
        assertTrue(sm.isHideBottomShortcuts());
        assertTrue(sm.areBottomShortcutsHidden());

        // Visual math checks
        assertEquals(0f, LockscreenImmersiveControlsPolicy.shortcutOpacity(-0.1), 1e-5f);
        assertEquals(1f, LockscreenImmersiveControlsPolicy.shortcutOpacity(1.2), 1e-5f);
        assertEquals(72f, LockscreenImmersiveControlsPolicy.shortcutTranslationYPx(1.0, 3f), 1e-4f);
        assertEquals(1f, LockscreenImmersiveControlsPolicy.shortcutScale(0.0), 1e-5f);
        assertEquals(LockscreenImmersiveControlsPolicy.SHORTCUT_HIDE_MIN_SCALE,
                LockscreenImmersiveControlsPolicy.shortcutScale(1.0), 1e-5f);

        // Expansion math: with bottom shortcuts hidden, lyrics expand through the lower margin band (capped cleanly)
        int expandWithoutShortcutBand = LockscreenImmersiveControlsPolicy.resolveMaxExpandPx(
                1000, 2600, 400, 450, 280, 60, false);
        int expandWithShortcutBand = LockscreenImmersiveControlsPolicy.resolveMaxExpandPx(
                1000, 2600, 400, 450, 280, 60, true);
        assertEquals(450, expandWithoutShortcutBand);
        assertEquals(670, expandWithShortcutBand);
        assertEquals(0, LockscreenImmersiveControlsPolicy.resolveMaxExpandPx(
                0, 2600, 400, 450, 280, 60, true));
    }

    @Test
    public void reconcileActiveWakeStateHealsStaleAodOrScreenOffWithoutResettingRunningTimer() {
        LockscreenImmersiveControlsPolicy.StateMachine sm = armedMachine(4, false, false, 1000L);
        sm.onScreenOff(2000L);
        assertFalse(sm.isScreenOn());

        // Simulated wake tick clears AOD/screen-off and arms 4000ms timer
        LockscreenImmersiveControlsPolicy.Transition woke =
                sm.reconcileActiveWakeState(true, true, true, true, false, 3000L);
        assertTrue(sm.isScreenOn());
        assertFalse(sm.isAodActive());
        assertFalse(sm.areControlsHidden());
        assertEquals(4000L, woke.nextTimerDelayMs);

        // Stale AOD-true arrives or post-wake settle runs after 1500ms: running deadline is preserved
        LockscreenImmersiveControlsPolicy.Transition tick =
                sm.reconcileActiveWakeState(true, true, true, true, false, 4500L);
        assertEquals(2500L, tick.nextTimerDelayMs);

        // If AOD became stuck true again while interactive, reconcileActiveWakeState heals it cleanly
        sm.onAodChanged(true, 4600L);
        assertTrue(sm.isAodActive());
        LockscreenImmersiveControlsPolicy.Transition healed =
                sm.reconcileActiveWakeState(true, true, true, true, false, 5000L);
        assertFalse(sm.isAodActive());
        assertFalse(sm.isInSleepOrAodSession());
        assertEquals(4000L, healed.nextTimerDelayMs);
        assertTrue(sm.onIdleTimerFired(9000L).controlsHidden);
    }

    @Test
    public void wakeFromAodAfterTransientRecyclerHidePreservesPlaybackAndArmsAutoHideTimer() {
        LockscreenImmersiveControlsPolicy.StateMachine sm = armedMachine(4, false, false, 1000L);
        sm.onScreenOff(2000L);
        sm.onAodChanged(true, 2050L);

        // View-detach during AOD calls onLyricModeChanged(false, false, lastPlaying, lastTimed, ...)
        sm.onLyricModeChanged(false, false, true, true, false, 2200L);
        assertFalse(sm.isLyricModeActive());
        assertTrue(sm.isPlaying());
        assertTrue(sm.hasTimedLyrics());

        // Wake happens while container is still INVISIBLE (lyricVisible = false)
        LockscreenImmersiveControlsPolicy.Transition earlyWake =
                sm.onScreenOn(true, false, true, true, false, 3000L);
        assertFalse(earlyWake.controlsHidden);
        assertFalse(earlyWake.hasTimer());

        // 250ms later, OplusImmersiveViewManager#applyImmersiveVisibility makes container VISIBLE
        LockscreenImmersiveControlsPolicy.Transition shownWake =
                sm.reconcileActiveWakeState(true, true, true, true, false, 3250L);
        assertTrue(sm.isLyricModeActive());
        assertTrue(sm.canAutoHide());
        assertFalse(shownWake.controlsHidden);
        assertEquals(4000L, shownWake.nextTimerDelayMs);

        // Hides cleanly after 4000ms
        assertTrue(sm.onIdleTimerFired(7250L).controlsHidden);
    }

    @Test
    public void duplicateScreenOnAfterDozingWakePreservesVisibleTapRevealAndActivePointer() {
        LockscreenImmersiveControlsPolicy.StateMachine sm = armedMachine(4, false, false, 1000L);
        sm.onScreenOff(2000L);
        sm.onAodChanged(true, 2020L);

        // StatusBarStateController#setIsDozing(false) fires first when interactive is already true
        LockscreenImmersiveControlsPolicy.Transition dozingWake =
                sm.onScreenOn(true, true, true, true, false, 3000L);
        assertEquals(4000L, dozingWake.nextTimerDelayMs);

        // User starts holding controls while visible before ACTION_SCREEN_ON arrives
        sm.onPointerDown(3200L);
        assertTrue(sm.isPointerDown());

        // Duplicate ACTION_SCREEN_ON arrives 300ms later: must NOT clear active pointerDown
        LockscreenImmersiveControlsPolicy.Transition screenOnDup =
                sm.onScreenOn(true, true, true, true, false, 3300L);
        assertTrue(sm.isPointerDown());
        assertFalse(screenOnDup.hasTimer());

        // Releasing pointer arms fresh 4000ms countdown
        LockscreenImmersiveControlsPolicy.Transition up = sm.onPointerUp(3600L);
        assertFalse(sm.isPointerDown());
        assertEquals(4000L, up.nextTimerDelayMs);
    }

    @Test
    public void environmentTickBetweenWakeAndRecyclerReattachPreservesHiddenAodSession() {
        LockscreenImmersiveControlsPolicy.StateMachine sm = armedMachine(4, false, false, 1000L);
        sm.onIdleTimerFired(5000L);
        assertTrue(sm.areControlsHidden());

        sm.onScreenOff(6000L);
        sm.onAodChanged(true, 6020L);
        sm.onLyricModeChanged(false, false, true, true, false, 6200L);

        // Wake while recycler is still INVISIBLE preserves wasHiddenBeforeScreenOff in session
        LockscreenImmersiveControlsPolicy.Transition wakePending =
                sm.onScreenOn(true, false, true, true, false, 7000L);
        assertFalse(wakePending.controlsHidden);
        assertTrue(sm.isInSleepOrAodSession());
        assertTrue(sm.wasHiddenBeforeScreenOff());

        // Intermediate playback tick before container becomes visible must NOT discard session
        sm.onEnvironmentStateChanged(true, true, true, false, 7100L);
        assertTrue(sm.isInSleepOrAodSession());
        assertTrue(sm.wasHiddenBeforeScreenOff());

        // Container becomes VISIBLE -> restores hidden controls cleanly
        LockscreenImmersiveControlsPolicy.Transition reattached =
                sm.reconcileActiveWakeState(true, true, true, true, false, 7250L);
        assertFalse(sm.isInSleepOrAodSession());
        assertTrue(reattached.controlsHidden);
        assertTrue(reattached.immediate);
    }

    @Test
    public void cardRevealCurvesTrackedBaseAndLockedLyricExitTransitionsBehaveSmoothly() {
        // Hide opacity stays linear; reveal opacity delays past Frame 1 pop and eases smoothly
        assertEquals(0.25f, LockscreenImmersiveControlsPolicy.cardVisualOpacity(0.25, false), 1e-5f);
        assertEquals(0f, LockscreenImmersiveControlsPolicy.cardVisualOpacity(0.036, true), 1e-5f);
        assertTrue(LockscreenImmersiveControlsPolicy.isCardHitBlocked(
                LockscreenImmersiveControlsPolicy.cardVisualOpacity(0.036, true)));
        float reveal25 = LockscreenImmersiveControlsPolicy.cardVisualOpacity(0.25, true);
        float reveal50 = LockscreenImmersiveControlsPolicy.cardVisualOpacity(0.50, true);
        float reveal75 = LockscreenImmersiveControlsPolicy.cardVisualOpacity(0.75, true);
        assertTrue(reveal25 > 0f && reveal25 < reveal50 && reveal50 < reveal75 && reveal75 < 1f);
        assertEquals(1f, LockscreenImmersiveControlsPolicy.cardVisualOpacity(1.0, true), 1e-5f);
        assertEquals(LockscreenImmersiveControlsPolicy.cardVisualOpacity(0.50, true),
                LockscreenImmersiveControlsPolicy.shortcutVisualOpacity(0.50, true), 1e-5f);

        // Blur ramps monotonically and smoothly during reveal
        assertEquals(0.4f, LockscreenImmersiveControlsPolicy.cardBlurFraction(0.4f, false), 1e-5f);
        float blur50 = LockscreenImmersiveControlsPolicy.cardBlurFraction(0.5f, true);
        assertEquals(0.5f, blur50, 1e-4f);
        assertTrue(LockscreenImmersiveControlsPolicy.cardBlurFraction(0.25f, true) < 0.25f);
        assertEquals(1f, LockscreenImmersiveControlsPolicy.cardBlurFraction(1.0f, true), 1e-5f);

        // Base-value tracker keeps saved base when unchanged, adopts external SystemUI update otherwise
        assertEquals(10f, LockscreenImmersiveControlsPolicy.resolveTrackedBaseValue(42f, 10f, 42f, 0.5f), 1e-5f);
        assertEquals(10f, LockscreenImmersiveControlsPolicy.resolveTrackedBaseValue(42.2f, 10f, 42f, 0.5f), 1e-5f);
        assertEquals(120f, LockscreenImmersiveControlsPolicy.resolveTrackedBaseValue(120f, 10f, 42f, 0.5f), 1e-5f);
        assertEquals(10f, LockscreenImmersiveControlsPolicy.resolveTrackedBaseValue(120f, 10f, Float.NaN, 0.5f), 1e-5f);

        // Exiting lyric mode while locked and hidden animates reveal smoothly (immediate == false)
        LockscreenImmersiveControlsPolicy.StateMachine sm = armedMachine(4, false, false, 1000L);
        sm.onIdleTimerFired(5000L);
        assertTrue(sm.areControlsHidden());
        LockscreenImmersiveControlsPolicy.Transition lockedExit =
                sm.onLyricModeChanged(false, true, true, true, false, 6000L);
        assertFalse(lockedExit.controlsHidden);
        assertFalse(lockedExit.immediate);
        assertTrue(lockedExit.stateChanged);

        // Unlock (keyguardLocked = false or onUserPresent) restores via deferred silent restore
        LockscreenImmersiveControlsPolicy.StateMachine smUnlock = armedMachine(4, false, false, 1000L);
        smUnlock.onIdleTimerFired(5000L);
        LockscreenImmersiveControlsPolicy.Transition unlockedExit =
                smUnlock.onLyricModeChanged(false, false, false, false, false, 6000L);
        assertFalse(unlockedExit.controlsHidden);
        assertTrue(unlockedExit.immediate);
        assertTrue(unlockedExit.deferSilentRestore);
        assertTrue(unlockedExit.deferRestoreShortcuts);
    }

    @Test
    public void classifyImmersiveHideTargetDistinguishesStackCapsuleAndKeyguardDismiss() {
        assertEquals(
                LockscreenImmersiveControlsPolicy.ImmersiveExitTarget.RETURN_TO_STACK,
                LockscreenImmersiveControlsPolicy.classifyImmersiveHideTarget(
                        0, true, "ImmersiveGoBack"));
        assertEquals(
                LockscreenImmersiveControlsPolicy.ImmersiveExitTarget.RETURN_TO_STACK,
                LockscreenImmersiveControlsPolicy.classifyImmersiveHideTarget(
                        3, true, "ExtStateTouchSwipeTransition:l_swipe_up:isFromImmersive"));
        assertEquals(
                LockscreenImmersiveControlsPolicy.ImmersiveExitTarget.COLLAPSE_TO_CAPSULE,
                LockscreenImmersiveControlsPolicy.classifyImmersiveHideTarget(
                        1, true, "ImmersiveGoCapsule"));
        assertEquals(
                LockscreenImmersiveControlsPolicy.ImmersiveExitTarget.DISMISS_KEYGUARD,
                LockscreenImmersiveControlsPolicy.classifyImmersiveHideTarget(
                        0, false, "stateChanged:SHADE:immersive:pause"));
        assertEquals(
                LockscreenImmersiveControlsPolicy.ImmersiveExitTarget.DISMISS_KEYGUARD,
                LockscreenImmersiveControlsPolicy.classifyImmersiveHideTarget(
                        0, true, "handleExitKeyguard"));
        assertEquals(
                LockscreenImmersiveControlsPolicy.ImmersiveExitTarget.DISMISS_KEYGUARD,
                LockscreenImmersiveControlsPolicy.classifyImmersiveHideTarget(
                        9, true, "unknown"));
    }

    @Test
    public void swipeUpUnlockBouncerAndCapsuleExitSuppressCardFlashViaDeferredSilentRestore() {
        // Case 1: Swipe-up to bouncer -> SystemUI suppresses immersive view -> must NOT flash card on recycler hide
        LockscreenImmersiveControlsPolicy.StateMachine smBouncer = armedMachine(4, false, false, 1000L);
        smBouncer.onIdleTimerFired(5000L);
        assertTrue(smBouncer.areControlsHidden());

        LockscreenImmersiveControlsPolicy.Transition bouncerShown =
                smBouncer.onSystemUiSuppressionChanged(true, 6000L);
        assertTrue(bouncerShown.controlsHidden);
        assertTrue(smBouncer.isSystemUiSuppressed());

        LockscreenImmersiveControlsPolicy.Transition hiddenWhileSuppressed =
                smBouncer.onLyricModeChanged(false, true, true, true, false, 6050L);
        assertTrue(hiddenWhileSuppressed.controlsHidden);
        assertFalse(hiddenWhileSuppressed.stateChanged);

        // User completes unlock on bouncer -> deferred silent restore protects dismissal transition
        LockscreenImmersiveControlsPolicy.Transition unlocked = smBouncer.onUserPresent(6500L);
        assertFalse(unlocked.controlsHidden);
        assertTrue(unlocked.immediate);
        assertTrue(unlocked.deferSilentRestore);
        assertTrue(unlocked.deferRestoreShortcuts);
        assertFalse(smBouncer.isSystemUiSuppressed());

        // Case 2: Swiping/backing to Capsule -> deferred silent restore for card, shortcuts restore immediately
        LockscreenImmersiveControlsPolicy.StateMachine smCapsule = armedMachine(4, false, false, 1000L);
        smCapsule.onIdleTimerFired(5000L);
        LockscreenImmersiveControlsPolicy.Transition capsuleHide =
                smCapsule.onImmersiveHideStarted(
                        LockscreenImmersiveControlsPolicy.ImmersiveExitTarget.COLLAPSE_TO_CAPSULE,
                        6000L);
        assertFalse(capsuleHide.controlsHidden);
        assertTrue(capsuleHide.immediate);
        assertTrue(capsuleHide.stateChanged);
        assertTrue(capsuleHide.deferSilentRestore);
        assertFalse(capsuleHide.deferRestoreShortcuts);

        // Subsequent late recycler-hide callback does not snap or cancel deferred silent restore
        LockscreenImmersiveControlsPolicy.Transition lateHide =
                smCapsule.onLyricModeChanged(false, true, true, true, false, 6200L);
        assertFalse(lateHide.controlsHidden);
        assertFalse(lateHide.immediate);
        assertFalse(lateHide.stateChanged);

        // Case 3: Direct swipe-to-unlock exit (e.g. handleExitKeyguard) while hidden
        LockscreenImmersiveControlsPolicy.StateMachine smDismiss = armedMachine(4, false, false, 1000L);
        smDismiss.onIdleTimerFired(5000L);
        LockscreenImmersiveControlsPolicy.Transition dismissHide =
                smDismiss.onImmersiveHideStarted(
                        LockscreenImmersiveControlsPolicy.ImmersiveExitTarget.DISMISS_KEYGUARD,
                        6000L);
        assertFalse(dismissHide.controlsHidden);
        assertTrue(dismissHide.immediate);
        assertTrue(dismissHide.deferSilentRestore);
        assertTrue(dismissHide.deferRestoreShortcuts);
    }

    @Test
    public void immersiveHideToStackRevealsSmoothlyAndSubsequentRecyclerHideDoesNotSnapSpring() {
        LockscreenImmersiveControlsPolicy.StateMachine sm = armedMachine(4, false, false, 1000L);
        sm.onIdleTimerFired(5000L);
        assertTrue(sm.areControlsHidden());

        // Returning to stack starts smooth reveal right when ImmersiveCardControl#hide fires
        LockscreenImmersiveControlsPolicy.Transition stackHide =
                sm.onImmersiveHideStarted(
                        LockscreenImmersiveControlsPolicy.ImmersiveExitTarget.RETURN_TO_STACK,
                        6000L);
        assertFalse(stackHide.controlsHidden);
        assertFalse(stackHide.immediate);
        assertTrue(stackHide.stateChanged);
        assertFalse(stackHide.deferSilentRestore);

        // Subsequent recycler-hidden signal after animation starts must keep smooth reveal running
        LockscreenImmersiveControlsPolicy.Transition laterHidden =
                sm.onLyricModeChanged(false, true, true, true, false, 6200L);
        assertFalse(laterHidden.controlsHidden);
        assertFalse(laterHidden.immediate);
        assertFalse(laterHidden.stateChanged);

        // Re-entering lyrics clears pendingExitHandled cleanly
        LockscreenImmersiveControlsPolicy.Transition reenter =
                sm.onLyricModeChanged(true, true, true, true, false, 8000L);
        assertFalse(reenter.controlsHidden);
        assertTrue(reenter.hasTimer());
    }

    @Test
    public void cardBlurRateLimitAndExternalResetRecoveryWorkSmoothly() {
        assertTrue(LockscreenImmersiveControlsPolicy.shouldApplyCardBlurAmount(
                1.0f, 0.9f, 1.0f, Float.NaN));
        assertTrue(LockscreenImmersiveControlsPolicy.shouldApplyCardBlurAmount(
                1.0f, 0.21f, 1.0f, 0.2f));
        assertTrue(LockscreenImmersiveControlsPolicy.shouldApplyCardBlurAmount(
                0.5f, 0f, 1.0f, 0.5f));
        assertTrue(LockscreenImmersiveControlsPolicy.shouldApplyCardBlurAmount(
                0.98f, 1.0f, 1.0f, 0.98f));
        assertFalse(LockscreenImmersiveControlsPolicy.shouldApplyCardBlurAmount(
                0.5f, 0.52f, 1.0f, 0.5f));
        assertTrue(LockscreenImmersiveControlsPolicy.shouldApplyCardBlurAmount(
                0.5f, 0.54f, 1.0f, 0.5f));

        assertEquals(1.0f, LockscreenImmersiveControlsPolicy.resolveSavedBlurAmount(
                0f, 1.0f, 0.5f, 0.5f, 1.0f), 1e-5f);
        assertEquals(0.8f, LockscreenImmersiveControlsPolicy.resolveSavedBlurAmount(
                0.8f, 1.0f, 0.5f, 1.0f, 1.0f), 1e-5f);
        assertEquals(1.2f, LockscreenImmersiveControlsPolicy.resolveSavedBlurAmount(
                1.2f, 1.0f, 0.5f, 0.6f, 1.0f), 1e-5f);

        assertFalse(LockscreenImmersiveControlsPolicy.resolveCardChildrenVisible(true, true));
        assertTrue(LockscreenImmersiveControlsPolicy.resolveCardChildrenVisible(true, false));
        assertTrue(LockscreenImmersiveControlsPolicy.resolveCardChildrenVisible(false, true));
        assertTrue(LockscreenImmersiveControlsPolicy.resolveCardChildrenVisible(false, false));
    }

    @Test
    public void blurTypeRoutingWarmupAlphaAndBackgroundVisibilityPreventPlatformBlurFlicker() {
        assertFalse(LockscreenImmersiveControlsPolicy.requiresSeparateBlurProxyFade(
                "com.oplusos.systemui.common.blurability.ViewBlurProxy$BlurType$BlurTypePlatformStatic", true));
        assertFalse(LockscreenImmersiveControlsPolicy.requiresSeparateBlurProxyFade(
                "com.oplusos.systemui.common.blurability.ViewBlurProxy$BlurType$BlurTypeStatic", true));
        assertFalse(LockscreenImmersiveControlsPolicy.requiresSeparateBlurProxyFade(
                "com.oplusos.systemui.common.blurability.ViewBlurProxy$BlurType$BlurTypeBlendWallpaper", true));
        assertFalse(LockscreenImmersiveControlsPolicy.requiresSeparateBlurProxyFade(
                "com.oplusos.systemui.common.blurability.ViewBlurProxy$BlurType$BlurTypeNon", true));
        assertTrue(LockscreenImmersiveControlsPolicy.requiresSeparateBlurProxyFade(
                "com.oplusos.systemui.common.blurability.ViewBlurProxy$BlurType$BlurTypeMotion", true));
        assertTrue(LockscreenImmersiveControlsPolicy.requiresSeparateBlurProxyFade(null, false));
        assertTrue(LockscreenImmersiveControlsPolicy.requiresSeparateBlurProxyFade(
                "BlurTypePlatformStatic", false));

        // Imperceptible warm-up alpha only applies during active reveal on unified alpha blur types
        assertEquals(
                LockscreenImmersiveControlsPolicy.CARD_REVEAL_WARMUP_ALPHA,
                LockscreenImmersiveControlsPolicy.resolveCardAppliedAlpha(1f, 0f, 1.0, true, false),
                1e-6f);
        assertEquals(
                0f,
                LockscreenImmersiveControlsPolicy.resolveCardAppliedAlpha(1f, 0f, 0.0, false, false),
                1e-6f);
        assertEquals(
                0f,
                LockscreenImmersiveControlsPolicy.resolveCardAppliedAlpha(1f, 0f, 1.0, true, true),
                1e-6f);
        assertEquals(
                0.4f,
                LockscreenImmersiveControlsPolicy.resolveCardAppliedAlpha(0.8f, 0.5f, 1.0, true, false),
                1e-6f);
        assertEquals(
                0f,
                LockscreenImmersiveControlsPolicy.resolveCardAppliedAlpha(0f, 0f, 1.0, true, false),
                1e-6f);

        assertFalse(LockscreenImmersiveControlsPolicy.shouldHideCardChildWhenSettled(true));
        assertTrue(LockscreenImmersiveControlsPolicy.shouldHideCardChildWhenSettled(false));
    }

    @Test
    public void synchronizedCurtainChoreographyLocksCardAndLyricEdgesOneToOne() {
        assertEquals(1, LockscreenImmersiveControlsPolicy.BG_EXPAND_ANIMATING_MIN_DELTA_PX);
        assertEquals(0f, LockscreenImmersiveControlsPolicy.synchronizedCardVisualOpacity(0.0), 1e-6f);
        assertEquals(1f, LockscreenImmersiveControlsPolicy.synchronizedCardVisualOpacity(1.0), 1e-6f);
        assertEquals(0f, LockscreenImmersiveControlsPolicy.synchronizedLyricExpandProgress(0.0), 1e-6f);
        assertEquals(1f, LockscreenImmersiveControlsPolicy.synchronizedLyricExpandProgress(1.0), 1e-6f);

        // Monotonicity and exact 1:1 edge coupling across [0, 1] (with and without bottom shortcut band)
        float prevCard = -1f;
        float prevLyric = -1f;
        for (int i = 0; i <= 100; i++) {
            double p = i / 100.0;
            float card = LockscreenImmersiveControlsPolicy.synchronizedCardVisualOpacity(p);
            float lyric = LockscreenImmersiveControlsPolicy.synchronizedLyricExpandProgress(p);
            assertTrue(card >= prevCard - 1e-6f);
            assertTrue(lyric >= prevLyric - 1e-6f);
            prevCard = card;
            prevLyric = lyric;

            float slideWithBand =
                    LockscreenImmersiveControlsPolicy.curtainCardTranslationYPx(p, 904, 576, 4f);
            int extraWithBand = LockscreenImmersiveControlsPolicy.synchronizedExtraBottomPx(p, 904);
            assertTrue(Math.abs(slideWithBand - extraWithBand) <= 0.5f);

            float slideCardOnly =
                    LockscreenImmersiveControlsPolicy.curtainCardTranslationYPx(p, 576, 576, 4f);
            int extraCardOnly = LockscreenImmersiveControlsPolicy.synchronizedExtraBottomPx(p, 576);
            assertTrue(Math.abs(slideCardOnly - extraCardOnly) <= 0.5f);
        }

        // Reveal warm-up band at bottom edge keeps imperceptible alpha before smooth fade-in
        assertEquals(0f, LockscreenImmersiveControlsPolicy.synchronizedCardVisualOpacity(0.0), 1e-6f);
        assertEquals(0f, LockscreenImmersiveControlsPolicy.synchronizedCardVisualOpacity(0.05), 1e-6f);
        assertEquals(
                LockscreenImmersiveControlsPolicy.CARD_REVEAL_WARMUP_ALPHA,
                LockscreenImmersiveControlsPolicy.resolveCardAppliedAlpha(1f, 0f, 1.0, true, false),
                1e-6f);

        // Mid-slide visibility and pixel mapping
        float midCard = LockscreenImmersiveControlsPolicy.synchronizedCardVisualOpacity(0.5);
        assertTrue(midCard > 0.5f && midCard < 0.7f);
        assertEquals(452, LockscreenImmersiveControlsPolicy.synchronizedExtraBottomPx(0.5, 904));
        assertEquals(0, LockscreenImmersiveControlsPolicy.synchronizedExtraBottomPx(0.0, 904));
        assertEquals(904, LockscreenImmersiveControlsPolicy.synchronizedExtraBottomPx(1.0, 904));

        // Fallback curtain travel when maxExpandPx is unavailable
        assertEquals(576f, LockscreenImmersiveControlsPolicy.resolveCardCurtainTravelPx(0, 576, 4f), 1e-4f);
        assertEquals(128f, LockscreenImmersiveControlsPolicy.resolveCardCurtainTravelPx(0, 0, 4f), 1e-4f);
        assertEquals(224f, LockscreenImmersiveControlsPolicy.curtainShortcutTranslationYPx(1.0, 4f), 1e-4f);
    }

    @Test
    public void externalBaseTranslationYAndHiddenTouchBlockingGuardAgainstRevealJump() {
        // Prefers authoritative ViewState.mYTranslation over transient incoming Y
        assertEquals(
                2184f,
                LockscreenImmersiveControlsPolicy.resolveExternalCardBaseTranslationY(
                        true, 2184f, 2312f, 2000f),
                1e-4f);
        // Falls back to incoming Y when ViewState is unavailable
        assertEquals(
                2312f,
                LockscreenImmersiveControlsPolicy.resolveExternalCardBaseTranslationY(
                        false, Float.NaN, 2312f, 2000f),
                1e-4f);
        // Preserves current base on non-finite input
        assertEquals(
                2000f,
                LockscreenImmersiveControlsPolicy.resolveExternalCardBaseTranslationY(
                        false, Float.NaN, Float.NaN, 2000f),
                1e-4f);

        // Blocks card touches while pending silent restore, hidden, hiding, or hit-blocked
        assertTrue(LockscreenImmersiveControlsPolicy.shouldBlockCardTouch(
                true, false, false, 1.0, 1.0f));
        assertTrue(LockscreenImmersiveControlsPolicy.shouldBlockCardTouch(
                false, true, true, 0.0, 0.0f));
        assertTrue(LockscreenImmersiveControlsPolicy.shouldBlockCardTouch(
                false, true, false, 0.0, 0.8f));
        assertTrue(LockscreenImmersiveControlsPolicy.shouldBlockCardTouch(
                false, true, false, 1.0, 0.005f));
        assertFalse(LockscreenImmersiveControlsPolicy.shouldBlockCardTouch(
                false, true, false, 1.0, 0.5f));
        assertFalse(LockscreenImmersiveControlsPolicy.shouldBlockCardTouch(
                false, false, true, 0.0, 0.0f));
    }

    @Test
    public void springSettlePrecisionStaysSubPixelAcrossFullCurtainTravel() {
        LockscreenImmersiveControlsPolicy.Spring1D layout =
                new LockscreenImmersiveControlsPolicy.Spring1D(1.0);
        layout.retarget(0.0, false, false);

        double maxResidualPx = 0.0;
        int frames = 0;
        while (!layout.isSettled() && frames < 60) {
            double prevVal = layout.value();
            layout.advance(1.0 / 60.0);
            frames++;
            if (layout.isSettled()) {
                maxResidualPx = Math.abs(prevVal - layout.value()) * 904.0;
            }
        }
        assertTrue("Expected Spring A to settle within 60 frames, got " + frames, layout.isSettled());
        assertEquals(0.0, layout.value(), 1e-6);
        assertTrue("Expected sub-pixel settle step (< 0.5px), got " + maxResidualPx, maxResidualPx < 0.5);
    }

    @Test
    public void notificationCapsuleCurtainSettingsTranslationTouchAndWarmupAlpha() {
        LockscreenImmersiveControlsPolicy.StateMachine sm =
                new LockscreenImmersiveControlsPolicy.StateMachine();
        assertFalse(sm.isHideNotificationCapsule());
        assertFalse(sm.isNotificationCapsuleHidden());

        // 7-arg overload enables immersive + hideShortcuts + hideNotificationCapsule
        sm.onSettingsChanged(true, true, true, false, false, 4, 1000L);
        sm.onLyricModeChanged(true, true, true, true, false, 1000L);
        sm.onIdleTimerFired(5000L);
        assertTrue(sm.isNotificationCapsuleHidden());

        // Turning off hideNotificationCapsule clears isNotificationCapsuleHidden while controls remain hidden
        sm.onSettingsChanged(true, true, false, false, false, 4, 5100L);
        assertFalse(sm.isHideNotificationCapsule());
        assertFalse(sm.isNotificationCapsuleHidden());
        assertTrue(sm.areControlsHidden());

        // 56dp curtain translation matches bottom shortcuts
        assertEquals(
                LockscreenImmersiveControlsPolicy.curtainShortcutTranslationYPx(0.5, 3f),
                LockscreenImmersiveControlsPolicy.curtainNotificationCapsuleTranslationYPx(0.5, 3f),
                1e-4f);
        assertEquals(
                168f,
                LockscreenImmersiveControlsPolicy.curtainNotificationCapsuleTranslationYPx(1.0, 3f),
                1e-4f);

        // Touch blocking respects hideCapsuleEnabled
        assertFalse(LockscreenImmersiveControlsPolicy.shouldBlockCapsuleTouchDuringImmersive(
                false, true, true, 0.0, 0.0f));
        assertTrue(LockscreenImmersiveControlsPolicy.shouldBlockCapsuleTouchDuringImmersive(
                true, true, false, 1.0, 1.0f));
        assertTrue(LockscreenImmersiveControlsPolicy.shouldBlockCapsuleTouchDuringImmersive(
                true, false, true, 0.0, 0.0f));
        assertTrue(LockscreenImmersiveControlsPolicy.shouldBlockCapsuleTouchDuringImmersive(
                true, false, false, 0.0, 0.8f));
        assertTrue(LockscreenImmersiveControlsPolicy.shouldBlockCapsuleTouchDuringImmersive(
                true, false, false, 1.0, 0.005f));
        assertFalse(LockscreenImmersiveControlsPolicy.shouldBlockCapsuleTouchDuringImmersive(
                true, false, false, 1.0, 0.5f));

        // 0.002f warm-up alpha during reveal prevents BlurTypePlatformStatic flicker
        assertEquals(
                LockscreenImmersiveControlsPolicy.CARD_REVEAL_WARMUP_ALPHA,
                LockscreenImmersiveControlsPolicy.resolveCapsuleImmersiveAlpha(1f, 0f, 1.0, true),
                1e-6f);
        assertEquals(
                0f,
                LockscreenImmersiveControlsPolicy.resolveCapsuleImmersiveAlpha(1f, 0f, 0.0, false),
                1e-6f);
        assertEquals(
                0.5f,
                LockscreenImmersiveControlsPolicy.resolveCapsuleImmersiveAlpha(1f, 0.5f, 1.0, true),
                1e-6f);
    }

    @Test
    public void curtainVisualTrimAndThrottledBlurSyncSupportSmoothExit() {
        assertEquals(0, LockscreenImmersiveControlsPolicy.curtainVisualTrimPx(904, 904));
        assertEquals(452, LockscreenImmersiveControlsPolicy.curtainVisualTrimPx(904, 452));
        assertEquals(904, LockscreenImmersiveControlsPolicy.curtainVisualTrimPx(904, 0));
        assertEquals(904, LockscreenImmersiveControlsPolicy.curtainVisualTrimPx(904, -10));
        assertEquals(0, LockscreenImmersiveControlsPolicy.curtainVisualTrimPx(904, 1200));
        assertEquals(0, LockscreenImmersiveControlsPolicy.curtainVisualTrimPx(0, 100));
        assertEquals(0, LockscreenImmersiveControlsPolicy.curtainVisualTrimPx(-50, 0));

        assertTrue(LockscreenImmersiveControlsPolicy.shouldSyncCurtainBlur(400, -1, 0L, false));
        assertFalse(LockscreenImmersiveControlsPolicy.shouldSyncCurtainBlur(400, 400, 100L, false));
        assertFalse(LockscreenImmersiveControlsPolicy.shouldSyncCurtainBlur(410, 400, 100L, false));
        assertFalse(LockscreenImmersiveControlsPolicy.shouldSyncCurtainBlur(430, 400, 16L, false));
        assertTrue(LockscreenImmersiveControlsPolicy.shouldSyncCurtainBlur(424, 400, 32L, false));
        assertTrue(LockscreenImmersiveControlsPolicy.shouldSyncCurtainBlur(464, 400, 8L, false));
        assertFalse(LockscreenImmersiveControlsPolicy.shouldSyncCurtainBlur(0, 0, 0L, true));
        assertTrue(LockscreenImmersiveControlsPolicy.shouldSyncCurtainBlur(0, 12, 0L, true));
    }

    @Test
    public void curtainBlurQuantizationRoundsUpSafelyWithoutShrinkingVisibleViewport() {
        // Density 4x -> step = 64px; 3x -> step = 48px; rounded-up quantized extra never trails visibleExtra.
        assertEquals(0, LockscreenImmersiveControlsPolicy.quantizeCurtainBlurExtraPx(0, 904, 4f));
        assertEquals(0, LockscreenImmersiveControlsPolicy.quantizeCurtainBlurExtraPx(-5, 904, 4f));
        assertEquals(0, LockscreenImmersiveControlsPolicy.quantizeCurtainBlurExtraPx(120, 0, 4f));
        assertEquals(64, LockscreenImmersiveControlsPolicy.quantizeCurtainBlurExtraPx(1, 904, 4f));
        assertEquals(64, LockscreenImmersiveControlsPolicy.quantizeCurtainBlurExtraPx(64, 904, 4f));
        assertEquals(128, LockscreenImmersiveControlsPolicy.quantizeCurtainBlurExtraPx(65, 904, 4f));
        assertEquals(904, LockscreenImmersiveControlsPolicy.quantizeCurtainBlurExtraPx(900, 904, 4f));
        assertEquals(904, LockscreenImmersiveControlsPolicy.quantizeCurtainBlurExtraPx(1000, 904, 4f));
        assertEquals(48, LockscreenImmersiveControlsPolicy.quantizeCurtainBlurExtraPx(20, 576, 3f));

        // Viewport blur height combines stable H_base = recyclerHeight - layoutExtra with quantized syncedExtra.
        assertEquals(-1, LockscreenImmersiveControlsPolicy.resolveCurtainBlurViewportHeightPx(0, 904, 128));
        assertEquals(-1, LockscreenImmersiveControlsPolicy.resolveCurtainBlurViewportHeightPx(2420, 0, 0));
        assertEquals(1516, LockscreenImmersiveControlsPolicy.resolveCurtainBlurViewportHeightPx(2420, 904, 0));
        assertEquals(1644, LockscreenImmersiveControlsPolicy.resolveCurtainBlurViewportHeightPx(2420, 904, 128));
        assertEquals(2420, LockscreenImmersiveControlsPolicy.resolveCurtainBlurViewportHeightPx(2420, 904, 1200));
    }

    private static LockscreenImmersiveControlsPolicy.StateMachine armedMachine(
            int delaySeconds, boolean revealTrack, boolean revealScreenOffTrack, long nowMs) {
        LockscreenImmersiveControlsPolicy.StateMachine sm =
                new LockscreenImmersiveControlsPolicy.StateMachine();
        sm.onSettingsChanged(true, revealTrack, revealScreenOffTrack, delaySeconds, nowMs);
        sm.onLyricModeChanged(true, true, true, true, false, nowMs);
        return sm;
    }
}
