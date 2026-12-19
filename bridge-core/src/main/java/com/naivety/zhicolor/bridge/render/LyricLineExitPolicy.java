package com.naivety.zhicolor.bridge.render;

/** Per-lyric-line completion and highlight fade; never attached to a recycled Android view. */
public final class LyricLineExitPolicy {
    public static final long APPLE_FINISH_LINE_PROGRESS_MS = 500L;
    private static final long MAX_EXIT_MS = 640L;
    private static final long MAX_OBSERVATION_GAP_MS = 1_000L;
    private boolean initialized;
    private boolean active;
    private boolean exiting;
    private boolean scrubFinishSweep;
    private final ZhiToolLyricMotion.Value entrance = new ZhiToolLyricMotion.Value();
    private final ZhiToolLyricMotion.Value liftEntrance = new ZhiToolLyricMotion.Value();
    private float exitFromHighlight;
    private float exitFromLift;
    private float liftActivation;
    private long lastPosition;
    private long lastSampleAt;
    private long finishPosition;
    private long exitStartedAt;
    private long exitFromPosition;
    private long exitMillis;
    private long renderPosition;
    private float highlight;
    private long lastPassThroughCompletePosition = Long.MIN_VALUE;

    /**
     * Active reveal follows playback exactly, including pause. A natural deactivation completes
     * the reveal/lift and fades the highlight together, using one bounded monotonic UI clock.
     * Position jumps, detached/reused rows and disabled animation discard the tail immediately.
     */
    public void sample(boolean nextActive, long position, long now, boolean animate,
                       long completeAtPosition, long highlightFadeMillis) {
        sample(nextActive, position, now, animate, completeAtPosition, highlightFadeMillis,
                false, 0L, false);
    }

