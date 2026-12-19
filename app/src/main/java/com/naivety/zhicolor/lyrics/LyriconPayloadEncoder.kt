package com.naivety.zhicolor.lyrics

import io.github.proify.lyricon.lyric.model.Song
import io.github.proify.lyricon.lyric.model.LyricWord
import io.github.proify.lyricon.lyric.model.RichLyricLine
import com.naivety.zhicolor.bridge.HomeCardLyricBridge
import com.naivety.zhicolor.bridge.render.TimedLyricTextMapper
import com.naivety.zhicolor.bridge.render.WordRange
import org.json.JSONArray
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.text.Normalizer
import java.util.Locale

/** Only translates Lyricon model objects; it never reads another Provider family's payload. */
object LyriconPayloadEncoder {
    private const val MIN_PARTIAL_LYRIC_LENGTH = 6
    private const val MAX_CACHE_ENTRIES = 4
    private val NON_WORD_REGEX = Regex("[\\p{P}\\p{Z}\\s]")
    private val METADATA_COPY_KEYS = listOf(
        "parentLineId",
        "role",
        "agent",
        "group",
        "backgroundPosition",
        "translationKey",
        "language",
        "languageTag",
        "languageCode",
    )

    private class NormalizedLyricIndex(
        val songRef: WeakReference<Song>,
        val lineCount: Int,
        val exactLines: HashSet<String>,
        val longLines: Array<String>,
    )

    private class TrackMatchCacheEntry(
        val songRef: WeakReference<Song>,
        val lineCount: Int,
        val songId: String?,
        val songName: String?,
        val songArtist: String?,
        val songDuration: Long,
        val title: String?,
        val artist: String?,
        val album: String?,
        val mediaId: String?,
        val durationMs: Long,
        val matched: Boolean,
    )

    private val matchCacheLock = Any()
    private val normalizedLyricCache = ArrayList<NormalizedLyricIndex>(MAX_CACHE_ENTRIES)
    private val trackMatchCache = ArrayList<TrackMatchCacheEntry>(MAX_CACHE_ENTRIES)
    private val contaminatedMatchCache = ArrayList<TrackMatchCacheEntry>(MAX_CACHE_ENTRIES)

