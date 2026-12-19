package com.naivety.zhicolor.bridge;

/**
 * Pure-JVM state machine, gesture arbiter, and Apple Music dual-spring physics for
 * auto-hiding ColorOS 17 lockscreen playback controls in full-screen lyrics mode.
 *
 * <p>Timing and physics match iOS 27 Apple Music verified constants:
 * default idle timeout {@code 4000 ms}, position/reveal spring {@code (k=300, c=40, m=1)},
 * fast fade-out spring {@code (k=986, c=62, m=1)}, and {@code 150 ms} translation-button reveal delay.</p>
 */
public final class LockscreenImmersiveControlsPolicy {
    public static final long DEFAULT_IDLE_DELAY_MS =
            LyricAppearanceSettings.DEFAULT_IMMERSIVE_IDLE_DELAY_SECONDS * 1000L;
    public static final long MIN_IDLE_DELAY_MS =
            LyricAppearanceSettings.MIN_IMMERSIVE_IDLE_DELAY_SECONDS * 1000L;
    public static final long MAX_IDLE_DELAY_MS =
            LyricAppearanceSettings.MAX_IMMERSIVE_IDLE_DELAY_SECONDS * 1000L;

    /** Apple NowPlayingControlsViewController position/layout/reveal spring: k=300, c=40, m=1. */
    public static final double LAYOUT_SPRING_STIFFNESS = 300.0;
    public static final double LAYOUT_SPRING_DAMPING = 40.0;

    /** Apple NowPlayingControlsViewController fast fade-out spring: k=986, c=62, m=1. */
    public static final double FADE_OUT_SPRING_STIFFNESS = 986.0;
    public static final double FADE_OUT_SPRING_DAMPING = 62.0;

    /** Card drop distance (dp), expansion scale, bottom pivot, and reveal ramp bounds. */
    public static final float CARD_HIDE_TRANSLATION_Y_DP = 32f;
    public static final float CARD_HIDE_MIN_SCALE = 0.91f;
    public static final float CARD_PIVOT_Y_FRACTION = 0.82f;
    public static final float CARD_REVEAL_OPACITY_FLOOR = 0.06f;
    public static final float CARD_REVEAL_OPACITY_CEIL = 0.94f;
    public static final float CARD_HIT_BLOCKED_ALPHA_THRESHOLD = 0.01f;
    public static final float CARD_BLUR_STEP_THRESHOLD = 0.04f;
    public static final float CARD_BLUR_EXTERNAL_DRIFT_TOLERANCE = 0.015f;
    public static final int BG_EXPAND_ANIMATING_MIN_DELTA_PX = 1;
    public static final int CURTAIN_BLUR_SYNC_MIN_DELTA_PX = 24;
    public static final int CURTAIN_BLUR_SYNC_FAST_DELTA_PX = 64;
    public static final long CURTAIN_BLUR_SYNC_MIN_INTERVAL_MS = 32L;
    public static final float CURTAIN_BLUR_QUANTIZE_STEP_DP = 16f;

    /**
     * Imperceptible non-zero alpha (0.002 * 255 = 0.51 -> 0 in 8-bit output) used during the
     * reveal warm-up window so HWUI draws ColorOS 17 {@code PlatformBlurDrawable}'s
     * {@code RenderNode} and completes SurfaceFlinger blur registration before visible fade-in.
     */
    public static final float CARD_REVEAL_WARMUP_ALPHA = 0.002f;

    /**
     * 1:1 directional curtain phase windows on the shared Spring A timeline ({@code k=300, c=40})
     * so the control card slides cleanly across the full lyric expansion range in lockstep with
     * the lyric viewport edge, keeping a brief warm-up band at the bottom edge on reveal and full
     * C1 continuity on mid-flight reversal.
     */
    public static final float SYNC_CARD_OPACITY_START = 0.06f;
    public static final float SYNC_CARD_OPACITY_END = 0.88f;
    public static final float SYNC_LYRIC_EXPAND_START = 0.0f;
    public static final float SYNC_LYRIC_EXPAND_END = 1.0f;

    /** Bottom lockscreen shortcut drop distance (dp) and subtle shrink on hide. */
    public static final float SHORTCUT_HIDE_TRANSLATION_Y_DP = 24f;
    public static final float SHORTCUT_CURTAIN_TRANSLATION_Y_DP = 56f;
    public static final float SHORTCUT_HIDE_MIN_SCALE = 0.92f;

    /** Sub-pixel settle tolerances so a full curtain slide settles without a visible tail snap. */
    public static final double SPRING_SETTLE_OFFSET_EPSILON = 0.0005;
    public static final double SPRING_SETTLE_VELOCITY_EPSILON = 0.005;
    public static final double SPRING_MAX_DURATION_SEC = 1.35;

    /** Apple NowPlayingLyricsViewController control reveal delay before overlay button fades in. */
    public static final long TRANSLATION_BUTTON_REVEAL_DELAY_MS = 150L;
    public static final long TRANSLATION_BUTTON_REVEAL_FADE_MS = 220L;

    public static final long REDUCED_MOTION_FADE_DURATION_MS = 300L;
    public static final long NO_TIMER = -1L;

    private LockscreenImmersiveControlsPolicy() {
    }

    public static long clampIdleDelayMs(long delayMs) {
        if (delayMs <= 0L) {
            return DEFAULT_IDLE_DELAY_MS;
        }
        return Math.max(MIN_IDLE_DELAY_MS, Math.min(MAX_IDLE_DELAY_MS, delayMs));
    }

    /** Target transition when ColorOS exits lockscreen immersive mode. */
    public enum ImmersiveExitTarget {
        RETURN_TO_STACK,
        COLLAPSE_TO_CAPSULE,
        DISMISS_KEYGUARD
    }

    /** Classifies the native {@code ImmersiveCardControl#hide} target. */
    public static ImmersiveExitTarget classifyImmersiveHideTarget(
            int toState, boolean animate, String reason) {
        if (!animate) {
            return ImmersiveExitTarget.DISMISS_KEYGUARD;
        }
        String normalized = reason == null ? "" : reason.toLowerCase(java.util.Locale.ROOT);
        if (normalized.contains("shade")
                || normalized.contains("exitkeyguard")
                || normalized.contains("pause")
                || normalized.contains("dismiss")
                || normalized.contains("unlock")) {
            return ImmersiveExitTarget.DISMISS_KEYGUARD;
        }
        if (toState == 1) {
            return ImmersiveExitTarget.COLLAPSE_TO_CAPSULE;
        }
        if (toState == 0 || toState == 3) {
            return ImmersiveExitTarget.RETURN_TO_STACK;
        }
        return ImmersiveExitTarget.DISMISS_KEYGUARD;
    }

