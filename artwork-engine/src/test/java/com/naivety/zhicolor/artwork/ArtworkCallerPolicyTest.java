package com.naivety.zhicolor.artwork;

import android.os.Process;
import org.junit.Test;
import static org.junit.Assert.*;

public class ArtworkCallerPolicyTest {
    @Test
    public void allowsOwnUidAndSystemUid() {
        assertTrue(ArtworkCallerPolicy.validateCaller(10123, 10123, () -> new String[0], () -> false));
        assertTrue(ArtworkCallerPolicy.validateCaller(Process.SYSTEM_UID, 10123, () -> new String[0], () -> false));
    }

    @Test
    public void allowsPlatformSignedSystemUi() {
        assertTrue(ArtworkCallerPolicy.validateCaller(
                10099,
                10123,
                () -> new String[] { "com.android.systemui" },
                () -> true));
    }

    @Test
    public void rejectsUntrustedSystemUiPackageOrThirdPartyApps() {
        assertFalse(ArtworkCallerPolicy.validateCaller(
                10099,
                10123,
                () -> new String[] { "com.android.systemui" },
                () -> false));
        assertFalse(ArtworkCallerPolicy.validateCaller(
                10199,
                10123,
                () -> new String[] { "com.example.other" },
                () -> true));
        assertFalse(ArtworkCallerPolicy.validateCaller(-1, 10123, () -> new String[] { "com.android.systemui" }, () -> true));
        assertFalse(ArtworkCallerPolicy.validateCaller(10199, 10123, () -> null, () -> true));
    }
}
