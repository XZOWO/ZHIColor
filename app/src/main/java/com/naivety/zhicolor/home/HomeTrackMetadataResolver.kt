package com.naivety.zhicolor.home

import com.naivety.zhicolor.bridge.HomeCardLyricBridge
import io.github.proify.lyricon.lyric.model.Song
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/**
 * Resolves real track identity for the Home card against Bluetooth/car/status-bar lyric mutations
 * where players replace MediaMetadata TITLE with live lyric lines (or empty text before line 1)
 * while moving "Song - Artist" / "Song-Artist" / "Artist - Song" into ARTIST.
 */
internal object HomeTrackMetadataResolver {
    data class ResolvedSnapshotTrack(
        val matchedSong: Song?,
        val title: String?,
        val artist: String?,
        val isLyricTitleMutation: Boolean,
    )

    fun resolve(
        playerPackage: String?,
        rawTitle: String?,
        rawArtist: String?,
        sessionDurationMs: Long,
        coverUnchanged: Boolean,
        candidateSong: Song?,
        previousPlayback: HomePlayback,
    ): ResolvedSnapshotTrack {
        val rawTitleBlank = HomeCardLyricBridge.isBlankDisplayTitle(rawTitle)

        // 1. Check Lyricon candidate song via canonical/composite track matcher.
        if (candidateSong != null) {
            val directMatch = HomeCardLyricBridge.doesSongMatchTrack(
                candidateSong.name,
                candidateSong.artist,
                rawTitle,
                rawArtist,
            )
            if (directMatch) {
                val songTitle = candidateSong.name?.takeIf { !HomeCardLyricBridge.isBlankDisplayTitle(it) }
                val songArtist = candidateSong.artist?.takeIf { !HomeCardLyricBridge.isBlankDisplayTitle(it) }
                val resolvedTitle = songTitle ?: rawTitle
                val resolvedArtist = songArtist ?: rawArtist
                val titleDiffers = !sameNormalized(rawTitle, resolvedTitle)
                return ResolvedSnapshotTrack(
                    matchedSong = candidateSong,
                    title = resolvedTitle,
                    artist = resolvedArtist,
                    isLyricTitleMutation = titleDiffers,
                )
            }

            // 2. Player put a lyric line into rawTitle while keeping plain artist/cover/duration
            //    (without embedding song title into rawArtist). Verify rawTitle against song lyrics.
            if (isLyricLineOfSong(
                    candidateSong = candidateSong,
                    rawTitle = rawTitle,
                    rawArtist = rawArtist,
                    sessionDurationMs = sessionDurationMs,
                    coverUnchanged = coverUnchanged,
                    samePackageAsPrevious = previousPlayback.mediaAvailable && previousPlayback.playerPackage == playerPackage,
                )
            ) {
                val songTitle = candidateSong.name?.takeIf { !HomeCardLyricBridge.isBlankDisplayTitle(it) }
                val songArtist = candidateSong.artist?.takeIf { !HomeCardLyricBridge.isBlankDisplayTitle(it) }
                return ResolvedSnapshotTrack(
                    matchedSong = candidateSong,
                    title = songTitle ?: previousPlayback.title ?: rawTitle,
                    artist = songArtist ?: previousPlayback.artist ?: rawArtist,
                    isLyricTitleMutation = true,
                )
            }
        }

        // 3. No matching Lyricon song yet (or plain-lyric / native-only player): protect the
        //    remembered stable track identity when rawArtist embeds "Title - Artist" / "Title-Artist"
        //    or when rawTitle goes blank on the exact same cover/artist.
        val samePackage = previousPlayback.mediaAvailable &&
            !playerPackage.isNullOrBlank() &&
            previousPlayback.playerPackage == playerPackage &&
            !HomeCardLyricBridge.isBlankDisplayTitle(previousPlayback.title)
        if (samePackage) {
            val prevTitle = previousPlayback.title!!
            val prevArtist = previousPlayback.artist
            val durationCompatible = sessionDurationMs <= 0L ||
                previousPlayback.durationMs <= 0L ||
                abs(sessionDurationMs - previousPlayback.durationMs) <= 3_000L
            val compositeMatchesPrevious = HomeCardLyricBridge.isCompositeArtistMatchingTrack(
                rawArtist,
                prevTitle,
                prevArtist,
            )
            val titleCarriedInArtist = HomeCardLyricBridge.artistCarriesTrackTitle(
                rawArtist,
                prevTitle,
            )
            val liveLyricMutationMatchesPrevious = durationCompatible &&
                HomeCardLyricBridge.isLiveLyricInTitleForSong(
                    prevTitle,
                    prevArtist,
                    rawTitle,
                    rawArtist,
                )
            val weakLiveLyricMatchesPrevious = durationCompatible &&
                coverUnchanged &&
                HomeCardLyricBridge.isWeakLiveLyricInTitleForSong(
                    prevTitle,
                    prevArtist,
                    rawTitle,
                    rawArtist,
                )
            val blankTitleSameTrack = rawTitleBlank && (
                compositeMatchesPrevious ||
                    (durationCompatible && titleCarriedInArtist) ||
                    (coverUnchanged && (HomeCardLyricBridge.isBlankDisplayTitle(rawArtist) ||
                        sameNormalized(rawArtist, prevArtist)))
                )
            val lyricMutationOnSameComposite = compositeMatchesPrevious && !sameNormalized(rawTitle, prevTitle)
            if (blankTitleSameTrack || lyricMutationOnSameComposite || liveLyricMutationMatchesPrevious || weakLiveLyricMatchesPrevious) {
                return ResolvedSnapshotTrack(
                    matchedSong = null,
                    title = prevTitle,
                    artist = prevArtist,
                    isLyricTitleMutation = true,
                )
            }
        }

        // 4. Cold start with blank rawTitle and composite rawArtist (e.g. "歌名 - 歌手" / "歌名-歌手").
        if (rawTitleBlank && !HomeCardLyricBridge.isBlankDisplayTitle(rawArtist)) {
            val fallbackTitle = HomeCardLyricBridge.extractFallbackTitleFromComposite(
                rawArtist,
                previousPlayback.title,
                previousPlayback.artist,
            )
            if (!HomeCardLyricBridge.isBlankDisplayTitle(fallbackTitle)) {
                return ResolvedSnapshotTrack(
                    matchedSong = null,
                    title = fallbackTitle,
                    artist = rawArtist,
                    isLyricTitleMutation = true,
                )
            }
        }

        return ResolvedSnapshotTrack(
            matchedSong = null,
            title = rawTitle,
            artist = rawArtist,
            isLyricTitleMutation = false,
        )
    }

