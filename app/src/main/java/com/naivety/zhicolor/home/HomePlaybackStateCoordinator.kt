package com.naivety.zhicolor.home

/**
 * Pure state-machine coordinator for Home play/pause state synchronization across asynchronous
 * user transport commands, Lyricon active-player callbacks, multi-player SystemUI sessions, and
 * buffering/preparing transitions.
 */
internal class HomePlaybackStateCoordinator {
    data class LyricStateDecision(
        val shouldUpdatePlayback: Boolean,
        val playing: Boolean,
        val shouldRequestSnapshot: Boolean,
    )

    data class SnapshotPositionDecision(
        val positionMs: Long,
        val positionUpdatedAtMs: Long,
        val playbackSpeed: Float,
        val holdPreviousPosition: Boolean,
    )

    companion object {
        const val STATE_NONE = 0
        const val STATE_STOPPED = 1
        const val STATE_PAUSED = 2
        const val STATE_PLAYING = 3
        const val STATE_FAST_FORWARDING = 4
        const val STATE_REWINDING = 5
        const val STATE_BUFFERING = 6
        const val STATE_ERROR = 7
        const val STATE_CONNECTING = 8
        const val STATE_SKIPPING_TO_PREVIOUS = 9
        const val STATE_SKIPPING_TO_NEXT = 10
        const val STATE_SKIPPING_TO_QUEUE_ITEM = 11

        const val PENDING_USER_TOGGLE_HOLD_MS = 1_650L
        const val LYRIC_TRANSITION_GRACE_MS = 950L
        const val LYRIC_PLAY_SIGNAL_FRESH_MS = 2_200L
        const val LYRIC_POS_ADVANCE_FRESH_MS = 1_400L
        const val PLAY_PAUSE_JITTER_SMOOTH_MS = 650L
        const val RESUME_SMALL_FORWARD_SNAP_MS = 180L

        private const val SNAPSHOT_POS_ADVANCE_MIN_DT_MS = 120L
        private const val SNAPSHOT_POS_ADVANCE_MAX_DT_MS = 3_000L
        private const val SNAPSHOT_POS_ADVANCE_MIN_DELTA_MS = 180L
        private const val SNAPSHOT_POS_FREEZE_DT_MS = 500L

        fun isMotionState(playbackStateCode: Int): Boolean =
            playbackStateCode == STATE_PLAYING ||
                playbackStateCode == STATE_FAST_FORWARDING ||
                playbackStateCode == STATE_REWINDING

        fun isTransientLoadingState(playbackStateCode: Int): Boolean =
            playbackStateCode == STATE_BUFFERING ||
                playbackStateCode == STATE_CONNECTING ||
                playbackStateCode == STATE_SKIPPING_TO_PREVIOUS ||
                playbackStateCode == STATE_SKIPPING_TO_NEXT ||
                playbackStateCode == STATE_SKIPPING_TO_QUEUE_ITEM
    }

    private var lyricProviderPkg: String? = null
    private var lyricProviderPlaying: Boolean? = null
    private var lyricStateChangedAtMs: Long = 0L
    private var lyricTransitionTarget: Boolean? = null
    private var lyricTransitionAtMs: Long = 0L
    private var lastLyricPosMs: Long = -1L
    private var lastLyricPosAdvanceAtMs: Long = 0L

    private var pendingUserTargetPlaying: Boolean? = null
    private var pendingUserTargetPkg: String? = null
    private var pendingUserSinceMs: Long = 0L
    private var clockFrozenPendingResume: Boolean = false
    private var clockFrozenSinceMs: Long = 0L

    private var lastSnapshotPkg: String? = null
    private var lastSnapshotTitle: String? = null
    private var lastSnapshotRawPosMs: Long = -1L
    private var lastSnapshotAtMs: Long = 0L
    private var lastSnapshotPosAdvancing: Boolean = false

    @Synchronized
    fun reset() {
        clearLyricProviderStateLocked()
        clearPendingUserToggleLocked()
        clockFrozenPendingResume = false
        clockFrozenSinceMs = 0L
        lastSnapshotPkg = null
        lastSnapshotTitle = null
        lastSnapshotRawPosMs = -1L
        lastSnapshotAtMs = 0L
        lastSnapshotPosAdvancing = false
    }

    @Synchronized
    fun onActiveProviderChanged(pkg: String?) {
        if (pkg != lyricProviderPkg) {
            clearLyricProviderStateLocked()
            lyricProviderPkg = pkg
        }
    }

    @Synchronized
    fun onLyricDisconnected() {
        clearLyricProviderStateLocked()
    }

