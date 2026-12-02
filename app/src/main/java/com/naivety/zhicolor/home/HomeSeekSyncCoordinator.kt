package com.naivety.zhicolor.home

import com.naivety.zhicolor.bridge.LyricScrubSyncPolicy
import kotlin.math.abs

/**
 * Coordinates Home progress-bar scrubbing with the lockscreen [LyricScrubSyncPolicy]
 * state machine so post-seek lyrics and seekbar indicators hold steady at the committed target
 * instead of snapping backward while the player is still seeking or buffering.
 */
internal class HomeSeekSyncCoordinator {
    data class SnapshotArbitration(
        val positionMs: Long,
        val positionUpdatedAtMs: Long,
        val playing: Boolean,
        val wasSeekArbitrated: Boolean = false,
    )

    private val policy = LyricScrubSyncPolicy()

    @Synchronized
    fun beginScrub(
        initialTargetMs: Long,
        preSeekPlayerPosMs: Long,
        playing: Boolean,
        playbackSpeed: Float,
        nowElapsedMs: Long,
    ) {
        policy.beginScrub(
            initialTargetMs.coerceAtLeast(0L),
            preSeekPlayerPosMs.coerceAtLeast(0L),
            playing,
            playbackSpeed,
            nowElapsedMs,
        )
    }

    @Synchronized
    fun updateScrub(targetMs: Long, nowElapsedMs: Long) {
        policy.updateScrub(targetMs.coerceAtLeast(0L), nowElapsedMs)
    }

    @Synchronized
    fun commitSeek(
        targetMs: Long,
        preSeekPlayerPosMs: Long,
        playing: Boolean,
        playbackSpeed: Float,
        nowElapsedMs: Long,
    ): Long {
        val clamped = targetMs.coerceAtLeast(0L)
        if (!policy.isScrubbing(nowElapsedMs)) {
            policy.beginScrub(
                clamped,
                preSeekPlayerPosMs.coerceAtLeast(0L),
                playing,
                playbackSpeed,
                nowElapsedMs,
            )
        }
        return policy.commitScrub(clamped, playing, nowElapsedMs)
    }

    @Synchronized
    fun cancel() {
        policy.cancelScrub()
    }

    @Synchronized
    fun updateOrBeginScrub(
        targetMs: Long,
        preSeekPlayerPosMs: Long,
        playing: Boolean,
        playbackSpeed: Float,
        nowElapsedMs: Long,
    ) {
        if (!policy.isScrubbing(nowElapsedMs)) {
            beginScrub(
                initialTargetMs = targetMs,
                preSeekPlayerPosMs = preSeekPlayerPosMs,
                playing = playing,
                playbackSpeed = playbackSpeed,
                nowElapsedMs = nowElapsedMs,
            )
        } else {
            updateScrub(targetMs, nowElapsedMs)
        }
    }

    @Synchronized
    fun isScrubOrCommitActive(nowElapsedMs: Long): Boolean =
        policy.isScrubOrCommitActive(nowElapsedMs)

    @Synchronized
    fun isPostSeekGuardActive(nowElapsedMs: Long): Boolean =
        policy.isPostSeekGuardActive(nowElapsedMs)

    @Synchronized
    fun shouldSuppressTrackRestart(nowElapsedMs: Long): Boolean =
        policy.shouldSuppressTrackRestart(nowElapsedMs)

    @Synchronized
    fun shouldAcceptLyriconPosition(positionMs: Long, nowElapsedMs: Long): Boolean {
        if (policy.isScrubOrCommitActive(nowElapsedMs)) {
            return false
        }
        if (policy.isPostSeekGuardActive(nowElapsedMs)) {
            val held = policy.resolveEffectivePositionMillis(positionMs.coerceAtLeast(0L), true, 1f, nowElapsedMs)
            return abs(positionMs - held) <= LyricScrubSyncPolicy.COMMIT_CONVERGENCE_TOLERANCE_MS
        }
        return true
    }

    @Synchronized
    fun arbitrateExternalSeekTo(positionMs: Long, playing: Boolean, nowElapsedMs: Long): Boolean {
        val clamped = positionMs.coerceAtLeast(0L)
        // Never allow an early Lyricon onSeekTo echo to prematurely exit Phase.COMMITTING before
        // SystemUIMediaBridge / MediaSession confirms the seeked PlaybackState; otherwise the very
        // next in-flight MediaSession snapshot still carrying the pre-seek position would snap the
        // Home seekbar backward toward the original position.
        if (policy.isScrubOrCommitActive(nowElapsedMs)) {
            return false
        }
        if (!policy.isPostSeekGuardActive(nowElapsedMs)) {
            return true
        }
        val stateCode = if (playing) LyricScrubSyncPolicy.STATE_PLAYING else LyricScrubSyncPolicy.STATE_PAUSED
        return policy.observePlaybackState(
            stateCode,
            clamped,
            0L,
            playing,
            1f,
            nowElapsedMs,
        ) != LyricScrubSyncPolicy.PlaybackArbitration.IGNORE_STALE_POSITION
    }

