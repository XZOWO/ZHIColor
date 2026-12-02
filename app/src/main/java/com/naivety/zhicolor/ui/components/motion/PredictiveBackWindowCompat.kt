package com.naivety.zhicolor.ui.components.motion

import android.app.Activity
import android.os.Build

/**
 * Android 17+ (`SDK_INT >= 37`) sets app-side progress generation during initial view attachment,
 * leaving SystemUI to suppress progress IPCs. Re-applying PhoneWindow's attributes after attach
 * restores SystemUI progress delivery without affecting Android 16 and earlier.
 */
internal object PredictiveBackWindowCompat {
    internal const val ANDROID_17_SDK_INT = 37

    internal fun shouldSyncWindowAttributesAfterAttach(sdkInt: Int): Boolean =
        sdkInt >= ANDROID_17_SDK_INT

    fun onActivityAttachedToWindow(activity: Activity, sdkInt: Int = Build.VERSION.SDK_INT) {
        if (!shouldSyncWindowAttributesAfterAttach(sdkInt)) return
        runCatching {
            val window = activity.window ?: return
            window.attributes = window.attributes
        }
    }
}
