package com.naivety.zhicolor.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateUiStateTest {
    @Test fun emptyStateIsIdle() {
        val state = UpdateUiState()
        assertFalse(state.checking)
        assertEquals(null, state.availableRelease)
        assertEquals(UpdateCheckStatus.IDLE, state.lastCheckStatus)
        assertEquals(null, state.task)
    }

    @Test fun taskPhasesTrackDownloadAndScheduledStates() {
        val scheduled = UpdateUiState(task = UpdateTaskUiState(UpdateTaskPhase.SCHEDULED, 0))
        assertEquals(UpdateTaskPhase.SCHEDULED, scheduled.task?.phase)
        val failed = UpdateUiState(task = UpdateTaskUiState(UpdateTaskPhase.FAILED, 0))
        assertEquals(UpdateTaskPhase.FAILED, failed.task?.phase)
        assertEquals(null, scheduled.copy(task = null).task)
    }

    @Test fun availableReleaseAndCheckStatusTrackInlineUpdateCard() {
        val release = UpdateRelease(
            versionCode = 999L,
            versionName = "2.0.0",
            changelog = "New features",
            githubUrl = "https://github.com/XZOWO/ZHIColor/releases/tag/v2.0.0",
            downloadUrl = "https://github.com/XZOWO/ZHIColor/releases/download/v2.0.0/ZHIColor-2.0.0.apk",
            sha256 = "0".repeat(64),
        )
        val withUpdate = UpdateUiState(availableRelease = release, lastCheckStatus = UpdateCheckStatus.IDLE)
        assertEquals("2.0.0", withUpdate.availableRelease?.versionName)
        assertEquals(UpdateCheckStatus.IDLE, withUpdate.lastCheckStatus)

        val upToDate = withUpdate.copy(availableRelease = null, lastCheckStatus = UpdateCheckStatus.CURRENT)
        assertEquals(null, upToDate.availableRelease)
        assertEquals(UpdateCheckStatus.CURRENT, upToDate.lastCheckStatus)
    }
}
