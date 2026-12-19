package com.naivety.zhicolor.lyrics

import io.github.proify.lyricon.lyric.model.RichLyricLine
import io.github.proify.lyricon.lyric.model.Song
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LyricSourceIdentityPolicyTest {
    private val song=Song(name="Old Song",artist="Artist",lyrics=listOf(
        RichLyricLine(begin=1_000L,end=2_000L,text="old words")))

    @Test fun cachedTimedSongIsUnavailableForNextSessionTrack() {
        assertFalse(LyricSourceIdentityPolicy.timedPayloadAvailable(song,"encoded","Next Song","Artist"))
        assertTrue(LyricSourceIdentityPolicy.timedPayloadAvailable(song,"encoded","Old Song","Artist"))
    }
    @Test fun netEaseLiveLyricInTitleKeepsTimedPayloadAvailableAndRejectsRealChanges() {
        val netEaseSong=Song(
            name="读心术",
            artist="卓文萱",
            lyrics=listOf(
                RichLyricLine(begin=10_000L,end=14_000L,text="仿佛我只须轻轻地闭上眼",translation="Just closing my eyes")))
        assertTrue(LyricSourceIdentityPolicy.timedPayloadAvailable(
            netEaseSong,"encoded","仿佛我只须轻轻地闭上眼","读心术"))
        assertTrue(LyricSourceIdentityPolicy.timedPayloadAvailable(
            netEaseSong,"encoded","仿佛我只须轻轻地闭上眼","读心术 - 卓文萱"))
        assertTrue(LyricSourceIdentityPolicy.timedPayloadAvailable(
            netEaseSong,"encoded","仿佛我只须轻轻地闭上眼","卓文萱"))
        assertFalse(LyricSourceIdentityPolicy.timedPayloadAvailable(
            netEaseSong,"encoded","阴天","莫文蔚"))
        assertTrue(LyricSourceIdentityPolicy.timedPayloadAvailable(
            netEaseSong,"encoded","仿佛我只须轻轻地闭上眼","读心术 | 卓文萱"))
        assertTrue(LyricSourceIdentityPolicy.timedPayloadAvailable(
            netEaseSong,"encoded","读心术 - 卓文萱","卓文萱"))
        assertTrue(LyricSourceIdentityPolicy.timedPayloadAvailable(
            netEaseSong,"encoded","","读心术"))
    }
    @Test fun selfTitledSongAcceptsOwnLyricLineAndRejectsDifferentTrackAndSwappedNumericArtist() {
        val selfTitled=Song(
            name="Bad Company",
            artist="Bad Company",
            lyrics=listOf(RichLyricLine(begin=10_000L,end=13_000L,text="Company always on the run")))
        assertTrue(LyricSourceIdentityPolicy.timedPayloadAvailable(
            selfTitled,"encoded","Company always on the run","Bad Company","Bad Company"))
        assertFalse(LyricSourceIdentityPolicy.timedPayloadAvailable(
            selfTitled,"encoded","Feel Like Makin' Love","Bad Company","Bad Company"))
        val numericArtistSong=Song(
            name="Song",
            artist="1975",
            lyrics=listOf(RichLyricLine(begin=1_000L,end=2_000L,text="ordinary lyric")))
        assertFalse(LyriconPayloadEncoder.matches(numericArtistSong,"1975","Song"))

        val substringSong=Song(
            name="Song A",
            artist="Artist",
            lyrics=listOf(RichLyricLine(begin=1_000L,end=2_000L,text="I will always love you")))
        assertFalse(LyriconPayloadEncoder.matches(substringSong,"Love","Artist"))
        assertTrue(LyriconPayloadEncoder.matches(substringSong,"I will always love you!","Artist"))

        val queenPrev=Song(
            name="Queen",
            artist="Perfume Genius",
            lyrics=listOf(RichLyricLine(begin=1_000L,end=2_000L,text="No family is safe")))
        assertFalse(LyriconPayloadEncoder.matches(queenPrev,"Bohemian Rhapsody","Queen"))
    }
    @Test fun incompleteMetadataAndMissingEncodingDoNotClaimAvailability() {
        assertFalse(LyricSourceIdentityPolicy.timedPayloadAvailable(song,"encoded",null,null))
        assertFalse(LyricSourceIdentityPolicy.timedPayloadAvailable(song,null,"Old Song","Artist"))
        assertFalse(LyricSourceIdentityPolicy.timedPayloadAvailable(song,"encoded","Old Song","Other Artist"))
    }
    @Test fun trackKeyIncludesTitleEvenWhenPlayerReusesMediaId() {
        val old=track("Old Song")
        val next=track("Next Song")
        assertNotEquals(old,next)
        val window=LyricTextWindow()
        window.accept("old words",old)
        assertFalse(window.available(next))
        assertNull(window.encode("Next Song","Artist",next))
        assertTrue(window.available(old))
    }
    @Test fun metadataChangeDiscardsOldTextRowsBeforeNewTextArrives() {
        val window=LyricTextWindow()
        window.accept("old words",track("Old Song"))
        window.retainOnlyTrack(track("Next Song"))
        assertFalse(window.available(track("Old Song")))
        assertFalse(window.available(track("Next Song")))
    }
    @Test fun firstEventForNextTrackStartsFreshWindow() {
        val window=LyricTextWindow()
        window.accept("old words",track("Old Song"))
        window.accept("new words\n新翻译",track("Next Song"))
        val json=JSONObject(window.encode("Next Song","Artist",track("Next Song"))!!)
        assertEquals(0,json.getInt("currentLine"))
        assertFalse(json.getString("lyric").contains("old words"))
        assertTrue(json.getString("translationLyric").contains("新翻译"))
    }
    @Test fun eventWithoutSessionIdentityDoesNotKeepAnUnboundWindow() {
        val window=LyricTextWindow()
        window.accept("old words",track("Old Song"))
        window.accept("unbound words","")
        assertFalse(window.available(track("Old Song")))
        assertNull(window.encode("Next Song","Artist",track("Next Song")))
    }
    private fun track(title:String)=LyricSourceIdentityPolicy.trackKey(
        "com.apple.android.music","reused-media-id",title,"Artist",100_000L)

    @Test fun truncatedAndBilingualLiveLyricsMatchTimedSongWhileShortWordsFail() {
        val bilingual=Song(
            name="悬崖",
            artist="歌手甲",
            lyrics=listOf(
                RichLyricLine(
                    begin=10_000L,
                    end=15_000L,
                    text="就算生活把我推向孤单的悬崖",
                    translation="Even if life pushes me off the cliff",
                ),
            ),
        )
        assertTrue(LyricSourceIdentityPolicy.timedPayloadAvailable(
            bilingual, "encoded", "就算生活把我推向孤", "悬崖"))
        assertTrue(LyricSourceIdentityPolicy.timedPayloadAvailable(
            bilingual, "encoded", "就算生活把我推向孤单的悬崖 Even if life", "悬崖"))

        val shortSong=Song(
            name="Song A",
            artist="Artist",
            lyrics=listOf(RichLyricLine(begin=10_000L, end=14_000L, text="I will always love you")),
        )
        assertFalse(LyricSourceIdentityPolicy.timedPayloadAvailable(shortSong, "encoded", "Love", "Artist"))
    }

    @Test fun contaminatedNetEaseSongMatchesPreIntroPauseAndResumesCanonicalIdentity() {
        val player = "com.netease.cloudmusic"
        val contaminatedSong = Song(
            id = "64638",
            name = "作词: 何启弘",
            artist = "圣诞结",
            duration = 285_000L,
            lyrics = listOf(
                RichLyricLine(begin = 1_000L, end = 4_000L, text = "作词 : 何启弘"),
                RichLyricLine(begin = 18_000L, end = 22_000L, text = "心碎的像街上的纸屑"),
            ),
        )

        assertTrue(LyricSourceIdentityPolicy.timedPayloadAvailable(
            contaminatedSong, "encoded", "圣诞结", "陈奕迅", null, "64638", 285_000L))
        assertTrue(LyricSourceIdentityPolicy.timedPayloadAvailable(
            contaminatedSong, "encoded", "圣诞结", "陈奕迅", null, "https://music.163.com/song?id=64638", 285_000L))
        assertTrue(LyricSourceIdentityPolicy.timedPayloadAvailable(
            contaminatedSong, "encoded", "圣诞结", "陈奕迅", null, "netease:64638", 285_000L))
        assertTrue(LyricSourceIdentityPolicy.timedPayloadAvailable(
            contaminatedSong, "encoded", "圣诞结", "陈奕迅", null, null, 0L))

        val blankNameContaminated = contaminatedSong.copy(name = "")
        assertTrue(LyricSourceIdentityPolicy.timedPayloadAvailable(
            blankNameContaminated, "encoded", "圣诞结", "陈奕迅", null, "64638", 285_000L))
        assertFalse(LyricSourceIdentityPolicy.timedPayloadAvailable(
            blankNameContaminated, "encoded", "圣诞结", "陈奕迅", null, null, 0L))
        assertFalse(LyricSourceIdentityPolicy.timedPayloadAvailable(
            blankNameContaminated, "encoded", "浮夸", "陈奕迅", null, "64638", 285_000L))

        val compositeArtistContaminated = contaminatedSong.copy(artist = "圣诞结 - 陈奕迅")
        assertTrue(LyricSourceIdentityPolicy.timedPayloadAvailable(
            compositeArtistContaminated, "encoded", "圣诞结", "陈奕迅"))
        assertFalse(LyricSourceIdentityPolicy.timedPayloadAvailable(
            compositeArtistContaminated, "encoded", "圣诞结", "其他歌手"))

        assertFalse(LyricSourceIdentityPolicy.timedPayloadAvailable(
            contaminatedSong, "encoded", "圣诞结", "陈奕迅", null, "99999", 285_000L))
        assertFalse(LyricSourceIdentityPolicy.timedPayloadAvailable(
            contaminatedSong, "encoded", "圣诞结", "陈奕迅", null, "64638", 180_000L))

        val cleanSongReusedId = Song(
            id = "reused",
            name = "Old Song",
            artist = "Artist",
            lyrics = listOf(RichLyricLine(begin = 1_000L, end = 2_000L, text = "Old Song")),
        )
        assertFalse(LyricSourceIdentityPolicy.timedPayloadAvailable(
            cleanSongReusedId, "encoded", "Next Song", "Artist", null, "reused", 0L))

        val swappedSongInLyrics = Song(
            name = "Song",
            artist = "1975",
            lyrics = listOf(RichLyricLine(begin = 1_000L, end = 2_000L, text = "Song")),
        )
        assertFalse(LyriconPayloadEncoder.matches(swappedSongInLyrics, "1975", "Song"))
        val queenPrevInLyrics = Song(
            name = "Queen",
            artist = "Perfume Genius",
            lyrics = listOf(RichLyricLine(begin = 1_000L, end = 2_000L, text = "Queen")),
        )
        assertFalse(LyriconPayloadEncoder.matches(queenPrevInLyrics, "Bohemian Rhapsody", "Queen"))

        val baseEncoded = LyriconPayloadEncoder.encode(contaminatedSong, player)!!
        val rewritten = LyriconPayloadEncoder.withTrackIdentity(
            baseEncoded, player, contaminatedSong.id, "圣诞结", "陈奕迅")
        val rewrittenJson = JSONObject(rewritten)
        assertEquals("圣诞结", rewrittenJson.getString("songName"))
        assertEquals("陈奕迅", rewrittenJson.getString("artist"))
        assertEquals("$player|64638|圣诞结|陈奕迅", rewrittenJson.getString("trackKey"))
        assertSame(
            rewritten,
            LyriconPayloadEncoder.withTrackIdentity(
                rewritten, player, contaminatedSong.id, "圣诞结", "陈奕迅"))

        val initialKey = LyricSourceIdentityPolicy.trackKey(
            player, "64638", "作词: 何启弘", "圣诞结", 285_000L)
        val paused = LyricSourceIdentityPolicy.resolveEffectiveIdentity(
            player = player,
            currentSong = contaminatedSong,
            previousPlayer = player,
            previousSong = contaminatedSong,
            previousTitle = "作词: 何启弘",
            previousArtist = "圣诞结",
            previousTrackKey = initialKey,
            previousMediaId = "64638",
            previousDurationMs = 285_000L,
            rawTitle = "圣诞结",
            rawArtist = "陈奕迅",
            rawAlbum = null,
            rawMediaId = null,
            rawDurationMs = 0L,
            sessionLyricMutation = false,
        )
        assertTrue(paused.stableMatched)
        assertTrue(paused.contaminatedMatched)
        assertFalse(paused.switchedTrack)
        assertEquals("圣诞结", paused.title)
        assertEquals("陈奕迅", paused.artist)

        val preIntro = LyricSourceIdentityPolicy.resolveEffectiveIdentity(
            player = player,
            currentSong = contaminatedSong,
            previousPlayer = player,
            previousSong = contaminatedSong,
            previousTitle = paused.title,
            previousArtist = paused.artist,
            previousTrackKey = paused.trackKey,
            previousMediaId = "64638",
            previousDurationMs = 285_000L,
            rawTitle = "圣诞结",
            rawArtist = "陈奕迅",
            rawAlbum = null,
            rawMediaId = "64638",
            rawDurationMs = 285_000L,
            sessionLyricMutation = false,
        )
        assertEquals(paused.trackKey, preIntro.trackKey)
        assertFalse(preIntro.switchedTrack)

        val resumedLiveLyric = LyricSourceIdentityPolicy.resolveEffectiveIdentity(
            player = player,
            currentSong = contaminatedSong,
            previousPlayer = player,
            previousSong = contaminatedSong,
            previousTitle = preIntro.title,
            previousArtist = preIntro.artist,
            previousTrackKey = preIntro.trackKey,
            previousMediaId = "64638",
            previousDurationMs = 285_000L,
            rawTitle = "心碎的像街上的纸屑",
            rawArtist = "圣诞结",
            rawAlbum = null,
            rawMediaId = "64638",
            rawDurationMs = 285_000L,
            sessionLyricMutation = false,
        )
        assertTrue(resumedLiveLyric.stableMatched)
        assertEquals("圣诞结", resumedLiveLyric.title)
        assertEquals("陈奕迅", resumedLiveLyric.artist)
        assertEquals(preIntro.trackKey, resumedLiveLyric.trackKey)
        assertFalse(resumedLiveLyric.switchedTrack)

        val nextTrack = LyricSourceIdentityPolicy.resolveEffectiveIdentity(
            player = player,
            currentSong = contaminatedSong,
            previousPlayer = player,
            previousSong = contaminatedSong,
            previousTitle = resumedLiveLyric.title,
            previousArtist = resumedLiveLyric.artist,
            previousTrackKey = resumedLiveLyric.trackKey,
            previousMediaId = "64638",
            previousDurationMs = 285_000L,
            rawTitle = "浮夸",
            rawArtist = "陈奕迅",
            rawAlbum = null,
            rawMediaId = "65528",
            rawDurationMs = 282_000L,
            sessionLyricMutation = false,
        )
        assertFalse(nextTrack.stableMatched)
        assertTrue(nextTrack.switchedTrack)
    }
}
