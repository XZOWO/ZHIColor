package com.naivety.zhicolor.home

import com.naivety.zhicolor.bridge.LyricScrubSyncPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeSeekSyncCoordinatorTest {
    @Test
    fun dragSeekHoldsCommittedTargetThroughStaleSnapshotAndLaggingLyricon() {
        val coordinator = HomeSeekSyncCoordinator()
        val prev = HomePlayback(
            title = "Song A",
            artist = "Artist",
            playerPackage = "com.apple.android.music",
            playing = true,
            mediaAvailable = true,
            durationMs = 200_000L,
            positionMs = 30_000L,
            positionUpdatedAtMs = 1_000L,
            playbackSpeed = 1f,
        )

        coordinator.beginScrub(
            initialTargetMs = 30_000L,
            preSeekPlayerPosMs = 30_000L,
            playing = true,
            playbackSpeed = 1f,
            nowElapsedMs = 1_050L,
        )
        coordinator.updateScrub(95_000L, 1_150L)
        val committed = coordinator.commitSeek(
            targetMs = 95_000L,
            preSeekPlayerPosMs = 30_000L,
            playing = true,
            playbackSpeed = 1f,
            nowElapsedMs = 1_200L,
        )
        assertEquals(95_000L, committed)
        assertTrue(coordinator.isScrubOrCommitActive(1_210L))

        // Immediate SystemUIMediaBridge snapshot after executeCommand still carries old 30s timeline.
        val immediateStale = coordinator.arbitrateSnapshot(
            playbackStateCode = LyricScrubSyncPolicy.STATE_PLAYING,
            rawPosMs = 30_200L,
            rawPosUpdatedAtMs = 1_000L,
            playing = true,
            playbackSpeed = 1f,
            durationMs = 200_000L,
            previousPlayback = prev.copy(positionMs = 95_000L, positionUpdatedAtMs = 1_200L),
            nowElapsedMs = 1_210L,
        )
        assertEquals(95_000L, immediateStale.positionMs)
        assertEquals(
            95_000L,
            coordinator.resolveEffectivePositionMs(immediateStale.positionMs, true, 1f, 200_000L, 1_300L),
        )

        // Buffering notification extends hold without dropping playing state or rewinding.
        val buffering = coordinator.arbitrateSnapshot(
            playbackStateCode = LyricScrubSyncPolicy.STATE_BUFFERING,
            rawPosMs = 30_200L,
            rawPosUpdatedAtMs = 1_900L,
            playing = false,
            playbackSpeed = 0f,
            durationMs = 200_000L,
            previousPlayback = prev.copy(positionMs = 95_000L, positionUpdatedAtMs = 1_210L, playing = true),
            nowElapsedMs = 2_000L,
        )
        assertEquals(95_000L, buffering.positionMs)
        assertTrue(buffering.playing)
        assertFalse(coordinator.shouldAcceptLyriconPosition(31_000L, 2_100L))

        // Player finishes seeking around 95.2s.
        val converged = coordinator.arbitrateSnapshot(
            playbackStateCode = LyricScrubSyncPolicy.STATE_PLAYING,
            rawPosMs = 95_200L,
            rawPosUpdatedAtMs = 2_300L,
            playing = true,
            playbackSpeed = 1f,
            durationMs = 200_000L,
            previousPlayback = prev.copy(positionMs = 95_000L, positionUpdatedAtMs = 2_000L),
            nowElapsedMs = 2_300L,
        )
        assertEquals(95_200L, converged.positionMs)

        // Lagging dual-source snapshot shortly after convergence is still rejected by post-seek guard.
        val laggingPostConverge = coordinator.arbitrateSnapshot(
            playbackStateCode = LyricScrubSyncPolicy.STATE_PLAYING,
            rawPosMs = 31_500L,
            rawPosUpdatedAtMs = 0L,
            playing = true,
            playbackSpeed = 1f,
            durationMs = 200_000L,
            previousPlayback = prev.copy(positionMs = 95_200L, positionUpdatedAtMs = 2_300L),
            nowElapsedMs = 2_500L,
        )
        assertTrue(laggingPostConverge.positionMs >= 95_000L)
    }

    @Test
    fun tapSeekCapturesPreSeekAndHoldsBehindConvergedWholeSecondFloor() {
        val coordinator = HomeSeekSyncCoordinator()
        val prev = HomePlayback(
            title = "Song B",
            artist = "Artist",
            playing = true,
            mediaAvailable = true,
            durationMs = 180_000L,
            positionMs = 20_000L,
            positionUpdatedAtMs = 900L,
            playbackSpeed = 1f,
        )

        coordinator.commitSeek(
            targetMs = 80_450L,
            preSeekPlayerPosMs = 20_000L,
            playing = true,
            playbackSpeed = 1f,
            nowElapsedMs = 1_000L,
        )

        val stale = coordinator.arbitrateSnapshot(
            playbackStateCode = -1,
            rawPosMs = 20_300L,
            rawPosUpdatedAtMs = 900L,
            playing = true,
            playbackSpeed = 1f,
            durationMs = 180_000L,
            previousPlayback = prev.copy(positionMs = 80_450L, positionUpdatedAtMs = 1_000L),
            nowElapsedMs = 1_100L,
        )
        assertEquals(80_450L, stale.positionMs)

        // ColorOS whole-second floor returns 80_000ms (-450ms behind committed 80_450ms).
        val floorConverged = coordinator.arbitrateSnapshot(
            playbackStateCode = -1,
            rawPosMs = 80_000L,
            rawPosUpdatedAtMs = 1_400L,
            playing = true,
            playbackSpeed = 1f,
            durationMs = 180_000L,
            previousPlayback = prev.copy(positionMs = 80_450L, positionUpdatedAtMs = 1_100L),
            nowElapsedMs = 1_400L,
        )
        assertEquals(80_000L, floorConverged.positionMs)
        // Monotonic phase lock holds 80_450ms instead of rewinding to 80_000ms until playback catches up.
        assertEquals(
            80_450L,
            coordinator.resolveEffectivePositionMs(80_000L, true, 1f, 180_000L, 1_450L),
        )
        assertEquals(
            80_600L,
            coordinator.resolveEffectivePositionMs(80_600L, true, 1f, 180_000L, 2_000L),
        )
    }

    @Test
    fun unknownPlaybackStateMinusOneDuringCommitPreservesPlaying() {
        val coordinator = HomeSeekSyncCoordinator()
        val prev = HomePlayback(
            title = "Song C",
            artist = "Artist",
            playerPackage = "com.apple.android.music",
            playing = true,
            mediaAvailable = true,
            durationMs = 200_000L,
            positionMs = 25_000L,
            positionUpdatedAtMs = 950L,
            playbackSpeed = 1f,
        )

        coordinator.commitSeek(
            targetMs = 90_000L,
            preSeekPlayerPosMs = 25_000L,
            playing = true,
            playbackSpeed = 1f,
            nowElapsedMs = 1_000L,
        )

        // When SystemUIMediaBridge isn't reloaded it omits playbackStateCode (-1),
        // and during seek buffering rawPlaying may briefly drop to false.
        val staleDuringCommit = coordinator.arbitrateSnapshot(
            playbackStateCode = -1,
            rawPosMs = 25_200L,
            rawPosUpdatedAtMs = 1_150L,
            playing = false,
            playbackSpeed = 0f,
            durationMs = 200_000L,
            previousPlayback = prev.copy(positionMs = 90_000L, positionUpdatedAtMs = 1_000L, playing = true),
            nowElapsedMs = 1_200L,
        )
        assertEquals(90_000L, staleDuringCommit.positionMs)
        assertTrue(staleDuringCommit.playing)
    }

    @Test
    fun earlyLyriconOnSeekToDuringCommitDoesNotTearDownHoldAgainstLaggingSnapshot() {
        val coordinator = HomeSeekSyncCoordinator()
        val prev = HomePlayback(
            title = "Song D",
            artist = "Artist",
            playerPackage = "com.apple.android.music",
            playing = true,
            mediaAvailable = true,
            durationMs = 240_000L,
            positionMs = 30_000L,
            positionUpdatedAtMs = 9_900L,
            playbackSpeed = 1f,
        )

        coordinator.updateOrBeginScrub(
            targetMs = 120_000L,
            preSeekPlayerPosMs = 30_000L,
            playing = true,
            playbackSpeed = 1f,
            nowElapsedMs = 10_000L,
        )
        coordinator.commitSeek(
            targetMs = 120_000L,
            preSeekPlayerPosMs = 30_000L,
            playing = true,
            playbackSpeed = 1f,
            nowElapsedMs = 10_100L,
        )

        // Lyricon provider echoes onSeekTo(120_000) before MediaSession has updated.
        // Must NOT exit Phase.COMMITTING prematurely.
        assertFalse(coordinator.arbitrateExternalSeekTo(120_000L, playing = true, nowElapsedMs = 10_140L))
        assertTrue(coordinator.isScrubOrCommitActive(10_140L))

        // Subsequent SystemUIMediaBridge snapshot still carrying old 30s timeline (even with fresh timestamp)
        // must remain blocked at 120_000ms without bouncing back toward 30s.
        val laggingSnapshot = coordinator.arbitrateSnapshot(
            playbackStateCode = LyricScrubSyncPolicy.STATE_PLAYING,
            rawPosMs = 30_300L,
            rawPosUpdatedAtMs = 10_320L,
            playing = true,
            playbackSpeed = 1f,
            durationMs = 240_000L,
            previousPlayback = prev.copy(positionMs = 120_000L, positionUpdatedAtMs = 10_100L),
            nowElapsedMs = 10_320L,
        )
        assertEquals(120_000L, laggingSnapshot.positionMs)
        assertTrue(laggingSnapshot.wasSeekArbitrated)

        // Real MediaSession convergence at 120_100ms unlocks cleanly and keeps post-seek guard active.
        val converged = coordinator.arbitrateSnapshot(
            playbackStateCode = LyricScrubSyncPolicy.STATE_PLAYING,
            rawPosMs = 120_100L,
            rawPosUpdatedAtMs = 10_550L,
            playing = true,
            playbackSpeed = 1f,
            durationMs = 240_000L,
            previousPlayback = prev.copy(positionMs = 120_000L, positionUpdatedAtMs = 10_320L),
            nowElapsedMs = 10_550L,
        )
        assertEquals(120_100L, converged.positionMs)
        assertTrue(coordinator.isPostSeekGuardActive(10_600L))

        // Even 900ms after convergence, a freshly-stamped lagging pre-seek snapshot (31s) is still blocked.
        val lateBounce = coordinator.arbitrateSnapshot(
            playbackStateCode = LyricScrubSyncPolicy.STATE_PLAYING,
            rawPosMs = 31_400L,
            rawPosUpdatedAtMs = 11_450L,
            playing = true,
            playbackSpeed = 1f,
            durationMs = 240_000L,
            previousPlayback = prev.copy(positionMs = 120_100L, positionUpdatedAtMs = 10_550L),
            nowElapsedMs = 11_450L,
        )
        assertTrue(lateBounce.positionMs >= 120_100L)
        assertTrue(lateBounce.wasSeekArbitrated)
    }
}
