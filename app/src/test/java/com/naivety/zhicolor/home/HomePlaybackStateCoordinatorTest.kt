package com.naivety.zhicolor.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomePlaybackStateCoordinatorTest {
    @Test
    fun playToggleHoldsTargetSteadilyThroughStaleControlAndPrepareStates() {
        val coordinator = HomePlaybackStateCoordinator()
        val amPkg = "com.apple.android.music"
        coordinator.onActiveProviderChanged(amPkg)

        val pausedPlayback = HomePlayback(
            title = "Song A",
            artist = "Artist",
            playerPackage = amPkg,
            playing = false,
            mediaAvailable = true,
            positionMs = 15_000L,
            positionUpdatedAtMs = 900L,
        )

        val target = coordinator.onUserPlayPause(
            currentPlaying = pausedPlayback.playing,
            currentPlayerPkg = pausedPlayback.playerPackage,
            nowElapsedMs = 1_000L,
        )
        assertTrue(target)
        assertEquals(amPkg, coordinator.preferredPackageForRequest(1_005L))
        val activePlayback = pausedPlayback.copy(playing = true)

        // Lyricon callback arrives shortly after tap while optimistic target is already true.
        val lyricDecision = coordinator.onLyricPlaybackStateChanged(
            isPlaying = true,
            currentPlayback = activePlayback,
            seekOrCommitActive = false,
            nowElapsedMs = 1_010L,
        )
        assertFalse(lyricDecision.shouldUpdatePlayback)
        assertTrue(lyricDecision.playing)
        assertFalse(lyricDecision.shouldRequestSnapshot)

        // Immediate SystemUIMediaBridge CONTROL reply still reflects old PAUSED state.
        assertTrue(
            coordinator.resolveSnapshotPlaying(
                pkg = amPkg,
                title = "Song A",
                rawPlaying = false,
                playbackStateCode = HomePlaybackStateCoordinator.STATE_PAUSED,
                rawPosMs = 15_000L,
                audioSessionId = 0,
                previousPlayback = activePlayback,
                seekOrCommitActive = false,
                nowElapsedMs = 1_015L,
            ),
        )

        // Player takes 410ms through PAUSED / BUFFERING prepare phases before entering PLAYING.
        assertTrue(
            coordinator.resolveSnapshotPlaying(
                pkg = amPkg,
                title = "Song A",
                rawPlaying = false,
                playbackStateCode = HomePlaybackStateCoordinator.STATE_BUFFERING,
                rawPosMs = 15_000L,
                audioSessionId = 0,
                previousPlayback = activePlayback,
                seekOrCommitActive = false,
                nowElapsedMs = 1_410L,
            ),
        )

        // Real playback confirms STATE_PLAYING.
        assertTrue(
            coordinator.resolveSnapshotPlaying(
                pkg = amPkg,
                title = "Song A",
                rawPlaying = true,
                playbackStateCode = HomePlaybackStateCoordinator.STATE_PLAYING,
                rawPosMs = 15_200L,
                audioSessionId = 3345,
                previousPlayback = activePlayback,
                seekOrCommitActive = false,
                nowElapsedMs = 1_550L,
            ),
        )
    }

    @Test
    fun pauseToggleHoldsThroughStalePlayingAndFadeOutAudioUntilSettled() {
        val coordinator = HomePlaybackStateCoordinator()
        val neteasePkg = "com.netease.cloudmusic"
        val playingPlayback = HomePlayback(
            title = "Song B",
            artist = "Artist",
            playerPackage = neteasePkg,
            playing = true,
            mediaAvailable = true,
            positionMs = 45_000L,
            positionUpdatedAtMs = 950L,
            audioSessionId = 4401,
        )

        val target = coordinator.onUserPlayPause(
            currentPlaying = playingPlayback.playing,
            currentPlayerPkg = playingPlayback.playerPackage,
            nowElapsedMs = 1_000L,
        )
        assertFalse(target)
        val pausedOptimistic = playingPlayback.copy(playing = false)

        // Immediate CONTROL snapshot still reports STATE_PLAYING.
        assertFalse(
            coordinator.resolveSnapshotPlaying(
                pkg = neteasePkg,
                title = "Song B",
                rawPlaying = true,
                playbackStateCode = HomePlaybackStateCoordinator.STATE_PLAYING,
                rawPosMs = 45_050L,
                audioSessionId = 4401,
                previousPlayback = pausedOptimistic,
                seekOrCommitActive = false,
                nowElapsedMs = 1_015L,
            ),
        )

        // 500ms audio fade-out keeps audioSessionId > 0 even after MediaSession flips PAUSED.
        assertFalse(
            coordinator.resolveSnapshotPlaying(
                pkg = neteasePkg,
                title = "Song B",
                rawPlaying = false,
                playbackStateCode = HomePlaybackStateCoordinator.STATE_PAUSED,
                rawPosMs = 45_300L,
                audioSessionId = 4401,
                previousPlayback = pausedOptimistic,
                seekOrCommitActive = false,
                nowElapsedMs = 1_500L,
            ),
        )

        // Settled pause clears hold and remains false.
        assertFalse(
            coordinator.resolveSnapshotPlaying(
                pkg = neteasePkg,
                title = "Song B",
                rawPlaying = false,
                playbackStateCode = HomePlaybackStateCoordinator.STATE_PAUSED,
                rawPosMs = 45_300L,
                audioSessionId = 0,
                previousPlayback = pausedOptimistic,
                seekOrCommitActive = false,
                nowElapsedMs = 1_800L,
            ),
        )
    }

    @Test
    fun rapidPlayPauseDoubleTapMaintainsLatestTargetWithoutInversion() {
        val coordinator = HomePlaybackStateCoordinator()
        val pkg = "com.apple.android.music"
        coordinator.onActiveProviderChanged(pkg)

        val firstTarget = coordinator.onUserPlayPause(
            currentPlaying = false,
            currentPlayerPkg = pkg,
            nowElapsedMs = 1_000L,
        )
        assertTrue(firstTarget)

        val secondTarget = coordinator.onUserPlayPause(
            currentPlaying = firstTarget,
            currentPlayerPkg = pkg,
            nowElapsedMs = 1_120L,
        )
        assertFalse(secondTarget)

        // Even if delayed PLAYING event from tap 1 arrives, tap 2's paused target wins.
        assertFalse(
            coordinator.resolveSnapshotPlaying(
                pkg = pkg,
                title = "Song C",
                rawPlaying = true,
                playbackStateCode = HomePlaybackStateCoordinator.STATE_PLAYING,
                rawPosMs = 10_000L,
                audioSessionId = 901,
                previousPlayback = HomePlayback(playerPackage = pkg, playing = false, mediaAvailable = true),
                seekOrCommitActive = false,
                nowElapsedMs = 1_250L,
            ),
        )
    }

    @Test
    fun pausedLyriconProviderDoesNotShadowOtherPlayingMediaApp() {
        val coordinator = HomePlaybackStateCoordinator()
        val amPkg = "com.apple.android.music"
        val neteasePkg = "com.netease.cloudmusic"
        coordinator.onActiveProviderChanged(amPkg)

        // AM paused; preferredPackageForRequest must release so active players aren't shadowed.
        val amPausedDecision = coordinator.onLyricPlaybackStateChanged(
            isPlaying = false,
            currentPlayback = HomePlayback(playerPackage = amPkg, playing = true, mediaAvailable = true),
            seekOrCommitActive = false,
            nowElapsedMs = 1_000L,
        )
        assertFalse(amPausedDecision.playing)
        assertNull(coordinator.preferredPackageForRequest(1_100L))

        val neteasePlaying = HomePlayback(
            title = "Hongdou",
            artist = "Faye Wong",
            playerPackage = neteasePkg,
            playing = true,
            mediaAvailable = true,
            audioSessionId = 2134,
        )
        assertFalse(coordinator.isLyricProviderAuthoritativeFor(neteasePlaying))
        assertEquals(neteasePkg, coordinator.preferredPackageForControl(neteasePkg))

        // Background AM paused update cannot flip active NetEase playback to paused.
        val lateAmPause = coordinator.onLyricPlaybackStateChanged(
            isPlaying = false,
            currentPlayback = neteasePlaying,
            seekOrCommitActive = false,
            nowElapsedMs = 2_000L,
        )
        assertFalse(lateAmPause.shouldUpdatePlayback)
        assertTrue(lateAmPause.playing)
        assertFalse(lateAmPause.shouldRequestSnapshot)

        // If AM itself starts playing, Lyricon triggers snapshot handoff back to AM.
        val amStarted = coordinator.onLyricPlaybackStateChanged(
            isPlaying = true,
            currentPlayback = neteasePlaying,
            seekOrCommitActive = false,
            nowElapsedMs = 3_000L,
        )
        assertTrue(amStarted.shouldRequestSnapshot)
        assertEquals(amPkg, coordinator.preferredPackageForRequest(3_010L))
    }

    @Test
    fun bufferingConnectingAndMissingStateCodeDuringSeekNeverFlashPaused() {
        val coordinator = HomePlaybackStateCoordinator()
        val pkg = "com.apple.android.music"
        val playingPrev = HomePlayback(
            title = "Start Understanding",
            playerPackage = pkg,
            playing = true,
            mediaAvailable = true,
            positionMs = 22_000L,
            positionUpdatedAtMs = 1_000L,
            audioSessionId = 3301,
        )

        assertTrue(
            coordinator.resolveSnapshotPlaying(
                pkg = pkg,
                title = "Start Understanding",
                rawPlaying = false,
                playbackStateCode = HomePlaybackStateCoordinator.STATE_BUFFERING,
                rawPosMs = 76_000L,
                audioSessionId = 3301,
                previousPlayback = playingPrev,
                seekOrCommitActive = false,
                nowElapsedMs = 1_200L,
            ),
        )
        assertTrue(
            coordinator.resolveSnapshotPlaying(
                pkg = pkg,
                title = "Start Understanding",
                rawPlaying = false,
                playbackStateCode = HomePlaybackStateCoordinator.STATE_CONNECTING,
                rawPosMs = 76_000L,
                audioSessionId = 0,
                previousPlayback = playingPrev,
                seekOrCommitActive = false,
                nowElapsedMs = 1_350L,
            ),
        )
        // Un-restarted SystemUIMediaBridge omits playbackStateCode (-1) while seek commit holds.
        assertTrue(
            coordinator.resolveSnapshotPlaying(
                pkg = pkg,
                title = "Start Understanding",
                rawPlaying = false,
                playbackStateCode = -1,
                rawPosMs = 76_000L,
                audioSessionId = 0,
                previousPlayback = playingPrev,
                seekOrCommitActive = true,
                nowElapsedMs = 1_500L,
            ),
        )
    }

    @Test
    fun activeAudioWithAdvancingPositionOrFreshLyricPlaySignalOverridesStalePausedSession() {
        val coordinator = HomePlaybackStateCoordinator()
        val pkg = "com.apple.android.music"
        coordinator.onActiveProviderChanged(pkg)
        val basePrev = HomePlayback(
            title = "Track X",
            playerPackage = pkg,
            playing = true,
            mediaAvailable = true,
        )

        // Advancing position + active AudioTrack while MediaSession still reports PAUSED.
        coordinator.resolveSnapshotPlaying(
            pkg = pkg,
            title = "Track X",
            rawPlaying = false,
            playbackStateCode = HomePlaybackStateCoordinator.STATE_PAUSED,
            rawPosMs = 10_000L,
            audioSessionId = 5501,
            previousPlayback = basePrev,
            seekOrCommitActive = false,
            nowElapsedMs = 1_000L,
        )
        assertTrue(
            coordinator.resolveSnapshotPlaying(
                pkg = pkg,
                title = "Track X",
                rawPlaying = false,
                playbackStateCode = HomePlaybackStateCoordinator.STATE_PAUSED,
                rawPosMs = 10_800L,
                audioSessionId = 5501,
                previousPlayback = basePrev,
                seekOrCommitActive = false,
                nowElapsedMs = 1_800L,
            ),
        )

        // Fresh Lyricon play signal keeps playing = true even with lagging snapshot.
        coordinator.onLyricPlaybackStateChanged(
            isPlaying = true,
            currentPlayback = basePrev,
            seekOrCommitActive = false,
            nowElapsedMs = 2_000L,
        )
        assertTrue(
            coordinator.resolveSnapshotPlaying(
                pkg = pkg,
                title = "Track X",
                rawPlaying = false,
                playbackStateCode = HomePlaybackStateCoordinator.STATE_PAUSED,
                rawPosMs = 10_800L,
                audioSessionId = 0,
                previousPlayback = basePrev,
                seekOrCommitActive = false,
                nowElapsedMs = 2_400L,
            ),
        )

        // Genuinely paused after Lyricon pauses & audio session closes + frozen position -> false.
        coordinator.onLyricPlaybackStateChanged(
            isPlaying = false,
            currentPlayback = basePrev,
            seekOrCommitActive = false,
            nowElapsedMs = 4_000L,
        )
        assertFalse(
            coordinator.resolveSnapshotPlaying(
                pkg = pkg,
                title = "Track X",
                rawPlaying = false,
                playbackStateCode = HomePlaybackStateCoordinator.STATE_PAUSED,
                rawPosMs = 10_800L,
                audioSessionId = 0,
                previousPlayback = basePrev.copy(playing = false),
                seekOrCommitActive = false,
                nowElapsedMs = 4_550L,
            ),
        )
    }

    @Test
    fun externalLyriconTransitionGraceSuppressesInFlightStalePollSnapshots() {
        val coordinator = HomePlaybackStateCoordinator()
        val pkg = "com.apple.android.music"
        coordinator.onActiveProviderChanged(pkg)

        // External resume from notification / AM app -> playing = true.
        val playDecision = coordinator.onLyricPlaybackStateChanged(
            isPlaying = true,
            currentPlayback = HomePlayback(playerPackage = pkg, playing = false, mediaAvailable = true),
            seekOrCommitActive = false,
            nowElapsedMs = 1_000L,
        )
        assertTrue(playDecision.shouldUpdatePlayback)
        assertTrue(playDecision.playing)
        assertTrue(
            coordinator.resolveSnapshotPlaying(
                pkg = pkg,
                title = "Track Y",
                rawPlaying = false,
                playbackStateCode = HomePlaybackStateCoordinator.STATE_PAUSED,
                rawPosMs = 5_000L,
                audioSessionId = 0,
                previousPlayback = HomePlayback(playerPackage = pkg, playing = true, mediaAvailable = true),
                seekOrCommitActive = false,
                nowElapsedMs = 1_300L,
            ),
        )

        // External pause -> playing = false; stale in-flight PLAYING poll is suppressed inside grace.
        val pauseDecision = coordinator.onLyricPlaybackStateChanged(
            isPlaying = false,
            currentPlayback = HomePlayback(playerPackage = pkg, playing = true, mediaAvailable = true),
            seekOrCommitActive = false,
            nowElapsedMs = 2_500L,
        )
        assertTrue(pauseDecision.shouldUpdatePlayback)
        assertFalse(pauseDecision.playing)
        assertFalse(
            coordinator.resolveSnapshotPlaying(
                pkg = pkg,
                title = "Track Y",
                rawPlaying = true,
                playbackStateCode = HomePlaybackStateCoordinator.STATE_PLAYING,
                rawPosMs = 6_000L,
                audioSessionId = 12,
                previousPlayback = HomePlayback(playerPackage = pkg, playing = false, mediaAvailable = true),
                seekOrCommitActive = false,
                nowElapsedMs = 2_750L,
            ),
        )
    }

    @Test
    fun pauseAndResumePositionResolutionPreventsBackwardSnapsAndStalePausedExtrapolation() {
        val coordinator = HomePlaybackStateCoordinator()
        val pkg = "com.apple.android.music"
        val playingAt120s = HomePlayback(
            title = "Deadman",
            artist = "蔡徐坤",
            playerPackage = pkg,
            playing = true,
            mediaAvailable = true,
            durationMs = 240_000L,
            positionMs = 120_000L,
            positionUpdatedAtMs = 10_000L,
            playbackSpeed = 1f,
        )

        // 1. User taps Pause at 120_000ms. Immediate reply still reports STATE_PLAYING with
        //    850ms-old rawPos=119_200ms. Must hold 120_000ms instead of jumping backward.
        assertFalse(coordinator.onUserPlayPause(true, pkg, 10_000L))
        assertFalse(coordinator.isClockFrozenPendingResume(10_010L))
        val optimisticPaused = playingAt120s.copy(playing = false, positionMs = 120_000L, positionUpdatedAtMs = 10_000L, playbackSpeed = 0f)
        val unconfirmedPause = coordinator.resolveSnapshotPosition(
            rawPlaying = true,
            playbackStateCode = HomePlaybackStateCoordinator.STATE_PLAYING,
            rawPosMs = 119_200L,
            rawPosUpdatedAtMs = 9_150L,
            rawSpeed = 1f,
            effectivePlaying = false,
            durationMs = 240_000L,
            previousPlayback = optimisticPaused,
            isSameTrack = true,
            isFirstSnapshotAfterResume = false,
            seekOrCommitActive = false,
            nowElapsedMs = 10_020L,
        )
        assertEquals(120_000L, unconfirmedPause.positionMs)
        assertTrue(unconfirmedPause.holdPreviousPosition)

        // Confirmed STATE_PAUSED with 300ms AudioTrack buffer lag behind 120_000ms stays steady.
        val confirmedPause = coordinator.resolveSnapshotPosition(
            rawPlaying = false,
            playbackStateCode = HomePlaybackStateCoordinator.STATE_PAUSED,
            rawPosMs = 119_700L,
            rawPosUpdatedAtMs = 10_150L,
            rawSpeed = 0f,
            effectivePlaying = false,
            durationMs = 240_000L,
            previousPlayback = optimisticPaused,
            isSameTrack = true,
            isFirstSnapshotAfterResume = false,
            seekOrCommitActive = false,
            nowElapsedMs = 10_150L,
        )
        assertEquals(120_000L, confirmedPause.positionMs)
        assertTrue(confirmedPause.holdPreviousPosition)

        // 2. After staying paused 45 seconds, user taps Play at t = 55_000ms.
        //    Clock holds steady pending player confirmation; stale PAUSED snapshot (updated 45s ago)
        //    must NEVER extrapolate +45s into the future.
        assertTrue(coordinator.onUserPlayPause(false, pkg, 55_000L))
        assertTrue(coordinator.isClockFrozenPendingResume(55_020L))
        val optimisticPlaying = optimisticPaused.copy(playing = true, positionMs = 120_000L, positionUpdatedAtMs = 55_000L, playbackSpeed = 1f)
        val stalePausedReply = coordinator.resolveSnapshotPosition(
            rawPlaying = false,
            playbackStateCode = HomePlaybackStateCoordinator.STATE_PAUSED,
            rawPosMs = 120_000L,
            rawPosUpdatedAtMs = 10_150L,
            rawSpeed = 0f,
            effectivePlaying = true,
            durationMs = 240_000L,
            previousPlayback = optimisticPlaying,
            isSameTrack = true,
            isFirstSnapshotAfterResume = false,
            seekOrCommitActive = false,
            nowElapsedMs = 55_030L,
        )
        assertEquals(120_000L, stalePausedReply.positionMs)
        assertEquals(55_030L, stalePausedReply.positionUpdatedAtMs)
        assertTrue(coordinator.isClockFrozenPendingResume(55_030L))

        // Confirmed STATE_PLAYING with slight AudioTrack priming dip (-250ms) holds 120_000ms and releases freeze.
        val confirmedResume = coordinator.resolveSnapshotPosition(
            rawPlaying = true,
            playbackStateCode = HomePlaybackStateCoordinator.STATE_PLAYING,
            rawPosMs = 119_750L,
            rawPosUpdatedAtMs = 55_200L,
            rawSpeed = 1f,
            effectivePlaying = true,
            durationMs = 240_000L,
            previousPlayback = optimisticPlaying,
            isSameTrack = true,
            isFirstSnapshotAfterResume = false,
            seekOrCommitActive = false,
            nowElapsedMs = 55_200L,
        )
        assertEquals(120_000L, confirmedResume.positionMs)
        assertEquals(1f, confirmedResume.playbackSpeed, 0.001f)
        assertFalse(coordinator.isClockFrozenPendingResume(55_200L))

        // 3. Transient STATE_BUFFERING carrying 0ms mid-track holds continuous playback position.
        val bufferingMidSong = coordinator.resolveSnapshotPosition(
            rawPlaying = false,
            playbackStateCode = HomePlaybackStateCoordinator.STATE_BUFFERING,
            rawPosMs = 0L,
            rawPosUpdatedAtMs = 56_000L,
            rawSpeed = 0f,
            effectivePlaying = true,
            durationMs = 240_000L,
            previousPlayback = optimisticPlaying.copy(positionMs = 120_000L, positionUpdatedAtMs = 55_200L),
            isSameTrack = true,
            isFirstSnapshotAfterResume = false,
            seekOrCommitActive = false,
            nowElapsedMs = 56_000L,
        )
        assertEquals(120_800L, bufferingMidSong.positionMs)
        assertTrue(bufferingMidSong.holdPreviousPosition)
    }
}