    /** Immutable output of one state-machine transition. */
    public static final class Transition {
        public final boolean controlsHidden;
        public final boolean immediate;
        public final long nextTimerDelayMs;
        public final boolean stateChanged;
        public final boolean deferSilentRestore;
        public final boolean deferRestoreShortcuts;

        Transition(
                boolean controlsHidden,
                boolean immediate,
                long nextTimerDelayMs,
                boolean stateChanged) {
            this(controlsHidden, immediate, nextTimerDelayMs, stateChanged, false, false);
        }

        Transition(
                boolean controlsHidden,
                boolean immediate,
                long nextTimerDelayMs,
                boolean stateChanged,
                boolean deferSilentRestore,
                boolean deferRestoreShortcuts) {
            this.controlsHidden = controlsHidden;
            this.immediate = immediate;
            this.nextTimerDelayMs = nextTimerDelayMs;
            this.stateChanged = stateChanged;
            this.deferSilentRestore = deferSilentRestore;
            this.deferRestoreShortcuts = deferRestoreShortcuts;
        }

        public boolean hasTimer() {
            return nextTimerDelayMs > 0L;
        }
    }

    /** Exact closed-form 1D damped harmonic oscillator for Spring A (k=300, c=40) and Spring B (k=986, c=62). */
    public static final class Spring1D {
        private double x0;
        private double v0;
        private double target;
        private double currentX;
        private double currentV;
        private double elapsedSec;
        private boolean useFadeOutSpring;
        private boolean settled;

        public Spring1D(double initialValue) {
            this.x0 = initialValue;
            this.target = initialValue;
            this.currentX = initialValue;
            this.settled = true;
        }

        public double value() {
            return currentX;
        }

        public double velocity() {
            return currentV;
        }

        public double target() {
            return target;
        }

        public boolean isSettled() {
            return settled;
        }

        public boolean usesFadeOutSpring() {
            return useFadeOutSpring;
        }

        public void retarget(double nextTarget, boolean fadeOutSpring, boolean immediate) {
            if (immediate) {
                x0 = nextTarget;
                v0 = 0.0;
                target = nextTarget;
                currentX = nextTarget;
                currentV = 0.0;
                elapsedSec = 0.0;
                useFadeOutSpring = fadeOutSpring;
                settled = true;
                return;
            }
            if (Math.abs(target - nextTarget) < 1e-6 && useFadeOutSpring == fadeOutSpring) {
                if (settled || (Math.abs(currentX - nextTarget) < SPRING_SETTLE_OFFSET_EPSILON
                        && Math.abs(currentV) < SPRING_SETTLE_VELOCITY_EPSILON)) {
                    x0 = nextTarget;
                    v0 = 0.0;
                    currentX = nextTarget;
                    currentV = 0.0;
                    settled = true;
                }
                return;
            }
            if (Math.abs(currentX - nextTarget) < SPRING_SETTLE_OFFSET_EPSILON
                    && Math.abs(currentV) < SPRING_SETTLE_VELOCITY_EPSILON) {
                x0 = nextTarget;
                v0 = 0.0;
                target = nextTarget;
                currentX = nextTarget;
                currentV = 0.0;
                elapsedSec = 0.0;
                useFadeOutSpring = fadeOutSpring;
                settled = true;
                return;
            }
            x0 = currentX;
            v0 = currentV;
            target = nextTarget;
            useFadeOutSpring = fadeOutSpring;
            elapsedSec = 0.0;
            settled = false;
        }

        public boolean advance(double dtSec) {
            if (settled || dtSec <= 0.0 || !Double.isFinite(dtSec)) {
                return !settled;
            }
            elapsedSec += dtSec;
            double d0 = x0 - target;
            double t = elapsedSec;
            double offset;
            double vel;

            if (useFadeOutSpring) {
                // k=986, c=62, m=1 -> gamma = 31.0, omega_d = sqrt(986 - 31^2) = 5.0
                double exp = Math.exp(-31.0 * t);
                double cos = Math.cos(5.0 * t);
                double sin = Math.sin(5.0 * t);
                double a = d0;
                double b = (v0 + 31.0 * d0) / 5.0;
                offset = exp * (a * cos + b * sin);
                vel = exp * ((-31.0 * a + 5.0 * b) * cos + (-31.0 * b - 5.0 * a) * sin);
            } else {
                // k=300, c=40, m=1 -> overdamped roots r1 = -10.0, r2 = -30.0
                double e1 = Math.exp(-10.0 * t);
                double e2 = Math.exp(-30.0 * t);
                double a = (v0 + 30.0 * d0) / 20.0;
                double b = d0 - a;
                offset = a * e1 + b * e2;
                vel = -10.0 * a * e1 - 30.0 * b * e2;
            }

            currentX = target + offset;
            currentV = vel;
            if ((Math.abs(offset) < SPRING_SETTLE_OFFSET_EPSILON
                    && Math.abs(vel) < SPRING_SETTLE_VELOCITY_EPSILON)
                    || elapsedSec >= SPRING_MAX_DURATION_SEC) {
                currentX = target;
                currentV = 0.0;
                x0 = target;
                v0 = 0.0;
                elapsedSec = 0.0;
                settled = true;
            }
            return !settled;
        }
    }

    /** Event-driven immersive-controls state machine for lockscreen full-screen lyrics mode. */
    public static final class StateMachine {
        private boolean featureEnabled;
        private boolean hideBottomShortcuts =
                LyricAppearanceSettings.DEFAULT_IMMERSIVE_HIDE_BOTTOM_SHORTCUTS;
        private boolean hideNotificationCapsule =
                LyricAppearanceSettings.DEFAULT_IMMERSIVE_HIDE_NOTIFICATION_CAPSULE;
        private boolean revealOnTrackChange;
        private boolean revealOnScreenOffTrackChange;
        private long idleDelayMs = DEFAULT_IDLE_DELAY_MS;

        private boolean lyricModeActive;
        private boolean keyguardLocked;
        private boolean screenOn = true;
        private boolean aodActive;
        private boolean playing;
        private boolean hasTimedLyrics;
        private boolean scrubbing;
        private boolean accessibilityTouchExploration;
        private boolean pointerDown;

        private boolean controlsHidden;
        private boolean systemUiSuppressed;
        private boolean pendingExitHandled;
        private long idleDeadlineMs = NO_TIMER;
        private boolean inSleepOrAodSession;
        private boolean wasHiddenBeforeScreenOff;
        private boolean trackChangedWhileScreenOff;
        private String lastTrackKey = "";

        public boolean isSystemUiSuppressed() {
            return systemUiSuppressed;
        }

        public boolean isKeyguardLocked() {
            return keyguardLocked;
        }

        public boolean isFeatureEnabled() {
            return featureEnabled;
        }

