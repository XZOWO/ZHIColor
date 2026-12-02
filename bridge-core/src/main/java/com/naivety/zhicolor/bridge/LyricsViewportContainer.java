package com.naivety.zhicolor.bridge;

import android.view.View;
import android.widget.TextView;

/**
 * Package-private seam implemented by {@link InAppLyricViewportView} so
 * {@link LockscreenLyricsModule.OfficialLyricTextRenderer} samples viewport
 * distance blur/opacity, stagger cascade, alignment, and frame pacing in-app
 * identically to SystemUI's {@code LyricsRecyclerView}.
 */
interface LyricsViewportContainer {
    int getChildAdapterPosition(View child);

    default int getCascadeSeedChildPosition(View child) {
        return getChildAdapterPosition(child);
    }

    int getScrollState();

    int resolveChildScaleAlignment(TextView child);

    void requestViewportAnimationFrame();
}