    @JvmOverloads
    fun encode(song: Song, player: String, lyricsSnapshot: List<RichLyricLine>? = null): String? {
        val rawLyrics = lyricsSnapshot ?: song.lyrics?.let { ArrayList(it) }.orEmpty()
        val lines=rawLyrics.filter { it.begin>=0 && (!it.text.isNullOrBlank() || !it.words.isNullOrEmpty()) }.sortedBy { it.begin }
        if(lines.isEmpty()) return null
        val display=StringBuilder(); val raw=StringBuilder(); val translation=StringBuilder()
        val metadata=JSONArray()
        // Match FullLyricView: Apple/duet direction is per line; ordinary sources are centered.
        val honorDirection=player=="com.apple.android.music" || lines.any { it.isAlignedRight }
        for((lineIndex,line) in lines.withIndex()) {
            val main=line.text?.takeIf { it.isNotBlank() } ?: line.words.orEmpty().joinToString("") { it.text.orEmpty() }
            display.append('[').append(time(line.begin)).append(']').append(clean(main)).append('\n')
            raw.append('[').append(time(line.begin)).append(']').append(words(line.words,main,line.end)).append('\n')
            val row=JSONObject().put("begin",line.begin).put("text",clean(main))
                .put("end",line.end).put("words",wordMetadata(line.words))
                .put("alignment",if(honorDirection) { if(line.isAlignedRight) 2 else 0 } else 1)
                .put("alignmentProvided",honorDirection)
            val lineId=line.metadata?.get("lineId")?.takeIf(String::isNotBlank) ?: "${line.begin}:$lineIndex"
            val translated = line.translation?.takeIf(String::isNotBlank)
                ?: line.translationWords.orEmpty().joinToString("") { it.text.orEmpty() }
            val translationText = clean(translated).trim()
            row.put("lineId",lineId)
                .put("translationText", translationText)
                .put("translation", translationText)
                .put("romanization", clean(line.roma.orEmpty()).trim())
            if (translationText.isNotEmpty()) {
                row.put("translationWords", wordMetadata(line.translationWords))
                translation.append('[').append(time(line.begin)).append(']')
                    .append(words(line.translationWords, translationText, line.end)).append('\n')
            }
            for(key in METADATA_COPY_KEYS) {
                line.metadata?.get(key)?.takeIf(String::isNotBlank)?.let { row.put(key,it) }
            }
            val secondary=line.secondary?.takeIf(String::isNotBlank)
                ?: line.secondaryWords.orEmpty().joinToString("") { it.text.orEmpty() }
            if(secondary.isNotBlank()) {
                val secondaryWords=wordMetadata(line.secondaryWords)
                val secondaryRow=JSONObject().put("text",clean(secondary))
                    .put("begin",if(secondaryWords.length()>0) secondaryWords.getJSONObject(0).getLong("begin") else line.begin)
                    .put("end",if(secondaryWords.length()>0) (0 until secondaryWords.length()).maxOf { secondaryWords.getJSONObject(it).getLong("end") } else line.end)
                    .put("words",secondaryWords)
                    .put("lineId","$lineId:background").put("parentLineId",lineId)
                    .put("role","background")
                line.metadata?.get("backgroundPosition")?.takeIf(String::isNotBlank)?.let {
                    secondaryRow.put("backgroundPosition",it)
                }
                // AppleSongMapper publishes this only from the same native row's real
                // htmlTranslatedBackgroundVocalsLineText. It carries no word clock.
                line.metadata?.get("secondaryTranslation")?.takeIf(String::isNotBlank)?.let {
                    secondaryRow.put("translation",clean(it))
                    secondaryRow.put("translationText",clean(it))
                }
                line.metadata?.get("secondaryRomanization")?.takeIf(String::isNotBlank)?.let {
                    secondaryRow.put("romanization",clean(it))
                }
                row.put("secondary",secondaryRow)
            }
            metadata.put(row)
        }
        return JSONObject().put("songName",song.name.orEmpty()).put("artist",song.artist.orEmpty()).put("songId",song.id.orEmpty())
            .put("lyric",display.toString()).put("rawLyric",raw.toString()).put("translationLyric",translation.toString())
            .put("lineMetadata",metadata)
            .put("provider","lyricon").put("source","lyricon").put("trackKey",player+"|"+song.id.orEmpty()+"|"+song.name.orEmpty()+"|"+song.artist.orEmpty()).toString()
    }

    private val DIGITS_ONLY = Regex("^\\d+$")
    private val QUERY_ID_PARAM = Regex("(?:^|[?&])id=(\\d+)(?:&|$)")
    private val TRAILING_COLON_ID = Regex(".*:(\\d+)$")
    private const val DURATION_TOLERANCE_MS = 3_000L

    internal fun extractNumericMediaId(value: String?): String? {
        val trimmed = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val digits = when {
            DIGITS_ONLY.matches(trimmed) -> trimmed
            else -> QUERY_ID_PARAM.find(trimmed)?.groupValues?.getOrNull(1)
                ?: TRAILING_COLON_ID.find(trimmed)?.groupValues?.getOrNull(1)
        } ?: return null
        val parsed = digits.toLongOrNull() ?: return null
        return if (parsed > 0L) digits else null
    }

    internal fun mediaIdsMatch(first: String?, second: String?): Boolean {
        val a = first?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val b = second?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        if (a == b) return true
        val numA = extractNumericMediaId(a) ?: return false
        val numB = extractNumericMediaId(b) ?: return false
        return numA == numB
    }

