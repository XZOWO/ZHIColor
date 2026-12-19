package com.naivety.zhicolor.xposed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LockscreenFaceUnlockIconPolicyTest {
    @Test fun disabledNeverHidesInAnyState() {
        val allStates = listOf(
            LockscreenFaceUnlockIconPolicy.STATE_LOCKED,
            LockscreenFaceUnlockIconPolicy.STATE_UNLOCKED,
            LockscreenFaceUnlockIconPolicy.STATE_FACE_SCANNING,
            LockscreenFaceUnlockIconPolicy.STATE_FACE_FAILED,
            -1,
            99,
        )
        for (onlyAfterUnlock in listOf(false, true)) {
            for (state in allStates) {
                assertFalse(
                    LockscreenFaceUnlockIconPolicy.shouldHide(
                        enabled = false,
                        onlyAfterUnlock = onlyAfterUnlock,
                        lockState = state,
                    ),
                )
            }
        }
    }

    @Test fun onlyAfterUnlockHidesSolelyInUnlockedState() {
        assertFalse(
            LockscreenFaceUnlockIconPolicy.shouldHide(
                enabled = true,
                onlyAfterUnlock = true,
                lockState = LockscreenFaceUnlockIconPolicy.STATE_LOCKED,
            ),
        )
        assertTrue(
            LockscreenFaceUnlockIconPolicy.shouldHide(
                enabled = true,
                onlyAfterUnlock = true,
                lockState = LockscreenFaceUnlockIconPolicy.STATE_UNLOCKED,
            ),
        )
        assertFalse(
            LockscreenFaceUnlockIconPolicy.shouldHide(
                enabled = true,
                onlyAfterUnlock = true,
                lockState = LockscreenFaceUnlockIconPolicy.STATE_FACE_SCANNING,
            ),
        )
        assertFalse(
            LockscreenFaceUnlockIconPolicy.shouldHide(
                enabled = true,
                onlyAfterUnlock = true,
                lockState = LockscreenFaceUnlockIconPolicy.STATE_FACE_FAILED,
            ),
        )
        assertFalse(
            LockscreenFaceUnlockIconPolicy.shouldHide(
                enabled = true,
                onlyAfterUnlock = true,
                lockState = 99,
            ),
        )
    }

    @Test fun alwaysHideModeHidesEveryStateWhenEnabled() {
        val allStates = listOf(
            LockscreenFaceUnlockIconPolicy.STATE_LOCKED,
            LockscreenFaceUnlockIconPolicy.STATE_UNLOCKED,
            LockscreenFaceUnlockIconPolicy.STATE_FACE_SCANNING,
            LockscreenFaceUnlockIconPolicy.STATE_FACE_FAILED,
            -1,
            99,
        )
        for (state in allStates) {
            assertTrue(
                LockscreenFaceUnlockIconPolicy.shouldHide(
                    enabled = true,
                    onlyAfterUnlock = false,
                    lockState = state,
                ),
            )
        }
    }

    @Test fun lifecycleTransitionsReflectBothModesAcrossScanFailUnlockAndRelock() {
        val lifecycle = listOf(
            LockscreenFaceUnlockIconPolicy.STATE_FACE_SCANNING,
            LockscreenFaceUnlockIconPolicy.STATE_FACE_FAILED,
            LockscreenFaceUnlockIconPolicy.STATE_FACE_SCANNING,
            LockscreenFaceUnlockIconPolicy.STATE_UNLOCKED,
            LockscreenFaceUnlockIconPolicy.STATE_LOCKED,
            LockscreenFaceUnlockIconPolicy.STATE_FACE_SCANNING,
            LockscreenFaceUnlockIconPolicy.STATE_UNLOCKED,
        )
        assertEquals(
            listOf(false, false, false, true, false, false, true),
            lifecycle.map {
                LockscreenFaceUnlockIconPolicy.shouldHide(
                    enabled = true,
                    onlyAfterUnlock = true,
                    lockState = it,
                )
            },
        )
        assertEquals(
            listOf(true, true, true, true, true, true, true),
            lifecycle.map {
                LockscreenFaceUnlockIconPolicy.shouldHide(
                    enabled = true,
                    onlyAfterUnlock = false,
                    lockState = it,
                )
            },
        )
    }

    private class FakeController(
        @JvmField val lockIconView: Any,
        @JvmField var lastState: Int,
        @JvmField val lockIconTipsController: Any,
    ) {
        fun checkUpdateStateAndVisibility(force: Boolean) {}
    }

    private class FakeControllerWrongLastStateType(
        @JvmField val lockIconView: Any,
        @JvmField val lastState: String,
    ) {
        fun checkUpdateStateAndVisibility(force: Boolean) {}
    }

    private class FakeLockIconView(
        @JvmField val mLockIcon: Any,
        @JvmField val mBgView: Any,
    ) {
        fun getLockIcon(): Any = mLockIcon
        fun updateColorAndBackgroundVisibility() {}
    }

    private class FakeUnrelatedView

    @Test fun resolvesValidControllerAndViewBindingsAndRejectsMismatchesCleanly() {
        val controllerBinding = LockscreenFaceUnlockIconPolicy.resolveControllerBinding(FakeController::class.java)
        assertNotNull(controllerBinding)
        assertEquals(Int::class.javaPrimitiveType, controllerBinding!!.lastStateField.type)
        assertNotNull(controllerBinding.lockIconTipsControllerField)

        assertNull(
            LockscreenFaceUnlockIconPolicy.resolveControllerBinding(FakeControllerWrongLastStateType::class.java),
        )

        val viewBinding = LockscreenFaceUnlockIconPolicy.resolveLockIconViewBinding(FakeLockIconView::class.java)
        assertNotNull(viewBinding)
        assertNotNull(viewBinding!!.getLockIconMethod)
        assertNotNull(viewBinding.lockIconField)
        assertNotNull(viewBinding.bgViewField)
        assertNotNull(viewBinding.updateColorAndBackgroundVisibilityMethod)

        assertNull(
            LockscreenFaceUnlockIconPolicy.resolveLockIconViewBinding(FakeUnrelatedView::class.java),
        )
    }

    @Test fun acceptRevisionEnforcesLiveOverCacheOrdering() {
        assertTrue(LockscreenFaceUnlockIconPolicy.acceptRevision(-1L, 0L, true, true))
        assertTrue(LockscreenFaceUnlockIconPolicy.acceptRevision(0L, 0L, true, false))
        assertFalse(LockscreenFaceUnlockIconPolicy.acceptRevision(0L, 0L, false, false))
        assertFalse(LockscreenFaceUnlockIconPolicy.acceptRevision(0L, 0L, false, true))
        assertFalse(LockscreenFaceUnlockIconPolicy.acceptRevision(10L, 20L, false, true))
        assertTrue(LockscreenFaceUnlockIconPolicy.acceptRevision(10L, 11L, false, false))
    }
}
