package com.naivety.zhicolor.artwork;

import android.content.Context;
import java.io.File;

/** Release builds omit deep inspection sidecars; keep hook for AmResolver call compatibility. */
final class AmInspectionFeature {
    private AmInspectionFeature() {}

    static void capture(Context context, File source, AmHls.Variant variant, AmHls.FilePlan plan, AmFailure failure) {}
}
