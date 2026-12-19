package com.naivety.zhicolor.xposed

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModuleEntryProcessFilterTest {
    @Test fun smartSidebarMatchesUiEdgepanelAndSettingSubprocessesOnly() {
        assertTrue(isContourTargetProcess("com.coloros.smartsidebar", "com.coloros.smartsidebar"))
        assertTrue(isContourTargetProcess("com.coloros.smartsidebar", "com.coloros.smartsidebar:ui"))
        assertTrue(isContourTargetProcess("com.coloros.smartsidebar", "com.coloros.smartsidebar:edgepanel"))
        assertTrue(isContourTargetProcess("com.coloros.smartsidebar", "com.coloros.smartsidebar:setting"))

        assertFalse(
            isContourTargetProcess(
                "com.coloros.smartsidebar",
                "com.coloros.smartsidebar:com.oplus.smartsidebar.panelview.edgepanel.PriorityService",
            ),
        )
        assertFalse(isContourTargetProcess("com.coloros.smartsidebar", "com.coloros.smartsidebar:other"))
    }

    @Test fun otherContourPackagesMatchMainProcessOnly() {
        for (pkg in listOf(
            "com.android.systemui",
            "com.android.launcher",
            "com.android.settings",
            "com.oplus.uxdesign",
            "com.coloros.assistantscreen",
        )) {
            assertTrue(isContourTargetProcess(pkg, pkg))
            assertFalse(isContourTargetProcess(pkg, "$pkg:watch"))
            assertFalse(isContourTargetProcess(pkg, "$pkg:iflows_main"))
        }
    }

    @Test fun unrelatedPackagesAreRejected() {
        assertFalse(isContourTargetProcess("com.example.app", "com.example.app"))
        assertFalse(isContourTargetProcess("system", "system"))
    }
}
