package com.naivety.zhicolor.lyrics

import android.content.*
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.naivety.zhicolor.bridge.HomeCardLyricBridge
import com.naivety.zhicolor.bridge.ZhiBridgeRuntime
import io.github.proify.lyricon.central.BridgeCentral
import io.github.proify.lyricon.lyric.model.Song
import io.github.proify.lyricon.subscriber.*
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

internal object LyriconBridgeRuntime : ZhiBridgeRuntime.Input {
    private val started=AtomicBoolean(false)
    private val handler=Handler(Looper.getMainLooper())
    private data class SourceSnapshot(val player:String?=null,val song:Song?=null,val encoded:String?=null)
    @Volatile private var source=SourceSnapshot()
    private data class SessionSnapshot(
        val player:String?=null,
        val title:String?=null,
        val artist:String?=null,
        val trackKey:String="",
        val durationMs:Long=0L,
        val mediaId:String?=null,
        val album:String?=null,
        val boundSong:Song?=null)
    @Volatile private var session=SessionSnapshot()
    private data class TimedAvailability(val source:SourceSnapshot?=null,val session:SessionSnapshot?=null,val available:Boolean=false)
    @Volatile private var timedAvailability=TimedAvailability()
    private data class CanonicalPayloadCache(
        val song:Song,
        val encodedSource:String,
        val title:String,
        val artist:String,
        val canonicalEncoded:String)
    @Volatile private var canonicalPayloadCache:CanonicalPayloadCache?=null
    private var subscriber: LyriconSubscriber?=null
    private var mode: String?=null
    private var embeddedInitialized=false
    private var embeddedRegistered=false
    private var embeddedReceiver: BroadcastReceiver?=null
    private var host:Context?=null
    @Volatile private var controllers:List<MediaController> = emptyList()
    private val controllerCallbacks=mutableMapOf<MediaSession.Token,Pair<MediaController,MediaController.Callback>>()
    private var activeListener:MediaSessionManager.OnActiveSessionsChangedListener?=null
    private val textWindow=LyricTextWindow()
    private val availabilityLock=Any()
    private val encodeWorker by lazy {
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "ZHIColor-lyric-encode").apply { isDaemon = true }
        }
    }
    private var subscriberGeneration = 0L
    private var sourceGeneration = 0L

    fun start(context: Context) {
        if(!started.compareAndSet(false,true))return
        val app=context.applicationContext
        ZhiBridgeRuntime.setInput(this)
        ZhiBridgeRuntime.attach(app)
        host=app
        Log.i("ZHIColorDelivery", "lyric runtime started in SystemUI")
        val manager=app.getSystemService(MediaSessionManager::class.java)
        activeListener=MediaSessionManager.OnActiveSessionsChangedListener { bindControllers(it.orEmpty()) }.also {
            runCatching { manager.addOnActiveSessionsChangedListener(it,null,handler);bindControllers(manager.getActiveSessions(null)) }
                .onFailure {Log.w("ZHIColorLyrics","media session access failed",it)}
        }
        val receiver=object:BroadcastReceiver(){override fun onReceive(c:Context,i:Intent){onSettingsChanged()}}
        ContextCompat.registerReceiver(app,receiver,IntentFilter().apply {addAction(Intent.ACTION_PACKAGE_ADDED);addAction(Intent.ACTION_PACKAGE_REMOVED);addAction(Intent.ACTION_PACKAGE_CHANGED);addDataScheme("package")},ContextCompat.RECEIVER_EXPORTED)
        onSettingsChanged()
    }
    override fun onSettingsChanged() {
        handler.post {
            val app=host ?: return@post
            runCatching {
                val next=when(LyricSourceMode.choose(ZhiBridgeRuntime.enabled(),hasOfficial(app))){LyricSourceMode.OFF->"off";LyricSourceMode.OFFICIAL->"official";LyricSourceMode.DIRECT_PROVIDER->"direct"}
                if(next!=mode)changeMode(app,next)
                selectCurrent()
            }.onFailure {Log.w("ZHIColorLyrics","source switch failed",it)}
        }
    }
    private fun bindControllers(next:List<MediaController>) {
        controllerCallbacks.values.forEach {runCatching{it.first.unregisterCallback(it.second)}};controllerCallbacks.clear()
        controllers=next
        next.forEach {controller->
            val callback=object:MediaController.Callback(){
                override fun onPlaybackStateChanged(state:PlaybackState?){selectCurrent()}
                override fun onMetadataChanged(metadata:MediaMetadata?){selectCurrent()}
                override fun onSessionDestroyed(){controllers=controllers.filterNot{it.sessionToken==controller.sessionToken};selectCurrent()}
            }
            controller.registerCallback(callback,handler);controllerCallbacks[controller.sessionToken]=controller to callback
        }
        selectCurrent()
    }
    private fun selectCurrent() {
        val active=controllers.firstOrNull {ZhiBridgeRuntime.enabledFor(it.packageName) && it.playbackState?.state==PlaybackState.STATE_PLAYING}
            ?: controllers.firstOrNull {it.playbackState?.state==PlaybackState.STATE_PLAYING}
            ?: controllers.firstOrNull {it.packageName==source.player}
            ?: controllers.firstOrNull {ZhiBridgeRuntime.enabledFor(it.packageName)}
            ?: controllers.firstOrNull()
        val metadata=active?.metadata
        var switchedTrack=false
        val next=if(active!=null && metadata!=null) {
            val rawTitle=metadataText(metadata,MediaMetadata.METADATA_KEY_TITLE,MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            val rawArtist=metadataText(metadata,MediaMetadata.METADATA_KEY_ARTIST,MediaMetadata.METADATA_KEY_ALBUM_ARTIST,MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            val rawAlbum=metadataText(metadata,MediaMetadata.METADATA_KEY_ALBUM)
            val rawMediaId=metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)
            val rawDuration=metadata.getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0L)
            val currentSong=source.song.takeIf { source.player==active.packageName }
            val stableMatched=currentSong!=null &&
                LyriconPayloadEncoder.matches(currentSong,rawTitle,rawArtist,rawAlbum,rawMediaId,rawDuration)
            val durationOk=rawDuration<=0L || session.durationMs<=0L || kotlin.math.abs(rawDuration-session.durationMs)<=3_000L
            val mediaIdChanged=!rawMediaId.isNullOrBlank() && !session.mediaId.isNullOrBlank() &&
                !LyriconPayloadEncoder.mediaIdsMatch(rawMediaId,session.mediaId)
            val sameAlbum=!rawAlbum.isNullOrBlank() && !session.album.isNullOrBlank() && rawAlbum==session.album
            val sameMediaId=!rawMediaId.isNullOrBlank() && !session.mediaId.isNullOrBlank() &&
                LyriconPayloadEncoder.mediaIdsMatch(rawMediaId,session.mediaId)
            val blankInterludeSameTrack=rawTitle.isNullOrBlank() && rawArtist.isNullOrBlank() && (sameMediaId || sameAlbum)
            val sessionLyricMutation=!stableMatched &&
                !mediaIdChanged &&
                session.player==active.packageName &&
                !session.title.isNullOrBlank() &&
                session.trackKey.isNotEmpty() &&
                durationOk &&
                (HomeCardLyricBridge.isLiveLyricInTitleForSong(session.title,session.artist,rawTitle,rawArtist) ||
                    HomeCardLyricBridge.isBlankTitleSameTrackMutation(session.title,session.artist,rawTitle,rawArtist) ||
                    blankInterludeSameTrack ||
                    ((sameAlbum || sameMediaId) && HomeCardLyricBridge.isWeakLiveLyricInTitleForSong(session.title,session.artist,rawTitle,rawArtist)))
            val resolved=LyricSourceIdentityPolicy.resolveEffectiveIdentity(
                player=active.packageName,
                currentSong=currentSong,
                previousPlayer=session.player,
                previousSong=session.boundSong,
                previousTitle=session.title,
                previousArtist=session.artist,
                previousTrackKey=session.trackKey,
                previousMediaId=session.mediaId,
                previousDurationMs=session.durationMs,
                rawTitle=rawTitle,
                rawArtist=rawArtist,
                rawAlbum=rawAlbum,
                rawMediaId=rawMediaId,
                rawDurationMs=rawDuration,
                sessionLyricMutation=sessionLyricMutation)
            switchedTrack=resolved.switchedTrack
            val effectiveDuration=when {
                rawDuration>0L -> rawDuration
                resolved.stableMatched || sessionLyricMutation -> session.durationMs
                else -> 0L
            }
            val effectiveMediaId=when {
                !rawMediaId.isNullOrBlank() -> rawMediaId
                resolved.stableMatched || sessionLyricMutation -> session.mediaId
                else -> null
            }
            val effectiveAlbum=when {
                !rawAlbum.isNullOrBlank() -> rawAlbum
                resolved.stableMatched || sessionLyricMutation -> session.album
                else -> null
            }
            SessionSnapshot(
                player=active.packageName,
                title=resolved.title,
                artist=resolved.artist,
                trackKey=resolved.trackKey,
                durationMs=effectiveDuration,
                mediaId=effectiveMediaId,
                album=effectiveAlbum,
                boundSong=currentSong.takeIf { resolved.stableMatched })
        } else SessionSnapshot(player=active?.packageName)
        val trackChanged=next.trackKey!=session.trackKey
        synchronized(availabilityLock) {
            session=next
            refreshTimedAvailability()
        }
        textWindow.retainOnlyTrack(next.trackKey)
        ZhiBridgeRuntime.setCurrentPackage(active?.packageName)
        if (switchedTrack) {
            ZhiBridgeRuntime.onPlayerTrackChanged(next.player, next.title, next.artist)
        }
        if(trackChanged)ZhiBridgeRuntime.lyricsChanged()
    }

    private fun hasOfficial(context: Context)=listOf("io.github.proify.lyricon","io.github.proify.lyricon.core").any { runCatching {context.packageManager.getPackageInfo(it,0)}.isSuccess }
    private fun changeMode(context: Context,next: String) {
        subscriberGeneration++
        sourceGeneration++
        subscriber?.let { runCatching {it.unregister();it.destroy()} };subscriber=null
        textWindow.clear();replaceSource(SourceSnapshot())
        if(next!="direct" && embeddedRegistered) {
            embeddedReceiver?.let { runCatching {context.unregisterReceiver(it)} };embeddedRegistered=false
        }

        mode=next
        Log.i("ZHIColorDelivery", "source mode=$next")
        if(next=="off") {ZhiBridgeRuntime.lyricsChanged();return}
        // The central keys subscribers by package/process. Keep this module separate from
        // any other SystemUI subscriber while delegating IPC to the real host Context.
        val subscriberContext=object:ContextWrapper(context) {
            override fun getPackageName()=com.naivety.zhicolor.BuildConfig.APPLICATION_ID
            override fun getApplicationContext():Context=this
        }
        val sub=LyriconFactory.createSubscriber(subscriberContext)
        fun current(action:()->Unit) {
            handler.post {if(subscriber===sub)action()}
        }
        fun reconnectLater() {
            handler.postDelayed({if(subscriber===sub && mode!="off")sub.register()},5000)
        }
        sub.addConnectionListener(object:ConnectionListener {
            override fun onConnected(subscriber:LyriconSubscriber) {
                current {Log.i("ZHIColorDelivery","lyric source connected");ZhiBridgeRuntime.lyricsChanged()}
            }
            override fun onReconnected(subscriber:LyriconSubscriber)=onConnected(subscriber)
            override fun onDisconnected(subscriber:LyriconSubscriber) {
                current {
                    sourceGeneration++
                    textWindow.clear();replaceSource(SourceSnapshot())
                    Log.i("ZHIColorDelivery","lyric source disconnected")
                    selectCurrent();ZhiBridgeRuntime.lyricsChanged();reconnectLater()
                }
            }
            override fun onConnectTimeout(subscriber:LyriconSubscriber) {
                current {
                    Log.w("ZHIColorDelivery","lyric source connection timeout mode=$mode")
                    if(mode=="direct" && !embeddedRegistered) {
                        runCatching {enableEmbedded(context);sub.register()}
                            .onFailure {Log.w("ZHIColorLyrics","provider central start failed",it);reconnectLater()}
                    } else reconnectLater()
                }
            }
        })
        sub.subscribeActivePlayer(object:ActivePlayerListener {
            override fun onActiveProviderChanged(providerInfo: ProviderInfo?) {
                current {
                    sourceGeneration++
                    providerInfo?.let {info->runCatching {context.contentResolver.call(android.net.Uri.parse("content://"+com.naivety.zhicolor.bridge.BridgeSettings.CONFIG_AUTHORITY),"bind",null,android.os.Bundle().apply{putString("player",info.playerPackageName);putString("provider",info.providerPackageName)})}
                        .onFailure {Log.w("ZHIColorDelivery","provider binding failed",it)}}
                    textWindow.clear();replaceSource(SourceSnapshot(player=providerInfo?.playerPackageName))
                    Log.i("ZHIColorDelivery","active lyric player="+source.player.orEmpty())
                    selectCurrent();ZhiBridgeRuntime.lyricsChanged()
                }
            }
            override fun onSongChanged(song: Song?) {
                current {
                    val subGen = subscriberGeneration
                    val srcGen = ++sourceGeneration
                    val previous = source
                    val player = previous.player.orEmpty()
                    if (song == null || song.lyrics.isNullOrEmpty()) {
                        val encoded = song?.let { LyriconPayloadEncoder.encode(it, player) }
                        publishSongSource(player, song, encoded)
                    } else if (previous.song === song && !previous.encoded.isNullOrBlank()) {
                        return@current
                    } else {
                        val lyricsSnapshot = ArrayList(song.lyrics.orEmpty())
                        encodeWorker.execute {
                            val encoded = runCatching {
                                LyriconPayloadEncoder.encode(song, player, lyricsSnapshot)
                            }.getOrNull()
                            handler.post {
                                if (subscriber === sub &&
                                    subscriberGeneration == subGen &&
                                    sourceGeneration == srcGen &&
                                    source.player == previous.player) {
                                    publishSongSource(player, song, encoded)
                                }
                            }
                        }
                    }
                }
            }
            override fun onPlaybackStateChanged(isPlaying: Boolean)=Unit
            // The rendering clock is the native MediaSession clock, never the central's clock.
            override fun onPositionChanged(position: Long)=Unit
            override fun onSeekTo(position: Long)=Unit
            override fun onReceiveText(text: String?) {
                current {
                    val snapshot=source
                    if(snapshot.song?.lyrics.isNullOrEmpty()) {
                        val player=snapshot.player.orEmpty()
                        val current=session
                        if(player==current.player && textWindow.accept(text,current.trackKey)) {
                            ZhiBridgeRuntime.lyricsChanged()
                        }
                    }
                }
            }
            override fun onDisplayTranslationChanged(isDisplayTranslation: Boolean)=Unit
            override fun onDisplayRomaChanged(isDisplayRoma: Boolean)=Unit
        })
        subscriber=sub;sub.register()
    }
    private fun enableEmbedded(context:Context) {

            if(!embeddedInitialized) {
                BridgeCentral.initialize(context)
                embeddedInitialized=true;embeddedRegistered=true
                embeddedReceiver=runCatching {BridgeCentral::class.java.getDeclaredField("receiver").apply {isAccessible=true}.get(null) as BroadcastReceiver}.getOrNull()
            } else if(!embeddedRegistered) {
                val receiver=embeddedReceiver ?: return
                ContextCompat.registerReceiver(context,receiver,IntentFilter().apply {
                    addAction("io.github.proify.lyricon.lyric.bridge.REGISTER_PROVIDER")
                    addAction("io.github.proify.lyricon.lyric.bridge.REGISTER_SUBSCRIBER")
                },ContextCompat.RECEIVER_EXPORTED)
                embeddedRegistered=true
            }
            BridgeCentral.sendBootCompleted()

    }
    override fun hasPayload(packageName: String): Boolean {
        val snapshot=source
        if(packageName!=snapshot.player)return false
        // View hooks call this gate for every frame. Session IPC happens only in callback-driven
        // selectCurrent(); this read never calls MediaController or encodes another payload.
        val current=session
        if(packageName!=current.player || current.trackKey.isEmpty())return false
        return if(!snapshot.song?.lyrics.isNullOrEmpty()) {
            val availability=timedAvailability
            if (availability.source===snapshot && availability.session===current) {
                availability.available
            } else {
                LyricSourceIdentityPolicy.timedPayloadAvailable(
                    snapshot.song,
                    snapshot.encoded,
                    current.title,
                    current.artist,
                    current.album,
                    current.mediaId,
                    current.durationMs)
            }
        } else textWindow.available(current.trackKey)
    }
    override fun currentLyricInfo(packageName: String): String? {
        val snapshot = source
        val current = session
        if (!hasPayload(packageName)) return null
        val info = if (snapshot.song?.lyrics.isNullOrEmpty()) {
            textWindow.encode(current.title, current.artist, current.trackKey)
        } else {
            canonicalizeEncoded(
                snapshot,
                current.title,
                current.artist,
                current.mediaId,
                current.durationMs)
        }
        return info.takeIf { source === snapshot && session === current }
    }

    override fun payload(metadata: MediaMetadata,packageName: String): String? {
        val snapshot=source
        if(packageName!=snapshot.player)return null
        val title=metadataText(metadata,MediaMetadata.METADATA_KEY_TITLE,MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        val artist=metadataText(metadata,MediaMetadata.METADATA_KEY_ARTIST,MediaMetadata.METADATA_KEY_ALBUM_ARTIST,MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
        val album=metadataText(metadata,MediaMetadata.METADATA_KEY_ALBUM)
        val rawMediaId=metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)
        val rawDuration=metadata.getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0L)
        val current=snapshot.song
        val currentSession=session
        if(current!=null && !current.lyrics.isNullOrEmpty()) {
            if (!LyricSourceIdentityPolicy.timedPayloadAvailable(
                    current,snapshot.encoded,title,artist,album,rawMediaId,rawDuration)) {
                return null
            }
            var canonicalTitle=title
            var canonicalArtist=artist
            var canonicalMediaId=rawMediaId
            var canonicalDuration=rawDuration
            if(!LyriconPayloadEncoder.isContaminatedSongMatchingTrack(
                    current,title,artist,rawMediaId,rawDuration) &&
                currentSession.player==packageName &&
                currentSession.boundSong===current &&
                !currentSession.title.isNullOrBlank() &&
                LyriconPayloadEncoder.isContaminatedSongMatchingTrack(
                    current,currentSession.title,currentSession.artist,currentSession.mediaId,currentSession.durationMs) &&
                (LyriconPayloadEncoder.isLiveLyricForCanonicalTrack(
                    current,currentSession.title,title,artist) ||
                    (!title.isNullOrBlank() && !current.name.isNullOrBlank() &&
                        title==current.name &&
                        HomeCardLyricBridge.artistCarriesTrackTitle(artist,currentSession.title)))) {
                canonicalTitle=currentSession.title
                canonicalArtist=currentSession.artist
                canonicalMediaId=currentSession.mediaId
                canonicalDuration=currentSession.durationMs
            }
            return canonicalizeEncoded(
                snapshot,canonicalTitle,canonicalArtist,canonicalMediaId,canonicalDuration)
        }
        val durationOk=rawDuration<=0L || currentSession.durationMs<=0L || kotlin.math.abs(rawDuration-currentSession.durationMs)<=3_000L
        val mediaIdChanged=!rawMediaId.isNullOrBlank() && !currentSession.mediaId.isNullOrBlank() &&
            !LyriconPayloadEncoder.mediaIdsMatch(rawMediaId,currentSession.mediaId)
        val sameAlbum=!album.isNullOrBlank() && !currentSession.album.isNullOrBlank() && album==currentSession.album
        val sameMediaId=!rawMediaId.isNullOrBlank() && !currentSession.mediaId.isNullOrBlank() &&
            LyriconPayloadEncoder.mediaIdsMatch(rawMediaId,currentSession.mediaId)
        val blankInterludeSameTrack=title.isNullOrBlank() && artist.isNullOrBlank() && (sameMediaId || sameAlbum)
        if(!mediaIdChanged &&
            durationOk &&
            currentSession.player==packageName &&
            !currentSession.title.isNullOrBlank() &&
            currentSession.trackKey.isNotEmpty() &&
            (HomeCardLyricBridge.doesSongMatchTrack(currentSession.title,currentSession.artist,title,artist) ||
                HomeCardLyricBridge.isBlankTitleSameTrackMutation(currentSession.title,currentSession.artist,title,artist) ||
                blankInterludeSameTrack ||
                ((sameAlbum || sameMediaId) && HomeCardLyricBridge.isWeakLiveLyricInTitleForSong(currentSession.title,currentSession.artist,title,artist)))) {
            return textWindow.encode(currentSession.title,currentSession.artist,currentSession.trackKey)
        }
        return textWindow.encode(title,artist,sessionIdentity(metadata,packageName))
    }
    private fun canonicalizeEncoded(
        snapshot:SourceSnapshot,
        title:String?,
        artist:String?,
        mediaId:String?,
        durationMs:Long,
    ): String? {
        val base=snapshot.encoded ?: return null
        val song=snapshot.song ?: return base
        val player=snapshot.player.orEmpty()
        if(!LyriconPayloadEncoder.isContaminatedSongMatchingTrack(song,title,artist,mediaId,durationMs)) {
            return base
        }
        val cleanTitle=title?.trim().orEmpty()
        if(cleanTitle.isEmpty()) return base
        val cleanArtist=artist?.trim().orEmpty()
        val cached=canonicalPayloadCache
        if(cached!=null &&
            cached.song===song &&
            cached.encodedSource===base &&
            cached.title==cleanTitle &&
            cached.artist==cleanArtist) {
            return cached.canonicalEncoded
        }
        val rewritten=LyriconPayloadEncoder.withTrackIdentity(base,player,song.id,cleanTitle,cleanArtist)
        canonicalPayloadCache=CanonicalPayloadCache(song,base,cleanTitle,cleanArtist,rewritten)
        return rewritten
    }
    private fun publishSongSource(player: String, song: Song?, encoded: String?) {
        textWindow.clear()
        synchronized(availabilityLock) {
            val latest = source
            canonicalPayloadCache = null
            source = latest.copy(song = song, encoded = encoded)
            val current = session
            if (song != null &&
                current.player == player &&
                current.boundSong !== song &&
                LyriconPayloadEncoder.matches(
                    song,
                    current.title,
                    current.artist,
                    current.album,
                    current.mediaId,
                    current.durationMs)) {
                session = current.copy(boundSong = song)
            }
            refreshTimedAvailability()
        }
        Log.i("ZHIColorDelivery", "song received timed=" + !encoded.isNullOrBlank())
        ZhiBridgeRuntime.lyricsChanged()
    }
    private fun replaceSource(next:SourceSnapshot) {
        synchronized(availabilityLock) {
            if(next.song!==source.song) {
                canonicalPayloadCache=null
            }
            source=next
            refreshTimedAvailability()
        }
    }
    private fun refreshTimedAvailability() {
        val snapshot=source
        val current=session
        timedAvailability=TimedAvailability(snapshot,current,
            snapshot.player==current.player && current.trackKey.isNotEmpty() &&
                LyricSourceIdentityPolicy.timedPayloadAvailable(
                    snapshot.song,
                    snapshot.encoded,
                    current.title,
                    current.artist,
                    current.album,
                    current.mediaId,
                    current.durationMs))
    }
    private fun metadataText(metadata:MediaMetadata,vararg keys:String)=
        keys.firstNotNullOfOrNull {key->metadata.getText(key)?.toString()?.takeIf(String::isNotBlank)}
    private fun sessionIdentity(metadata:MediaMetadata,packageName:String)=LyricSourceIdentityPolicy.trackKey(
        packageName,
        metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID),
        metadataText(metadata,MediaMetadata.METADATA_KEY_TITLE,MediaMetadata.METADATA_KEY_DISPLAY_TITLE),
        metadataText(metadata,MediaMetadata.METADATA_KEY_ARTIST,MediaMetadata.METADATA_KEY_ALBUM_ARTIST,MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
        metadata.getLong(MediaMetadata.METADATA_KEY_DURATION))
}