    @Synchronized
    fun onLyricPositionChanged(positionMs: Long, nowElapsedMs: Long) {
        val pos = positionMs.coerceAtLeast(0L)
        if (lastLyricPosMs >= 0L && pos > lastLyricPosMs) {
            lastLyricPosAdvanceAtMs = nowElapsedMs
            clockFrozenPendingResume = false
            clockFrozenSinceMs = 0L
        }
        lastLyricPosMs = pos
    }

    @Synchronized
    fun onLyricTrackChanged() {
        lastLyricPosMs = -1L
        lastLyricPosAdvanceAtMs = 0L
        clockFrozenPendingResume = false
        clockFrozenSinceMs = 0L
    }

    @Synchronized
    fun clearPendingUserToggle() {
        clearPendingUserToggleLocked()
        clockFrozenPendingResume = false
        clockFrozenSinceMs = 0L
    }

    @Synchronized
    fun clearClockFrozenPendingResume() {
        clockFrozenPendingResume = false
        clockFrozenSinceMs = 0L
    }

    @Synchronized
    fun isClockFrozenPendingResume(nowElapsedMs: Long): Boolean {
        expirePendingUserToggleIfNeededLocked(nowElapsedMs)
        expireLyricTransitionIfNeededLocked(nowElapsedMs)
        if (clockFrozenPendingResume &&
            (nowElapsedMs < clockFrozenSinceMs ||
                nowElapsedMs - clockFrozenSinceMs >= PENDING_USER_TOGGLE_HOLD_MS)
        ) {
            clockFrozenPendingResume = false
            clockFrozenSinceMs = 0L
        }
        return clockFrozenPendingResume
    }

    @Synchronized
    fun onUserPlayPause(
        currentPlaying: Boolean,
        currentPlayerPkg: String?,
        nowElapsedMs: Long,
    ): Boolean {
        val target = !currentPlaying
        pendingUserTargetPlaying = target
        pendingUserTargetPkg = currentPlayerPkg?.takeIf(String::isNotBlank) ?: lyricProviderPkg
        pendingUserSinceMs = nowElapsedMs
        lyricTransitionTarget = null
        lyricTransitionAtMs = 0L
        if (target) {
            clockFrozenPendingResume = true
            clockFrozenSinceMs = nowElapsedMs
        } else {
            clockFrozenPendingResume = false
            clockFrozenSinceMs = 0L
        }
        return target
    }

    @Synchronized
    fun preferredPackageForRequest(nowElapsedMs: Long = -1L): String? {
        if (nowElapsedMs >= 0L) {
            expirePendingUserToggleIfNeededLocked(nowElapsedMs)
        }
        if (pendingUserTargetPlaying != null) {
            return pendingUserTargetPkg?.takeIf(String::isNotBlank)
                ?: lyricProviderPkg?.takeIf { lyricProviderPlaying == true }
        }
        return if (lyricProviderPlaying == true) lyricProviderPkg else null
    }

    @Synchronized
    fun preferredPackageForControl(currentPlayerPkg: String?): String? =
        currentPlayerPkg?.takeIf(String::isNotBlank) ?: lyricProviderPkg

    @Synchronized
    fun isLyricProviderAuthoritativeFor(currentPlayback: HomePlayback): Boolean {
        val currentPkg = currentPlayback.playerPackage
        val lyricPkg = lyricProviderPkg
        return currentPkg.isNullOrBlank() ||
            lyricPkg.isNullOrBlank() ||
            currentPkg == lyricPkg ||
            !currentPlayback.playing
    }

    @Synchronized
    fun onLyricPlaybackStateChanged(
        isPlaying: Boolean,
        currentPlayback: HomePlayback,
        seekOrCommitActive: Boolean,
        nowElapsedMs: Long,
    ): LyricStateDecision {
        expirePendingUserToggleIfNeededLocked(nowElapsedMs)
        lyricProviderPlaying = isPlaying
        lyricStateChangedAtMs = nowElapsedMs

        val currentPkg = currentPlayback.playerPackage
        val lyricPkg = lyricProviderPkg
        val mismatchWithActiveSession = !currentPkg.isNullOrBlank() &&
            !lyricPkg.isNullOrBlank() &&
            currentPkg != lyricPkg

        if (mismatchWithActiveSession) {
            if (!isPlaying) {
                return LyricStateDecision(
                    shouldUpdatePlayback = false,
                    playing = currentPlayback.playing,
                    shouldRequestSnapshot = false,
                )
            }
            return LyricStateDecision(
                shouldUpdatePlayback = !currentPlayback.mediaAvailable,
                playing = true,
                shouldRequestSnapshot = true,
            )
        }

        val pending = pendingUserTargetPlaying
        if (pending != null) {
            return LyricStateDecision(
                shouldUpdatePlayback = currentPlayback.playing != pending,
                playing = pending,
                shouldRequestSnapshot = false,
            )
        }

        if (seekOrCommitActive && !isPlaying && currentPlayback.playing) {
            return LyricStateDecision(
                shouldUpdatePlayback = false,
                playing = true,
                shouldRequestSnapshot = false,
            )
        }

        lyricTransitionTarget = isPlaying
        lyricTransitionAtMs = nowElapsedMs
        val willUpdate = currentPlayback.playing != isPlaying
        if (willUpdate && isPlaying) {
            clockFrozenPendingResume = true
            clockFrozenSinceMs = nowElapsedMs
        } else if (!isPlaying) {
            clockFrozenPendingResume = false
            clockFrozenSinceMs = 0L
        }
        return LyricStateDecision(
            shouldUpdatePlayback = willUpdate,
            playing = isPlaying,
            shouldRequestSnapshot = true,
        )
    }

