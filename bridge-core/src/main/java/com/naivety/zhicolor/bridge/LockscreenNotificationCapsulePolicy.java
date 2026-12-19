package com.naivety.zhicolor.bridge;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Pure-JVM policy, aggregation helpers, iOS-matched spring physics, and state machine for
 * replacing ColorOS lockscreen bottom notification capsules with an iOS-style single-line
 * summary ({@code ● N 条通知} or optional deduplicated app icons) that toggles the native
 * capsule on tap.
 */
public final class LockscreenNotificationCapsulePolicy {
    public static final int MAX_NOTIFICATION_COUNT = 999;

    /** iOS 26/27 {@code NCNotificationListCountIndicatorButton} press & release feedback. */
    public static final float TOUCH_PRESSED_ALPHA = 0.55f;
    public static final double TOUCH_RELEASE_SPRING_STIFFNESS = 240.0;
    public static final double TOUCH_RELEASE_SPRING_DAMPING = 20.0;

    /**
     * Switch spring aligned with {@link LockscreenImmersiveControlsPolicy#LAYOUT_SPRING_STIFFNESS}
     * and {@link LockscreenImmersiveControlsPolicy#LAYOUT_SPRING_DAMPING} ({@code k=300, c=40})
     * so single-line text <-> native capsule motion shares the lockscreen curtain kinematics.
     */
    public static final double SWITCH_SPRING_DAMPING_RATIO = 0.845;
    public static final double SWITCH_SPRING_RESPONSE_SEC = 0.531;
    public static final double SWITCH_SPRING_STIFFNESS =
            LockscreenImmersiveControlsPolicy.LAYOUT_SPRING_STIFFNESS;
    public static final double SWITCH_SPRING_DAMPING =
            LockscreenImmersiveControlsPolicy.LAYOUT_SPRING_DAMPING;

    public static final float TEXT_SWITCH_TRANSLATION_Y_DP = 16f;
    public static final float TEXT_SWITCH_MIN_SCALE = 0.88f;
    public static final float CAPSULE_SWITCH_TRANSLATION_Y_DP = 28f;
    public static final float CAPSULE_SWITCH_MIN_SCALE = 0.90f;

    /** Imperceptible non-zero alpha to warm up {@code BlurTypePlatformStatic} before reveal. */
    public static final float CAPSULE_REVEAL_WARMUP_ALPHA =
            LockscreenImmersiveControlsPolicy.CARD_REVEAL_WARMUP_ALPHA;

    public static final int LIGHT_TEXT_COLOR = 0xEBFFFFFF;
    public static final int LIGHT_TEXT_SHADOW_COLOR = 0x52000000;
    public static final int DARK_TEXT_COLOR = 0xE6000000;
    public static final int DARK_TEXT_SHADOW_COLOR = 0x24FFFFFF;

    public static final float ICON_SIZE_DP = 16f;
    public static final float ICON_CORNER_RADIUS_DP = 4f;
    public static final float ICON_GAP_DP = 3.5f;
    public static final float ICON_GROUP_TEXT_GAP_DP = 6f;
    public static final float DOT_SIZE_DP = 4.5f;
    public static final float DOT_TEXT_GAP_DP = 5.5f;
    public static final float TEXT_SIZE_SP = 14.5f;
    public static final float TOUCH_PADDING_DP = 10f;
    public static final float MIN_TOUCH_HEIGHT_DP = 48f;
    public static final int MAX_RENDERED_ICON_SLOTS = 12;

    /** Dock placement just above the bottom gesture/navigation home bar in immersive & AOD modes. */
    public static final float DOCK_GAP_ABOVE_NAV_BAR_DP = 2f;
    public static final float DOCK_FALLBACK_BOTTOM_INSET_DP = 10f;
    public static final float DOCK_DEFAULT_VISUAL_HEIGHT_DP = 16f;

    public static final double SPRING_SETTLE_OFFSET_EPSILON = 0.0005;
    public static final double SPRING_SETTLE_VELOCITY_EPSILON = 0.005;
    public static final double SPRING_MAX_DURATION_SEC = 1.35;

    private LockscreenNotificationCapsulePolicy() {
    }

    public enum DisplayMode {
        HIDDEN_EMPTY,
        COLLAPSED_TEXT,
        REVEALED_CAPSULE
    }

    public static final class AppIdentity {
        public final String packageName;
        public final int userId;