        public boolean isHideBottomShortcuts() {
            return hideBottomShortcuts;
        }

        public boolean isHideNotificationCapsule() {
            return hideNotificationCapsule;
        }

        public boolean areBottomShortcutsHidden() {
            return featureEnabled && hideBottomShortcuts && controlsHidden;
        }

        public boolean isNotificationCapsuleHidden() {
            return featureEnabled && hideNotificationCapsule && controlsHidden;
        }

        public boolean isRevealOnTrackChange() {
            return revealOnTrackChange;
        }

        public boolean isRevealOnScreenOffTrackChange() {
            return revealOnScreenOffTrackChange;
        }

        public long idleDelayMs() {
            return idleDelayMs;
        }

        public boolean isLyricModeActive() {
            return lyricModeActive;
        }

        public boolean areControlsHidden() {
            return controlsHidden;
        }

        public boolean isTimerArmed() {
            return idleDeadlineMs > 0L;
        }

        public boolean isPointerDown() {
            return pointerDown;
        }

        public boolean isScreenOn() {
            return screenOn;
        }

        public boolean isAodActive() {
            return aodActive;
        }

        public boolean isInSleepOrAodSession() {
            return inSleepOrAodSession;
        }

        public boolean isPlaying() {
            return playing;
        }

        public boolean isScrubbing() {
            return scrubbing;
        }

        public boolean hasTimedLyrics() {
            return hasTimedLyrics;
        }

        public boolean wasHiddenBeforeScreenOff() {
            return wasHiddenBeforeScreenOff;
        }

        public boolean hasTrackChangedWhileScreenOff() {
            return trackChangedWhileScreenOff;
        }

        public boolean canAutoHide() {
            return featureEnabled
                    && lyricModeActive
                    && keyguardLocked
                    && !systemUiSuppressed
                    && screenOn
                    && !aodActive
                    && playing
                    && hasTimedLyrics
                    && !scrubbing
                    && !accessibilityTouchExploration;
        }

        public Transition onSettingsChanged(
                boolean enabled,
                boolean revealTrack,
                boolean revealScreenOffTrack,
                int idleDelaySeconds,
                long nowMs) {
            return onSettingsChanged(
                    enabled,
                    this.hideBottomShortcuts,
                    this.hideNotificationCapsule,
                    revealTrack,
                    revealScreenOffTrack,
                    idleDelaySeconds,
                    nowMs);
        }

        public Transition onSettingsChanged(
                boolean enabled,
                boolean hideBottomShortcuts,
                boolean revealTrack,
                boolean revealScreenOffTrack,
                int idleDelaySeconds,
                long nowMs) {
            return onSettingsChanged(
                    enabled,
                    hideBottomShortcuts,
                    this.hideNotificationCapsule,
                    revealTrack,
                    revealScreenOffTrack,
                    idleDelaySeconds,
                    nowMs);
        }

        public Transition onSettingsChanged(
                boolean enabled,
                boolean hideBottomShortcuts,
                boolean hideNotificationCapsule,
                boolean revealTrack,
                boolean revealScreenOffTrack,
                int idleDelaySeconds,
                long nowMs) {
            long nextDelayMs = clampIdleDelayMs(idleDelaySeconds * 1000L);
            boolean delayChanged = nextDelayMs != this.idleDelayMs;
            this.featureEnabled = enabled;
            this.hideBottomShortcuts = hideBottomShortcuts;
            this.hideNotificationCapsule = hideNotificationCapsule;
            this.revealOnTrackChange = revealTrack;
            this.revealOnScreenOffTrackChange = revealScreenOffTrack;
            this.idleDelayMs = nextDelayMs;

            boolean prevHidden = controlsHidden;
            if (!enabled || !keyguardLocked || (!lyricModeActive && !inSleepOrAodSession)) {
                return forceHardRestore(prevHidden);
            }
            if (!screenOn || aodActive) {
                idleDeadlineMs = NO_TIMER;
                return finishTransition(prevHidden, false, nowMs);
            }
            if (!lyricModeActive) {
                return forceHardRestore(prevHidden);
            }
            if (!canAutoHide()) {
                controlsHidden = false;
                idleDeadlineMs = NO_TIMER;
                return finishTransition(prevHidden, false, nowMs);
            }
            if (!controlsHidden && !pointerDown && (idleDeadlineMs <= 0L || delayChanged)) {
                idleDeadlineMs = nowMs + idleDelayMs;
            }
            return finishTransition(prevHidden, false, nowMs);
        }

        public Transition onSystemUiSuppressionChanged(boolean suppressed, long nowMs) {
            if (this.systemUiSuppressed == suppressed) {
                return new Transition(controlsHidden, false, remainingTimerDelay(nowMs), false);
            }
            this.systemUiSuppressed = suppressed;
            if (suppressed) {
                idleDeadlineMs = NO_TIMER;
                pointerDown = false;
                scrubbing = false;
                return new Transition(controlsHidden, false, NO_TIMER, false);
            }
            if (lyricModeActive) {
                return reevaluateActiveSurface(controlsHidden, nowMs);
            }
            return new Transition(controlsHidden, false, remainingTimerDelay(nowMs), false);
        }

        public Transition onImmersiveHideStarted(ImmersiveExitTarget target, long nowMs) {
            boolean prevHidden = controlsHidden;
            if (!featureEnabled) {
                return forceHardRestore(prevHidden);
            }
            lyricModeActive = false;
            idleDeadlineMs = NO_TIMER;
            pointerDown = false;
            scrubbing = false;
            pendingExitHandled = true;
            if (!screenOn || aodActive) {
                controlsHidden = false;
                return finishTransition(prevHidden, true, nowMs);
            }
            inSleepOrAodSession = false;
            wasHiddenBeforeScreenOff = false;
            trackChangedWhileScreenOff = false;
            if (target == ImmersiveExitTarget.RETURN_TO_STACK
                    && keyguardLocked
                    && !systemUiSuppressed) {
                controlsHidden = false;
                if (prevHidden) {
                    return new Transition(false, false, NO_TIMER, true);
                }
                return new Transition(false, false, NO_TIMER, false);
            }
            controlsHidden = false;
            if (prevHidden) {
                boolean deferShortcuts =
                        (target != ImmersiveExitTarget.COLLAPSE_TO_CAPSULE)
                                || !keyguardLocked
                                || systemUiSuppressed;
                return new Transition(false, true, NO_TIMER, true, true, deferShortcuts);
            }
            return new Transition(false, true, NO_TIMER, false);
        }

