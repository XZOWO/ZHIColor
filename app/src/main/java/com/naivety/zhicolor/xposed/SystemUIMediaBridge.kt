package com.naivety.zhicolor.xposed

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.naivety.zhicolor.advanced.ArtworkPreparationWorker
import com.naivety.zhicolor.advanced.PlaybackCaptureRequest
import com.naivety.zhicolor.bridge.BridgeArtworkSnapshot
import com.naivety.zhicolor.bridge.HomeCardLyricBridge
import com.naivety.zhicolor.home.MediaCoverCachePolicy
import com.naivety.zhicolor.home.PlaybackSessionPolicy
import com.naivety.zhicolor.home.MediaContract as C
import java.io.ByteArrayOutputStream
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

internal object SystemUIMediaBridge {
    private const val IDLE_UNREGISTER_MS = 10_000L
    private const val MISSING_METADATA_REFRESH_MS = 2_000L

    private val initialized = AtomicBoolean(false)
    @Volatile
    private var appContext: Context? = null
    private val workerThread = HandlerThread("ZHIColor-media-read").apply {
        isDaemon = true
        start()
    }
    private val mediaHandler = Handler(workerThread.looper)
    private val trackedSessions = LinkedHashMap<MediaSession.Token, TrackedSession>()
    private val uidCache = HashMap<String, Int>()
    private val idleCleanup = Runnable {
        trackedSessions.values.forEach(::unregisterSession)
        trackedSessions.clear()
        uidCache.clear()
    }

    private class TrackedSession(val controller: MediaController) {
        var callbackRegistered = false
        var destroyed = false
        var hasMetadata = false
        var mediaId: String = ""
        var album: String = ""
        var stableTitle: String? = null
        var stableArtist: String? = null
        var title: String? = null
        var artist: String? = null
        var durationMs: Long = 0L
        var coverBytes: ByteArray? = null
        var coverHash: Long = 0L
        var coverThumb: IntArray? = null
        var coverMaxEdge: Int = 0
        var playing: Boolean = false
        var playbackStateCode: Int = PlaybackState.STATE_NONE
        var positionMs: Long = 0L
        var positionUpdatedAtMs: Long = 0L
        var playbackSpeed: Float = 0f
        var lastMetadataRefreshAtMs: Long = 0L

        val callback: MediaController.Callback = object : MediaController.Callback() {
            override fun onMetadataChanged(metadata: MediaMetadata?) {
                if (!destroyed) ingestMetadata(this@TrackedSession, metadata)
            }

            override fun onPlaybackStateChanged(state: PlaybackState?) {
                if (!destroyed) ingestPlaybackState(this@TrackedSession, state)
            }

            override fun onSessionDestroyed() {
                destroyed = true
                unregisterSession(this@TrackedSession)
                trackedSessions.remove(controller.sessionToken)
            }
        }
    }

