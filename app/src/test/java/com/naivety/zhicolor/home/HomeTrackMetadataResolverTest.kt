package com.naivety.zhicolor.home

import io.github.proify.lyricon.lyric.model.LyricWord
import io.github.proify.lyricon.lyric.model.RichLyricLine
import io.github.proify.lyricon.lyric.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeTrackMetadataResolverTest {
    private fun sampleSong(): Song = Song(
        id = "song-qingtian",
        name = "晴天",
        artist = "周杰伦",
        duration = 269_000L,
        lyrics = listOf(
            RichLyricLine(begin = 28_000L, end = 32_000L, text = "故事的小黄花"),
            RichLyricLine(begin = 32_000L, end = 36_000L, text = "从出生那年就飘着"),
            RichLyricLine(
                begin = 36_000L,
                end = 40_000L,
                text = "",
                words = listOf(
                    LyricWord(begin = 36_000L, end = 37_000L, text = "童年的"),
                    LyricWord(begin = 37_000L, end = 40_000L, text = "荡秋千"),
                ),
            ),
        ),
    )

    private fun previousStablePlayback(): HomePlayback = HomePlayback(
        title = "晴天",
        artist = "周杰伦",
        playerPackage = "com.netease.cloudmusic",
        playing = true,
        mediaAvailable = true,
        durationMs = 269_000L,
    )

    @Test
    fun lyricInTitleWithCompositeArtistInEitherOrderPreservesSongAndRealTitle() {
        val song = sampleSong()
        val prev = previousStablePlayback()

        val titleFirst = HomeTrackMetadataResolver.resolve(
            playerPackage = "com.netease.cloudmusic",
            rawTitle = "故事的小黄花",
            rawArtist = "晴天 - 周杰伦",
            sessionDurationMs = 269_000L,
            coverUnchanged = true,
            candidateSong = song,
            previousPlayback = prev,
        )
        assertSame(song, titleFirst.matchedSong)
        assertEquals("晴天", titleFirst.title)
        assertEquals("周杰伦", titleFirst.artist)
        assertTrue(titleFirst.isLyricTitleMutation)

        val tightHyphen = HomeTrackMetadataResolver.resolve(
            playerPackage = "com.netease.cloudmusic",
            rawTitle = "从出生那年就飘着",
            rawArtist = "晴天-周杰伦",
            sessionDurationMs = 269_000L,
            coverUnchanged = true,
            candidateSong = song,
            previousPlayback = prev,
        )
        assertSame(song, tightHyphen.matchedSong)
        assertEquals("晴天", tightHyphen.title)
        assertEquals("周杰伦", tightHyphen.artist)
        assertTrue(tightHyphen.isLyricTitleMutation)

        val artistFirst = HomeTrackMetadataResolver.resolve(
            playerPackage = "com.netease.cloudmusic",
            rawTitle = "从出生那年就飘着",
            rawArtist = "周杰伦 - 晴天",
            sessionDurationMs = 269_000L,
            coverUnchanged = true,
            candidateSong = song,
            previousPlayback = prev,
        )
        assertSame(song, artistFirst.matchedSong)
        assertEquals("晴天", artistFirst.title)
        assertEquals("周杰伦", artistFirst.artist)
        assertTrue(artistFirst.isLyricTitleMutation)
    }

    @Test
    fun lyricInTitleWithPlainArtistStillMatchesCandidateSongLyricsIncludingWordOnlyLines() {
        val song = sampleSong()
        val prev = previousStablePlayback()

        val lineTextMatch = HomeTrackMetadataResolver.resolve(
            playerPackage = "com.netease.cloudmusic",
            rawTitle = "故事的小黄花",
            rawArtist = "周杰伦",
            sessionDurationMs = 269_000L,
            coverUnchanged = true,
            candidateSong = song,
            previousPlayback = prev,
        )
        assertSame(song, lineTextMatch.matchedSong)
        assertEquals("晴天", lineTextMatch.title)
        assertEquals("周杰伦", lineTextMatch.artist)
        assertTrue(lineTextMatch.isLyricTitleMutation)

        val wordOnlyMatch = HomeTrackMetadataResolver.resolve(
            playerPackage = "com.netease.cloudmusic",
            rawTitle = "童年的荡秋千",
            rawArtist = "周杰伦",
            sessionDurationMs = 269_000L,
            coverUnchanged = true,
            candidateSong = song,
            previousPlayback = prev,
        )
        assertSame(song, wordOnlyMatch.matchedSong)
        assertEquals("晴天", wordOnlyMatch.title)
        assertTrue(wordOnlyMatch.isLyricTitleMutation)
    }

    @Test
    fun blankTitleBeforeFirstLyricPreservesSongIdentityAndFallsBackCleanly() {
        val song = sampleSong()
        val prev = previousStablePlayback()

        val withCandidate = HomeTrackMetadataResolver.resolve(
            playerPackage = "com.netease.cloudmusic",
            rawTitle = "",
            rawArtist = "晴天-周杰伦",
            sessionDurationMs = 269_000L,
            coverUnchanged = true,
            candidateSong = song,
            previousPlayback = prev,
        )
        assertSame(song, withCandidate.matchedSong)
        assertEquals("晴天", withCandidate.title)
        assertEquals("周杰伦", withCandidate.artist)
        assertTrue(withCandidate.isLyricTitleMutation)

        val coldStartComposite = HomeTrackMetadataResolver.resolve(
            playerPackage = "com.netease.cloudmusic",
            rawTitle = " ",
            rawArtist = "稻香 - 周杰伦",
            sessionDurationMs = 223_000L,
            coverUnchanged = false,
            candidateSong = null,
            previousPlayback = HomePlayback(),
        )
        assertNull(coldStartComposite.matchedSong)
        assertEquals("稻香", coldStartComposite.title)
        assertTrue(coldStartComposite.isLyricTitleMutation)
    }

    @Test
    fun withoutCandidateSongCompositeArtistProtectsPreviousStableTrackButAllowsRealSkip() {
        val prev = previousStablePlayback()

        val lyricLineWithoutProvider = HomeTrackMetadataResolver.resolve(
            playerPackage = "com.netease.cloudmusic",
            rawTitle = "故事的小黄花",
            rawArtist = "晴天-周杰伦",
            sessionDurationMs = 269_000L,
            coverUnchanged = true,
            candidateSong = null,
            previousPlayback = prev,
        )
        assertEquals("晴天", lyricLineWithoutProvider.title)
        assertEquals("周杰伦", lyricLineWithoutProvider.artist)
        assertTrue(lyricLineWithoutProvider.isLyricTitleMutation)

        val realTrackSwitch = HomeTrackMetadataResolver.resolve(
            playerPackage = "com.netease.cloudmusic",
            rawTitle = "七里香",
            rawArtist = "周杰伦",
            sessionDurationMs = 299_000L,
            coverUnchanged = false,
            candidateSong = sampleSong(),
            previousPlayback = prev,
        )
        assertNull(realTrackSwitch.matchedSong)
        assertEquals("七里香", realTrackSwitch.title)
        assertEquals("周杰伦", realTrackSwitch.artist)
        assertFalse(realTrackSwitch.isLyricTitleMutation)
    }

    @Test
    fun withoutCandidateSongPreservesTrackAcrossTitleOnlyPipeCombinedAndBlankFormats() {
        val prev = previousStablePlayback()

        val titleOnlyArtist = HomeTrackMetadataResolver.resolve(
            playerPackage = "com.netease.cloudmusic",
            rawTitle = "故事的小黄花",
            rawArtist = "晴天",
            sessionDurationMs = 269_000L,
            coverUnchanged = true,
            candidateSong = null,
            previousPlayback = prev,
        )
        assertEquals("晴天", titleOnlyArtist.title)
        assertEquals("周杰伦", titleOnlyArtist.artist)
        assertTrue(titleOnlyArtist.isLyricTitleMutation)

        val titleAlbumArtist = HomeTrackMetadataResolver.resolve(
            playerPackage = "com.netease.cloudmusic",
            rawTitle = "从出生那年就飘着",
            rawArtist = "晴天 - 叶惠美",
            sessionDurationMs = 269_000L,
            coverUnchanged = true,
            candidateSong = null,
            previousPlayback = prev,
        )
        assertEquals("晴天", titleAlbumArtist.title)
        assertEquals("周杰伦", titleAlbumArtist.artist)
        assertTrue(titleAlbumArtist.isLyricTitleMutation)

        val pipeArtist = HomeTrackMetadataResolver.resolve(
            playerPackage = "com.kugou.android",
            rawTitle = "故事的小黄花",
            rawArtist = "晴天 | 周杰伦",
            sessionDurationMs = 269_000L,
            coverUnchanged = true,
            candidateSong = null,
            previousPlayback = prev.copy(playerPackage = "com.kugou.android"),
        )
        assertEquals("晴天", pipeArtist.title)
        assertEquals("周杰伦", pipeArtist.artist)
        assertTrue(pipeArtist.isLyricTitleMutation)

        val combinedTitle = HomeTrackMetadataResolver.resolve(
            playerPackage = "cn.kuwo.player",
            rawTitle = "晴天 - 周杰伦",
            rawArtist = "",
            sessionDurationMs = 269_000L,
            coverUnchanged = true,
            candidateSong = null,
            previousPlayback = prev.copy(playerPackage = "cn.kuwo.player"),
        )
        assertEquals("晴天", combinedTitle.title)
        assertEquals("周杰伦", combinedTitle.artist)
        assertTrue(combinedTitle.isLyricTitleMutation)

        val blankTitleWithTitleArtist = HomeTrackMetadataResolver.resolve(
            playerPackage = "com.netease.cloudmusic",
            rawTitle = "",
            rawArtist = "晴天",
            sessionDurationMs = 269_000L,
            coverUnchanged = false,
            candidateSong = null,
            previousPlayback = prev,
        )
        assertEquals("晴天", blankTitleWithTitleArtist.title)
        assertEquals("周杰伦", blankTitleWithTitleArtist.artist)
        assertTrue(blankTitleWithTitleArtist.isLyricTitleMutation)

        val realSkipWithDifferentDuration = HomeTrackMetadataResolver.resolve(
            playerPackage = "com.netease.cloudmusic",
            rawTitle = "七里香",
            rawArtist = "晴天",
            sessionDurationMs = 180_000L,
            coverUnchanged = false,
            candidateSong = null,
            previousPlayback = prev,
        )
        assertEquals("七里香", realSkipWithDifferentDuration.title)
        assertFalse(realSkipWithDifferentDuration.isLyricTitleMutation)
    }

    @Test
    fun nextArtistNamedLikePreviousTitleWithChangedCoverAndSubstringTitleNextTrackAreRealChanges() {
        val queenPrev = HomePlayback(
            title = "Queen",
            artist = "Perfume Genius",
            playerPackage = "com.netease.cloudmusic",
            playing = true,
            mediaAvailable = true,
            durationMs = 200_000L,
        )
        val queenNextTrack = HomeTrackMetadataResolver.resolve(
            playerPackage = "com.netease.cloudmusic",
            rawTitle = "Bohemian Rhapsody",
            rawArtist = "Queen",
            sessionDurationMs = 201_500L,
            coverUnchanged = false,
            candidateSong = null,
            previousPlayback = queenPrev,
        )
        assertEquals("Bohemian Rhapsody", queenNextTrack.title)
        assertEquals("Queen", queenNextTrack.artist)
        assertFalse(queenNextTrack.isLyricTitleMutation)

        val substringSong = Song(
            id = "song-a",
            name = "Song A",
            artist = "Artist",
            duration = 200_000L,
            lyrics = listOf(RichLyricLine(begin = 10_000L, end = 14_000L, text = "I will always love you")),
        )
        val substringNextTrack = HomeTrackMetadataResolver.resolve(
            playerPackage = "com.netease.cloudmusic",
            rawTitle = "Love",
            rawArtist = "Artist",
            sessionDurationMs = 200_000L,
            coverUnchanged = false,
            candidateSong = substringSong,
            previousPlayback = queenPrev.copy(title = "Song A", artist = "Artist"),
        )
        assertNull(substringNextTrack.matchedSong)
        assertEquals("Love", substringNextTrack.title)
        assertFalse(substringNextTrack.isLyricTitleMutation)
    }

    @Test
    fun truncatedAndBilingualLiveLyricsMatchCurrentSongWhileShortWordsDoNot() {
        val bilingualSong = Song(
            id = "song-bilingual",
            name = "悬崖",
            artist = "歌手甲",
            duration = 230_000L,
            lyrics = listOf(
                RichLyricLine(
                    begin = 10_000L,
                    end = 15_000L,
                    text = "就算生活把我推向孤单的悬崖",
                    translation = "Even if life pushes me off the cliff",
                ),
            ),
        )
        val previous = HomePlayback(
            mediaAvailable = true,
            playerPackage = "com.netease.cloudmusic",
            title = "悬崖",
            artist = "歌手甲",
            durationMs = 230_000L,
        )

        val truncated = HomeTrackMetadataResolver.resolve(
            playerPackage = "com.netease.cloudmusic",
            rawTitle = "就算生活把我推向孤",
            rawArtist = "悬崖",
            sessionDurationMs = 230_000L,
            coverUnchanged = false,
            candidateSong = bilingualSong,
            previousPlayback = previous,
        )
        assertSame(bilingualSong, truncated.matchedSong)
        assertEquals("悬崖", truncated.title)
        assertTrue(truncated.isLyricTitleMutation)

        val concatenated = HomeTrackMetadataResolver.resolve(
            playerPackage = "com.netease.cloudmusic",
            rawTitle = "就算生活把我推向孤单的悬崖 Even if life pushes me",
            rawArtist = "悬崖",
            sessionDurationMs = 230_000L,
            coverUnchanged = false,
            candidateSong = bilingualSong,
            previousPlayback = previous,
        )
        assertSame(bilingualSong, concatenated.matchedSong)
        assertTrue(concatenated.isLyricTitleMutation)
    }
}