        public Transition onLyricModeChanged(
                boolean active,
                boolean locked,
                boolean isPlaying,
                boolean timedLyrics,
                boolean a11yTouchExploration,
                long nowMs) {
            boolean wasActive = this.lyricModeActive;
            this.lyricModeActive = active;
            if (active || (screenOn && !aodActive)) {
                this.keyguardLocked = locked;
            }
            if (active) {
                this.pendingExitHandled = false;
                this.playing = isPlaying;
                this.hasTimedLyrics = timedLyrics;
            }
            this.accessibilityTouchExploration = a11yTouchExploration;

            boolean prevHidden = controlsHidden;
            if (!featureEnabled) {
                return forceHardRestore(prevHidden);
            }
            if (!this.keyguardLocked) {
                return restoreForUnlock(prevHidden);
            }
            if (!active) {
                if (!screenOn || aodActive) {
                    controlsHidden = false;
                    idleDeadlineMs = NO_TIMER;
                    pointerDown = false;
                    return finishTransition(prevHidden, true, nowMs);
                }
                if (systemUiSuppressed) {
                    idleDeadlineMs = NO_TIMER;
                    pointerDown = false;
                    scrubbing = false;
                    return new Transition(controlsHidden, false, NO_TIMER, false);
                }
                if (pendingExitHandled) {
                    idleDeadlineMs = NO_TIMER;
                    pointerDown = false;
                    scrubbing = false;
                    return new Transition(controlsHidden, false, NO_TIMER, false);
                }
                if (prevHidden) {
                    controlsHidden = false;
                    idleDeadlineMs = NO_TIMER;
                    pointerDown = false;
                    scrubbing = false;
                    inSleepOrAodSession = false;
                    wasHiddenBeforeScreenOff = false;
                    trackChangedWhileScreenOff = false;
                    return new Transition(false, false, NO_TIMER, true);
                }
                if (wasActive) {
                    return forceHardRestore(false);
                }
                return new Transition(false, false, NO_TIMER, false);
            }
            if (!wasActive) {
                if (inSleepOrAodSession) {
                    if (!screenOn || aodActive) {
                        controlsHidden = wasHiddenBeforeScreenOff;
                        idleDeadlineMs = NO_TIMER;
                        pointerDown = false;
                        return finishTransition(prevHidden, true, nowMs);
                    }
                    return resolveWakeFromSleepOrAod(prevHidden, nowMs);
                }
                controlsHidden = false;
                wasHiddenBeforeScreenOff = false;
                trackChangedWhileScreenOff = false;
                pointerDown = false;
                idleDeadlineMs = canAutoHide() ? nowMs + idleDelayMs : NO_TIMER;
                return finishTransition(prevHidden, false, nowMs);
            }
            return reevaluateActiveSurface(prevHidden, nowMs);
        }

        public Transition onEnvironmentStateChanged(
                boolean locked,
                boolean isPlaying,
                boolean timedLyrics,
                boolean a11yTouchExploration,
                long nowMs) {
            this.keyguardLocked = locked;
            this.playing = isPlaying;
            this.hasTimedLyrics = timedLyrics;
            this.accessibilityTouchExploration = a11yTouchExploration;
            return reevaluateActiveSurface(controlsHidden, nowMs);
        }

        public Transition onScrubbingChanged(boolean isScrubbing, long nowMs) {
            if (this.scrubbing == isScrubbing) {
                return new Transition(controlsHidden, false, remainingTimerDelay(nowMs), false);
            }
            this.scrubbing = isScrubbing;
            boolean prevHidden = controlsHidden;
            if (!featureEnabled || !lyricModeActive || !keyguardLocked) {
                return forceHardRestore(prevHidden);
            }
            if (isScrubbing) {
                controlsHidden = false;
                idleDeadlineMs = NO_TIMER;
                return finishTransition(prevHidden, false, nowMs);
            }
            if (!controlsHidden && canAutoHide() && !pointerDown) {
                idleDeadlineMs = nowMs + idleDelayMs;
            }
            return reevaluateActiveSurface(prevHidden, nowMs);
        }

        public Transition onPointerDown(long nowMs) {
            this.pointerDown = true;
            this.idleDeadlineMs = NO_TIMER;
            return new Transition(controlsHidden, false, NO_TIMER, false);
        }

        public Transition onPointerUp(long nowMs) {
            this.pointerDown = false;
            this.scrubbing = false;
            boolean prevHidden = controlsHidden;
            if (!controlsHidden && canAutoHide()) {
                idleDeadlineMs = nowMs + idleDelayMs;
            }
            return finishTransition(prevHidden, false, nowMs);
        }

        public Transition onUserInteraction(long nowMs) {
            boolean prevHidden = controlsHidden;
            if (featureEnabled && lyricModeActive && keyguardLocked && screenOn && !aodActive) {
                if (!controlsHidden && canAutoHide() && !pointerDown) {
                    idleDeadlineMs = nowMs + idleDelayMs;
                }
            }
            return finishTransition(prevHidden, false, nowMs);
        }

        public Transition onWakeTap(long nowMs) {
            boolean prevHidden = controlsHidden;
            this.pointerDown = false;
            if (!featureEnabled || !lyricModeActive || !keyguardLocked) {
                return forceHardRestore(prevHidden);
            }
            if (screenOn && !aodActive && controlsHidden) {
                controlsHidden = false;
                idleDeadlineMs = canAutoHide() ? nowMs + idleDelayMs : NO_TIMER;
            }
            return finishTransition(prevHidden, false, nowMs);
        }

        public Transition onIdleTimerFired(long nowMs) {
            boolean prevHidden = controlsHidden;
            if (!featureEnabled || !keyguardLocked) {
                return forceHardRestore(prevHidden);
            }
            if (!screenOn || aodActive) {
                idleDeadlineMs = NO_TIMER;
                return finishTransition(prevHidden, false, nowMs);
            }
            if (!lyricModeActive) {
                return forceHardRestore(prevHidden);
            }
            if (!canAutoHide()) {
                controlsHidden = false;
                idleDeadlineMs = NO_TIMER;
                return finishTransition(prevHidden, false, nowMs);
            }
            if (!controlsHidden && !pointerDown && idleDeadlineMs > 0L) {
                if (nowMs >= idleDeadlineMs) {
                    controlsHidden = true;
                    idleDeadlineMs = NO_TIMER;
                }
            }
            return finishTransition(prevHidden, false, nowMs);
        }

