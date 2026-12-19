package com.naivety.zhicolor.bridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class LyricInfoTrackMatcherTest {
    @Test
    public void rawTrackHintMismatchMakesPayloadStale() throws Exception {
        LyricInfoContract.Payload payload = payload(
                "Instrumental Gap",
                "Artist B",
                "",
                "[ti:Previous Song]\n[ar:Artist A]\n[00:00]old line");

        assertFalse(LyricInfoTrackMatcher.payloadMatchesTrack(
                payload,
                "Instrumental Gap",
                "Artist B"));
    }

    @Test
    public void nativePayloadUsesOriginalTrackKeyAfterDisplayCleanup() {
        String originalKey = TrackIdentity.buildKey("Song (Live)", "Artist feat. Guest");
        LyricInfoContract.Payload payload = new LyricInfoContract.Payload(
                "Song",
                "Artist",
                "Album",
                "id",
                "[00:00]line",
                "[00:00]line",
                "",
                "native-test",
                originalKey,
                1L,
                "test");

        assertTrue(LyricInfoTrackMatcher.payloadMatchesTrack(
                payload,
                "Song (Live)",
                "Artist feat. Guest"));
    }

    @Test
    public void providerCoreStableTrackKeyMatchesItsSystemUiTitleAndArtist() {
        LyricInfoContract.Payload payload = new LyricInfoContract.Payload(
                "I Knew It, I Knew You (Piano Version)",
                "Taylor Swift",
                "",
                "",
                "[00:00]line",
                "[00:00]line",
                "",
                "com.lxwalnut.music.mobile",
                "noid|i knew it, i knew you (piano version)|taylor swift|190",
                4L,
                "com.lxwalnut.music.mobile-v5");

        assertTrue(LyricInfoTrackMatcher.payloadMatchesTrack(
                payload,
                "I Knew It, I Knew You (Piano Version)",
                "Taylor Swift"));
        assertFalse(LyricInfoTrackMatcher.payloadMatchesTrack(
                payload,
                "I Knew It, I Knew You (Acoustic Version)",
                "Taylor Swift"));
    }

    @Test
    public void matchingStableKeyWinsOverDashedFirstLyric() {
        LyricInfoContract.Payload payload = new LyricInfoContract.Payload(
                "Song", "Artist", "", "", "[00:01]A - B", "[00:01]A - B", "",
                "provider", "id|song|artist|180", 7L, "provider-v5");

        assertTrue(LyricInfoTrackMatcher.payloadMatchesTrack(payload, "Song", "Artist"));
    }

    @Test
    public void identitylessPayloadDoesNotMatchArbitraryTrack() {
        LyricInfoContract.Payload payload = payload("", "", "", "[00:01]old line");

        assertFalse(LyricInfoTrackMatcher.payloadMatchesTrack(payload, "New Song", "Artist"));
    }

    @Test
    public void lyriconPlayerKeyMatchesTitleAndArtistAndRejectsOtherTracks() {
        LyricInfoContract.Payload payload = lyriconPayload("123", "Song", "Artist");

        assertTrue(LyricInfoTrackMatcher.payloadMatchesTrack(payload, "Song", "Artist"));
        assertFalse(LyricInfoTrackMatcher.payloadMatchesTrack(payload, "Other Song", "Artist"));
        assertFalse(LyricInfoTrackMatcher.payloadMatchesTrack(payload, "Song", "Other Artist"));
    }

    @Test
    public void lyriconNumericArtistIsNotInterpretedAsProviderDuration() {
        LyricInfoContract.Payload payload = lyriconPayload("", "Song", "1975");

        assertTrue(LyricInfoTrackMatcher.payloadMatchesTrack(payload, "Song", "1975"));
        assertFalse(LyricInfoTrackMatcher.payloadMatchesTrack(payload, "1975", "Song"));
    }

    @Test
    public void lyriconKeyPreservesLiteralPipesInSongFields() {
        LyricInfoContract.Payload payload = lyriconPayload("id|part", "Song | Title", "A | B");

        assertTrue(LyricInfoTrackMatcher.payloadMatchesTrack(payload, "Song | Title", "A | B"));
        assertFalse(LyricInfoTrackMatcher.payloadMatchesTrack(payload, "Song", "A | B"));
        assertFalse(LyricInfoTrackMatcher.payloadMatchesTrack(payload, "Song | Title", "Other"));
    }

    @Test
    public void lyriconStableKeyStillRejectsMismatchedPayloadNames() {
        LyricInfoContract.Payload payload = new LyricInfoContract.Payload(
                "New Song", "Artist", "", "123", "[00:01]line", "[00:01]line", "",
                "lyricon", "com.apple.android.music|123|Previous Song|Artist", 0L, "lyricon");

        assertFalse(LyricInfoTrackMatcher.payloadMatchesTrack(payload, "New Song", "Artist"));
        assertTrue(LyricInfoTrackMatcher.payloadMatchesTrack(payload, "Previous Song", "Artist"));
    }

    @Test
    public void netEaseCompositeArtistLiveLyricInTitleMatchesPayloadAndDetectsMutation() {
        LyricInfoContract.Payload payload = netEasePayload(
                "读心术",
                "卓文萱",
                "[00:10.00]仿佛我只须轻轻地闭上眼\n",
                "[00:10.00]Just closing my eyes\n");

        assertTrue(LyricInfoTrackMatcher.payloadMatchesTrack(
                payload, "仿佛我只须轻轻地闭上眼", "读心术 - 卓文萱"));
        assertTrue(LyricInfoTrackMatcher.isLiveLyricInTitleMutation(
                payload, null, "读心术", "卓文萱", "仿佛我只须轻轻地闭上眼", "读心术 - 卓文萱"));
        assertTrue(LyricInfoTrackMatcher.isLiveLyricInTitleMutation(
                null,
                null,
                "Lonely (Remastered)",
                "NANA DARKMAN/Booya Family",
                "I'm lonely, lonely, lonely",
                "Lonely (Remastered) - NANA DARKMAN/Booya Family"));
    }

    @Test
    public void netEaseTitleOnlyOrTitleAlbumArtistLiveLyricInTitleMatchesAndDetectsMutation() {
        LyricInfoContract.Payload payload = netEasePayload(
                "读心术",
                "卓文萱",
                "[00:10.00]仿佛我只须轻轻地闭上眼\n[00:14.00]就能感受你说的爱我\n",
                "");

        assertTrue(LyricInfoTrackMatcher.payloadMatchesTrack(
                payload, "仿佛我只须轻轻地闭上眼", "读心术"));
        assertTrue(LyricInfoTrackMatcher.payloadMatchesTrack(
                payload, "就能感受你说的爱我", "读心术 - 幸福氧气"));
        assertTrue(LyricInfoTrackMatcher.isLiveLyricInTitleMutation(
                payload, null, "读心术", "卓文萱", "仿佛我只须轻轻地闭上眼", "读心术"));
    }

    @Test
    public void sameArtistLiveLyricInTitleRequiresLyricLineMatch() {
        LyricInfoContract.Payload payload = netEasePayload(
                "读心术",
                "卓文萱",
                "[00:10.00]仿佛我只须轻轻地闭上眼\n",
                "[00:10.00]像能够透视你心理的猫眼\n");

        assertTrue(LyricInfoTrackMatcher.payloadMatchesTrack(
                payload, "仿佛我只须轻轻地闭上眼", "卓文萱"));
        assertTrue(LyricInfoTrackMatcher.payloadMatchesTrack(
                payload, "像能够透视你心理的猫眼", "卓文萱"));
        assertTrue(LyricInfoTrackMatcher.isLiveLyricInTitleMutation(
                payload, null, "读心术", "卓文萱", "仿佛我只须轻轻地闭上眼", "卓文萱"));
        assertFalse(LyricInfoTrackMatcher.payloadMatchesTrack(
                payload, "梁山伯与茱丽叶", "卓文萱"));
        assertFalse(LyricInfoTrackMatcher.isLiveLyricInTitleMutation(
                payload, null, "读心术", "卓文萱", "梁山伯与茱丽叶", "卓文萱"));
    }

    @Test
    public void selfTitledSongRejectsDifferentTrackBySameArtist() {
        LyricInfoContract.Payload selfTitled = netEasePayload(
                "Bad Company",
                "Bad Company",
                "[00:10.00]Company always on the run\n",
                "");

        assertFalse(LyricInfoTrackMatcher.payloadMatchesTrack(
                selfTitled, "Feel Like Makin' Love", "Bad Company"));
        assertFalse(LyricInfoTrackMatcher.isLiveLyricInTitleMutation(
                selfTitled, null, "Bad Company", "Bad Company", "Feel Like Makin' Love", "Bad Company"));
        assertTrue(LyricInfoTrackMatcher.payloadMatchesTrack(
                selfTitled, "Company always on the run", "Bad Company"));
        assertTrue(LyricInfoTrackMatcher.isLiveLyricInTitleMutation(
                selfTitled, null, "Bad Company", "Bad Company", "Company always on the run", "Bad Company"));
    }

    @Test
    public void realTrackChangeAndNormalTrackIdentityBehavePredictably() {
        LyricInfoContract.Payload payload = netEasePayload(
                "读心术",
                "卓文萱",
                "[00:10.00]仿佛我只须轻轻地闭上眼\n",
                "");

        assertFalse(LyricInfoTrackMatcher.payloadMatchesTrack(payload, "阴天", "莫文蔚"));
        assertFalse(LyricInfoTrackMatcher.isLiveLyricInTitleMutation(
                payload, null, "读心术", "卓文萱", "阴天", "莫文蔚"));
        assertTrue(LyricInfoTrackMatcher.payloadMatchesTrack(payload, "读心术", "卓文萱"));
        assertFalse(LyricInfoTrackMatcher.isLiveLyricInTitleMutation(
                payload, null, "读心术", "卓文萱", "读心术", "卓文萱"));
    }

    @Test
    public void pipeSeparatedAndCombinedTitlesAndBlankTitleWithTitleOnlyArtistMatchAcrossPlayers() {
        LyricInfoContract.Payload qingTian = netEasePayload(
                "晴天",
                "周杰伦",
                "[00:10.00]故事的小黄花\n",
                "");

        assertTrue(LyricInfoTrackMatcher.payloadMatchesTrack(
                qingTian, "故事的小黄花", "晴天 | 周杰伦"));
        assertTrue(LyricInfoTrackMatcher.isLiveLyricInTitleMutation(
                qingTian, null, "晴天", "周杰伦", "故事的小黄花", "晴天 | 周杰伦"));
        assertTrue(LyricInfoTrackMatcher.payloadMatchesTrack(
                qingTian, "晴天 - 周杰伦", "周杰伦"));
        assertTrue(LyricInfoTrackMatcher.payloadMatchesTrack(
                qingTian, "晴天 | 周杰伦", ""));
        assertTrue(LyricInfoTrackMatcher.isLiveLyricInTitleMutation(
                qingTian, null, "晴天", "周杰伦", "晴天 - 周杰伦", ""));
        assertTrue(HomeCardLyricBridge.doesSongMatchTrack("读心术", "卓文萱", "", "读心术"));
        assertTrue(HomeCardLyricBridge.doesSongMatchTrack("读心术", "卓文萱", "\u200B", "读心术 - 幸福氧气"));
        assertFalse(HomeCardLyricBridge.doesSongMatchTrack("七里香", "周杰伦", "", "晴天"));
    }

    @Test
    public void artistCarryingOnlyTheTitleNeedsALyricLineOfTheBoundTrack() {
        // "Title in the artist field" alone also describes the next track by an artist named like
        // the previous title, so it is accepted only with a lyric line of the bound track.
        assertFalse(LyricInfoTrackMatcher.isLiveLyricInTitleMutation(
                null, null, "阴天", "莫文蔚", "当所有思绪都一点一点沉淀", "阴天"));
        assertFalse(LyricInfoTrackMatcher.isLiveLyricInTitleMutation(
                null,
                null,
                "Lonely (Remastered)",
                "NANA DARKMAN/Booya Family",
                "I'm lonely, lonely, lonely",
                "Lonely (Remastered)"));
        LyricInfoContract.Payload yinTian = netEasePayload(
                "阴天", "莫文蔚", "[00:10.00]当所有思绪都一点一点沉淀\n", "");
        assertTrue(LyricInfoTrackMatcher.isLiveLyricInTitleMutation(
                yinTian, null, "阴天", "莫文蔚", "当所有思绪都一点一点沉淀", "阴天"));
    }

    @Test
    public void sameArtistNextTrackWhoseTitleOccursInsidePreviousLyricsIsATrackChange() {
        LyricInfoContract.Payload previous = netEasePayload(
                "Song A", "Artist", "[00:10.00]I will always love you\n", "");

        assertFalse(LyricInfoTrackMatcher.payloadMatchesTrack(previous, "Love", "Artist"));
        assertFalse(LyricInfoTrackMatcher.isLiveLyricInTitleMutation(
                previous, null, "Song A", "Artist", "Love", "Artist"));
        assertTrue(LyricInfoTrackMatcher.isLiveLyricInTitleMutation(
                previous, null, "Song A", "Artist", "I will always love you!", "Artist"));
    }

    @Test
    public void newPayloadLyricsNeverVouchForThePreviousTrack() {
        LyricInfoContract.Payload previous = netEasePayload(
                "Song A", "Artist", "[00:10.00]Nothing about the next song\n", "");
        LyricInfoContract.Payload incomingWithoutIdentity = new LyricInfoContract.Payload(
                "", "", "", "",
                "[00:10.00]Love story\n", "[00:10.00]Love story\n", "",
                "", "", 0L, "");

        assertEquals(LyricInfoTrackMatcher.LiveLyricIdentity.NONE,
                LyricInfoTrackMatcher.classifyLiveLyricInTitle(
                        previous, incomingWithoutIdentity,
                        "Song A", "Artist", "Love Story", "Artist"));
    }

    @Test
    public void incomingPayloadNamingTheIncomingTitleIsATrackChange() {
        LyricInfoContract.Payload previous = netEasePayload(
                "Song A", "Artist", "[00:10.00]Love story\n", "");
        LyricInfoContract.Payload next = netEasePayload(
                "Love Story", "Artist", "[00:10.00]Love story\n", "");

        assertEquals(LyricInfoTrackMatcher.LiveLyricIdentity.NONE,
                LyricInfoTrackMatcher.classifyLiveLyricInTitle(
                        previous, next, "Song A", "Artist", "Love Story", "Artist"));
    }

    @Test
    public void newTrackStartingInLiveLyricModeTakesTheIdentityOfItsPayload() {
        LyricInfoContract.Payload previous = netEasePayload(
                "读心术", "卓文萱", "[00:10.00]仿佛我只须轻轻地闭上眼\n", "");
        LyricInfoContract.Payload next = netEasePayload(
                "晴天", "周杰伦", "[00:10.00]故事的小黄花\n", "");

        assertEquals(LyricInfoTrackMatcher.LiveLyricIdentity.PAYLOAD_TRACK,
                LyricInfoTrackMatcher.classifyLiveLyricInTitle(
                        previous, next, "读心术", "卓文萱", "故事的小黄花", "晴天 - 周杰伦"));
        assertEquals(LyricInfoTrackMatcher.LiveLyricIdentity.STABLE_TRACK,
                LyricInfoTrackMatcher.classifyLiveLyricInTitle(
                        previous, null, "读心术", "卓文萱", "仿佛我只须轻轻地闭上眼", "读心术 - 卓文萱"));
    }

    @Test
    public void nextArtistNamedLikeThePreviousTitleIsATrackChange() {
        LyricInfoContract.Payload previous = netEasePayload(
                "Queen", "Perfume Genius", "[00:10.00]No family is safe\n", "");

        assertFalse(LyricInfoTrackMatcher.payloadMatchesTrack(
                previous, "Bohemian Rhapsody", "Queen"));
        assertFalse(LyricInfoTrackMatcher.isLiveLyricInTitleMutation(
                previous, null, "Queen", "Perfume Genius", "Bohemian Rhapsody", "Queen"));
        assertFalse(LyricInfoTrackMatcher.isLiveLyricInTitleMutation(
                netEasePayload("Run", "Snow Patrol", "[00:10.00]Light up, light up\n", ""),
                null, "Run", "Snow Patrol", "It's Tricky", "Run-DMC"));
    }

    @Test
    public void mediaIdOrDurationChangeIsAHardTrackChange() {
        assertTrue(LyricInfoTrackMatcher.hasHardIdentityChange("id-1", 240_000L, "id-2", 240_000L));
        assertTrue(LyricInfoTrackMatcher.hasHardIdentityChange("", 240_000L, "", 200_000L));
        assertFalse(LyricInfoTrackMatcher.hasHardIdentityChange("id-1", 240_000L, "id-1", 242_500L));
        assertFalse(LyricInfoTrackMatcher.hasHardIdentityChange("", 0L, "id-2", 200_000L));
        assertFalse(LyricInfoTrackMatcher.hasHardIdentityChange("id-1", 240_000L, "", 0L));
    }

    private static LyricInfoContract.Payload netEasePayload(
            String title,
            String artist,
            String lyric,
            String translation) {
        return new LyricInfoContract.Payload(
                title,
                artist,
                "",
                "ne-id",
                lyric,
                lyric,
                translation,
                "lyricon",
                "com.netease.cloudmusic|ne-id|" + title + '|' + artist,
                0L,
                "lyricon");
    }

    private static LyricInfoContract.Payload lyriconPayload(String id, String title, String artist) {
        return new LyricInfoContract.Payload(title, artist, "", id,
                "[00:01]line", "[00:01]line", "", "lyricon",
                "com.apple.android.music|" + id + '|' + title + '|' + artist, 0L, "lyricon");
    }

    private static LyricInfoContract.Payload payload(
            String title,
            String artist,
            String provider,
            String rawLyric) {
        return new LyricInfoContract.Payload(
                title,
                artist,
                "",
                "",
                rawLyric,
                rawLyric,
                "",
                provider,
                "",
                0L,
                "");
    }

    @Test
    public void truncatedPrefixAndBilingualLiveLyricsMatchWhileShortGenericWordsFail() {
        LyricInfoContract.Payload bilingual = netEasePayload(
                "悬崖",
                "歌手甲",
                "[00:10.00]哪怕再难我也不会放开你的手\n[00:20.00]Always remember us this way",
                "Even if it gets hard I will never let go");

        assertTrue(LyricInfoTrackMatcher.payloadContainsLyricLine(bilingual, "哪怕再难我也不会放"));
        assertTrue(LyricInfoTrackMatcher.payloadContainsLyricLine(bilingual, "Always remember us"));
        assertTrue(LyricInfoTrackMatcher.payloadContainsLyricLine(
                bilingual, "哪怕再难我也不会放开你的手 Even if it gets hard"));

        LyricInfoContract.Payload loveSong = payload("Song A", "Artist", "lyricon", "[00:10.00]I will always love you");
        assertFalse(LyricInfoTrackMatcher.payloadContainsLyricLine(loveSong, "Love"));
    }

    @Test
    public void contaminatedLiveLyricPayloadMatchesCleanPauseAndRejectsSwappedOrWrongArtist() {
        LyricInfoContract.Payload titleOnlyContaminated = netEasePayload(
                "作词: 何启弘",
                "圣诞结",
                "[00:01.00]作词 : 何启弘\n[00:18.00]心碎的像街上的纸屑",
                "");
        assertTrue(LyricInfoTrackMatcher.payloadMatchesTrack(
                titleOnlyContaminated, "圣诞结", "陈奕迅"));

        LyricInfoContract.Payload compositeContaminated = netEasePayload(
                "作词: 何启弘",
                "圣诞结 - 陈奕迅",
                "[00:01.00]作词 : 何启弘\n[00:18.00]心碎的像街上的纸屑",
                "");
        assertTrue(LyricInfoTrackMatcher.payloadMatchesTrack(
                compositeContaminated, "圣诞结", "陈奕迅"));
        assertFalse(LyricInfoTrackMatcher.payloadMatchesTrack(
                compositeContaminated, "圣诞结", "其他歌手"));

        LyricInfoContract.Payload swapped = netEasePayload(
                "Song", "1975", "[00:01.00]Song", "");
        assertFalse(LyricInfoTrackMatcher.payloadMatchesTrack(swapped, "1975", "Song"));
    }
}
