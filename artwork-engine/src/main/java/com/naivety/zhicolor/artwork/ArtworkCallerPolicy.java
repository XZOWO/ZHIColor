package com.naivety.zhicolor.artwork;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.Process;
import java.util.function.Supplier;

/** Enforces caller isolation so only ZHIColor itself, SYSTEM_UID, or platform-signed SystemUI can bind. */
final class ArtworkCallerPolicy {
    private static final String SYSTEMUI_PACKAGE = "com.android.systemui";
    private static final String ANDROID_PACKAGE = "android";

    private ArtworkCallerPolicy() {}

    static int requireAllowed(Context context) {
        int uid = Binder.getCallingUid();
        if (!isAllowed(context, uid)) {
            throw new SecurityException("caller_not_allowed");
        }
        return uid;
    }

    static boolean isAllowed(Context context) {
        return isAllowed(context, Binder.getCallingUid());
    }

    static boolean isAllowed(Context context, int callingUid) {
        PackageManager pm = context.getPackageManager();
        return validateCaller(
                callingUid,
                Process.myUid(),
                () -> pm.getPackagesForUid(callingUid),
                () -> isTrustedSystemUi(pm, callingUid));
    }

    static boolean validateCaller(
            int callingUid,
            int myUid,
            Supplier<String[]> packagesForUid,
            Supplier<Boolean> trustedSystemUi) {
        if (callingUid < 0) return false;
        if (callingUid == myUid || callingUid == Process.SYSTEM_UID) return true;
        String[] packages = packagesForUid.get();
        if (packages == null) return false;
        boolean hasSystemUi = false;
        for (String pkg : packages) {
            if (SYSTEMUI_PACKAGE.equals(pkg)) {
                hasSystemUi = true;
                break;
            }
        }
        return hasSystemUi && Boolean.TRUE.equals(trustedSystemUi.get());
    }

    private static boolean isTrustedSystemUi(PackageManager pm, int callingUid) {
        try {
            if (pm.checkSignatures(ANDROID_PACKAGE, SYSTEMUI_PACKAGE) == PackageManager.SIGNATURE_MATCH) {
                return true;
            }
            return pm.checkSignatures(Process.SYSTEM_UID, callingUid) == PackageManager.SIGNATURE_MATCH;
        } catch (Exception ignored) {
            return false;
        }
    }
}