        public Transition onTrackChanged(String rawTrackKey, long nowMs) {
            String normalized = rawTrackKey == null ? "" : rawTrackKey.trim();
            boolean prevHidden = controlsHidden;
            if (normalized.isEmpty()) {
                return new Transition(controlsHidden, false, remainingTimerDelay(nowMs), false);
            }
            if (lastTrackKey.isEmpty()) {
                lastTrackKey = normalized;
                return new Transition(controlsHidden, false, remainingTimerDelay(nowMs), false);
            }
            if (lastTrackKey.equals(normalized)) {
                return new Transition(controlsHidden, false, remainingTimerDelay(nowMs), false);
            }
            lastTrackKey = normalized;

            if (!featureEnabled || !keyguardLocked) {
                return new Transition(controlsHidden, false, remainingTimerDelay(nowMs), false);
            }
            if (!screenOn || aodActive) {
                if (lyricModeActive || inSleepOrAodSession) {
                    trackChangedWhileScreenOff = true;
                }
                return new Transition(controlsHidden, false, NO_TIMER, false);
            }
            if (!lyricModeActive) {
                return new Transition(controlsHidden, false, remainingTimerDelay(nowMs), false);
            }
            if (controlsHidden) {
                if (revealOnTrackChange) {
                    controlsHidden = false;
                    idleDeadlineMs = canAutoHide() && !pointerDown ? nowMs + idleDelayMs : NO_TIMER;
                }
            } else if (canAutoHide() && !pointerDown) {
                idleDeadlineMs = nowMs + idleDelayMs;
            }
            return finishTransition(prevHidden, false, nowMs);
        }

        public Transition onScreenOff(long nowMs) {
            boolean prevHidden = controlsHidden;
            pendingExitHandled = false;
            enterSleepOrAodSession();
            screenOn = false;
            return finishTransition(prevHidden, false, nowMs);
        }

        public Transition onAodChanged(boolean aod, long nowMs) {
            if (this.aodActive == aod) {
                return new Transition(controlsHidden, false, remainingTimerDelay(nowMs), false);
            }
            this.aodActive = aod;
            boolean prevHidden = controlsHidden;
            if (aod) {
                pendingExitHandled = false;
                enterSleepOrAodSession();
                return finishTransition(prevHidden, false, nowMs);
            }
            if (!screenOn) {
                return new Transition(controlsHidden, false, NO_TIMER, false);
            }
            if (inSleepOrAodSession) {
                return resolveWakeFromSleepOrAod(prevHidden, nowMs);
            }
            return reevaluateActiveSurface(prevHidden, nowMs);
        }

        public Transition onScreenOn(boolean locked, long nowMs) {
            boolean prevHidden = controlsHidden;
            this.screenOn = true;
            this.aodActive = false;
            this.keyguardLocked = locked;
            this.pointerDown = false;
            this.scrubbing = false;
            return resolveWakeFromSleepOrAod(prevHidden, nowMs);
        }

        public Transition onScreenOn(
                boolean locked,
                boolean lyricVisible,
                boolean isPlaying,
                boolean timedLyrics,
                boolean a11yTouchExploration,
                long nowMs) {
            if (this.screenOn && !this.aodActive && !this.inSleepOrAodSession) {
                return reconcileActiveWakeState(
                        locked,
                        lyricVisible,
                        isPlaying,
                        timedLyrics,
                        a11yTouchExploration,
                        nowMs);
            }
            boolean prevHidden = controlsHidden;
            this.screenOn = true;
            this.aodActive = false;
            this.keyguardLocked = locked;
            this.pointerDown = false;
            this.scrubbing = false;
            this.playing = isPlaying;
            this.hasTimedLyrics = timedLyrics;
            this.accessibilityTouchExploration = a11yTouchExploration;
            if (lyricVisible) {
                this.lyricModeActive = true;
            }
            return resolveWakeFromSleepOrAod(prevHidden, nowMs);
        }

        public Transition reconcileActiveWakeState(
                boolean locked,
                boolean lyricVisible,
                boolean isPlaying,
                boolean timedLyrics,
                boolean a11yTouchExploration,
                long nowMs) {
            if (!screenOn || aodActive || inSleepOrAodSession) {
                return onScreenOn(
                        locked,
                        lyricVisible,
                        isPlaying,
                        timedLyrics,
                        a11yTouchExploration,
                        nowMs);
            }
            if (lyricVisible && !lyricModeActive) {
                return onLyricModeChanged(
                        true,
                        locked,
                        isPlaying,
                        timedLyrics,
                        a11yTouchExploration,
                        nowMs);
            }
            if (lyricModeActive) {
                return onEnvironmentStateChanged(
                        locked,
                        isPlaying,
                        timedLyrics,
                        a11yTouchExploration,
                        nowMs);
            }
            this.keyguardLocked = locked;
            this.playing = isPlaying;
            this.hasTimedLyrics = timedLyrics;
            this.accessibilityTouchExploration = a11yTouchExploration;
            return new Transition(controlsHidden, false, NO_TIMER, false);
        }

        public Transition onUserPresent(long nowMs) {
            boolean prevHidden = controlsHidden;
            this.keyguardLocked = false;
            this.systemUiSuppressed = false;
            this.pendingExitHandled = false;
            return restoreForUnlock(prevHidden);
        }

        public void reset() {
            lyricModeActive = false;
            keyguardLocked = false;
            screenOn = true;
            aodActive = false;
            playing = false;
            hasTimedLyrics = false;
            scrubbing = false;
            accessibilityTouchExploration = false;
            pointerDown = false;
            controlsHidden = false;
            systemUiSuppressed = false;
            pendingExitHandled = false;
            idleDeadlineMs = NO_TIMER;
            inSleepOrAodSession = false;
            wasHiddenBeforeScreenOff = false;
            trackChangedWhileScreenOff = false;
            lastTrackKey = "";
        }

        private void enterSleepOrAodSession() {
            boolean captureHidden = featureEnabled && lyricModeActive && keyguardLocked && controlsHidden;
            if (!inSleepOrAodSession) {
                inSleepOrAodSession = true;
                wasHiddenBeforeScreenOff = captureHidden;
                trackChangedWhileScreenOff = false;
            } else if (captureHidden) {
                wasHiddenBeforeScreenOff = true;
            }
            idleDeadlineMs = NO_TIMER;
            pointerDown = false;
            scrubbing = false;
        }

        private Transition resolveWakeFromSleepOrAod(boolean prevHidden, long nowMs) {
            if (!featureEnabled || !keyguardLocked) {
                return forceHardRestore(prevHidden);
            }
            boolean hadSession = inSleepOrAodSession;
            boolean hadHidden = hadSession ? wasHiddenBeforeScreenOff : controlsHidden;
            boolean hadScreenOffTrack = hadSession && trackChangedWhileScreenOff;

            if (!lyricModeActive) {
                if (!hadHidden) {
                    inSleepOrAodSession = false;
                    wasHiddenBeforeScreenOff = false;
                    trackChangedWhileScreenOff = false;
                    return forceHardRestore(prevHidden);
                }
                controlsHidden = false;
                idleDeadlineMs = NO_TIMER;
                pointerDown = false;
                return finishTransition(prevHidden, true, nowMs);
            }

            inSleepOrAodSession = false;
            wasHiddenBeforeScreenOff = false;
            trackChangedWhileScreenOff = false;
            if (!canAutoHide()) {
                controlsHidden = false;
                idleDeadlineMs = NO_TIMER;
                return finishTransition(prevHidden, !prevHidden, nowMs);
            }
            if (hadHidden) {
                if (hadScreenOffTrack && revealOnTrackChange && revealOnScreenOffTrackChange) {
                    controlsHidden = false;
                    idleDeadlineMs = nowMs + idleDelayMs;
                    return finishTransition(prevHidden, false, nowMs);
                }
                controlsHidden = true;
                idleDeadlineMs = NO_TIMER;
                return finishTransition(prevHidden, true, nowMs);
            }
            controlsHidden = false;
            idleDeadlineMs = nowMs + idleDelayMs;
            return finishTransition(prevHidden, false, nowMs);
        }