    @Synchronized
    fun resolveSnapshotPosition(
        rawPlaying: Boolean,
        playbackStateCode: Int,
        rawPosMs: Long,
        rawPosUpdatedAtMs: Long,
        rawSpeed: Float,
        effectivePlaying: Boolean,
        durationMs: Long,
        previousPlayback: HomePlayback,
        isSameTrack: Boolean,
        isFirstSnapshotAfterResume: Boolean,
        seekOrCommitActive: Boolean,
        nowElapsedMs: Long,
    ): SnapshotPositionDecision {
        val clampedRaw = clampToDuration(rawPosMs.coerceAtLeast(0L), durationMs)
        val safeSpeed = rawSpeed.takeIf { it > 0f && it.isFinite() } ?: 1f
        if (seekOrCommitActive) {
            clockFrozenPendingResume = false
            clockFrozenSinceMs = 0L
            return SnapshotPositionDecision(
                positionMs = clampedRaw,
                positionUpdatedAtMs = rawPosUpdatedAtMs,
                playbackSpeed = rawSpeed,
                holdPreviousPosition = false,
            )
        }

        val rawInMotion = rawPlaying || isMotionState(playbackStateCode)
        val transientLoading = isTransientLoadingState(playbackStateCode)
        val wasFrozenPendingResume = isClockFrozenPendingResume(nowElapsedMs)
        val canAnchorPrevious = isSameTrack && previousPlayback.mediaAvailable && !isFirstSnapshotAfterResume
        val prevHeldPos = if (canAnchorPrevious) {
            val base = if (wasFrozenPendingResume || !previousPlayback.playing) {
                previousPlayback.positionMs.coerceAtLeast(0L)
            } else {
                previousPlayback.currentPositionMs(nowElapsedMs)
            }
            clampToDuration(base, durationMs)
        } else {
            -1L
        }

        // 1. Unconfirmed play/pause transition or transient buffering on the same track:
        //    never adopt a stale pre-toggle position or extrapolate a stale PAUSED timestamp.
        if (canAnchorPrevious) {
            if (!effectivePlaying && (rawInMotion || transientLoading)) {
                clockFrozenPendingResume = false
                clockFrozenSinceMs = 0L
                return SnapshotPositionDecision(
                    positionMs = prevHeldPos,
                    positionUpdatedAtMs = nowElapsedMs,
                    playbackSpeed = 0f,
                    holdPreviousPosition = true,
                )
            }
            if (effectivePlaying && !rawInMotion) {
                if (!wasFrozenPendingResume) {
                    clockFrozenPendingResume = true
                    clockFrozenSinceMs = nowElapsedMs
                }
                return SnapshotPositionDecision(
                    positionMs = prevHeldPos,
                    positionUpdatedAtMs = nowElapsedMs,
                    playbackSpeed = 0f,
                    holdPreviousPosition = true,
                )
            }
        }

        if (rawInMotion || !effectivePlaying || !isSameTrack || isFirstSnapshotAfterResume) {
            clockFrozenPendingResume = false
            clockFrozenSinceMs = 0L
        }

        // 2. Non-motion snapshot with effectivePlaying == true (e.g. cold start / track switch
        //    under lyric play override): never extrapolate from a stale PAUSED update timestamp.
        if (effectivePlaying && !rawInMotion) {
            return SnapshotPositionDecision(
                positionMs = clampedRaw,
                positionUpdatedAtMs = nowElapsedMs,
                playbackSpeed = safeSpeed,
                holdPreviousPosition = false,
            )
        }

        // 3. Confirmed Pause: smooth out small AudioTrack buffer latency dips so pausing never
        //    visibly snaps the active lyric or progress bar backward.
        if (!effectivePlaying) {
            if (canAnchorPrevious && kotlin.math.abs(clampedRaw - prevHeldPos) <= PLAY_PAUSE_JITTER_SMOOTH_MS) {
                return SnapshotPositionDecision(
                    positionMs = prevHeldPos,
                    positionUpdatedAtMs = nowElapsedMs,
                    playbackSpeed = 0f,
                    holdPreviousPosition = true,
                )
            }
            return SnapshotPositionDecision(
                positionMs = clampedRaw,
                positionUpdatedAtMs = nowElapsedMs,
                playbackSpeed = 0f,
                holdPreviousPosition = false,
            )
        }

        // 4. Confirmed Playing: extrapolate cleanly from rawPosUpdatedAtMs and absorb small
        //    quantization / AudioTrack priming jitter without jumping backward or twitching.
        val incomingCurrentPos = if (rawPosUpdatedAtMs > 0L) {
            clampToDuration(
                clampedRaw + ((nowElapsedMs - rawPosUpdatedAtMs).coerceAtLeast(0L) * safeSpeed).toLong(),
                durationMs,
            )
        } else {
            clampedRaw
        }
        if (canAnchorPrevious) {
            val delta = incomingCurrentPos - prevHeldPos
            if (kotlin.math.abs(delta) <= PLAY_PAUSE_JITTER_SMOOTH_MS) {
                val shouldHoldTrajectory = when {
                    wasFrozenPendingResume -> delta <= RESUME_SMALL_FORWARD_SNAP_MS
                    previousPlayback.playing -> true
                    else -> delta < 0L
                }
                if (shouldHoldTrajectory) {
                    return SnapshotPositionDecision(
                        positionMs = prevHeldPos,
                        positionUpdatedAtMs = nowElapsedMs,
                        playbackSpeed = safeSpeed,
                        holdPreviousPosition = true,
                    )
                }
            }
        }
        return SnapshotPositionDecision(
            positionMs = incomingCurrentPos,
            positionUpdatedAtMs = nowElapsedMs,
            playbackSpeed = safeSpeed,
            holdPreviousPosition = false,
        )
    }

