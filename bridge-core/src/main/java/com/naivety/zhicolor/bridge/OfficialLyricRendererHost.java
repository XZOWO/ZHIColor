package com.naivety.zhicolor.bridge;

import android.os.SystemClock;
import android.view.View;
import android.widget.TextView;

/**
 * Host abstraction allowing {@link OfficialLyricTextRenderer} to run inside both
 * the Xposed SystemUI lockscreen hook and the in-app music card without referencing
 * Xposed-only classes.
 */
interface OfficialLyricRendererHost {

    OfficialLyricRendererHost IDLE_DEFAULT = new OfficialLyricRendererHost() {
    };

    default long sampleAnimationTimeMillis() {
        return SystemClock.elapsedRealtime();
    }

    default long estimatePlaybackPositionMillis() {
        return -1L;
    }

    default boolean isScrubOrPostSeekActive() {
        return false;
    }

    default boolean isLyricScrubbingNow() {
        return false;
    }

    default boolean isPostSeekPhaseLocking() {
        return false;
    }

    default boolean isSecondaryPlaybackAdvancing(boolean fallbackPlaybackAdvancing) {
        return fallbackPlaybackAdvancing;
    }

    default boolean isLyricScrubScaleNeutralized() {
        return false;
    }

    default boolean moduleOwnsOfficialRowScale() {
        return true;
    }

    default float sampleScrubTrackingBlurFactor(long nowMs) {
        return 1f;
    }

    default boolean isScrubTrackingBlurAnimating(long nowMs) {
        return false;
    }

    default boolean hasEffectivelyVisibleLyricSurface(View excluding) {
        return false;
    }

    default void requestSecondaryLyricLayoutRefresh() {
    }

    default void requestAnimationFrame(View view) {
        OfficialLyricViewportSupport.requestViewportOrViewAnimationFrame(view);
    }

    default int resolveScaleAlignment(TextView textView, int configuredAlignment) {
        View container = OfficialLyricViewportSupport.findContainingLyricsRecyclerView(textView);
        if (container instanceof LyricsViewportContainer) {
            return ((LyricsViewportContainer) container).resolveChildScaleAlignment(textView);
        }
        return configuredAlignment != LyricUiConfig.ALIGN_DEFAULT
                ? configuredAlignment
                : LyricUiConfig.ALIGN_CENTER;
    }

    default boolean isViewEffectAllowed(View view) {
        return true;
    }

    default boolean isImmersiveLayoutAnimating(View view) {
        return false;
    }

    default int resolveCurtainBlurViewportHeightPx(View recycler) {
        return -1;
    }

    default boolean isLayoutDiagnosticsEnabled() {
        return false;
    }

    default boolean isVerboseDiagnosticsEnabled() {
        return false;
    }
}