    fun initialize(context: Context) {
        val app = context.applicationContext
        appContext = app
        if (!initialized.compareAndSet(false, true)) return
        try {
            val filter = IntentFilter().apply {
                addAction(C.REQUEST)
                addAction(C.CONTROL)
            }
            ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    val action = intent.action ?: return
                    if (action != C.REQUEST && action != C.CONTROL) return
                    @Suppress("DEPRECATION")
                    val callback = intent.getParcelableExtra<PendingIntent>(C.CALLBACK) ?: return
                    if (callback.creatorPackage != C.APPLICATION_ID) return
                    val expectedUid = runCatching { app.packageManager.getApplicationInfo(C.APPLICATION_ID, 0).uid }.getOrNull() ?: return
                    if (callback.creatorUid != expectedUid) return
                    val nonce = intent.getStringExtra(C.NONCE) ?: return
                    val preferred = intent.getStringExtra(C.PREFERRED_PACKAGE)
                    val knownCoverHash = intent.getLongExtra(C.KNOWN_COVER_HASH, 0L)
                    val command = if (action == C.CONTROL) intent.getStringExtra(C.COMMAND) else null
                    val seekPosition = if (action == C.CONTROL) intent.getLongExtra(C.SEEK_POSITION, 0L) else 0L
                    val targetPlaying = if (action == C.CONTROL && intent.hasExtra(C.TARGET_PLAYING)) {
                        intent.getBooleanExtra(C.TARGET_PLAYING, false)
                    } else {
                        null
                    }
                    val pending = goAsync()
                    mediaHandler.post {
                        try {
                            mediaHandler.removeCallbacks(idleCleanup)
                            mediaHandler.postDelayed(idleCleanup, IDLE_UNREGISTER_MS)
                            if (command != null) {
                                executeCommand(app, preferred, command, seekPosition, targetPlaying)
                            }
                            val reply = snapshot(app, preferred, knownCoverHash).putExtra(C.NONCE, nonce)
                            callback.send(app, 0, reply)
                        } catch (t: Throwable) {
                            Log.w("ZHIColorMedia", "media response failed", t)
                        } finally { pending.finish() }
                    }
                }
            }, filter, ContextCompat.RECEIVER_EXPORTED)
        } catch (t: Throwable) {
            initialized.set(false)
            throw t
        }
    }

    private fun unregisterSession(entry: TrackedSession) {
        if (entry.callbackRegistered) {
            runCatching { entry.controller.unregisterCallback(entry.callback) }
            entry.callbackRegistered = false
        }
    }

    private fun isSessionActivelyPlaying(state: PlaybackState?, previouslyPlaying: Boolean): Boolean =
        when (state?.state) {
            PlaybackState.STATE_PLAYING,
            PlaybackState.STATE_FAST_FORWARDING,
            PlaybackState.STATE_REWINDING -> true
            PlaybackState.STATE_BUFFERING,
            PlaybackState.STATE_CONNECTING,
            PlaybackState.STATE_SKIPPING_TO_PREVIOUS,
            PlaybackState.STATE_SKIPPING_TO_NEXT,
            PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM -> previouslyPlaying
            else -> false
        }

    private fun ingestPlaybackState(entry: TrackedSession, state: PlaybackState?) {
        if (state == null) {
            entry.playing = false
            entry.playbackStateCode = PlaybackState.STATE_NONE
            entry.positionMs = 0L
            entry.positionUpdatedAtMs = SystemClock.elapsedRealtime()
            entry.playbackSpeed = 0f
            return
        }
        val nextPlaying = isSessionActivelyPlaying(state, entry.playing)
        val nextPos = state.position.coerceAtLeast(0L)
        val rawUpdateTime = state.lastPositionUpdateTime
        val nextUpdatedAt = when {
            rawUpdateTime > 0L -> rawUpdateTime
            entry.positionUpdatedAtMs <= 0L ||
                entry.positionMs != nextPos ||
                entry.playbackStateCode != state.state -> SystemClock.elapsedRealtime()
            else -> entry.positionUpdatedAtMs
        }
        entry.playing = nextPlaying
        entry.playbackStateCode = state.state
        entry.positionMs = nextPos
        entry.positionUpdatedAtMs = nextUpdatedAt
        entry.playbackSpeed = state.playbackSpeed.takeIf { it > 0f } ?: if (entry.playing) 1f else 0f
    }

    private fun executeCommand(
        context: Context,
        preferred: String?,
        command: String,
        seekPositionMs: Long,
        targetPlaying: Boolean? = null,
    ) {
        val sessions = runCatching {
            context.getSystemService(MediaSessionManager::class.java).getActiveSessions(null)
        }.getOrNull().orEmpty()
        val target = if (command == C.CMD_PLAY_PAUSE && targetPlaying == true && !preferred.isNullOrBlank()) {
            sessions.firstOrNull { it.packageName == preferred }
                ?: sessions.firstOrNull { isSessionActivelyPlaying(it.playbackState, false) }
                ?: sessions.firstOrNull()
        } else {
            sessions.firstOrNull { it.packageName == preferred && isSessionActivelyPlaying(it.playbackState, false) }
                ?: sessions.firstOrNull { isSessionActivelyPlaying(it.playbackState, false) }
                ?: sessions.firstOrNull { it.packageName == preferred }
                ?: sessions.firstOrNull()
        } ?: return
        val controls = target.transportControls
        when (command) {
            C.CMD_PLAY_PAUSE -> {
                val wantPlay = targetPlaying ?: !isSessionActivelyPlaying(target.playbackState, false)
                if (wantPlay) controls.play() else controls.pause()
            }
            C.CMD_PREVIOUS -> controls.skipToPrevious()
            C.CMD_NEXT -> controls.skipToNext()
            C.CMD_SEEK_TO -> controls.seekTo(seekPositionMs.coerceAtLeast(0L))
        }
    }

    private fun ingestMetadata(entry: TrackedSession, data: MediaMetadata?) {
        entry.lastMetadataRefreshAtMs = SystemClock.elapsedRealtime()
        if (data == null) {
            entry.hasMetadata = false
            entry.mediaId = ""
            entry.album = ""
            entry.stableTitle = null
            entry.stableArtist = null
            entry.title = null
            entry.artist = null
            entry.durationMs = 0L
            entry.coverBytes = null
            entry.coverHash = 0L
            entry.coverThumb = null
            entry.coverMaxEdge = 0
            return
        }
        val rawMediaId = data.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)?.trim().orEmpty()
        val rawAlbum = data.getString(MediaMetadata.METADATA_KEY_ALBUM)?.trim().orEmpty()
        val rawTitle = (data.getText(MediaMetadata.METADATA_KEY_TITLE)?.toString()?.takeIf(String::isNotBlank)
            ?: data.getText(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)?.toString())?.take(1024)
        val rawArtist = (data.getText(MediaMetadata.METADATA_KEY_ARTIST)?.toString()?.takeIf(String::isNotBlank)
            ?: data.getText(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)?.toString()?.takeIf(String::isNotBlank)
            ?: data.getText(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)?.toString())?.take(1024)
        val rawDuration = data.getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0L)

        val previousTitle = entry.stableTitle ?: entry.title
        val previousArtist = entry.stableArtist ?: entry.artist
        val durationCompatible = rawDuration <= 0L ||
            entry.durationMs <= 0L ||
            kotlin.math.abs(rawDuration - entry.durationMs) <= 3_000L
        val mediaIdConflict = rawMediaId.isNotEmpty() &&
            entry.mediaId.isNotEmpty() &&
            rawMediaId != entry.mediaId
        val exactSameTrack = entry.hasMetadata &&
            !mediaIdConflict &&
            durationCompatible &&
            ((rawMediaId.isNotEmpty() && rawMediaId == entry.mediaId) ||
                (!rawTitle.isNullOrBlank() && rawTitle == entry.title && rawArtist == entry.artist) ||
                (!rawTitle.isNullOrBlank() && rawTitle == previousTitle && rawArtist == previousArtist))
        val liveLyricDrift = entry.hasMetadata &&
            !exactSameTrack &&
            !mediaIdConflict &&
            durationCompatible &&
            !previousTitle.isNullOrBlank() &&
            (HomeCardLyricBridge.isLiveLyricInTitleForSong(previousTitle, previousArtist, rawTitle, rawArtist) ||
                HomeCardLyricBridge.isBlankTitleSameTrackMutation(previousTitle, previousArtist, rawTitle, rawArtist) ||
                (((rawAlbum.isNotEmpty() && rawAlbum == entry.album) ||
                    (rawMediaId.isNotEmpty() && rawMediaId == entry.mediaId)) &&
                    HomeCardLyricBridge.isWeakLiveLyricInTitleForSong(previousTitle, previousArtist, rawTitle, rawArtist)))
        val isSameTrack = exactSameTrack || liveLyricDrift

        entry.hasMetadata = true
        entry.title = rawTitle
        entry.artist = rawArtist
        if (!isSameTrack) {
            entry.mediaId = rawMediaId
            entry.album = rawAlbum
            entry.stableTitle = rawTitle
            entry.stableArtist = rawArtist
        } else {
            if (rawMediaId.isNotEmpty()) entry.mediaId = rawMediaId
            if (rawAlbum.isNotEmpty()) entry.album = rawAlbum
            if (!liveLyricDrift && !rawTitle.isNullOrBlank()) {
                entry.stableTitle = rawTitle
                entry.stableArtist = rawArtist
            }
        }
        entry.durationMs = if (rawDuration > 0L) rawDuration else if (isSameTrack) entry.durationMs else 0L

        val context = appContext
        val art = runCatching {
            data.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: data.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: data.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
                ?: data.description.iconBitmap
                ?: context?.let { decodeLocalMetadataArtworkUri(it, data) }
                ?: resolveBridgeSnapshotArtwork(
                    playerPackage = entry.controller.packageName,
                    rawMediaId = rawMediaId,
                    rawAlbum = rawAlbum,
                    rawTitle = rawTitle,
                    rawArtist = rawArtist,
                    stableTitle = entry.stableTitle,
                    stableArtist = entry.stableArtist,
                )
        }.getOrNull()

        if (art != null) {
            val thumb = ArtworkPreparationWorker.extractVisualThumb(art)
            val maxEdge = maxOf(art.width, art.height)
            val canSkipSameCover = isSameTrack &&
                entry.coverBytes != null &&
                entry.coverThumb != null &&
                thumb != null &&
                !(entry.coverMaxEdge in 1 until 96 && maxEdge >= 192) &&
                ArtworkPreparationWorker.areThumbnailsVisuallyEquivalent(entry.coverThumb!!, thumb)
            if (!canSkipSameCover) {
                val encoded = encodeCover(art)
                entry.coverBytes = encoded
                entry.coverHash = MediaCoverCachePolicy.hashBytes(encoded)
                entry.coverThumb = thumb
                entry.coverMaxEdge = maxEdge
            }
        } else if (!isSameTrack) {
            entry.coverBytes = null
            entry.coverHash = 0L
            entry.coverThumb = null
            entry.coverMaxEdge = 0
        }
    }

    private fun resolveBridgeSnapshotArtwork(
        playerPackage: String?,
        rawMediaId: String,
        rawAlbum: String,
        rawTitle: String?,
        rawArtist: String?,
        stableTitle: String?,
        stableArtist: String?,
    ): Bitmap? {
        if (playerPackage.isNullOrBlank()) return null
        val snapshot = BridgeArtworkSnapshot.latest() ?: return null
        if (snapshot.playerPackage != playerPackage) return null
        val matches = (rawMediaId.isNotEmpty() &&
            snapshot.matchesTrackIdentity(
                rawMediaId,
                rawTitle,
                rawArtist,
                rawAlbum,
            )) ||
            (!rawTitle.isNullOrBlank() &&
                snapshot.title == rawTitle &&
                snapshot.artist == rawArtist.orEmpty()) ||
            (!stableTitle.isNullOrBlank() &&
                snapshot.title == stableTitle &&
                snapshot.artist == stableArtist.orEmpty()) ||
            HomeCardLyricBridge.doesSongMatchTrack(snapshot.title, snapshot.artist, rawTitle, rawArtist) ||
            (!stableTitle.isNullOrBlank() &&
                HomeCardLyricBridge.doesSongMatchTrack(snapshot.title, snapshot.artist, stableTitle, stableArtist)) ||
            ((rawAlbum.isNotEmpty() || rawMediaId.isNotEmpty()) &&
                HomeCardLyricBridge.isWeakLiveLyricInTitleForSong(snapshot.title, snapshot.artist, rawTitle, rawArtist))
        return if (matches) snapshot.bitmap else null
    }

    private fun decodeLocalMetadataArtworkUri(context: Context, data: MediaMetadata): Bitmap? {
        val uriKeys = arrayOf(
            MediaMetadata.METADATA_KEY_ALBUM_ART_URI,
            MediaMetadata.METADATA_KEY_ART_URI,
            MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI,
        )
        for (key in uriKeys) {
            val rawUri = data.getString(key)
            if (rawUri.isNullOrBlank()) continue
            val uri = runCatching { android.net.Uri.parse(rawUri) }.getOrNull() ?: continue
            val scheme = uri.scheme
            if (!"content".equals(scheme, ignoreCase = true) && !"file".equals(scheme, ignoreCase = true)) {
                continue
            }
            var boundsStream: java.io.InputStream? = null
            var decodeStream: java.io.InputStream? = null
            try {
                boundsStream = context.contentResolver.openInputStream(uri) ?: continue
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeStream(boundsStream, null, bounds)
                boundsStream.close()
                boundsStream = null
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) continue
                var sampleSize = 1
                while ((bounds.outWidth / sampleSize) > 512 || (bounds.outHeight / sampleSize) > 512) {
                    sampleSize *= 2
                }
                decodeStream = context.contentResolver.openInputStream(uri) ?: continue
                val opts = android.graphics.BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val decoded = android.graphics.BitmapFactory.decodeStream(decodeStream, null, opts)
                if (decoded != null && !decoded.isRecycled) {
                    return decoded
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { boundsStream?.close() }
                runCatching { decodeStream?.close() }
            }
        }
        return null
    }

    private fun snapshot(context: Context, preferred: String?, knownCoverHash: Long): Intent {
        val sessions = context.getSystemService(MediaSessionManager::class.java).getActiveSessions(null)
        val nowMs = SystemClock.elapsedRealtime()
        val activeTokens = HashSet<MediaSession.Token>(sessions.size)
        sessions.forEach { activeTokens.add(it.sessionToken) }
        val iterator = trackedSessions.entries.iterator()
        while (iterator.hasNext()) {
            val (token, entry) = iterator.next()
            if (entry.destroyed || token !in activeTokens) {
                unregisterSession(entry)
                iterator.remove()
            }
        }

        val entries = sessions.map { controller ->
            val existing = trackedSessions[controller.sessionToken]
            if (existing == null) {
                TrackedSession(controller).also { entry ->
                    ingestPlaybackState(entry, runCatching { controller.playbackState }.getOrNull())
                    entry.callbackRegistered = runCatching {
                        controller.registerCallback(entry.callback, mediaHandler)
                    }.isSuccess
                    trackedSessions[controller.sessionToken] = entry
                    ingestMetadata(entry, controller.metadata)
                }
            } else {
                if (!existing.callbackRegistered ||
                    (!existing.hasMetadata && nowMs - existing.lastMetadataRefreshAtMs >= MISSING_METADATA_REFRESH_MS) ||
                    knownCoverHash == 0L ||
                    existing.coverBytes == null
                ) {
                    ingestMetadata(existing, controller.metadata)
                }
                existing
            }
        }

        val selected = entries.firstOrNull { it.controller.packageName == preferred && it.playing && it.hasMetadata }
            ?: entries.firstOrNull { it.playing && it.hasMetadata }
            ?: entries.firstOrNull { it.controller.packageName == preferred && it.hasMetadata }
            ?: entries.firstOrNull { it.hasMetadata }
            ?: return Intent().putExtra(C.AVAILABLE, false)

        runCatching { selected.controller.playbackState }.getOrNull()?.let { state ->
            ingestPlaybackState(selected, state)
        }

        val pkg = selected.controller.packageName
        val audio = activeAudioSession(context, pkg)
        val omitCover = MediaCoverCachePolicy.shouldOmitCover(selected.coverHash, knownCoverHash)
        return Intent()
            .putExtra(C.AVAILABLE, true)
            .putExtra(C.PACKAGE, pkg)
            .putExtra(C.TITLE, selected.title)
            .putExtra(C.ARTIST, selected.artist)
            .putExtra(C.PLAYING, selected.playing)
            .putExtra(C.PLAYBACK_STATE, selected.playbackStateCode)
            .putExtra(C.DURATION, selected.durationMs)
            .putExtra(C.POSITION, selected.positionMs)
            .putExtra(C.POSITION_UPDATED_AT, selected.positionUpdatedAtMs)
            .putExtra(C.PLAYBACK_SPEED, selected.playbackSpeed)
            .putExtra(C.AUDIO_SESSION, audio.sessionId)
            .putExtra(C.AUDIO_ROUTE, audio.routeKey)
            .putExtra(C.COVER_HASH, selected.coverHash)
            .putExtra(C.COVER_UNCHANGED, omitCover)
            .apply {
                if (!omitCover) putExtra(C.COVER, selected.coverBytes)
            }
    }

    internal fun resolveActivePlayback(context: Context, onResult: (PlaybackCaptureRequest?) -> Unit) {
        val app = context.applicationContext ?: context
        mediaHandler.post {
            val request = runCatching {
                val sessions = app.getSystemService(MediaSessionManager::class.java)
                    ?.getActiveSessions(null)
                    .orEmpty()
                val playing = ArrayList<MediaController>(sessions.size)
                val others = ArrayList<MediaController>(sessions.size)
                for (controller in sessions) {
                    val isPlaying = runCatching {
                        controller.playbackState?.state == PlaybackState.STATE_PLAYING
                    }.getOrDefault(false)
                    if (isPlaying) playing.add(controller) else others.add(controller)
                }
                var found: PlaybackCaptureRequest? = null
                for (group in arrayOf(playing, others)) {
                    for (controller in group) {
                        val pkg = controller.packageName ?: continue
                        val audio = activeAudioSession(app, pkg)
                        if (audio.sessionId > 0) {
                            found = PlaybackCaptureRequest(audio.sessionId, audio.routeKey, "", pkg)
                            break
                        }
                    }
                    if (found != null) break
                }
                found
            }.getOrNull()
            runCatching { onResult(request) }
        }
    }

    private data class AudioSessionInfo(val sessionId: Int = 0, val routeKey: String = "")

    private class PlaybackConfigMethods(type: Class<*>) {
        val getClientUid: Method?
        val isActive: Method?
        val getAudioSessionId: Method?
        val isMuted: Method?
        val getMutedState: Method?
        val getAudioDeviceInfos: Method?
        val getAudioDeviceInfo: Method?

        init {
            var clientUid: Method? = null
            var active: Method? = null
            var sessionIdPrimary: Method? = null
            var sessionIdSecondary: Method? = null
            var sessionIdTertiary: Method? = null
            var muted: Method? = null
            var mutedState: Method? = null
            var deviceInfos: Method? = null
            var deviceInfo: Method? = null
            for (method in type.methods) {
                if (method.parameterCount != 0) continue
                when (method.name) {
                    "getClientUid" -> clientUid = method
                    "isActive" -> active = method
                    "getAudioSessionId" -> sessionIdPrimary = method
                    "getSessionId" -> sessionIdSecondary = method
                    "getClientAudioSessionId" -> sessionIdTertiary = method
                    "isMuted" -> muted = method
                    "getMutedState" -> mutedState = method
                    "getAudioDeviceInfos" -> deviceInfos = method
                    "getAudioDeviceInfo" -> deviceInfo = method
                }
            }
            getClientUid = clientUid
            isActive = active
            // The hidden accessor name varies between platform releases and vendor builds.
            getAudioSessionId = sessionIdPrimary ?: sessionIdSecondary ?: sessionIdTertiary
            isMuted = muted
            getMutedState = mutedState
            getAudioDeviceInfos = deviceInfos
            getAudioDeviceInfo = deviceInfo
        }
    }

    private val playbackConfigMethodCache = ConcurrentHashMap<Class<*>, PlaybackConfigMethods>()

    private fun methodsForConfig(type: Class<*>): PlaybackConfigMethods =
        playbackConfigMethodCache[type] ?: PlaybackConfigMethods(type).also {
            playbackConfigMethodCache.putIfAbsent(type, it)
        }

    private fun isConfigurationMuted(configuration: Any, methods: PlaybackConfigMethods): Boolean {
        val isMutedResult = methods.isMuted?.let { m ->
            runCatching { m.invoke(configuration) as? Boolean }.getOrNull()
        }
        if (isMutedResult != null) return isMutedResult
        val state = methods.getMutedState?.let { m ->
            runCatching { (m.invoke(configuration) as? Number)?.toInt() }.getOrNull()
        }
        return state != null && state != 0
    }

    private fun activeAudioSession(context: Context, playerPackage: String): AudioSessionInfo = runCatching {
        val playerUid = uidCache[playerPackage]
            ?: context.packageManager.getApplicationInfo(playerPackage, 0).uid.also { uidCache[playerPackage] = it }
        val audioManager = context.getSystemService(AudioManager::class.java) ?: return@runCatching AudioSessionInfo()
        val candidates = audioManager.activePlaybackConfigurations.mapNotNull { configuration ->
            runCatching candidate@ {
                val methods = methodsForConfig(configuration.javaClass)
                val clientUid = (methods.getClientUid?.invoke(configuration) as? Number)?.toInt()
                    ?: return@candidate null
                val active = methods.isActive?.invoke(configuration) == true
                val sessionId = (methods.getAudioSessionId?.invoke(configuration) as? Number)?.toInt() ?: 0
                val muted = isConfigurationMuted(configuration, methods)
                PlaybackSessionPolicy.Candidate(clientUid, active, sessionId, configuration.audioAttributes.usage, muted) to configuration
            }.getOrNull()
        }
        val sessionId = PlaybackSessionPolicy.select(playerUid, candidates.map { it.first })
        if (sessionId <= 0) return@runCatching AudioSessionInfo()
        val selectedConfiguration = candidates.firstOrNull { (candidate, _) ->
            candidate.clientUid == playerUid && candidate.active && candidate.sessionId == sessionId && !candidate.muted
        }?.second ?: candidates.firstOrNull { (candidate, _) ->
            candidate.clientUid == playerUid && candidate.active && candidate.sessionId == sessionId
        }?.second
        AudioSessionInfo(sessionId, selectedConfiguration?.let(::audioRouteKey).orEmpty())
    }.getOrDefault(AudioSessionInfo())

    private fun audioRouteKey(configuration: Any): String {
        val methods = methodsForConfig(configuration.javaClass)
        val candidates = arrayOf(methods.getAudioDeviceInfos, methods.getAudioDeviceInfo)
        for (method in candidates) {
            if (method == null) continue
            val key = runCatching {
                val result = method.invoke(configuration)
                val devices = when (result) {
                    is AudioDeviceInfo -> listOf(result)
                    is Array<*> -> result.filterIsInstance<AudioDeviceInfo>()
                    is Iterable<*> -> result.filterIsInstance<AudioDeviceInfo>()
                    else -> emptyList()
                }
                PlaybackSessionPolicy.formatRouteKey(
                    devices.map { it.id to it.type },
                    AudioDeviceInfo.TYPE_REMOTE_SUBMIX,
                )
            }.getOrDefault("")
            if (key.isNotEmpty()) return key
        }
        return ""
    }

    private fun encodeCover(bitmap: Bitmap): ByteArray? = runCatching {
        if (bitmap.width <= 0 || bitmap.height <= 0 || bitmap.isRecycled) return null
        val scale = minOf(1f, 512f / maxOf(bitmap.width, bitmap.height))
        val scaled = if (scale < 1f) Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1), true) else bitmap
        val bytes = ByteArrayOutputStream().use { out -> scaled.compress(Bitmap.CompressFormat.JPEG, 88, out); out.toByteArray() }
        if (scaled !== bitmap) scaled.recycle()
        bytes.takeIf { it.size in 1..C.MAX_COVER_BYTES }
    }.getOrNull()
}
