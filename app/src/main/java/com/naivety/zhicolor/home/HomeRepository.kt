package com.naivety.zhicolor.home

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import io.github.proify.lyricon.lyric.model.RichLyricLine
import io.github.proify.lyricon.lyric.model.Song
import io.github.proify.lyricon.subscriber.ActivePlayerListener
import io.github.proify.lyricon.subscriber.ConnectionListener
import io.github.proify.lyricon.subscriber.LyriconFactory
import io.github.proify.lyricon.subscriber.LyriconSubscriber
import io.github.proify.lyricon.subscriber.ProviderInfo
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.ArrayDeque
import java.util.UUID

internal data class HomePlayback(
    val title: String? = null,
    val artist: String? = null,
    val playerPackage: String? = null,
    val playing: Boolean = false,
    val mediaAvailable: Boolean = false,
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val positionUpdatedAtMs: Long = 0L,
    val playbackSpeed: Float = 0f,
    val cover: ByteArray? = null,
    val audioSessionId: Int = 0,
    val audioRouteKey: String = "",
) {
    fun currentPositionMs(nowElapsedRealtime: Long = SystemClock.elapsedRealtime()): Long {
        if (!mediaAvailable) return 0L
        val extrapolated = if (playing && positionUpdatedAtMs > 0L) {
            val speed = playbackSpeed.takeIf { it > 0f } ?: 1f
            positionMs + ((nowElapsedRealtime - positionUpdatedAtMs).coerceAtLeast(0L) * speed).toLong()
        } else {
            positionMs
        }
        val clamped = extrapolated.coerceAtLeast(0L)
        return if (durationMs > 0L) clamped.coerceAtMost(durationMs) else clamped
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is HomePlayback) return false
        return title == other.title &&
            artist == other.artist &&
            playerPackage == other.playerPackage &&
            playing == other.playing &&
            mediaAvailable == other.mediaAvailable &&
            durationMs == other.durationMs &&
            positionMs == other.positionMs &&
            positionUpdatedAtMs == other.positionUpdatedAtMs &&
            playbackSpeed == other.playbackSpeed &&
            (cover === other.cover || (cover != null && other.cover != null && cover.contentEquals(other.cover))) &&
            audioSessionId == other.audioSessionId &&
            audioRouteKey == other.audioRouteKey
    }

    override fun hashCode(): Int {
        var result = title?.hashCode() ?: 0
        result = 31 * result + (artist?.hashCode() ?: 0)
        result = 31 * result + (playerPackage?.hashCode() ?: 0)
        result = 31 * result + playing.hashCode()
        result = 31 * result + mediaAvailable.hashCode()
        result = 31 * result + durationMs.hashCode()
        result = 31 * result + positionMs.hashCode()
        result = 31 * result + positionUpdatedAtMs.hashCode()
        result = 31 * result + playbackSpeed.hashCode()
        result = 31 * result + (cover?.contentHashCode() ?: 0)
        result = 31 * result + audioSessionId
        result = 31 * result + audioRouteKey.hashCode()
        return result
    }
}

internal object HomeRepository {
    private val playbackState = MutableStateFlow(HomePlayback())
    val playback = playbackState.asStateFlow()
    private val songState = MutableStateFlow<Song?>(null)
    val song = songState.asStateFlow()
    private val plainLyricState = MutableStateFlow<String?>(null)
    val plainLyric = plainLyricState.asStateFlow()
    private val connectedState = MutableStateFlow(false)
    val lyricConnected = connectedState.asStateFlow()
    private val resumeSyncingState = MutableStateFlow(true)
    val resumeSyncing = resumeSyncingState.asStateFlow()
    private val presence = MediaPresencePolicy()
    private var subscriber: LyriconSubscriber? = null
    private var callback: PendingIntent? = null
    private var scope: CoroutineScope? = null
    private val nonceLock = Any()
    private val validNonces = ArrayDeque<String>(6)
    private val seekSync = HomeSeekSyncCoordinator()
    private val playbackCoordinator = HomePlaybackStateCoordinator()
    @Volatile private var generation = 0L
    @Volatile private var lyricSong: Song? = null
    @Volatile private var providerPackage: String? = null
    @Volatile private var knownCoverHash: Long = 0L
    @Volatile private var lyricPositionMs: Long = 0L
    @Volatile private var lyricPositionAtMs: Long = 0L
    @Volatile private var trackChangedAtMs: Long = 0L
    @Volatile private var lastSkipControlAtMs: Long = 0L
    @Volatile private var hasBeenBackgrounded = false
    @Volatile private var awaitingFirstForegroundSnapshot = true
    @Volatile private var resumeMinHoldUntilMs = 0L