    internal fun mediaIdsContradict(first: String?, second: String?): Boolean {
        val numA = extractNumericMediaId(first) ?: return false
        val numB = extractNumericMediaId(second) ?: return false
        return numA != numB
    }

    /**
     * Providers that overwrite their cache from MediaMetadata can publish a live Bluetooth lyric
     * line in [Song.name] while placing the track title (or `title - artist`) in [Song.artist].
     * Matches that contaminated [Song] back to the clean track identity without allowing false
     * positives on unrelated songs or swapped `(title, artist)` metadata.
     */
    fun isContaminatedSongMatchingTrack(
        song: Song,
        title: String?,
        artist: String?,
        mediaId: String? = null,
        durationMs: Long = 0L,
    ): Boolean {
        lookupTrackMatchCache(
            contaminatedMatchCache,
            song,
            title,
            artist,
            album = null,
            mediaId = mediaId,
            durationMs = durationMs,
        )?.let { return it }
        val result = computeIsContaminatedSongMatchingTrack(song, title, artist, mediaId, durationMs)
        storeTrackMatchCache(
            contaminatedMatchCache,
            song,
            title,
            artist,
            album = null,
            mediaId = mediaId,
            durationMs = durationMs,
            matched = result,
        )
        return result
    }

    private fun computeIsContaminatedSongMatchingTrack(
        song: Song,
        title: String?,
        artist: String?,
        mediaId: String?,
        durationMs: Long,
    ): Boolean {
        if (song.lyrics.isNullOrEmpty()) return false
        val observed = normalize(title)
        if (observed.isEmpty()) return false
        val wanted = normalize(song.name)
        if (wanted.isNotEmpty() && wanted == observed) return false
        if (!artist.isNullOrBlank() && !song.name.isNullOrBlank()
            && HomeCardLyricBridge.isSameArtist(song.name, artist)) {
            return false
        }
        val songDuration = song.duration
        if (songDuration > 0L && durationMs > 0L
            && kotlin.math.abs(songDuration - durationMs) > DURATION_TOLERANCE_MS) {
            return false
        }
        if (mediaIdsContradict(song.id, mediaId)) {
            return false
        }
        val sameMediaId = mediaIdsMatch(song.id, mediaId)
        val sameNumericId = extractNumericMediaId(song.id)?.let {
            it.length >= 4 && it == extractNumericMediaId(mediaId)
        } == true
        val artistIsCompositeForTrack =
            HomeCardLyricBridge.isCompositeArtistMatchingTrack(song.artist, title, artist)
        val artistIsTitle =
            !song.artist.isNullOrBlank() && HomeCardLyricBridge.isSameArtist(song.artist, title)
        val artistCarriesTitleWhenNoArtist =
            artist.isNullOrBlank() && HomeCardLyricBridge.artistCarriesTrackTitle(song.artist, title)
        val artistCarriesTitle =
            artistIsCompositeForTrack || artistIsTitle || artistCarriesTitleWhenNoArtist
        val nameIsLyricLine = wanted.isNotEmpty() && songContainsLyricLine(song, song.name)
        if (wanted.isEmpty()) {
            return artistCarriesTitle && (sameMediaId || artistIsCompositeForTrack)
        }
        if (artistCarriesTitle && (nameIsLyricLine || sameMediaId || artistIsCompositeForTrack)) {
            return true
        }
        return !artist.isNullOrBlank()
            && HomeCardLyricBridge.isSameArtist(song.artist, artist)
            && sameNumericId
            && nameIsLyricLine
            && wanted.length >= 4
            && !songContainsLyricLine(song, title)
    }

