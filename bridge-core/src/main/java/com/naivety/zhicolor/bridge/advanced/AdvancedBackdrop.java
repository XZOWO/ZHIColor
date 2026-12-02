package com.naivety.zhicolor.bridge.advanced;

import android.graphics.Bitmap;

/** Process boundary adapter; its View paints inside the native animated target. */
public interface AdvancedBackdrop {
    void setPlayback(Bitmap artwork, boolean playing, int audioSessionId,
            String route, String playerPackage, String trackKey);
    void setActive(boolean active);
    /** Allows one-shot static frame preparation/delivery while continuous animation stays paused (e.g. AOD). */
    default void setStaticVisible(boolean visible) {}
    void setOptions(boolean dynamicBackground, boolean audioReactive);
    void setInvalidateCallback(Runnable callback);
    /** Native drawing remains in charge until an actual frame is available. */
    boolean isReady();
    default void setGlowColorCallback(java.util.function.IntConsumer callback) {}
    @FunctionalInterface
    interface BackdropLuminanceCallback {
        void onLuminance(float lyricsLuminance, float cardLuminance);
    }
    default void setBackdropLuminanceCallback(BackdropLuminanceCallback callback) {}
    void release();
}
