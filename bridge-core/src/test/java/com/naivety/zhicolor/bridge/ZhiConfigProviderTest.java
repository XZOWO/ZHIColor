package com.naivety.zhicolor.bridge;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public final class ZhiConfigProviderTest {
    @Test public void acceptsColorOsSystemUiWithApplicationUid() {
        assertTrue(ZhiConfigProvider.isTrustedCaller(10218, 10046, 10218));
    }
    @Test public void acceptsModuleAndSystemServer() {
        assertTrue(ZhiConfigProvider.isTrustedCaller(10046, 10046, 10218));
        assertTrue(ZhiConfigProvider.isTrustedCaller(1000, 10046, 10218));
    }
    @Test public void rejectsOtherAppsShellAndMissingSystemUi() {
        assertFalse(ZhiConfigProvider.isTrustedCaller(10219, 10046, 10218));
        assertFalse(ZhiConfigProvider.isTrustedCaller(2000, 10046, 10218));
        assertFalse(ZhiConfigProvider.isTrustedCaller(-1, 10046, -1));
    }
    @Test public void toolsSnapshotTrustsExpandedContourScopesWhileCoreBridgeStaysStrict() {
        int[] trustedTools = {10218, 10220, 1000, 10225};
        assertTrue(ZhiConfigProvider.isTrustedToolsCaller(10046, 10046, trustedTools));
        assertTrue(ZhiConfigProvider.isTrustedToolsCaller(1000, 10046, trustedTools));
        assertTrue(ZhiConfigProvider.isTrustedToolsCaller(10218, 10046, trustedTools));
        assertTrue(ZhiConfigProvider.isTrustedToolsCaller(10220, 10046, trustedTools));
        assertTrue(ZhiConfigProvider.isTrustedToolsCaller(10225, 10046, trustedTools));
        assertFalse(ZhiConfigProvider.isTrustedCaller(10220, 10046, 10218));
        assertFalse(ZhiConfigProvider.isTrustedToolsCaller(10299, 10046, trustedTools));
        assertFalse(ZhiConfigProvider.isTrustedToolsCaller(2000, 10046, trustedTools));
        assertFalse(ZhiConfigProvider.isTrustedToolsCaller(-1, 10046, new int[]{-1, -1}));
        assertEquals(
                ToolsSettings.TOOL_BROADCAST_PACKAGES.length,
                ZhiConfigProvider.cachedTrustedToolsUids.length);
        assertTrue(Arrays.asList(ToolsSettings.TOOL_BROADCAST_PACKAGES)
                .contains("com.coloros.assistantscreen"));
        assertTrue(Arrays.asList(ToolsSettings.TOOL_BROADCAST_PACKAGES)
                .contains("com.coloros.smartsidebar"));
    }
}
