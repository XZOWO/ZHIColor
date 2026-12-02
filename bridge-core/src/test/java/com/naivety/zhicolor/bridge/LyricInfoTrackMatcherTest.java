package com.naivety.zhicolor.bridge;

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
                payload, "读心术", "卓文萱", "仿佛我只须轻轻地闭上眼", "读心术 - 卓文萱"));
        assertTrue(LyricInfoTrackMatcher.isLiveLyricInTitleMutation(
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
                payload, "读心术", "卓文萱", "仿佛我只须轻轻地闭上眼", "读心术"));
        assertTrue(LyricInfoTrackMatcher.isLiveLyricInTitleMutation(
                null, "阴天", "莫文蔚", "当所有思绪都一点一点沉淀", "阴天"));
        assertTrue(LyricInfoTrackMatcher.isLiveLyricInTitleMutation(
                null,
                "Lonely (Remastered)",
                "NANA DARKMAN/Booya Family",
                "I'm lonely, lonely, lonely",
                "Lonely (Remastered)"));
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
                payload, "读心术", "卓文萱", "仿佛我只须轻轻地闭上眼", "卓文萱"));
        assertFalse(LyricInfoTrackMatcher.payloadMatchesTrack(
                payload, "梁山伯与茱丽叶", "卓文萱"));
        assertFalse(LyricInfoTrackMatcher.isLiveLyricInTitleMutation(
                payload, "读心术", "卓文萱", "梁山伯与茱丽叶", "卓文萱"));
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
                selfTitled, "Bad Company", "Bad Company", "Feel Like Makin' Love", "Bad Company"));
        assertTrue(LyricInfoTrackMatcher.payloadMatchesTrack(
                selfTitled, "Company always on the run", "Bad Company"));
        assertTrue(LyricInfoTrackMatcher.isLiveLyricInTitleMutation(
                selfTitled, "Bad Company", "Bad Company", "Company always on the run", "Bad Company"));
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
                payload, "读心术", "卓文萱", "阴天", "莫文蔚"));
        assertTrue(LyricInfoTrackMatcher.payloadMatchesTrack(payload, "读心术", "卓文萱"));
        assertFalse(LyricInfoTrackMatcher.isLiveLyricInTitleMutation(
                payload, "读心术", "卓文萱", "读心术", "卓文萱"));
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
                qingTian, "晴天", "周杰伦", "故事的小黄花", "晴天 | 周杰伦"));
        assertTrue(LyricInfoTrackMatcher.payloadMatchesTrack(
                qingTian, "晴天 - 周杰伦", "周杰伦"));
        assertTrue(LyricInfoTrackMatcher.payloadMatchesTrack(
                qingTian, "晴天 | 周杰伦", ""));
        assertTrue(LyricInfoTrackMatcher.isLiveLyricInTitleMutation(
                qingTian, "晴天", "周杰伦", "晴天 - 周杰伦", ""));
        assertTrue(HomeCardLyricBridge.doesSongMatchTrack("读心术", "卓文萱", "", "读心术"));
        assertTrue(HomeCardLyricBridge.doesSongMatchTrack("读心术", "卓文萱", "\u200B", "读心术 - 幸福氧气"));
        assertFalse(HomeCardLyricBridge.doesSongMatchTrack("七里香", "周杰伦", "", "晴天"));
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
}