    @Synchronized
    fun arbitrateSnapshot(
        playbackStateCode: Int,
        rawPosMs: Long,
        rawPosUpdatedAtMs: Long,
        playing: Boolean,
        playbackSpeed: Float,
        durationMs: Long,
        previousPlayback: HomePlayback,
        nowElapsedMs: Long,
    ): SnapshotArbitration {
        val effectiveStateCode = if (playbackStateCode > 0) {
            playbackStateCode
        } else if (playing) {
            LyricScrubSyncPolicy.STATE_PLAYING
        } else {
            LyricScrubSyncPolicy.STATE_PAUSED
        }
        val stateAllowsExtrapolation = playing && (
            playbackStateCode < 0 ||
                playbackStateCode == LyricScrubSyncPolicy.STATE_PLAYING ||
                playbackStateCode == LyricScrubSyncPolicy.STATE_FAST_FORWARDING ||
                playbackStateCode == LyricScrubSyncPolicy.STATE_REWINDING
            )
        val incomingCurrentPosMs = extrapolatePosition(
            basePosMs = rawPosMs,
            updatedAtMs = rawPosUpdatedAtMs,
            playing = stateAllowsExtrapolation,
            speed = playbackSpeed,
            durationMs = durationMs,
            nowElapsedMs = nowElapsedMs,
        )

        val arbitration = policy.observePlaybackState(
            effectiveStateCode,
            incomingCurrentPosMs,
            rawPosUpdatedAtMs,
            playing,
            playbackSpeed,
            nowElapsedMs,
        )
        return when (arbitration) {
            LyricScrubSyncPolicy.PlaybackArbitration.IGNORE_STALE_POSITION -> {
                val applyFlags = policy.shouldApplyPlaybackFlagsWhenIgnored(
                    playbackStateCode,
                    rawPosUpdatedAtMs,
                    nowElapsedMs,
                )
                val resolvedPlaying = if (applyFlags) playing else previousPlayback.playing
                val held = policy.resolveEffectivePositionMillis(
                    previousPlayback.currentPositionMs(nowElapsedMs),
                    resolvedPlaying,
                    playbackSpeed,
                    nowElapsedMs,
                ).coerceAtLeast(0L)
                val clampedHeld = if (durationMs > 0L) held.coerceAtMost(durationMs) else held
                SnapshotArbitration(
                    positionMs = clampedHeld,
                    positionUpdatedAtMs = nowElapsedMs,
                    playing = resolvedPlaying,
                    wasSeekArbitrated = true,
                )
            }
            LyricScrubSyncPolicy.PlaybackArbitration.ACCEPT_COMMITTED_SEEK -> SnapshotArbitration(
                positionMs = rawPosMs.coerceAtLeast(0L),
                positionUpdatedAtMs = if (rawPosUpdatedAtMs > 0L) rawPosUpdatedAtMs else nowElapsedMs,
                playing = playing,
                wasSeekArbitrated = true,
            )
            LyricScrubSyncPolicy.PlaybackArbitration.PASS_THROUGH -> SnapshotArbitration(
                positionMs = rawPosMs.coerceAtLeast(0L),
                positionUpdatedAtMs = rawPosUpdatedAtMs,
                playing = playing,
                wasSeekArbitrated = false,
            )
        }
    }

    @Synchronized
    fun resolveEffectivePositionMs(
        rawCurrentPosMs: Long,
        playing: Boolean,
        playbackSpeed: Float,
        durationMs: Long,
        nowElapsedMs: Long,
    ): Long {
        val resolved = policy.resolveEffectivePositionMillis(
            rawCurrentPosMs.coerceAtLeast(0L),
            playing,
            playbackSpeed,
            nowElapsedMs,
        ).coerceAtLeast(0L)
        return if (durationMs > 0L) resolved.coerceAtMost(durationMs) else resolved
    }

    private fun extrapolatePosition(
        basePosMs: Long,
        updatedAtMs: Long,
        playing: Boolean,
        speed: Float,
        durationMs: Long,
        nowElapsedMs: Long,
    ): Long {
        val extrapolated = if (playing && updatedAtMs > 0L) {
            val safeSpeed = speed.takeIf { it > 0f && it.isFinite() } ?: 1f
            basePosMs.coerceAtLeast(0L) +
                ((nowElapsedMs - updatedAtMs).coerceAtLeast(0L) * safeSpeed).toLong()
        } else {
            basePosMs.coerceAtLeast(0L)
        }
        return if (durationMs > 0L) extrapolated.coerceIn(0L, durationMs) else extrapolated.coerceAtLeast(0L)
    }
}