        private Transition reevaluateActiveSurface(boolean prevHidden, long nowMs) {
            if (!featureEnabled) {
                return forceHardRestore(prevHidden);
            }
            if (!keyguardLocked) {
                return restoreForUnlock(prevHidden);
            }
            if (!lyricModeActive) {
                if (!screenOn || aodActive || inSleepOrAodSession) {
                    controlsHidden = false;
                    idleDeadlineMs = NO_TIMER;
                    pointerDown = false;
                    return finishTransition(prevHidden, true, nowMs);
                }
                if (systemUiSuppressed) {
                    idleDeadlineMs = NO_TIMER;
                    pointerDown = false;
                    scrubbing = false;
                    return new Transition(controlsHidden, false, NO_TIMER, false);
                }
                return forceHardRestore(prevHidden);
            }
            if (!screenOn || aodActive) {
                idleDeadlineMs = NO_TIMER;
                pointerDown = false;
                return finishTransition(prevHidden, false, nowMs);
            }
            if (systemUiSuppressed) {
                idleDeadlineMs = NO_TIMER;
                pointerDown = false;
                scrubbing = false;
                return new Transition(controlsHidden, false, NO_TIMER, false);
            }
            if (!canAutoHide()) {
                controlsHidden = false;
                idleDeadlineMs = NO_TIMER;
                return finishTransition(prevHidden, false, nowMs);
            }
            if (!controlsHidden && !pointerDown && idleDeadlineMs <= 0L) {
                idleDeadlineMs = nowMs + idleDelayMs;
            }
            return finishTransition(prevHidden, false, nowMs);
        }

        private Transition restoreForUnlock(boolean prevHidden) {
            if (prevHidden && featureEnabled && screenOn && !aodActive) {
                controlsHidden = false;
                idleDeadlineMs = NO_TIMER;
                pointerDown = false;
                scrubbing = false;
                inSleepOrAodSession = false;
                wasHiddenBeforeScreenOff = false;
                trackChangedWhileScreenOff = false;
                return new Transition(false, true, NO_TIMER, true, true, true);
            }
            return forceHardRestore(prevHidden);
        }

        private Transition forceHardRestore(boolean prevHidden) {
            controlsHidden = false;
            pendingExitHandled = false;
            idleDeadlineMs = NO_TIMER;
            pointerDown = false;
            scrubbing = false;
            inSleepOrAodSession = false;
            wasHiddenBeforeScreenOff = false;
            trackChangedWhileScreenOff = false;
            return new Transition(false, true, NO_TIMER, prevHidden);
        }

        private Transition finishTransition(boolean prevHidden, boolean immediate, long nowMs) {
            return new Transition(
                    controlsHidden,
                    immediate,
                    remainingTimerDelay(nowMs),
                    prevHidden != controlsHidden);
        }

        private long remainingTimerDelay(long nowMs) {
            if (controlsHidden || pointerDown || !canAutoHide() || idleDeadlineMs <= 0L) {
                return NO_TIMER;
            }
            return Math.max(1L, idleDeadlineMs - nowMs);
        }
    }

    public static float clamp01(double value) {
        if (!Double.isFinite(value) || value <= 0.0) {
            return 0f;
        }
        if (value >= 1.0) {
            return 1f;
        }
        return (float) value;
    }

    public static float cardOpacity(double opacityProgress) {
        return clamp01(opacityProgress);
    }

    private static float smoothstep01(float u) {
        float c = clamp01(u);
        return clamp01(c * c * (3f - 2f * c));
    }

    public static float synchronizedCardVisualOpacity(double opacityProgress) {
        float raw = clamp01(opacityProgress);
        return smoothstep01(
                (raw - SYNC_CARD_OPACITY_START)
                        / (SYNC_CARD_OPACITY_END - SYNC_CARD_OPACITY_START));
    }

    public static float synchronizedLyricExpandProgress(double layoutProgress) {
        return clamp01(layoutProgress);
    }

    public static int synchronizedExtraBottomPx(double layoutProgress, int maxExpandPx) {
        return extraBottomPx(synchronizedLyricExpandProgress(layoutProgress), maxExpandPx);
    }

    public static int curtainVisualTrimPx(int layoutExtraBottomPx, int visibleExtraBottomPx) {
        if (layoutExtraBottomPx <= 0) {
            return 0;
        }
        int clampedVisible = Math.max(0, Math.min(layoutExtraBottomPx, visibleExtraBottomPx));
        return layoutExtraBottomPx - clampedVisible;
    }

    public static boolean shouldSyncCurtainBlur(
            int currentVisibleExtraPx,
            int lastSyncedVisibleExtraPx,
            long elapsedSinceLastSyncMs,
            boolean atEndpoint) {
        if (atEndpoint) {
            return currentVisibleExtraPx != lastSyncedVisibleExtraPx;
        }
        if (lastSyncedVisibleExtraPx < 0) {
            return true;
        }
        int delta = Math.abs(currentVisibleExtraPx - lastSyncedVisibleExtraPx);
        if (delta == 0) {
            return false;
        }
        return delta >= CURTAIN_BLUR_SYNC_FAST_DELTA_PX
                || (delta >= CURTAIN_BLUR_SYNC_MIN_DELTA_PX
                        && elapsedSinceLastSyncMs >= CURTAIN_BLUR_SYNC_MIN_INTERVAL_MS);
    }

    /**
     * Rounds the moving curtain blur checkpoint up to {@link #CURTAIN_BLUR_QUANTIZE_STEP_DP} so
     * rows inside the clipped region never drop below {@code viewportBottom} between steps while
     * avoiding 120Hz per-row {@code RenderEffect} re-creation when lyrics are scrolling.
     */
    public static int quantizeCurtainBlurExtraPx(
            int visibleExtraBottomPx, int layoutExtraBottomPx, float density) {
        if (layoutExtraBottomPx <= 0) {
            return 0;
        }
        int clamped = Math.max(0, Math.min(layoutExtraBottomPx, visibleExtraBottomPx));
        if (clamped == 0 || clamped >= layoutExtraBottomPx) {
            return clamped;
        }
        float safeDensity = Float.isFinite(density) && density > 0f ? density : 3f;
        int step = Math.max(16, Math.round(CURTAIN_BLUR_QUANTIZE_STEP_DP * safeDensity));
        int roundedUp = ((clamped + step - 1) / step) * step;
        return Math.min(layoutExtraBottomPx, roundedUp);
    }