    fun isLiveLyricForCanonicalTrack(
        song: Song,
        canonicalTitle: String?,
        rawTitle: String?,
        rawArtist: String?,
    ): Boolean {
        val cleanCanonical = normalize(canonicalTitle)
        if (cleanCanonical.isEmpty()) return false
        val cleanRaw = normalize(rawTitle)
        if (cleanRaw == cleanCanonical) return false
        val titleMatchesLyric = cleanRaw.isEmpty() || songContainsLyricLine(song, rawTitle)
        if (!titleMatchesLyric) return false
        return HomeCardLyricBridge.isSameArtist(rawArtist, canonicalTitle)
            || HomeCardLyricBridge.artistCarriesTrackTitle(rawArtist, canonicalTitle)
    }

    fun withTrackIdentity(
        encoded: String,
        player: String,
        songId: String?,
        title: String?,
        artist: String?,
    ): String {
        val cleanTitle = title?.trim().orEmpty()
        if (cleanTitle.isEmpty()) return encoded
        val cleanArtist = artist?.trim().orEmpty()
        val cleanSongId = songId.orEmpty()
        val expectedKey = "$player|$cleanSongId|$cleanTitle|$cleanArtist"
        return runCatching {
            val json = JSONObject(encoded)
            if (json.optString("songName") == cleanTitle
                && json.optString("artist") == cleanArtist
                && json.optString("trackKey") == expectedKey) {
                encoded
            } else {
                json.put("songName", cleanTitle)
                    .put("artist", cleanArtist)
                    .put("trackKey", expectedKey)
                    .toString()
            }
        }.getOrDefault(encoded)
    }

    private fun wordMetadata(items: List<LyricWord>?): JSONArray = JSONArray().also { result ->
        items.orEmpty().filter { it.begin>=0 && (it.end>it.begin || it.duration>0) && !it.text.isNullOrEmpty() }
            .sortedBy { it.begin }.forEach { word ->
                val finish=if(word.end>word.begin)word.end else word.begin+word.duration
                result.put(JSONObject().put("begin",word.begin).put("end",finish).put("text",clean(word.text.orEmpty())))
            }
    }
    fun matches(song: Song,title: String?,artist: String?): Boolean = matches(song,title,artist,null,null,0L)
    fun matches(song: Song,title: String?,artist: String?,album: String?): Boolean =
        matches(song,title,artist,album,null,0L)
    fun matches(
        song: Song,
        title: String?,
        artist: String?,
        album: String?,
        mediaId: String?,
        durationMs: Long,
    ): Boolean {
        lookupTrackMatchCache(
            trackMatchCache,
            song,
            title,
            artist,
            album = album,
            mediaId = mediaId,
            durationMs = durationMs,
        )?.let { return it }
        val result = computeMatches(song, title, artist, album, mediaId, durationMs)
        storeTrackMatchCache(
            trackMatchCache,
            song,
            title,
            artist,
            album = album,
            mediaId = mediaId,
            durationMs = durationMs,
            matched = result,
        )
        return result
    }

    private fun computeMatches(
        song: Song,
        title: String?,
        artist: String?,
        album: String?,
        mediaId: String?,
        durationMs: Long,
    ): Boolean {
        val wanted=normalize(song.name)
        if(wanted.isEmpty()) {
            return isContaminatedSongMatchingTrack(song,title,artist,mediaId,durationMs)
        }
        val observed=normalize(title); val observedArtist=normalize(artist)
        val wantedArtist=normalize(song.artist)
        val artistMatches=wantedArtist.isEmpty() || observedArtist.isEmpty() || wantedArtist==observedArtist
        if(wanted==observed && artistMatches) {
            return true
        }
        if(observed.isEmpty() && observedArtist.isEmpty()) return false
        if(HomeCardLyricBridge.doesSongMatchTrack(song.name,song.artist,title,artist)) {
            return true
        }
        if(HomeCardLyricBridge.isLiveLyricInTitleCandidateNeedingTextCheck(song.name,song.artist,title,artist)) {
            if(!HomeCardLyricBridge.isSameArtist(song.artist,artist)
                && !album.isNullOrBlank()
                && HomeCardLyricBridge.isSameArtist(song.artist,album)) {
                return true
            }
            if(songContainsLyricLine(song,title)) {
                return true
            }
        }
        return isContaminatedSongMatchingTrack(song,title,artist,mediaId,durationMs)
    }

