package com.naivety.zhicolor.lyrics

import com.naivety.zhicolor.bridge.HomeCardLyricBridge
import io.github.proify.lyricon.lyric.model.Song

/** A provider snapshot is available only for the session's current track. */
internal object LyricSourceIdentityPolicy {
    private const val DURATION_TOLERANCE_MS = 3_000L

    internal data class ResolvedSessionTrack(
        val title: String?,
        val artist: String?,
        val trackKey: String,
        val stableMatched: Boolean,
        val contaminatedMatched: Boolean,
        val switchedTrack: Boolean,
    )

    fun timedPayloadAvailable(
        song: Song?,
        encoded: String?,
        title: String?,
        artist: String?,
        album: String? = null,
        mediaId: String? = null,
        durationMs: Long = 0L,
    ): Boolean =
        song != null && !song.lyrics.isNullOrEmpty() && !encoded.isNullOrBlank() &&
            LyriconPayloadEncoder.matches(song, title, artist, album, mediaId, durationMs)

    fun resolveEffectiveIdentity(
        player: String,
        currentSong: Song?,
        previousPlayer: String?,
        previousSong: Song?,
        previousTitle: String?,
        previousArtist: String?,
        previousTrackKey: String,
        previousMediaId: String?,
        previousDurationMs: Long,
        rawTitle: String?,
        rawArtist: String?,
        rawAlbum: String?,
        rawMediaId: String?,
        rawDurationMs: Long,
        sessionLyricMutation: Boolean,
    ): ResolvedSessionTrack {
        val stableMatched = currentSong != null &&
            LyriconPayloadEncoder.matches(
                currentSong, rawTitle, rawArtist, rawAlbum, rawMediaId, rawDurationMs)
        val contaminatedMatched = stableMatched &&
            LyriconPayloadEncoder.isContaminatedSongMatchingTrack(
                currentSong, rawTitle, rawArtist, rawMediaId, rawDurationMs)
        val durationOk = rawDurationMs <= 0L || previousDurationMs <= 0L ||
            kotlin.math.abs(rawDurationMs - previousDurationMs) <= DURATION_TOLERANCE_MS
        val sameActiveSong = stableMatched &&
            previousSong === currentSong &&
            previousPlayer == player &&
            previousTrackKey.isNotEmpty() &&
            !LyriconPayloadEncoder.mediaIdsContradict(previousMediaId, rawMediaId) &&
            durationOk
        val previousCleanForContaminatedSong = sameActiveSong &&
            !previousTitle.isNullOrBlank() &&
            LyriconPayloadEncoder.isContaminatedSongMatchingTrack(
                currentSong, previousTitle, previousArtist, previousMediaId, previousDurationMs)

        val effectiveTitle: String?
        val effectiveArtist: String?
        if (previousCleanForContaminatedSong &&
            (LyriconPayloadEncoder.isLiveLyricForCanonicalTrack(
                currentSong, previousTitle, rawTitle, rawArtist) ||
                (!rawTitle.isNullOrBlank() && !currentSong.name.isNullOrBlank() &&
                    rawTitle == currentSong.name &&
                    HomeCardLyricBridge.artistCarriesTrackTitle(rawArtist, previousTitle)))) {
            effectiveTitle = previousTitle
            effectiveArtist = previousArtist
        } else if (contaminatedMatched) {
            effectiveTitle = rawTitle
            effectiveArtist = rawArtist?.takeIf { it.isNotBlank() }
                ?: if (previousCleanForContaminatedSong) previousArtist else rawArtist
        } else if (stableMatched && !currentSong.name.isNullOrBlank()) {
            effectiveTitle = currentSong.name
            effectiveArtist = currentSong.artist?.takeIf { it.isNotBlank() } ?: rawArtist
        } else if (sessionLyricMutation) {
            effectiveTitle = previousTitle
            effectiveArtist = previousArtist
        } else {
            effectiveTitle = rawTitle
            effectiveArtist = rawArtist
        }

        val effectiveKey = when {
            sessionLyricMutation -> previousTrackKey
            stableMatched &&
                previousPlayer == player &&
                previousTitle == effectiveTitle &&
                previousArtist == effectiveArtist &&
                previousTrackKey.isNotEmpty() &&
                (rawMediaId.isNullOrBlank() || rawDurationMs <= 0L || sameActiveSong) -> previousTrackKey
            stableMatched -> trackKey(player, rawMediaId, effectiveTitle, effectiveArtist, rawDurationMs)
            else -> trackKey(player, rawMediaId, rawTitle, rawArtist, rawDurationMs)
        }
        val trackChanged = effectiveKey != previousTrackKey
        val switchedTrack = trackChanged &&
            previousTrackKey.isNotEmpty() &&
            effectiveKey.isNotEmpty() &&
            player == previousPlayer &&
            !effectiveTitle.isNullOrBlank() &&
            !sameActiveSong

        return ResolvedSessionTrack(
            title = effectiveTitle,
            artist = effectiveArtist,
            trackKey = effectiveKey,
            stableMatched = stableMatched,
            contaminatedMatched = contaminatedMatched,
            switchedTrack = switchedTrack,
        )
    }

    fun trackKey(packageName: String, mediaId: String?, title: String?, artist: String?, duration: Long): String =
        listOf(packageName, mediaId.orEmpty(), title.orEmpty(), artist.orEmpty(), duration.toString())
            .joinToString("|") { "${it.length}:$it" }
}