    /**
     * Resolves the quantized blur viewport height for a curtain-clipped {@code LyricsRecyclerView}
     * whose layout height stays fixed at {@code H_full}.
     */
    public static int resolveCurtainBlurViewportHeightPx(
            int recyclerHeightPx, int layoutExtraBottomPx, int syncedExtraBottomPx) {
        if (recyclerHeightPx <= 0 || layoutExtraBottomPx <= 0) {
            return -1;
        }
        int baseHeight = Math.max(1, recyclerHeightPx - layoutExtraBottomPx);
        int clampedSynced = Math.max(0, Math.min(layoutExtraBottomPx, syncedExtraBottomPx));
        return Math.min(recyclerHeightPx, baseHeight + clampedSynced);
    }

    public static float resolveCardCurtainTravelPx(
            int maxExpandPx, int cardHeightPx, float density) {
        if (maxExpandPx > 0) {
            return (float) maxExpandPx;
        }
        if (cardHeightPx > 0) {
            return (float) cardHeightPx;
        }
        float safeDensity = Float.isFinite(density) && density > 0f ? density : 3f;
        return CARD_HIDE_TRANSLATION_Y_DP * safeDensity;
    }

    public static float curtainCardTranslationYPx(
            double layoutProgress, int maxExpandPx, int cardHeightPx, float density) {
        return synchronizedLyricExpandProgress(layoutProgress)
                * resolveCardCurtainTravelPx(maxExpandPx, cardHeightPx, density);
    }

    public static float curtainShortcutTranslationYPx(double layoutProgress, float density) {
        float safeDensity = Float.isFinite(density) && density > 0f ? density : 3f;
        return synchronizedLyricExpandProgress(layoutProgress)
                * SHORTCUT_CURTAIN_TRANSLATION_Y_DP
                * safeDensity;
    }

    public static float curtainNotificationCapsuleTranslationYPx(
            double layoutProgress, float density) {
        return curtainShortcutTranslationYPx(layoutProgress, density);
    }

    public static boolean shouldBlockCapsuleTouchDuringImmersive(
            boolean hideCapsuleEnabled,
            boolean pendingSilentRestore,
            boolean controlsHidden,
            double opacityTarget,
            float currentVisualOpacity) {
        if (!hideCapsuleEnabled) {
            return false;
        }
        return pendingSilentRestore
                || controlsHidden
                || opacityTarget < 0.5
                || isCardHitBlocked(currentVisualOpacity);
    }

    public static float resolveCapsuleImmersiveAlpha(
            float baseAlpha,
            float visualOpacity,
            double opacityTarget,
            boolean revealing) {
        float safeBase = clamp01(baseAlpha);
        float safeOpacity = clamp01(visualOpacity);
        float alpha = safeBase * safeOpacity;
        if (revealing
                && opacityTarget > 0.5
                && safeBase > 0.01f
                && safeOpacity <= 0.0005f) {
            return Math.min(safeBase, CARD_REVEAL_WARMUP_ALPHA);
        }
        return alpha;
    }

    public static float resolveExternalCardBaseTranslationY(
            boolean hasViewStateY, float viewStateY, float incomingY, float currentBaseY) {
        if (hasViewStateY && Float.isFinite(viewStateY)) {
            return viewStateY;
        }
        if (Float.isFinite(incomingY)) {
            return incomingY;
        }
        return currentBaseY;
    }

    public static boolean shouldBlockCardTouch(
            boolean pendingSilentRestore,
            boolean cardManaged,
            boolean controlsHidden,
            double opacityTarget,
            float currentVisualOpacity) {
        return pendingSilentRestore
                || (cardManaged
                && (controlsHidden
                || opacityTarget < 0.5
                || isCardHitBlocked(currentVisualOpacity)));
    }

    /**
     * Only ColorOS {@code BlurTypeMotion} (or legacy builds without {@code ViewBlurProxy#getBlurType()})
     * requires separate {@code setBlurAmount}/{@code setDrawableAlpha} fading. ColorOS 17
     * {@code BlurTypePlatformStatic}, {@code BlurTypeStatic}, {@code BlurTypeBlendWallpaper}, and
     * {@code BlurTypeNon} render inside {@code NotificationBackgroundView}'s RenderNode and fade
     * atomically via {@code OplusCustomRow#setAlpha}.
     */
    public static boolean requiresSeparateBlurProxyFade(
            String blurTypeClassName, boolean hasBlurTypeApi) {
        if (!hasBlurTypeApi) {
            return true;
        }
        return blurTypeClassName != null && blurTypeClassName.contains("BlurTypeMotion");
    }

    public static float resolveCardAppliedAlpha(
            float baseAlpha,
            float visualOpacity,
            double opacityTarget,
            boolean revealing,
            boolean separateBlurProxyFade) {
        float safeBase = clamp01(baseAlpha);
        float safeOpacity = clamp01(visualOpacity);
        float alpha = safeBase * safeOpacity;
        if (!separateBlurProxyFade
                && revealing
                && opacityTarget > 0.5
                && safeBase > 0.01f
                && safeOpacity <= 0.0005f) {
            return Math.min(safeBase, CARD_REVEAL_WARMUP_ALPHA);
        }
        return alpha;
    }

    /**
     * Keeps {@code NotificationBackgroundView} visible even when settled hidden so ColorOS 17's
     * {@code BaseDrawable}/{@code ContinuousBlurDrawable} does not hit {@code PositionState.LOST}
     * and tear down cached blur surfaces. Interactive content children still become invisible.
     */
    public static boolean shouldHideCardChildWhenSettled(boolean isBackgroundChild) {
        return !isBackgroundChild;
    }

    public static float cardVisualOpacity(double opacityProgress, boolean revealing) {
        float raw = clamp01(opacityProgress);
        if (!revealing) {
            return raw;
        }
        float u = clamp01(
                (raw - CARD_REVEAL_OPACITY_FLOOR)
                        / (CARD_REVEAL_OPACITY_CEIL - CARD_REVEAL_OPACITY_FLOOR));
        return clamp01(u * u * (3f - 2f * u));
    }

    public static float cardBlurFraction(float effectiveOpacity, boolean revealing) {
        float op = clamp01(effectiveOpacity);
        if (!revealing) {
            return op;
        }
        return clamp01(op * op * (3f - 2f * op));
    }