    private fun clampToDuration(posMs: Long, durationMs: Long): Long =
        if (durationMs > 0L) posMs.coerceIn(0L, durationMs) else posMs.coerceAtLeast(0L)

    @Synchronized
    fun resolveSnapshotPlaying(
        pkg: String?,
        title: String?,
        rawPlaying: Boolean,
        playbackStateCode: Int,
        rawPosMs: Long,
        audioSessionId: Int,
        previousPlayback: HomePlayback,
        seekOrCommitActive: Boolean,
        nowElapsedMs: Long,
    ): Boolean {
        expirePendingUserToggleIfNeededLocked(nowElapsedMs)
        expireLyricTransitionIfNeededLocked(nowElapsedMs)
        updateSnapshotPositionAdvancingLocked(pkg, title, rawPosMs, nowElapsedMs)

        val motionState = isMotionState(playbackStateCode)
        val transientLoadingState = isTransientLoadingState(playbackStateCode)
        val sameAsLyricPkg = !pkg.isNullOrBlank() && pkg == lyricProviderPkg
        val lyricPlayFresh = lyricStateChangedAtMs > 0L &&
            nowElapsedMs >= lyricStateChangedAtMs &&
            nowElapsedMs - lyricStateChangedAtMs <= LYRIC_PLAY_SIGNAL_FRESH_MS
        val lyricPosFresh = lastLyricPosAdvanceAtMs > 0L &&
            nowElapsedMs >= lastLyricPosAdvanceAtMs &&
            nowElapsedMs - lastLyricPosAdvanceAtMs <= LYRIC_POS_ADVANCE_FRESH_MS
        val lyricActivelyPlaying = sameAsLyricPkg &&
            lyricProviderPlaying == true &&
            (audioSessionId > 0 || lyricPlayFresh || lyricPosFresh)

        val underlyingPlaying = when {
            rawPlaying || motionState -> true
            transientLoadingState ->
                (previousPlayback.mediaAvailable &&
                    previousPlayback.playerPackage == pkg &&
                    previousPlayback.playing) ||
                    (sameAsLyricPkg && lyricProviderPlaying == true) ||
                    audioSessionId > 0
            seekOrCommitActive && playbackStateCode < 0 ->
                previousPlayback.playing || lyricActivelyPlaying
            lyricActivelyPlaying -> true
            audioSessionId > 0 && lastSnapshotPosAdvancing -> true
            else -> false
        }

        val pending = pendingUserTargetPlaying
        if (pending != null) {
            val appliesToSnapshot = pendingUserTargetPkg.isNullOrBlank() ||
                pkg.isNullOrBlank() ||
                pkg == pendingUserTargetPkg
            if (appliesToSnapshot) {
                if (pending) {
                    if (rawPlaying || motionState) {
                        clearPendingUserToggleLocked()
                        return true
                    }
                    return true
                } else {
                    if (!rawPlaying && !motionState && !transientLoadingState && audioSessionId == 0) {
                        clearPendingUserToggleLocked()
                        return false
                    }
                    return false
                }
            } else if (rawPlaying || motionState) {
                clearPendingUserToggleLocked()
            }
        }

        val lyricTarget = lyricTransitionTarget
        if (lyricTarget != null && sameAsLyricPkg) {
            if (lyricTarget) {
                if (rawPlaying || motionState) {
                    lyricTransitionTarget = null
                    lyricTransitionAtMs = 0L
                }
                return true
            } else {
                if (!rawPlaying && !motionState && !transientLoadingState) {
                    lyricTransitionTarget = null
                    lyricTransitionAtMs = 0L
                }
                return false
            }
        }

        return underlyingPlaying
    }