    /**
     * Scrub-aware overload matching iOS Apple Music {@code lineFinishProgressAnimationDuration}
     * ({@code 500ms}): rapid forward scrubbing sweeps deselected or skipped passed upper lines
     * smoothly to completion while backward scrubbing resets unplayed lines cleanly.
     */
    public void sample(boolean nextActive, long position, long now, boolean animate,
                       long completeAtPosition, long highlightFadeMillis,
                       boolean scrubbing, long lineStartPosition, boolean allowPassThroughSweep) {
        long elapsed = initialized ? Math.max(0L, now - lastSampleAt) : 0L;
        boolean validClock = initialized && now >= lastSampleAt && elapsed <= MAX_OBSERVATION_GAP_MS;
        boolean continuous = validClock
                && position >= lastPosition
                && position - lastPosition <= Math.max(160L, elapsed + 160L);

        if (scrubbing) {
            if (position < completeAtPosition) {
                lastPassThroughCompletePosition = Long.MIN_VALUE;
            }
            if (!animate || (initialized && !validClock)) {
                exiting = false;
                scrubFinishSweep = false;
                active = nextActive;
                entrance.reset(nextActive ? 1f : 0f);
                liftEntrance.reset(nextActive ? 1f : 0f);
            } else if (initialized && position < lastPosition) {
                // Backward scrub: re-activate target cleanly or extinguish unplayed lines below/at thumb.
                scrubFinishSweep = false;
                if (nextActive) {
                    boolean wasExiting = exiting;
                    float current = wasExiting ? exitHighlight(now) : 0f;
                    exiting = false;
                    if (!active) {
                        entrance.reset(current);
                        entrance.retarget(1f, now, Math.min(highlightFadeMillis, 180L), true);
                        liftEntrance.reset(wasExiting ? exitFromLift : current);
                        liftEntrance.retarget(1f, now, Math.min(highlightFadeMillis, 180L), true);
                    }
                } else if (position < completeAtPosition) {
                    exiting = false;
                    active = false;
                    entrance.reset(0f);
                    liftEntrance.reset(0f);
                }
            } else if (active && !nextActive && validClock && position > lastPosition) {
                long safeStart = Math.min(lineStartPosition, completeAtPosition);
                long targetEnd = Math.max(safeStart, completeAtPosition);
                exitFromHighlight = Math.max(0.80f, entrance.value(now));
                exitFromLift = Math.max(0.80f, liftEntrance.value(now));
                exiting = true;
                scrubFinishSweep = true;
                exitStartedAt = now;
                exitFromPosition = Math.max(safeStart, Math.min(lastPosition, targetEnd));
                finishPosition = targetEnd;
                exitMillis = APPLE_FINISH_LINE_PROGRESS_MS;
                lastPassThroughCompletePosition = targetEnd;
            } else if (!active && !nextActive && !exiting && allowPassThroughSweep
                    && completeAtPosition > lineStartPosition && position >= completeAtPosition
                    && lastPassThroughCompletePosition != completeAtPosition) {
                exitFromHighlight = 0.90f;
                exitFromLift = 1f;
                exiting = true;
                scrubFinishSweep = true;
                exitStartedAt = now;
                exitFromPosition = (initialized && lastPosition > lineStartPosition && lastPosition < completeAtPosition)
                        ? lastPosition
                        : lineStartPosition;
                finishPosition = completeAtPosition;
                exitMillis = APPLE_FINISH_LINE_PROGRESS_MS;
                lastPassThroughCompletePosition = completeAtPosition;
            } else if (!active && nextActive) {
                float current = exiting ? exitHighlight(now) : 0f;
                exiting = false;
                scrubFinishSweep = false;
                entrance.reset(current);
                entrance.retarget(1f, now, Math.min(highlightFadeMillis, 180L), true);
                liftEntrance.reset(current);
                liftEntrance.retarget(1f, now, Math.min(highlightFadeMillis, 180L), true);
            } else if (!initialized) {
                exiting = false;
                scrubFinishSweep = false;
                active = nextActive;
                entrance.reset(nextActive ? 1f : 0f);
                liftEntrance.reset(nextActive ? 1f : 0f);
            }
        } else {
            boolean keepScrubTailAfterRelease = scrubFinishSweep && exiting && validClock
                    && !nextActive && position >= lastPosition;
            if (!animate || (!continuous && !keepScrubTailAfterRelease)) {
                exiting = false;
                scrubFinishSweep = false;
                active = nextActive;
                entrance.reset(nextActive ? 1f : 0f);
                liftEntrance.reset(nextActive ? 1f : 0f);
            } else if (active && !nextActive) {
                exitFromHighlight = entrance.value(now);
                exitFromLift = liftEntrance.value(now);
                exiting = true;
                scrubFinishSweep = false;
                exitStartedAt = now;
                exitFromPosition = lastPosition;
                // A short/already-complete lift retains the normal focus fade. A longer lift
                // extends that same fade so neither channel ends before the other.
                exitMillis = Math.min(MAX_EXIT_MS, Math.max(Math.max(1L, highlightFadeMillis),
                        Math.max(0L, finishPosition - exitFromPosition)));
            } else if (!active && nextActive) {
                // An interrupted tail re-enters from the ink actually visible at this instant.
                float current = exiting ? exitHighlight(now) : 0f;
                boolean wasExiting = exiting;
                exiting = false;
                scrubFinishSweep = false;
                entrance.reset(current);
                entrance.retarget(1f, now, highlightFadeMillis, true);
                liftEntrance.reset(wasExiting ? exitFromLift : 0f);
                liftEntrance.retarget(1f, now, highlightFadeMillis, true);
            }
        }

        if (nextActive) {
            exiting = false;
            scrubFinishSweep = false;
            finishPosition = Math.max(position, completeAtPosition);
            renderPosition = position;
            highlight = entrance.value(now);
            liftActivation = liftEntrance.value(now);
        } else if (exiting) {
            long exitElapsed = Math.max(0L, now - exitStartedAt);
            double progress = Math.min(1d, exitElapsed / (double) Math.max(1L, exitMillis));
            renderPosition = exitFromPosition
                    + (long) ((finishPosition - exitFromPosition) * progress);
            // The complement of ZHITool's ease-out cubic, evaluated directly so tiny
            // positive highlight values do not round to zero before the shared deadline.
            highlight = exitHighlight(now);
            liftActivation = exitFromLift;
            if (exitElapsed >= exitMillis) {
                exiting = false;
                scrubFinishSweep = false;
                highlight = 0f;
                liftActivation = 0f;
            }
        } else {
            renderPosition = position;
            highlight = 0f;
            liftActivation = 0f;
        }
        initialized = true;
        active = nextActive;
        lastPosition = position;
        lastSampleAt = now;
    }

    public boolean isExiting() { return exiting; }
    public boolean isEntering(long now) { return active && entrance.isRunning(now); }
    public long exitDurationMillis() { return exiting ? exitMillis : 0L; }
    public long renderPosition() { return renderPosition; }
    public float highlightAmount() { return highlight; }
    public float liftActivationAmount() { return liftActivation; }

    private float exitHighlight(long now) {
        float remaining = (float) (1d - Math.min(1d,
                Math.max(0L, now - exitStartedAt) / (double) Math.max(1L, exitMillis)));
        return exitFromHighlight * remaining * remaining * remaining;
    }

    public void reset() {
        initialized = false;
        active = false;
        exiting = false;
        scrubFinishSweep = false;
        lastPassThroughCompletePosition = Long.MIN_VALUE;
        entrance.reset(0f);
        liftEntrance.reset(0f);
        liftActivation = 0f;
        highlight = 0f;
        renderPosition = 0L;
    }
}