    internal fun isLyricLineOfSong(
        candidateSong: Song,
        rawTitle: String?,
        rawArtist: String?,
        sessionDurationMs: Long,
        coverUnchanged: Boolean,
        samePackageAsPrevious: Boolean,
    ): Boolean {
        val lyrics = candidateSong.lyrics.orEmpty()
        if (lyrics.isEmpty()) return false
        val artistCompatible = isArtistOrSessionCompatible(
            songArtist = candidateSong.artist,
            songDurationMs = candidateSong.duration,
            rawArtist = rawArtist,
            sessionDurationMs = sessionDurationMs,
            coverUnchanged = coverUnchanged,
            samePackageAsPrevious = samePackageAsPrevious,
        )
        if (!artistCompatible) return false

        val normalizedRawTitle = normalizeCompact(rawTitle)
        if (normalizedRawTitle.isEmpty()) {
            // Blank title before first lyric line on matching artist/duration/cover.
            return true
        }
        if (normalizedRawTitle.length < 2) {
            return false
        }
        for (line in lyrics) {
            if (matchesLyricField(normalizedRawTitle, line.text)) return true
            if (matchesLyricField(normalizedRawTitle, line.translation)) return true
            if (matchesLyricField(normalizedRawTitle, line.roma)) return true
            if (matchesLyricField(normalizedRawTitle, line.secondary)) return true
            val words = line.words
            if (!words.isNullOrEmpty() && line.text.isNullOrBlank()) {
                val joined = buildString {
                    for (w in words) append(w.text.orEmpty())
                }
                if (matchesLyricField(normalizedRawTitle, joined)) return true
            }
        }
        return false
    }

    private fun isArtistOrSessionCompatible(
        songArtist: String?,
        songDurationMs: Long,
        rawArtist: String?,
        sessionDurationMs: Long,
        coverUnchanged: Boolean,
        samePackageAsPrevious: Boolean,
    ): Boolean {
        val normSongArtist = normalizeCompact(songArtist)
        val normRawArtist = normalizeCompact(rawArtist)
        if (normSongArtist.isNotEmpty() && normRawArtist.isNotEmpty()) {
            if (normSongArtist == normRawArtist ||
                normRawArtist.contains(normSongArtist) ||
                normSongArtist.contains(normRawArtist)
            ) {
                return true
            }
        }
        if (songDurationMs > 0L && sessionDurationMs > 0L && abs(songDurationMs - sessionDurationMs) <= 3_000L) {
            return true
        }
        return samePackageAsPrevious && coverUnchanged
    }

    private fun matchesLyricField(normalizedQuery: String, candidateText: String?): Boolean {
        if (candidateText.isNullOrBlank()) return false
        val normCandidate = normalizeCompact(candidateText)
        if (normCandidate.isEmpty()) return false
        if (normCandidate == normalizedQuery) return true
        val queryLen = normalizedQuery.length
        val lineLen = normCandidate.length
        if (normCandidate.startsWith(normalizedQuery) &&
            queryLen >= 6 &&
            (queryLen >= 10 || queryLen * 2 >= lineLen)
        ) {
            return true
        }
        return normalizedQuery.startsWith(normCandidate) && lineLen >= 6
    }

    private fun sameNormalized(a: String?, b: String?): Boolean {
        val na = normalizeCompact(a)
        val nb = normalizeCompact(b)
        return na == nb
    }

    private fun normalizeCompact(text: String?): String {
        if (text.isNullOrBlank()) return ""
        val nfkc = Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        val sb = StringBuilder(nfkc.length)
        for (ch in nfkc) {
            if (Character.isLetterOrDigit(ch)) {
                sb.append(ch)
            }
        }
        return sb.toString()
    }
}