    private fun lookupTrackMatchCache(
        cache: ArrayList<TrackMatchCacheEntry>,
        song: Song,
        title: String?,
        artist: String?,
        album: String?,
        mediaId: String?,
        durationMs: Long,
    ): Boolean? {
        val lineCount = song.lyrics?.size ?: 0
        synchronized(matchCacheLock) {
            var hitIndex = -1
            var matched = false
            val it = cache.iterator()
            var index = 0
            while (it.hasNext()) {
                val entry = it.next()
                val cachedSong = entry.songRef.get()
                if (cachedSong == null) {
                    it.remove()
                    continue
                }
                if (cachedSong === song &&
                    entry.lineCount == lineCount &&
                    entry.songId == song.id &&
                    entry.songName == song.name &&
                    entry.songArtist == song.artist &&
                    entry.songDuration == song.duration &&
                    entry.title == title &&
                    entry.artist == artist &&
                    entry.album == album &&
                    entry.mediaId == mediaId &&
                    entry.durationMs == durationMs) {
                    hitIndex = index
                    matched = entry.matched
                    break
                }
                index++
            }
            if (hitIndex >= 0) {
                if (hitIndex < cache.size - 1) {
                    val entry = cache.removeAt(hitIndex)
                    cache.add(entry)
                }
                return matched
            }
            return null
        }
    }

    private fun storeTrackMatchCache(
        cache: ArrayList<TrackMatchCacheEntry>,
        song: Song,
        title: String?,
        artist: String?,
        album: String?,
        mediaId: String?,
        durationMs: Long,
        matched: Boolean,
    ) {
        val entry = TrackMatchCacheEntry(
            songRef = WeakReference(song),
            lineCount = song.lyrics?.size ?: 0,
            songId = song.id,
            songName = song.name,
            songArtist = song.artist,
            songDuration = song.duration,
            title = title,
            artist = artist,
            album = album,
            mediaId = mediaId,
            durationMs = durationMs,
            matched = matched,
        )
        synchronized(matchCacheLock) {
            val it = cache.iterator()
            while (it.hasNext()) {
                val existing = it.next()
                val cachedSong = existing.songRef.get()
                if (cachedSong == null ||
                    (cachedSong === song &&
                        existing.title == title &&
                        existing.artist == artist &&
                        existing.album == album &&
                        existing.mediaId == mediaId &&
                        existing.durationMs == durationMs)) {
                    it.remove()
                }
            }
            while (cache.size >= MAX_CACHE_ENTRIES) {
                cache.removeAt(0)
            }
            cache.add(entry)
        }
    }

    private fun normalizedLyricIndex(song: Song): NormalizedLyricIndex {
        val rawLyrics = song.lyrics
        val lineCount = rawLyrics?.size ?: 0
        synchronized(matchCacheLock) {
            val it = normalizedLyricCache.iterator()
            while (it.hasNext()) {
                val entry = it.next()
                val cachedSong = entry.songRef.get()
                if (cachedSong == null) {
                    it.remove()
                    continue
                }
                if (cachedSong === song && entry.lineCount == lineCount) {
                    it.remove()
                    normalizedLyricCache.add(entry)
                    return entry
                }
            }
        }
        val exactLines = HashSet<String>(lineCount * 2 + 8)
        val longList = ArrayList<String>(lineCount)
        fun addNormalized(candidate: String?) {
            if (candidate.isNullOrBlank()) return
            val norm = normalizeCompact(candidate)
            if (norm.isEmpty()) return
            if (exactLines.add(norm) && norm.length >= MIN_PARTIAL_LYRIC_LENGTH) {
                longList.add(norm)
            }
        }
        for (line in rawLyrics.orEmpty()) {
            addNormalized(line.text)
            addNormalized(line.translation)
            addNormalized(line.roma)
            addNormalized(line.secondary)
            val lineWords = line.words
            if (!lineWords.isNullOrEmpty() && line.text.isNullOrBlank()) {
                val joined = buildString { for (w in lineWords) append(w.text.orEmpty()) }
                addNormalized(joined)
            }
        }
        val built = NormalizedLyricIndex(
            songRef = WeakReference(song),
            lineCount = lineCount,
            exactLines = exactLines,
            longLines = longList.toTypedArray(),
        )
        synchronized(matchCacheLock) {
            val it = normalizedLyricCache.iterator()
            while (it.hasNext()) {
                val entry = it.next()
                val cachedSong = entry.songRef.get()
                if (cachedSong == null || cachedSong === song) {
                    it.remove()
                }
            }
            while (normalizedLyricCache.size >= MAX_CACHE_ENTRIES) {
                normalizedLyricCache.removeAt(0)
            }
            normalizedLyricCache.add(built)
        }
        return built
    }