    private fun clearLyricProviderStateLocked() {
        lyricProviderPkg = null
        lyricProviderPlaying = null
        lyricStateChangedAtMs = 0L
        lyricTransitionTarget = null
        lyricTransitionAtMs = 0L
        lastLyricPosMs = -1L
        lastLyricPosAdvanceAtMs = 0L
    }

    private fun clearPendingUserToggleLocked() {
        pendingUserTargetPlaying = null
        pendingUserTargetPkg = null
        pendingUserSinceMs = 0L
    }

    private fun expirePendingUserToggleIfNeededLocked(nowElapsedMs: Long) {
        if (pendingUserTargetPlaying != null &&
            (nowElapsedMs < pendingUserSinceMs ||
                nowElapsedMs - pendingUserSinceMs >= PENDING_USER_TOGGLE_HOLD_MS)
        ) {
            clearPendingUserToggleLocked()
        }
    }

    private fun expireLyricTransitionIfNeededLocked(nowElapsedMs: Long) {
        if (lyricTransitionTarget != null &&
            (nowElapsedMs < lyricTransitionAtMs ||
                nowElapsedMs - lyricTransitionAtMs >= LYRIC_TRANSITION_GRACE_MS)
        ) {
            lyricTransitionTarget = null
            lyricTransitionAtMs = 0L
        }
    }

    private fun updateSnapshotPositionAdvancingLocked(
        pkg: String?,
        title: String?,
        rawPosMs: Long,
        nowElapsedMs: Long,
    ) {
        val clamped = rawPosMs.coerceAtLeast(0L)
        val hasIdentity = !pkg.isNullOrBlank() || !title.isNullOrBlank()
        val sameTrack = hasIdentity && pkg == lastSnapshotPkg && title == lastSnapshotTitle
        if (!sameTrack) {
            lastSnapshotPkg = pkg
            lastSnapshotTitle = title
            lastSnapshotRawPosMs = clamped
            lastSnapshotAtMs = nowElapsedMs
            lastSnapshotPosAdvancing = false
            return
        }
        val dt = nowElapsedMs - lastSnapshotAtMs
        if (dt in SNAPSHOT_POS_ADVANCE_MIN_DT_MS..SNAPSHOT_POS_ADVANCE_MAX_DT_MS) {
            when {
                clamped >= lastSnapshotRawPosMs + SNAPSHOT_POS_ADVANCE_MIN_DELTA_MS -> {
                    lastSnapshotPosAdvancing = true
                    lastSnapshotRawPosMs = clamped
                    lastSnapshotAtMs = nowElapsedMs
                }
                clamped < lastSnapshotRawPosMs -> {
                    lastSnapshotPosAdvancing = false
                    lastSnapshotRawPosMs = clamped
                    lastSnapshotAtMs = nowElapsedMs
                }
                dt >= SNAPSHOT_POS_FREEZE_DT_MS && clamped == lastSnapshotRawPosMs -> {
                    lastSnapshotPosAdvancing = false
                    lastSnapshotAtMs = nowElapsedMs
                }
            }
        } else if (dt > SNAPSHOT_POS_ADVANCE_MAX_DT_MS || dt < 0L) {
            lastSnapshotRawPosMs = clamped
            lastSnapshotAtMs = nowElapsedMs
            lastSnapshotPosAdvancing = false
        }
    }
}