    private const val RESUME_DOTS_MIN_SHOW_MS = 220L
    private const val RESUME_SYNC_SAFETY_TIMEOUT_MS = 900L

    @Synchronized fun markForegroundResumePending() {
        val now = SystemClock.elapsedRealtime()
        awaitingFirstForegroundSnapshot = true
        resumeMinHoldUntilMs = if (hasBeenBackgrounded && playbackState.value.mediaAvailable) {
            now + RESUME_DOTS_MIN_SHOW_MS
        } else {
            0L
        }
        resumeSyncingState.value = true
    }

    @Synchronized fun start(context: Context) {
        if (scope != null) return
        knownCoverHash = 0L
        playbackCoordinator.reset()
        val now = SystemClock.elapsedRealtime()
        awaitingFirstForegroundSnapshot = true
        if (hasBeenBackgrounded && playbackState.value.mediaAvailable && resumeMinHoldUntilMs <= now) {
            resumeMinHoldUntilMs = now + RESUME_DOTS_MIN_SHOW_MS
        }
        resumeSyncingState.value = true
        val app = context.applicationContext
        val epoch = ++generation
        val activeScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = activeScope
        activeScope.launch {
            delay(RESUME_SYNC_SAFETY_TIMEOUT_MS)
            if (generation == epoch && scope != null && resumeSyncingState.value) {
                awaitingFirstForegroundSnapshot = false
                resumeMinHoldUntilMs = 0L
                resumeSyncingState.value = false
            }
        }
        callback = PendingIntent.getBroadcast(app, 71,
            Intent(app, MediaSnapshotReceiver::class.java).setAction(MediaContract.RESPONSE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
        fun current() = generation == epoch && scope != null
        val listener = object : ActivePlayerListener {
            override fun onActiveProviderChanged(providerInfo: ProviderInfo?) {
                if (!current()) return
                providerInfo?.let {com.naivety.zhicolor.bridge.BridgeSettings.recordProvider(app,it.playerPackageName,it.providerPackageName)}
                val pkg = providerInfo?.playerPackageName
                if (pkg != providerPackage) {
                    providerPackage = pkg
                    playbackCoordinator.onActiveProviderChanged(pkg)
                    lyricSong = null
                    val old = playbackState.value
                    if (old.playerPackage == null || old.playerPackage == pkg || !old.playing) {
                        songState.value = null
                        plainLyricState.value = null
                        lyricPositionMs = 0L
                        lyricPositionAtMs = 0L
                    }
                    // Provider loss is not media-session removal; the SystemUI snapshot owns presence.
                    if (pkg != null && old.playerPackage != pkg && !old.playing) {
                        playbackState.value = old.copy(playing = false, audioSessionId = 0)
                    }
                }
            }
            override fun onSongChanged(song: Song?) {
                if (!current()) return
                val now = SystemClock.elapsedRealtime()
                val old = playbackState.value
                val previousLyricSong = lyricSong
                lyricSong = song
                if (!playbackCoordinator.isLyricProviderAuthoritativeFor(old)) {
                    if (old.playerPackage == providerPackage) {
                        songState.value = song
                    }
                    return
                }
                val matchesCurrentPlayback = song != null &&
                    old.mediaAvailable &&
                    com.naivety.zhicolor.bridge.HomeCardLyricBridge.doesSongMatchTrack(
                        song.name,
                        song.artist,
                        old.title,
                        old.artist,
                    )
                val songChanged = !awaitingFirstForegroundSnapshot &&
                    !matchesCurrentPlayback &&
                    (song?.id != previousLyricSong?.id || song?.name != old.title || song?.artist != old.artist)
                songState.value = song
                plainLyricState.value = null
                if (songChanged) {
                    playbackCoordinator.onLyricTrackChanged()
                    seekSync.cancel()
                    knownCoverHash = 0L
                    trackChangedAtMs = now
                    lyricPositionMs = 0L
                    lyricPositionAtMs = now
                }
                if (awaitingFirstForegroundSnapshot) {
                    return
                }
                playbackState.value = old.copy(
                    title = song?.name ?: old.title,
                    artist = song?.artist ?: old.artist,
                    durationMs = song?.duration?.takeIf { it > 0L } ?: old.durationMs,
                    positionMs = if (songChanged) 0L else old.positionMs,
                    positionUpdatedAtMs = if (songChanged) now else old.positionUpdatedAtMs,
                    playerPackage = providerPackage ?: old.playerPackage,
                    cover = old.cover,
                )
                if (songChanged) {
                    sendMediaRequest(app, MediaContract.REQUEST)
                    scheduleFollowUpRefreshes(app, 160L, 380L)
                }
            }
            override fun onPlaybackStateChanged(isPlaying: Boolean) {
                if (!current()) return
                val now = SystemClock.elapsedRealtime()
                val old = playbackState.value
                val heldPos = if (old.mediaAvailable) currentEffectivePositionMs(now) else old.positionMs
                val decision = playbackCoordinator.onLyricPlaybackStateChanged(
                    isPlaying = isPlaying,
                    currentPlayback = old,
                    seekOrCommitActive = seekSync.isScrubOrCommitActive(now),
                    nowElapsedMs = now,
                )
                if (decision.shouldUpdatePlayback && !awaitingFirstForegroundSnapshot) {
                    playbackState.value = old.copy(
                        playing = decision.playing,
                        positionMs = heldPos,
                        positionUpdatedAtMs = if (old.mediaAvailable) now else old.positionUpdatedAtMs,
                        playbackSpeed = if (decision.playing) (old.playbackSpeed.takeIf { it > 0f } ?: 1f) else 0f,
                    )
                }
                if (decision.shouldRequestSnapshot && !awaitingFirstForegroundSnapshot) {
                    sendMediaRequest(app, MediaContract.REQUEST)
                    scheduleFollowUpRefreshes(app, 150L, 420L)
                }
            }
            override fun onReceiveText(text: String?) {
                if (!current()) return
                if (!playbackCoordinator.isLyricProviderAuthoritativeFor(playbackState.value)) return
                if (lyricSong?.lyrics.isNullOrEmpty()) {
                    plainLyricState.value = text?.takeIf(String::isNotBlank)
                }
            }
            override fun onPositionChanged(position: Long) {
                if (!current()) return
                val now = SystemClock.elapsedRealtime()
                val clamped = position.coerceAtLeast(0L)
                playbackCoordinator.onLyricPositionChanged(clamped, now)
                if (playbackCoordinator.isLyricProviderAuthoritativeFor(playbackState.value) &&
                    seekSync.shouldAcceptLyriconPosition(clamped, now)
                ) {
                    lyricPositionMs = clamped
                    lyricPositionAtMs = now
                }
            }
            override fun onSeekTo(position: Long) {
                if (!current()) return
                val now = SystemClock.elapsedRealtime()
                val pos = position.coerceAtLeast(0L)
                val old = playbackState.value
                if (!playbackCoordinator.isLyricProviderAuthoritativeFor(old)) return
                if (!seekSync.arbitrateExternalSeekTo(pos, old.playing, now)) return
                lyricPositionMs = pos
                lyricPositionAtMs = now
                playbackState.value = old.copy(
                    positionMs = pos,
                    positionUpdatedAtMs = now,
                )
            }
            override fun onDisplayTranslationChanged(isDisplayTranslation: Boolean) = Unit
            override fun onDisplayRomaChanged(isDisplayRoma: Boolean) = Unit
        }
        runCatching {
            val sub = LyriconFactory.createSubscriber(app)
            sub.addConnectionListener(object : ConnectionListener {
                override fun onConnected(subscriber: LyriconSubscriber) { if (current()) connectedState.value = true }
                override fun onReconnected(subscriber: LyriconSubscriber) { if (current()) connectedState.value = true }
                override fun onDisconnected(subscriber: LyriconSubscriber) {
                    if (current()) {
                        connectedState.value = false
                        playbackCoordinator.onLyricDisconnected()
                    }
                }
                override fun onConnectTimeout(subscriber: LyriconSubscriber) {
                    if (current()) {
                        connectedState.value = false
                        playbackCoordinator.onLyricDisconnected()
                    }
                }
            })
            sub.subscribeActivePlayer(listener)
            subscriber = sub
            sub.register()
        }.onFailure { Log.w("ZHIColorHome", "Lyricon subscribe failed", it); connectedState.value = false }
        activeScope.launch {
            while (isActive) {
                sendMediaRequest(app, MediaContract.REQUEST)
                delay(800)
            }
        }
    }

    @Synchronized fun stop() {
        val now = SystemClock.elapsedRealtime()
        val old = playbackState.value
        if (old.mediaAvailable) {
            val frozenPos = currentEffectivePositionMs(now)
            playbackState.value = old.copy(
                positionMs = frozenPos,
                positionUpdatedAtMs = now,
                audioSessionId = 0,
                audioRouteKey = "",
            )
        }
        generation++
        scope?.cancel(); scope = null
        runCatching { subscriber?.unregister(); subscriber?.destroy() }; subscriber = null
        callback?.cancel(); callback = null
        synchronized(nonceLock) { validNonces.clear() }
        knownCoverHash = 0L; connectedState.value = false
        hasBeenBackgrounded = true
        awaitingFirstForegroundSnapshot = true
        resumeMinHoldUntilMs = 0L
        seekSync.cancel()
        playbackCoordinator.reset()
        lyricSong = null; songState.value = null; plainLyricState.value = null
        lyricPositionMs = 0L; lyricPositionAtMs = 0L
        trackChangedAtMs = 0L; lastSkipControlAtMs = 0L
    }

    fun playPause(context: Context) {
        val app = context.applicationContext
        val now = SystemClock.elapsedRealtime()
        if (!awaitingFirstForegroundSnapshot && resumeSyncingState.value) {
            resumeMinHoldUntilMs = 0L
            resumeSyncingState.value = false
        }
        val old = playbackState.value
        val heldPos = if (old.mediaAvailable) currentEffectivePositionMs(now) else old.positionMs
        val targetPlaying = playbackCoordinator.onUserPlayPause(
            currentPlaying = old.playing,
            currentPlayerPkg = old.playerPackage,
            nowElapsedMs = now,
        )
        if (old.mediaAvailable) {
            playbackState.value = old.copy(
                playing = targetPlaying,
                positionMs = heldPos,
                positionUpdatedAtMs = now,
                playbackSpeed = if (targetPlaying) (old.playbackSpeed.takeIf { it > 0f } ?: 1f) else 0f,
            )
        }
        sendControl(app, MediaContract.CMD_PLAY_PAUSE, targetPlaying = targetPlaying)
        scheduleFollowUpRefreshes(app, 120L, 300L, 600L, 1050L)
    }

    fun skipToPrevious(context: Context) {
        val app = context.applicationContext
        seekSync.cancel()
        playbackCoordinator.clearPendingUserToggle()
        lastSkipControlAtMs = SystemClock.elapsedRealtime()
        sendControl(app, MediaContract.CMD_PREVIOUS)
        scheduleFollowUpRefreshes(app, 140L, 340L)
    }

    fun skipToNext(context: Context) {
        val app = context.applicationContext
        seekSync.cancel()
        playbackCoordinator.clearPendingUserToggle()
        lastSkipControlAtMs = SystemClock.elapsedRealtime()
        sendControl(app, MediaContract.CMD_NEXT)
        scheduleFollowUpRefreshes(app, 140L, 340L)
    }

    private fun scheduleFollowUpRefreshes(app: Context, vararg delaysMs: Long) {
        val activeScope = scope ?: return
        for (waitMs in delaysMs) {
            activeScope.launch {
                delay(waitMs)
                sendMediaRequest(app, MediaContract.REQUEST)
            }
        }
    }

    fun beginSeekScrub(positionMs: Long) {
        val now = SystemClock.elapsedRealtime()
        if (!awaitingFirstForegroundSnapshot && resumeSyncingState.value) {
            resumeMinHoldUntilMs = 0L
            resumeSyncingState.value = false
        }
        val pb = playbackState.value
        seekSync.beginScrub(
            initialTargetMs = positionMs,
            preSeekPlayerPosMs = currentEffectivePositionMs(now),
            playing = pb.playing,
            playbackSpeed = pb.playbackSpeed.takeIf { it > 0f } ?: 1f,
            nowElapsedMs = now,
        )
    }

    fun updateOrBeginSeekScrub(positionMs: Long) {
        val now = SystemClock.elapsedRealtime()
        if (!awaitingFirstForegroundSnapshot && resumeSyncingState.value) {
            resumeMinHoldUntilMs = 0L
            resumeSyncingState.value = false
        }
        val pb = playbackState.value
        seekSync.updateOrBeginScrub(
            targetMs = positionMs,
            preSeekPlayerPosMs = currentEffectivePositionMs(now),
            playing = pb.playing,
            playbackSpeed = pb.playbackSpeed.takeIf { it > 0f } ?: 1f,
            nowElapsedMs = now,
        )
    }

    fun updateSeekScrub(positionMs: Long) {
        seekSync.updateScrub(positionMs, SystemClock.elapsedRealtime())
    }

    fun cancelSeekScrub() {
        seekSync.cancel()
    }

    fun isSeekScrubOrCommitActive(nowElapsedRealtime: Long = SystemClock.elapsedRealtime()): Boolean =
        seekSync.isScrubOrCommitActive(nowElapsedRealtime)

    fun isSeekPostGuardActive(nowElapsedRealtime: Long = SystemClock.elapsedRealtime()): Boolean =
        seekSync.isPostSeekGuardActive(nowElapsedRealtime)

    fun seekTo(context: Context, positionMs: Long) {
        val app = context.applicationContext
        val now = SystemClock.elapsedRealtime()
        if (!awaitingFirstForegroundSnapshot && resumeSyncingState.value) {
            resumeMinHoldUntilMs = 0L
            resumeSyncingState.value = false
        }
        playbackCoordinator.clearClockFrozenPendingResume()
        val old = playbackState.value
        val clamped = seekSync.commitSeek(
            targetMs = positionMs,
            preSeekPlayerPosMs = currentEffectivePositionMs(now),
            playing = old.playing,
            playbackSpeed = old.playbackSpeed.takeIf { it > 0f } ?: 1f,
            nowElapsedMs = now,
        )
        lyricPositionMs = clamped
        lyricPositionAtMs = now
        playbackState.value = old.copy(positionMs = clamped, positionUpdatedAtMs = now)
        sendControl(app, MediaContract.CMD_SEEK_TO, clamped)
        scheduleFollowUpRefreshes(app, 220L, 550L, 1100L, 1800L)
    }

    fun currentEffectivePositionMs(nowElapsedRealtime: Long = SystemClock.elapsedRealtime()): Long {
        val pb = playbackState.value
        val clockFrozen = awaitingFirstForegroundSnapshot ||
            playbackCoordinator.isClockFrozenPendingResume(nowElapsedRealtime)
        val baseRawPos = if (clockFrozen) {
            val clamped = pb.positionMs.coerceAtLeast(0L)
            if (pb.durationMs > 0L) clamped.coerceAtMost(pb.durationMs) else clamped
        } else if (pb.positionUpdatedAtMs > 0L || lyricPositionAtMs <= 0L) {
            pb.currentPositionMs(nowElapsedRealtime)
        } else {
            val fallback = if (pb.playing) {
                lyricPositionMs + (nowElapsedRealtime - lyricPositionAtMs).coerceAtLeast(0L)
            } else {
                lyricPositionMs
            }
            if (pb.durationMs > 0L) fallback.coerceIn(0L, pb.durationMs) else fallback.coerceAtLeast(0L)
        }
        return seekSync.resolveEffectivePositionMs(
            rawCurrentPosMs = baseRawPos,
            playing = pb.playing && !clockFrozen,
            playbackSpeed = pb.playbackSpeed.takeIf { it > 0f } ?: 1f,
            durationMs = pb.durationMs,
            nowElapsedMs = nowElapsedRealtime,
        )
    }

    fun currentLyricPositionMs(nowElapsedRealtime: Long = SystemClock.elapsedRealtime()): Long =
        currentEffectivePositionMs(nowElapsedRealtime)

    fun effectiveSong(): Song? {
        val pb = playbackState.value
        val activeProvider = providerPackage
        val matchesActivePackage = pb.playerPackage == null || activeProvider == null || pb.playerPackage == activeProvider
        val currentSong = if (matchesActivePackage) songState.value else null
        if (currentSong != null && !currentSong.lyrics.isNullOrEmpty()) return currentSong
        val text = if (matchesActivePackage) plainLyricState.value?.takeIf(String::isNotBlank) else null
        if (text == null) return currentSong
        return Song(
            name = pb.title,
            artist = pb.artist,
            duration = pb.durationMs,
            lyrics = listOf(RichLyricLine(begin = 0L, end = Long.MAX_VALUE / 4L, text = text)),
        )
    }

    private fun sendControl(
        context: Context,
        command: String,
        seekPositionMs: Long = 0L,
        targetPlaying: Boolean? = null,
    ) {
        sendMediaRequest(
            app = context.applicationContext,
            action = MediaContract.CONTROL,
            command = command,
            seekPositionMs = seekPositionMs,
            targetPlaying = targetPlaying,
        )
    }

    @Synchronized
    private fun sendMediaRequest(
        app: Context,
        action: String,
        command: String? = null,
        seekPositionMs: Long = 0L,
        targetPlaying: Boolean? = null,
    ) {
        val cb = callback ?: return
        val id = UUID.randomUUID().toString()
        synchronized(nonceLock) {
            // Invalidate pre-command in-flight REQUEST snapshots when sending user CONTROL actions
            // (play/pause/seek/skip) so stale replies from before the action cannot bounce UI state.
            if (action == MediaContract.CONTROL) {
                validNonces.clear()
            } else if (validNonces.size >= 6) {
                validNonces.removeFirst()
            }
            validNonces.addLast(id)
        }
        val now = SystemClock.elapsedRealtime()
        val preferredPkg = if (action == MediaContract.CONTROL) {
            playbackCoordinator.preferredPackageForControl(playbackState.value.playerPackage)
        } else {
            playbackCoordinator.preferredPackageForRequest(now)
        }
        val coverHash = if (!awaitingFirstForegroundSnapshot && playbackState.value.cover != null) knownCoverHash else 0L
        val intent = Intent(action).setPackage(MediaContract.SYSTEM_UI)
            .putExtra(MediaContract.CALLBACK, cb)
            .putExtra(MediaContract.NONCE, id)
            .putExtra(MediaContract.PREFERRED_PACKAGE, preferredPkg)
            .putExtra(MediaContract.KNOWN_COVER_HASH, coverHash)
        if (command != null) {
            intent.putExtra(MediaContract.COMMAND, command)
            intent.putExtra(MediaContract.SEEK_POSITION, seekPositionMs)
            if (targetPlaying != null) {
                intent.putExtra(MediaContract.TARGET_PLAYING, targetPlaying)
            }
        }
        app.sendBroadcast(intent)
    }

    fun acceptSnapshot(intent: Intent) {
        val replyNonce = intent.getStringExtra(MediaContract.NONCE)
        val acceptedNonce = synchronized(nonceLock) { replyNonce != null && validNonces.remove(replyNonce) }
        if (scope == null || !acceptedNonce) return
        val now = SystemClock.elapsedRealtime()
        val wasAwaitingForegroundSync = awaitingFirstForegroundSnapshot
        if (!intent.getBooleanExtra(MediaContract.AVAILABLE, false)) {
            awaitingFirstForegroundSnapshot = false
            resumeMinHoldUntilMs = 0L
            resumeSyncingState.value = false
            val old = playbackState.value
            val retained = presence.retainMissingSession(now, old.mediaAvailable)
            if (!retained) {
                knownCoverHash = 0L
                seekSync.cancel()
                playbackCoordinator.reset()
            }
            playbackState.value = if (retained)
                old.copy(playing = false, audioSessionId = 0, audioRouteKey = "") else HomePlayback()
            return
        }
        presence.sessionAvailable()
        val pkg = intent.getStringExtra(MediaContract.PACKAGE)
        val rawTitle = intent.getStringExtra(MediaContract.TITLE)
        val rawArtist = intent.getStringExtra(MediaContract.ARTIST)
        val bytes = intent.getByteArrayExtra(MediaContract.COVER)?.takeIf { it.size <= MediaContract.MAX_COVER_BYTES }
        val incomingHash = intent.getLongExtra(MediaContract.COVER_HASH, 0L)
        val coverUnchanged = intent.getBooleanExtra(MediaContract.COVER_UNCHANGED, false)
        val sessionDuration = intent.getLongExtra(MediaContract.DURATION, 0L).coerceAtLeast(0L)
        val old = playbackState.value
        val candidateSong = lyricSong.takeIf { providerPackage == pkg }
        val resolvedTrack = HomeTrackMetadataResolver.resolve(
            playerPackage = pkg,
            rawTitle = rawTitle,
            rawArtist = rawArtist,
            sessionDurationMs = sessionDuration,
            coverUnchanged = coverUnchanged,
            candidateSong = candidateSong,
            previousPlayback = old,
        )
        val song = resolvedTrack.matchedSong
        val songMatchesRawSnapshot = song != null
        if (songState.value !== song) {
            songState.value = song
        }
        if ((old.playerPackage != null && old.playerPackage != pkg && pkg != providerPackage) ||
            (!songMatchesRawSnapshot && !resolvedTrack.isLyricTitleMutation && !rawTitle.isNullOrBlank())
        ) {
            plainLyricState.value = null
        }
        val resolvedTitle = resolvedTrack.title
        val resolvedArtist = resolvedTrack.artist
        val samePackageAsOld = old.mediaAvailable && !old.playerPackage.isNullOrBlank() && old.playerPackage == pkg
        val titleChangedInSnapshot = resolvedTitle != old.title || resolvedArtist != old.artist
        val isSameTrack = samePackageAsOld && !titleChangedInSnapshot
        val resolvedCover = MediaCoverCachePolicy.resolveIncomingCover(
            previous = old.cover,
            previousHash = knownCoverHash,
            incomingBytes = bytes,
            incomingHash = incomingHash,
            coverUnchanged = coverUnchanged,
            presence = presence,
            clearStaleOnTrackChange = wasAwaitingForegroundSync && titleChangedInSnapshot,
        )
        knownCoverHash = resolvedCover.coverHash
        val songDuration = song?.duration?.takeIf { it > 0L } ?: 0L
        val rawPos = intent.getLongExtra(MediaContract.POSITION, 0L).coerceAtLeast(0L)
        val rawPosUpdatedAt = intent.getLongExtra(MediaContract.POSITION_UPDATED_AT, 0L)
        if (titleChangedInSnapshot && !wasAwaitingForegroundSync && samePackageAsOld && (now - trackChangedAtMs) > 200L) {
            trackChangedAtMs = now
        }
        if (titleChangedInSnapshot && !seekSync.shouldSuppressTrackRestart(now)) {
            seekSync.cancel()
        }
        val seekActiveNow = seekSync.isScrubOrCommitActive(now)
        val recentlySwitched = !wasAwaitingForegroundSync &&
            !seekActiveNow &&
            !seekSync.isPostSeekGuardActive(now) &&
            samePackageAsOld &&
            ((trackChangedAtMs > 0L && (now - trackChangedAtMs) < 750L) ||
                (lastSkipControlAtMs > 0L && (now - lastSkipControlAtMs) < 600L))
        val snapshotMatchesNewLyricSong = song == null || rawTitle == null || rawTitle == song.name || resolvedTrack.isLyricTitleMutation
        val timestampPredatesSwitch = rawPosUpdatedAt <= 0L ||
            (trackChangedAtMs > 0L && rawPosUpdatedAt < trackChangedAtMs - 100L) ||
            (lastSkipControlAtMs > 0L && rawPosUpdatedAt < lastSkipControlAtMs - 100L)
        val pos = if (recentlySwitched && (!snapshotMatchesNewLyricSong || (rawPos > 5_000L && timestampPredatesSwitch))) 0L else rawPos
        val posUpdatedAt = if (pos == 0L && rawPos > 5_000L && recentlySwitched) now else rawPosUpdatedAt
        val speed = intent.getFloatExtra(MediaContract.PLAYBACK_SPEED, 0f)
        val duration = maxOf(sessionDuration, songDuration)
        val audioSessionId = intent.getIntExtra(MediaContract.AUDIO_SESSION, 0).coerceAtLeast(0)
        val rawPlaying = intent.getBooleanExtra(MediaContract.PLAYING, false)
        val playbackStateCode = intent.getIntExtra(MediaContract.PLAYBACK_STATE, -1)
        val effectivePlaying = playbackCoordinator.resolveSnapshotPlaying(
            pkg = pkg,
            title = resolvedTitle,
            rawPlaying = rawPlaying,
            playbackStateCode = playbackStateCode,
            rawPosMs = pos,
            audioSessionId = audioSessionId,
            previousPlayback = old,
            seekOrCommitActive = seekActiveNow,
            nowElapsedMs = now,
        )
        val arbitrated = seekSync.arbitrateSnapshot(
            playbackStateCode = playbackStateCode,
            rawPosMs = pos,
            rawPosUpdatedAtMs = posUpdatedAt,
            playing = effectivePlaying,
            playbackSpeed = speed,
            durationMs = duration,
            previousPlayback = old,
            nowElapsedMs = now,
        )
        val finalPosMs: Long
        val finalPosUpdatedAtMs: Long
        val finalSpeed: Float
        if (arbitrated.wasSeekArbitrated) {
            finalPosMs = arbitrated.positionMs
            finalPosUpdatedAtMs = arbitrated.positionUpdatedAtMs
            finalSpeed = speed
        } else {
            val stabilized = playbackCoordinator.resolveSnapshotPosition(
                rawPlaying = rawPlaying,
                playbackStateCode = playbackStateCode,
                rawPosMs = arbitrated.positionMs,
                rawPosUpdatedAtMs = arbitrated.positionUpdatedAtMs,
                rawSpeed = speed,
                effectivePlaying = arbitrated.playing,
                durationMs = duration,
                previousPlayback = old,
                isSameTrack = isSameTrack,
                isFirstSnapshotAfterResume = wasAwaitingForegroundSync,
                seekOrCommitActive = false,
                nowElapsedMs = now,
            )
            finalPosMs = stabilized.positionMs
            finalPosUpdatedAtMs = stabilized.positionUpdatedAtMs
            finalSpeed = stabilized.playbackSpeed
        }
        playbackState.value = HomePlayback(
            title = resolvedTitle,
            artist = resolvedArtist,
            playerPackage = pkg,
            playing = arbitrated.playing,
            durationMs = duration,
            positionMs = finalPosMs,
            positionUpdatedAtMs = finalPosUpdatedAtMs,
            playbackSpeed = finalSpeed,
            cover = resolvedCover.cover,
            mediaAvailable = true,
            audioSessionId = audioSessionId,
            audioRouteKey = intent.getStringExtra(MediaContract.AUDIO_ROUTE)?.take(256).orEmpty(),
        )
        if (wasAwaitingForegroundSync) {
            awaitingFirstForegroundSnapshot = false
            val remainingMinHold = resumeMinHoldUntilMs - now
            if (remainingMinHold <= 0L) {
                resumeMinHoldUntilMs = 0L
                resumeSyncingState.value = false
            } else {
                val activeScope = scope
                val epoch = generation
                if (activeScope != null) {
                    activeScope.launch {
                        delay(remainingMinHold)
                        if (generation == epoch && scope != null && !awaitingFirstForegroundSnapshot) {
                            resumeMinHoldUntilMs = 0L
                            resumeSyncingState.value = false
                        }
                    }
                } else {
                    resumeMinHoldUntilMs = 0L
                    resumeSyncingState.value = false
                }
            }
        }
    }
}