    private fun songContainsLyricLine(song: Song,query: String?): Boolean {
        val normQuery=normalizeCompact(query)
        if(normQuery.isEmpty()) return false
        val index = normalizedLyricIndex(song)
        if(index.exactLines.contains(normQuery)) return true
        val queryLen = normQuery.length
        if(queryLen < MIN_PARTIAL_LYRIC_LENGTH) return false
        for(normCandidate in index.longLines) {
            val lineLen = normCandidate.length
            if(normCandidate.startsWith(normQuery) &&
                (queryLen >= 10 || queryLen * 2 >= lineLen)) {
                return true
            }
            if(normQuery.startsWith(normCandidate)) {
                return true
            }
        }
        return false
    }
    private fun normalizeCompact(text: String?): String {
        if(text.isNullOrBlank()) return ""
        val nfkc=Normalizer.normalize(text,Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        val sb=StringBuilder(nfkc.length)
        for(ch in nfkc) {
            if(Character.isLetterOrDigit(ch)) sb.append(ch)
        }
        return sb.toString()
    }
    private fun words(items: List<LyricWord>?,fallback: String,end: Long): String {
        val valid=items.orEmpty().filter { it.begin>=0 && (it.end>it.begin || it.duration>0) && !it.text.isNullOrEmpty() }.sortedBy { it.begin }
        if(valid.isEmpty()) return clean(fallback)
        val tokens=StringBuilder();val ranges=ArrayList<WordRange>()
        valid.forEach {word ->
            val start=tokens.length;tokens.append(clean(word.text.orEmpty()))
            ranges.add(WordRange(word.begin,start,tokens.length,if(word.end>word.begin)word.end else word.begin+word.duration))
        }
        val mapped=TimedLyricTextMapper.map(clean(fallback),tokens.toString(),ranges)
        if(mapped.words.isEmpty()) return clean(fallback)
        return buildString {
            var cursor=0
            mapped.words.forEach { word ->
                append(mapped.text.substring(cursor,word.start))
                append('<').append(time(word.timeMillis)).append('>').append(mapped.text.substring(word.start,word.end))
                append('<').append(time(word.endTimeMillis)).append('>')
                cursor=word.end
            }
            append(mapped.text.substring(cursor))
            if(end>mapped.words.last().endTimeMillis)append('<').append(time(end)).append('>')
        }
    }
    private fun clean(text: String)=text.replace('\n',' ').replace('\r',' ')
    private fun normalize(text: String?)=Normalizer.normalize(text.orEmpty(),Normalizer.Form.NFKC).lowercase(Locale.ROOT).replace(NON_WORD_REGEX,"")
    private fun time(value: Long): String { val ms=value.coerceAtLeast(0);return String.format(Locale.ROOT,"%02d:%02d.%03d",ms/60000,(ms/1000)%60,ms%1000) }
}