        public AppIdentity(String packageName, int userId) {
            this.packageName = packageName == null ? "" : packageName.trim();
            this.userId = Math.max(0, userId);
        }

        public String cacheKey() {
            return userId + ":" + packageName;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof AppIdentity)) {
                return false;
            }
            AppIdentity that = (AppIdentity) o;
            return userId == that.userId && packageName.equals(that.packageName);
        }

        @Override
        public int hashCode() {
            return Objects.hash(packageName, userId);
        }

        @Override
        public String toString() {
            return cacheKey();
        }
    }

    public static final class SummarySnapshot {
        public static final SummarySnapshot EMPTY =
                new SummarySnapshot(0, Collections.emptyList());

        public final int totalCount;
        public final List<AppIdentity> uniqueApps;

        public SummarySnapshot(int totalCount, List<AppIdentity> uniqueApps) {
            this.totalCount = Math.max(0, Math.min(MAX_NOTIFICATION_COUNT, totalCount));
            this.uniqueApps = uniqueApps == null || uniqueApps.isEmpty()
                    ? Collections.emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(uniqueApps));
        }

        public boolean isEmpty() {
            return totalCount <= 0;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof SummarySnapshot)) {
                return false;
            }
            SummarySnapshot that = (SummarySnapshot) o;
            return totalCount == that.totalCount && uniqueApps.equals(that.uniqueApps);
        }

        @Override
        public int hashCode() {
            return Objects.hash(totalCount, uniqueApps);
        }
    }

    /** Exact closed-form 1D damped harmonic oscillator for unit-mass springs. */
    public static final class DampedSpring1D {
        private final double stiffness;
        private final double damping;
        private double x0;
        private double v0;
        private double target;
        private double currentX;
        private double currentV;
        private double elapsedSec;
        private boolean settled;

        public DampedSpring1D(double stiffness, double damping, double initialValue) {
            if (!Double.isFinite(stiffness) || stiffness <= 0.0) {
                throw new IllegalArgumentException("stiffness must be positive");
            }
            if (!Double.isFinite(damping) || damping < 0.0) {
                throw new IllegalArgumentException("damping must be non-negative");
            }
            this.stiffness = stiffness;
            this.damping = damping;
            this.x0 = initialValue;
            this.target = initialValue;
            this.currentX = initialValue;
            this.settled = true;
        }

        public static DampedSpring1D createTouchReleaseSpring() {
            return new DampedSpring1D(
                    TOUCH_RELEASE_SPRING_STIFFNESS, TOUCH_RELEASE_SPRING_DAMPING, 1.0);
        }

        public static DampedSpring1D createModeSwitchSpring() {
            return new DampedSpring1D(
                    SWITCH_SPRING_STIFFNESS, SWITCH_SPRING_DAMPING, 1.0);
        }

        public static DampedSpring1D createSummaryEntranceSpring() {
            return new DampedSpring1D(
                    SWITCH_SPRING_STIFFNESS, SWITCH_SPRING_DAMPING, 1.0);
        }

        public static DampedSpring1D createAodDockSpring() {
            return new DampedSpring1D(
                    SWITCH_SPRING_STIFFNESS, SWITCH_SPRING_DAMPING, 0.0);
        }

        public double stiffness() {
            return stiffness;
        }

        public double damping() {
            return damping;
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

        public void retarget(double nextTarget, boolean immediate) {
            if (immediate) {
                x0 = nextTarget;
                v0 = 0.0;
                target = nextTarget;
                currentX = nextTarget;
                currentV = 0.0;
                elapsedSec = 0.0;
                settled = true;
                return;
            }
            if (Math.abs(target - nextTarget) < 1e-6) {
                if (settled || (Math.abs(currentX - nextTarget) < SPRING_SETTLE_OFFSET_EPSILON
                        && Math.abs(currentV) < SPRING_SETTLE_VELOCITY_EPSILON)) {
                    x0 = nextTarget;
                    v0 = 0.0;
                    currentX = nextTarget;
                    currentV = 0.0;
                    elapsedSec = 0.0;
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
                settled = true;
                return;
            }
            x0 = currentX;
            v0 = currentV;
            target = nextTarget;
            elapsedSec = 0.0;
            settled = false;
        }

        public boolean advance(double dtSec) {
            if (settled || dtSec <= 0.0 || !Double.isFinite(dtSec)) {
                return !settled;
            }
            elapsedSec += dtSec;
            double t = elapsedSec;
            double d0 = x0 - target;
            double omega0 = Math.sqrt(stiffness);
            double zeta = damping / (2.0 * omega0);
            double offset;
            double vel;

            if (zeta < 1.0 - 1e-6) {
                double gamma = zeta * omega0;
                double omegaD = omega0 * Math.sqrt(1.0 - zeta * zeta);
                double exp = Math.exp(-gamma * t);
                double cos = Math.cos(omegaD * t);
                double sin = Math.sin(omegaD * t);
                double a = d0;
                double b = (v0 + gamma * d0) / omegaD;
                offset = exp * (a * cos + b * sin);
                vel = exp * ((-gamma * a + omegaD * b) * cos + (-gamma * b - omegaD * a) * sin);
            } else if (Math.abs(zeta - 1.0) <= 1e-6) {
                double exp = Math.exp(-omega0 * t);
                double a = d0;
                double b = v0 + omega0 * d0;
                offset = exp * (a + b * t);
                vel = exp * (b - omega0 * (a + b * t));
            } else {
                double disc = omega0 * Math.sqrt(zeta * zeta - 1.0);
                double r1 = -zeta * omega0 + disc;
                double r2 = -zeta * omega0 - disc;
                double a = (v0 - r2 * d0) / (r1 - r2);
                double b = d0 - a;
                double e1 = Math.exp(r1 * t);
                double e2 = Math.exp(r2 * t);
                offset = a * e1 + b * e2;
                vel = r1 * a * e1 + r2 * b * e2;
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

    /** Event-driven state machine between single-line text mode and native capsule reveal. */
    public static final class StateMachine {
        private boolean featureEnabled =
                LyricAppearanceSettings.DEFAULT_LOCKSCREEN_MUSIC_NOTIFICATION_TEXT_LINE;
        private boolean lockscreenMusicActive;
        private boolean keyguardLocked;
        private boolean screenOn = true;
        private boolean aodActive;
        private boolean systemUiSuppressed;
        private boolean stackExpanded;
        private boolean capsuleContainerVisible = true;
        private int totalCount;
        private boolean userRevealedCapsule;

        public boolean isFeatureEnabled() {
            return featureEnabled;
        }

        public boolean isLockscreenMusicActive() {
            return lockscreenMusicActive;
        }

        public boolean isKeyguardLocked() {
            return keyguardLocked;
        }

        public boolean isScreenOn() {
            return screenOn;
        }

        public boolean isAodActive() {
            return aodActive;
        }

        public boolean isSystemUiSuppressed() {
            return systemUiSuppressed;
        }

        public boolean isStackExpanded() {
            return stackExpanded;
        }

        public boolean isCapsuleContainerVisible() {
            return capsuleContainerVisible;
        }

        public int totalCount() {
            return totalCount;
        }

        public boolean isUserRevealedCapsule() {
            return userRevealedCapsule;
        }

        public boolean isTextModeEligible() {
            return featureEnabled
                    && lockscreenMusicActive
                    && keyguardLocked
                    && !systemUiSuppressed
                    && !stackExpanded
                    && capsuleContainerVisible
                    && totalCount > 0;
        }

        public boolean isTextModeActive() {
            return isTextModeEligible() && !userRevealedCapsule;
        }

        public boolean isInteractiveTextMode() {
            return isTextModeActive() && screenOn && !aodActive;
        }

        public DisplayMode currentMode() {
            if (totalCount <= 0 || !capsuleContainerVisible) {
                return DisplayMode.HIDDEN_EMPTY;
            }
            if (!isTextModeEligible()) {
                return DisplayMode.REVEALED_CAPSULE;
            }
            return userRevealedCapsule ? DisplayMode.REVEALED_CAPSULE : DisplayMode.COLLAPSED_TEXT;
        }

        public boolean onFeatureEnabledChanged(boolean enabled) {
            DisplayMode prev = currentMode();
            featureEnabled = enabled;
            if (!enabled) {
                userRevealedCapsule = false;
            }
            return prev != currentMode();
        }

        public boolean onLockscreenMusicActiveChanged(boolean active) {
            DisplayMode prev = currentMode();
            lockscreenMusicActive = active;
            if (!active) {
                userRevealedCapsule = false;
            }
            return prev != currentMode();
        }

        public boolean onKeyguardLockedChanged(boolean locked) {
            DisplayMode prev = currentMode();
            keyguardLocked = locked;
            if (!locked) {
                userRevealedCapsule = false;
            }
            return prev != currentMode();
        }

        public boolean onScreenOff() {
            DisplayMode prev = currentMode();
            screenOn = false;
            userRevealedCapsule = false;
            return prev != currentMode();
        }

        public boolean onScreenOn(boolean locked) {
            DisplayMode prev = currentMode();
            screenOn = true;
            aodActive = false;
            keyguardLocked = locked;
            if (!locked) {
                userRevealedCapsule = false;
            }
            return prev != currentMode();
        }

        public boolean onAodChanged(boolean aod) {
            DisplayMode prev = currentMode();
            aodActive = aod;
            if (aod) {
                userRevealedCapsule = false;
            }
            return prev != currentMode();
        }

        public boolean onSystemUiSuppressedChanged(boolean suppressed) {
            DisplayMode prev = currentMode();
            systemUiSuppressed = suppressed;
            return prev != currentMode();
        }

        public boolean onStackExpandedChanged(boolean expanded) {
            DisplayMode prev = currentMode();
            boolean enteringStack = !stackExpanded && expanded;
            stackExpanded = expanded;
            if (enteringStack) {
                userRevealedCapsule = false;
            }
            return prev != currentMode();
        }

        public boolean onCapsuleContainerVisibleChanged(boolean visible) {
            DisplayMode prev = currentMode();
            capsuleContainerVisible = visible;
            return prev != currentMode();
        }

        public boolean onCountChanged(int count) {
            DisplayMode prev = currentMode();
            totalCount = Math.max(0, Math.min(MAX_NOTIFICATION_COUNT, count));
            if (totalCount == 0) {
                userRevealedCapsule = false;
            }
            return prev != currentMode();
        }

        public boolean onUserPresent() {
            DisplayMode prev = currentMode();
            keyguardLocked = false;
            systemUiSuppressed = false;
            userRevealedCapsule = false;
            return prev != currentMode();
        }

        public boolean onImmersiveControlsSettledHidden() {
            DisplayMode prev = currentMode();
            userRevealedCapsule = false;
            return prev != currentMode();
        }

        public boolean onSummaryClicked() {
            if (!isInteractiveTextMode() || userRevealedCapsule) {
                return false;
            }
            userRevealedCapsule = true;
            return true;
        }

        public boolean onOutsideBlankTap() {
            if (!userRevealedCapsule || !isTextModeEligible()) {
                return false;
            }
            userRevealedCapsule = false;
            return true;
        }

        public void reset() {
            lockscreenMusicActive = false;
            keyguardLocked = false;
            screenOn = true;
            aodActive = false;
            systemUiSuppressed = false;
            stackExpanded = false;
            capsuleContainerVisible = true;
            totalCount = 0;
            userRevealedCapsule = false;
        }
    }

    public static SummarySnapshot aggregate(
            int regularNotifCount,
            List<AppIdentity> regularApps,
            int seedingCount,
            List<AppIdentity> seedingApps) {
        int clampedRegular = Math.max(0, regularNotifCount);
        int clampedSeeding = Math.max(0, seedingCount);
        int total = Math.min(MAX_NOTIFICATION_COUNT, clampedRegular + clampedSeeding);
        if (total <= 0) {
            return SummarySnapshot.EMPTY;
        }
        Map<String, AppIdentity> deduplicated = new LinkedHashMap<>();
        appendApps(deduplicated, seedingApps);
        appendApps(deduplicated, regularApps);
        return new SummarySnapshot(total, new ArrayList<>(deduplicated.values()));
    }

    private static void appendApps(Map<String, AppIdentity> target, List<AppIdentity> apps) {
        if (apps == null || apps.isEmpty()) {
            return;
        }
        for (AppIdentity app : apps) {
            if (app == null || app.packageName.isEmpty()) {
                continue;
            }
            if (!target.containsKey(app.packageName)) {
                target.put(app.packageName, app);
            }
        }
    }

    public static String formatCountText(int totalCount, boolean isZhLocale) {
        int clamped = Math.min(MAX_NOTIFICATION_COUNT, totalCount);
        if (clamped <= 0) {
            return "";
        }
        if (isZhLocale) {
            return clamped + " 条通知";
        }
        return clamped == 1 ? "1 Notification" : clamped + " Notifications";
    }

    public static int resolveTextColor(boolean isLightBackground) {
        return isLightBackground ? DARK_TEXT_COLOR : LIGHT_TEXT_COLOR;
    }

    public static int resolveShadowColor(boolean isLightBackground) {
        return isLightBackground ? DARK_TEXT_SHADOW_COLOR : LIGHT_TEXT_SHADOW_COLOR;
    }

    /**
     * Computes how many individual app icons fit cleanly inside {@code availableIconsWidthPx}.
     * Whenever fewer than {@code totalApps} icons are shown, space is reserved for the trailing
     * {@code +k} overflow badge.
     */
    public static int computeVisibleIconCount(
            int totalApps,
            int availableIconsWidthPx,
            int iconSizePx,
            int iconGapPx,
            int overflowBadgeWidthPx) {
        if (totalApps <= 0 || availableIconsWidthPx <= 0 || iconSizePx <= 0) {
            return 0;
        }
        int safeGap = Math.max(0, iconGapPx);
        int safeBadge = Math.max(0, overflowBadgeWidthPx);
        if (totalApps <= MAX_RENDERED_ICON_SLOTS) {
            long fullWidth = (long) totalApps * iconSizePx + (long) (totalApps - 1) * safeGap;
            if (fullWidth <= availableIconsWidthPx) {
                return totalApps;
            }
        }
        int maxAllowed = Math.min(totalApps - 1, MAX_RENDERED_ICON_SLOTS);
        for (int count = maxAllowed; count >= 1; count--) {
            long widthWithBadge =
                    (long) count * iconSizePx + (long) count * safeGap + safeBadge;
            if (widthWithBadge <= availableIconsWidthPx) {
                return count;
            }
        }
        return 0;
    }

    private static float clamp01(double value) {
        if (!Double.isFinite(value) || value <= 0.0) {
            return 0f;
        }
        if (value >= 1.0) {
            return 1f;
        }
        return (float) value;
    }

    private static float smoothstep01(float u) {
        float c = clamp01(u);
        return clamp01(c * c * (3f - 2f * c));
    }

    public static float textCrossfadeOpacity(double switchProgress) {
        float p = clamp01(switchProgress);
        return 1f - smoothstep01(p / 0.45f);
    }

    /** Smooth fade-in opacity for {@code HIDDEN_EMPTY -> COLLAPSED_TEXT} entrance without flashing the capsule. */
    public static float summaryEntranceOpacity(double entranceProgress) {
        float p = clamp01(entranceProgress);
        return smoothstep01(p / 0.85f);
    }

    public static float capsuleCrossfadeOpacity(double switchProgress) {
        float p = clamp01(switchProgress);
        return smoothstep01((p - 0.06f) / (0.88f - 0.06f));
    }

    /** Vertical glide (px) for the single-line summary: {@code 0 -> +16dp} as it hides. */
    public static float textSwitchTranslationYPx(double switchProgress, float density) {
        float safeDensity = Float.isFinite(density) && density > 0f ? density : 1f;
        return clamp01(switchProgress) * TEXT_SWITCH_TRANSLATION_Y_DP * safeDensity;
    }

    /** Center-pivoted scale for the single-line summary: {@code 1.0 -> 0.88} as it hides. */
    public static float textSwitchScale(double switchProgress) {
        float p = clamp01(switchProgress);
        return 1f - (1f - TEXT_SWITCH_MIN_SCALE) * p;
    }

    /** Vertical glide (px) for the native capsule: {@code +28dp -> 0} rising into place. */
    public static float capsuleSwitchTranslationYPx(double switchProgress, float density) {
        float safeDensity = Float.isFinite(density) && density > 0f ? density : 1f;
        return (1f - clamp01(switchProgress)) * CAPSULE_SWITCH_TRANSLATION_Y_DP * safeDensity;
    }

    /** Pill-centered scale for the native capsule: {@code 0.90 -> 1.0} expanding into place. */
    public static float capsuleSwitchScale(double switchProgress) {
        float p = clamp01(switchProgress);
        return CAPSULE_SWITCH_MIN_SCALE + (1f - CAPSULE_SWITCH_MIN_SCALE) * p;
    }

    /**
     * Combines base system alpha, text-vs-capsule crossfade opacity, and immersive curtain opacity
     * while preserving {@link #CAPSULE_REVEAL_WARMUP_ALPHA} whenever the native capsule is
     * warming up from zero to visible so ColorOS 17 {@code BlurTypePlatformStatic} does not flash.
     */
    public static float resolveFinalCapsuleAlpha(
            float baseAlpha,
            float crossfadeOpacity,
            boolean crossfadeRevealing,
            double crossfadeTarget,
            float immersiveOpacity,
            boolean immersiveActive,
            boolean immersiveRevealing,
            double immersiveOpacityTarget) {
        float safeBase = clamp01(baseAlpha);
        float safeCrossfade = clamp01(crossfadeOpacity);
        float safeImmersive = immersiveActive ? clamp01(immersiveOpacity) : 1f;
        float alpha = safeBase * safeCrossfade * safeImmersive;
        if (safeBase > 0.01f && alpha <= 0.0005f) {
            boolean crossfadeWarming = crossfadeRevealing
                    && crossfadeTarget > 0.5
                    && (!immersiveActive
                            || safeImmersive > 0.0005f
                            || (immersiveRevealing && immersiveOpacityTarget > 0.5));
            boolean immersiveWarming = immersiveActive
                    && immersiveRevealing
                    && immersiveOpacityTarget > 0.5
                    && (safeCrossfade > 0.0005f
                            || (crossfadeRevealing && crossfadeTarget > 0.5));
            if (crossfadeWarming || immersiveWarming) {
                return Math.min(safeBase, CAPSULE_REVEAL_WARMUP_ALPHA);
            }
        }
        return alpha;
    }

    public static boolean shouldExcludeSeedingCapsule(
            boolean matchesAmbientImmersiveCard,
            boolean matchesTrackedImmersiveCard,
            String entryKey,
            String activeImmersiveKey,
            boolean matchesActiveImmersiveRow,
            boolean isGone) {
        if (isGone
                || matchesAmbientImmersiveCard
                || matchesTrackedImmersiveCard
                || matchesActiveImmersiveRow) {
            return true;
        }
        String normalizedEntryKey = entryKey == null ? "" : entryKey.trim();
        String normalizedActiveKey = activeImmersiveKey == null ? "" : activeImmersiveKey.trim();
        return !normalizedEntryKey.isEmpty() && normalizedEntryKey.equals(normalizedActiveKey);
    }

    public static boolean shouldBlockNativeCapsuleTouch(
            boolean textModeActive,
            boolean crossfadeToTextActive,
            boolean immersiveHideBlock) {
        return textModeActive || crossfadeToTextActive || immersiveHideBlock;
    }

    /**
     * Only the native capsule should reserve bottom viewport margin when entering immersive lyrics;
     * single-line text mode does not obstruct lyrics and therefore leaves lyric height, clip, and
     * blur unchanged.
     */
    public static boolean shouldReserveImmersiveBottomSpace(
            int totalCount, boolean capsuleContainerVisible, boolean textModeEnabled) {
        return totalCount > 0 && capsuleContainerVisible && !textModeEnabled;
    }

    public static float resolveDockProgress(
            double immersiveLayoutProgress, double aodDockProgress, boolean hideCapsuleEnabled) {
        if (hideCapsuleEnabled) {
            return 0f;
        }
        return Math.max(clamp01(immersiveLayoutProgress), clamp01(aodDockProgress));
    }

    /**
     * Computes downward translation (px) moving the single-line notification summary to dock
     * cleanly just above the bottom gesture bar / navigation inset during immersive & AOD modes.
     */
    public static float computeDockedTextOffsetYPx(
            float restingCenterYPx,
            int parentHeightPx,
            int navBarBottomInsetPx,
            float visualContentHeightPx,
            float density,
            double dockProgress) {
        if (parentHeightPx <= 0 || !Float.isFinite(restingCenterYPx)) {
            return 0f;
        }
        float progress = clamp01(dockProgress);
        if (progress <= 0f) {
            return 0f;
        }
        float safeDensity = Float.isFinite(density) && density > 0f ? density : 1f;
        float safeContentH = (Float.isFinite(visualContentHeightPx) && visualContentHeightPx > 0f)
                ? visualContentHeightPx
                : (DOCK_DEFAULT_VISUAL_HEIGHT_DP * safeDensity);
        float bottomAnchorPx = navBarBottomInsetPx > 0
                ? (navBarBottomInsetPx + DOCK_GAP_ABOVE_NAV_BAR_DP * safeDensity)
                : (DOCK_FALLBACK_BOTTOM_INSET_DP * safeDensity);
        float targetCenterY = parentHeightPx - bottomAnchorPx - (safeContentH * 0.5f);
        float maxDeltaY = Math.max(0f, targetCenterY - restingCenterYPx);
        return maxDeltaY * progress;
    }
}