    public static float cardTranslationYPx(double layoutProgress, float density) {
        float safeDensity = Float.isFinite(density) && density > 0f ? density : 3f;
        return clamp01(layoutProgress) * CARD_HIDE_TRANSLATION_Y_DP * safeDensity;
    }

    public static float cardScale(double layoutProgress) {
        return 1f - ((1f - CARD_HIDE_MIN_SCALE) * clamp01(layoutProgress));
    }

    public static float shortcutOpacity(double opacityProgress) {
        return clamp01(opacityProgress);
    }

    public static float shortcutVisualOpacity(double opacityProgress, boolean revealing) {
        return cardVisualOpacity(opacityProgress, revealing);
    }

    public static float resolveTrackedBaseValue(
            float currentValue,
            float savedBase,
            float lastAppliedValue,
            float tolerance) {
        if (Float.isNaN(lastAppliedValue) || !Float.isFinite(currentValue)) {
            return savedBase;
        }
        if (Math.abs(currentValue - lastAppliedValue) > tolerance) {
            return currentValue;
        }
        return savedBase;
    }

    public static float shortcutTranslationYPx(double layoutProgress, float density) {
        float safeDensity = Float.isFinite(density) && density > 0f ? density : 3f;
        return clamp01(layoutProgress) * SHORTCUT_HIDE_TRANSLATION_Y_DP * safeDensity;
    }

    public static float shortcutScale(double layoutProgress) {
        return 1f - ((1f - SHORTCUT_HIDE_MIN_SCALE) * clamp01(layoutProgress));
    }

    public static int resolveMaxExpandPx(
            int baseHeightPx,
            int containerHeightPx,
            int clockBottomPx,
            int cardHeightPx,
            int cardBottomMarginPx,
            int safeBottomPx,
            boolean includeBottomShortcutBand) {
        if (baseHeightPx <= 0 || containerHeightPx <= 0 || cardHeightPx <= 0) {
            return 0;
        }
        int safeBottom = Math.max(0, safeBottomPx);
        int availableMaxHeight =
                Math.max(baseHeightPx, containerHeightPx - Math.max(0, clockBottomPx) - safeBottom);
        int maxAvailableExpand = Math.max(0, availableMaxHeight - baseHeightPx);
        if (!includeBottomShortcutBand) {
            return Math.min(cardHeightPx, maxAvailableExpand);
        }
        int extraBottomBand = Math.max(0, Math.max(0, cardBottomMarginPx) - safeBottom);
        return Math.min(cardHeightPx + extraBottomBand, maxAvailableExpand);
    }

    public static int extraBottomPx(double layoutProgress, int maxExpandPx) {
        if (maxExpandPx <= 0) {
            return 0;
        }
        return Math.max(0, Math.min(maxExpandPx, Math.round(clamp01(layoutProgress) * maxExpandPx)));
    }

    public static boolean isCardHitBlocked(float cardOpacity) {
        return !Float.isFinite(cardOpacity) || cardOpacity <= CARD_HIT_BLOCKED_ALPHA_THRESHOLD;
    }

    /**
     * Avoids synchronous ColorOS {@code PlatformBlurDrawable#applyBlurConfig} calls on
     * sub-threshold animation deltas while immediately catching external resets and endpoints.
     */
    public static boolean shouldApplyCardBlurAmount(
            float currentBlur,
            float desiredBlur,
            float savedBlur,
            float lastAppliedBlur) {
        if (Float.isNaN(lastAppliedBlur) || !Float.isFinite(currentBlur)) {
            return true;
        }
        if (Math.abs(currentBlur - lastAppliedBlur) > CARD_BLUR_EXTERNAL_DRIFT_TOLERANCE) {
            return true;
        }
        if (desiredBlur <= 0.001f && lastAppliedBlur > 0.001f) {
            return true;
        }
        if (savedBlur > 0.01f && desiredBlur >= savedBlur - 0.001f && lastAppliedBlur < savedBlur - 0.001f) {
            return true;
        }
        return Math.abs(desiredBlur - lastAppliedBlur) >= CARD_BLUR_STEP_THRESHOLD;
    }

    /**
     * Tracks external updates to the card's base blur amount while ignoring transient zero resets
     * emitted by SystemUI mid-fade.
     */
    public static float resolveSavedBlurAmount(
            float currentBlur,
            float savedBlur,
            float lastAppliedBlur,
            float opacity,
            float baseAlpha) {
        if (Float.isNaN(lastAppliedBlur) || !Float.isFinite(currentBlur)) {
            return savedBlur;
        }
        if (Math.abs(currentBlur - lastAppliedBlur) <= CARD_BLUR_EXTERNAL_DRIFT_TOLERANCE) {
            return savedBlur;
        }
        if (currentBlur <= 0.01f && opacity < 0.99f && baseAlpha > 0.01f) {
            return savedBlur;
        }
        if (opacity >= 0.99f || currentBlur > savedBlur) {
            return currentBlur;
        }
        return savedBlur;
    }

    /**
     * Keeps card children invisible only after hide settles so reveal warms up
     * {@code NotificationBackgroundView} and {@code ViewPager2} invisibly at alpha {@code 0}.
     */
    public static boolean resolveCardChildrenVisible(boolean hitBlocked, boolean animationSettled) {
        return !hitBlocked || !animationSettled;
    }

    public static boolean shouldInterceptGestureName(
            boolean controlsHiddenOrHiding, String gestureName) {
        return controlsHiddenOrHiding
                && ("CLICK".equals(gestureName) || "IMMER_TO_IMMER_CLICK".equals(gestureName));
    }

    /**
     * Returns header-button reveal alpha multiplier during the first {@code 370 ms} of revealing
     * controls (holding at {@code 0f} for {@code 150 ms} to match Apple {@code 0x100280e40}), or
     * {@code 1f} when not actively revealing.
     */
    public static float translationButtonRevealAlpha(
            boolean revealing, long elapsedSinceRevealStartMs) {
        if (!revealing || elapsedSinceRevealStartMs < 0L) {
            return 1f;
        }
        if (elapsedSinceRevealStartMs < TRANSLATION_BUTTON_REVEAL_DELAY_MS) {
            return 0f;
        }
        long afterDelay = elapsedSinceRevealStartMs - TRANSLATION_BUTTON_REVEAL_DELAY_MS;
        if (afterDelay >= TRANSLATION_BUTTON_REVEAL_FADE_MS) {
            return 1f;
        }
        double t = (double) afterDelay / (double) TRANSLATION_BUTTON_REVEAL_FADE_MS;
        // Cubic ease-out
        double inv = 1.0 - t;
        return clamp01(1.0 - inv * inv * inv);
    }
}
