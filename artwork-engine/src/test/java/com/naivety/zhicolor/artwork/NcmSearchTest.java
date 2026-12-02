package com.naivety.zhicolor.artwork;

import java.util.List;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;
import com.naivety.zhicolor.artwork.contract.ArtworkQuery;
import com.naivety.zhicolor.artwork.contract.ArtworkResult.Status;

public class NcmSearchTest {
    private static ArtworkQuery query(String artist, String album, long duration) {
        return new ArtworkQuery("Something Just Like This", artist, album, duration, "", 288, 288, 1080, 1080, 20 * 1024 * 1024);
    }
    private static NcmSearch.Song song(String id, String artist, String album, String albumId, long duration) {
        return new NcmSearch.Song(id, "Something Just Like This", artist, album, albumId, duration);
    }
    @Test public void pastedShareTextExtractsSongAndCollaborationWithoutVisitingShortUrl() throws Exception {
        var input = NcmSearch.input("分享The Chainsmokers/Coldplay的单曲《Something Just Like This》: https://163cn.tv/bh430Lg7 (来自@网易云音乐)");
        assertEquals("Something Just Like This The Chainsmokers/Coldplay", input.terms());
        assertTrue(input.netease()); assertEquals("", input.songId());
        assertEquals("1465111971", NcmSearch.input("https://music.163.com/#/song?id=1465111971").songId());
        assertEquals("1465111971", NcmSearch.input("https://music.163.com/song?id=1465111971&userid=irrelevant").songId());
        assertFalse(NcmSearch.input("https://music.apple.com/us/album/test/123").netease());
        try { NcmSearch.input("https://163cn.tv/bh430Lg7"); fail(); }
        catch (AmFailure expected) { assertEquals("netease_share_text_required", expected.reason); }
    }
    @Test public void parseBothSearchAndSongDetailShapesAndRejectSchemaChanges() throws Exception {
        var search = new JSONObject("{\"code\":200,\"result\":{\"songs\":[{\"id\":1,\"name\":\"Something Just Like This\",\"ar\":[{\"name\":\"The Chainsmokers\"},{\"name\":\"Coldplay\"}],\"al\":{\"id\":9,\"name\":\"Memories\"},\"dt\":247000}]}}");
        var songs = NcmSearch.songs(search);
        assertEquals("The Chainsmokers/Coldplay", songs.get(0).artist());
        assertEquals("9", songs.get(0).albumId());
        assertEquals("", songs.get(0).artwork());
        search.getJSONObject("result").getJSONArray("songs").getJSONObject(0).getJSONObject("al")
                .put("picUrl", "http://p1.music.126.net/sample/1.jpg");
        assertEquals("https://p1.music.126.net/sample/1.jpg?param=300y300", NcmSearch.songs(search).get(0).artwork());
        var detail = new JSONObject("{\"code\":200,\"songs\":[{\"id\":1,\"name\":\"Something Just Like This\",\"artists\":[{\"name\":\"Coldplay\"}],\"album\":{\"id\":9,\"name\":\"Memories\"},\"duration\":247000}]}");
        assertEquals(247000, NcmSearch.songs(detail).get(0).durationMs());
        detail.getJSONArray("songs").getJSONObject(0).getJSONObject("album")
                .put("picUrl", "https://p2.music.126.net/sample/2.jpg");
        assertEquals("https://p2.music.126.net/sample/2.jpg?param=300y300", NcmSearch.songs(detail).get(0).artwork());
        assertTrue(NcmSearch.songs(new JSONObject("{\"code\":200,\"result\":{\"songCount\":0}}")).isEmpty());
        try { NcmSearch.songs(new JSONObject("{\"code\":200}")); fail(); }
        catch (AmFailure expected) { assertEquals("netease_search_schema", expected.reason); }
    }
    @Test public void missingOrInvalidPictureNeverDropsTheSongOrChangesIdentityStorage() throws Exception {
        var response = new JSONObject("{\"code\":200,\"songs\":[{\"id\":1,\"name\":\"Something Just Like This\","
                + "\"ar\":[{\"name\":\"Coldplay\"}],\"al\":{\"id\":9,\"name\":\"Memories\",\"picUrl\":\"https://evil.example/cover.jpg\"},\"dt\":247000}]}");
        var songs = NcmSearch.songs(response);
        assertEquals(1, songs.size()); assertEquals("", songs.get(0).artwork());
        assertEquals("1", NcmSearch.choose(songs, query("Coldplay", "Memories", 247000), AmIdentity.MatchProfile.STANDARD).id());
        var illustrated = new NcmSearch.Song("1", songs.get(0).title(), "Coldplay", "Memories", "9", 247000,
                "https://p1.music.126.net/sample/1.jpg?param=300y300");
        assertEquals(songs.get(0).json().toString(), illustrated.json().toString());
    }
    @Test public void automaticSearchRejectsCoversAndDifferentRecordingsRatherThanTakingFirstResult() throws Exception {
        var cover = song("1", "Piano Tribute", "Memories", "9", 247000);
        var correct = song("2", "The Chainsmokers/Coldplay", "Memories", "9", 247000);
        var live = song("3", "The Chainsmokers/Coldplay", "Memories", "9", 320000);
        assertEquals(correct, NcmSearch.choose(List.of(cover, live, correct), query("The Chainsmokers/Coldplay", "Memories", 247000), AmIdentity.MatchProfile.STANDARD));
        // Device decision 2026-10-07: without any strict match, the same exact-named album is the album
        // version's cover even though the player's duration metadata disagrees; a foreign artist never is.
        assertEquals(live, NcmSearch.choose(List.of(cover, live), query("The Chainsmokers/Coldplay", "Memories", 247000), AmIdentity.MatchProfile.STANDARD));
        try { NcmSearch.choose(List.of(cover), query("The Chainsmokers/Coldplay", "Memories", 247000), AmIdentity.MatchProfile.STANDARD); fail(); }
        catch (AmFailure expected) { assertEquals(Status.RETRY_LATER, expected.status); }
        try { NcmSearch.choose(List.of(correct), query("", "Memories", 247000), AmIdentity.MatchProfile.STANDARD); fail(); }
        catch (AmFailure expected) { assertEquals(Status.AMBIGUOUS, expected.status); }
    }

    @Test public void songIdentitySurvivesPlayerAlbumAndDurationDrift() throws Exception {
        // Device 2026-10-07: the player reported 259,064 ms for 危险世界 while NetEase lists 374,256 ms.
        var albumVersion = new NcmSearch.Song("28254913", "危险世界", "方大同", "危险世界", "2759704", 374256);
        var request = new ArtworkQuery("危险世界", "方大同", "危险世界", 259064, "", 288, 288, 1280, 1280, 20 * 1024 * 1024);
        assertEquals(albumVersion, NcmSearch.choose(List.of(albumVersion), request, AmIdentity.MatchProfile.STANDARD));
        assertTrue(NcmSearch.accepts(albumVersion, request, AmIdentity.MatchProfile.STANDARD));
        assertTrue(NcmSearch.accepts(albumVersion, request, AmIdentity.MatchProfile.STRICT));
        var otherAlbum = new NcmSearch.Song("1", "危险世界", "方大同", "Other Album", "9", 374256);
        assertEquals(otherAlbum, NcmSearch.choose(List.of(otherAlbum), request, AmIdentity.MatchProfile.STANDARD));
        var secondAlbum = new NcmSearch.Song("2", "危险世界", "方大同", "危险世界", "10", 300000);
        try { NcmSearch.choose(List.of(albumVersion, secondAlbum), request, AmIdentity.MatchProfile.STANDARD); fail(); }
        catch (AmFailure expected) { assertEquals(Status.AMBIGUOUS, expected.status); }
        var renamed = new NcmSearch.Song("3", "危险世界 (Live)", "方大同", "危险世界", "9", 300000);
        try { NcmSearch.choose(List.of(renamed), request, AmIdentity.MatchProfile.STANDARD); fail(); }
        catch (AmFailure expected) { assertEquals("catalog_match_unconfirmed", expected.reason); }
    }

    @Test public void titleOnlySearchStripsTranslationButKeepsRecordingLabels() {
        assertEquals("Something Just Like This", NcmSearch.searchTerm(query("The Chainsmokers/Coldplay", "Memories", 247000)));
        var request = new ArtworkQuery("特别的人 (Special Person)", "方大同", "危险世界", 259064, "", 288, 288, 1280, 1280, 20 * 1024 * 1024);
        assertEquals("特别的人", NcmSearch.searchTerm(request));
        var live = new ArtworkQuery("特别的人 (Live)", "方大同", "现场专辑", 0, "", 288, 288, 1280, 1280, 20 * 1024 * 1024);
        assertEquals("特别的人 (Live)", NcmSearch.searchTerm(live));
    }

    @Test public void missingDurationAndDifferentAlbumDoNotBlockTheOnlyMatchingSong() throws Exception {
        var original = new NcmSearch.Song("28403111", "特别的人", "方大同", "危险世界", "2759704", 259064);
        var request = new ArtworkQuery("特别的人 (Special Person)", "方大同", "本地专辑", 0, "", 288, 288, 1280, 1280, 20 * 1024 * 1024);
        assertEquals(original, NcmSearch.choose(List.of(original), request, AmIdentity.MatchProfile.STRICT));
        assertTrue(NcmSearch.accepts(original, request, AmIdentity.MatchProfile.STRICT));
    }

    @Test public void nativeLanguageAndRerecordingLabelsNeverBecomeTranslatedAliases() {
        var original = new NcmSearch.Song("1", "Song", "Artist", "Album", "9", 200000);
        var request = new ArtworkQuery("Song", "Artist", "Album", 200000, "", 288, 288, 1280, 1280, 20 * 1024 * 1024);
        for (String label : List.of("中文版", "粵語版", "日语版", "重錄", "現場")) {
            var version = new NcmSearch.Song("2", "Song (" + label + ")", "Artist", "Album", "9", 200000);
            var versionQuery = new ArtworkQuery(version.title(), "Artist", "Album", 200000, "", 288, 288, 1280, 1280, 20 * 1024 * 1024);
            for (var profile : List.of(AmIdentity.MatchProfile.STRICT, AmIdentity.MatchProfile.STANDARD, AmIdentity.MatchProfile.LOOSE)) {
                assertFalse(label, NcmSearch.accepts(version, request, profile));
                assertFalse(label, NcmSearch.accepts(original, versionQuery, profile));
                assertTrue(label, NcmSearch.accepts(version, versionQuery, profile));
            }
            assertNotEquals(label, NcmSearch.queryKey(request, "standard"), NcmSearch.queryKey(versionQuery, "standard"));
        }
    }

    @Test public void collaborationCreditOrderAndDuplicateRowsCannotHideTheSongId() throws Exception {
        var original = song("1", "The Chainsmokers/Coldplay", "Memories", "9", 247000);
        var cover = song("2", "Piano Tribute", "Memories", "9", 247000);
        assertEquals(original, NcmSearch.choose(List.of(cover, original, original),
                query("Coldplay/The Chainsmokers", "Different Store Album", 247000), AmIdentity.MatchProfile.STANDARD));
        assertEquals(original, NcmSearch.choose(List.of(original, cover),
                query("The Chainsmokers", "Different Store Album", 247000), AmIdentity.MatchProfile.STANDARD));
    }

    @Test public void englishAliasTitleStillMatchesTheAlbumVersion() throws Exception {
        // Device 2026-10-07: the player reported "特别的人 (Special Person)" for catalog "特别的人".
        var original = new NcmSearch.Song("28403111", "特别的人", "方大同", "危险世界", "2759704", 259064);
        var live = new NcmSearch.Song("30039341", "特别的人 (live)", "方大同", "2015浙江卫视跨年演唱会", "12", 241371);
        var request = new ArtworkQuery("特别的人 (Special Person)", "方大同", "危险世界", 259064, "", 288, 288, 1280, 1280, 20 * 1024 * 1024);
        assertEquals(original, NcmSearch.choose(List.of(live, original), request, AmIdentity.MatchProfile.STANDARD));
        assertTrue(NcmSearch.accepts(original, request, AmIdentity.MatchProfile.STANDARD));
        // A version label never disappears, even on the same album and duration.
        var liveSameAlbum = new NcmSearch.Song("9", "特别的人 (Live)", "方大同", "危险世界", "2759704", 259064);
        try { NcmSearch.choose(List.of(liveSameAlbum), request, AmIdentity.MatchProfile.STANDARD); fail(); }
        catch (AmFailure expected) { assertEquals("catalog_match_unconfirmed", expected.reason); }
    }
    @Test public void ambiguousAlbumVersionsStayAmbiguousAndTheirCachesStaySeparate() throws Exception {
        var original = song("1", "The Chainsmokers/Coldplay", "Memories", "9", 247000);
        var deluxe = song("2", "The Chainsmokers/Coldplay", "Memories (Deluxe)", "10", 247000);
        try { NcmSearch.choose(List.of(original, deluxe), query("The Chainsmokers/Coldplay", "", 247000), AmIdentity.MatchProfile.STANDARD); fail(); }
        catch (AmFailure expected) { assertEquals(Status.AMBIGUOUS, expected.status); }
        var request = query("The Chainsmokers/Coldplay", "Memories", 247000);
        assertNotEquals(NcmSearch.albumKey(original, request), NcmSearch.albumKey(deluxe, request));
        assertNotEquals(NcmSearch.albumKey(original, request), NcmSearch.albumKey(song("3", original.artist(), original.album(), "11", 247000), request));
        assertEquals(NcmSearch.albumKey(original, request), NcmSearch.albumKey(song("4", original.artist(), original.album(), "9", 200000), request));
        assertNotEquals(NcmSearch.queryKey(request, "standard"), NcmSearch.queryKey(request, "strict"));
    }
    @Test public void oldAmBindingsMigrateAndNeteaseBindingStoresRepresentativeSongAndSource() {
        var old = AmBindings.decode("[{\"localAlbum\":\"Local\",\"country\":\"us\",\"albumId\":\"9\",\"title\":\"Memories\",\"artist\":\"Coldplay\"}]").get(0);
        assertFalse(old.netease()); assertEquals("am", old.source());
        var ncm = new AmBindings.Binding("Local", "", "cn", "9", "Memories", "Coldplay", "netease", "2");
        assertEquals(List.of(ncm), AmBindings.decode(AmBindings.encode(List.of(ncm))));
        var all = AmBindings.put(List.of(old), ncm);
        assertEquals(1, all.size()); assertTrue(all.get(0).netease());
        assertFalse(AmBindings.valid(new AmBindings.Binding("Local", "", "cn", "9", "Memories", "Coldplay", "netease", "")));
    }

    @Test public void parsesAliaAliasAndTnsAndPreservesJsonWhenEmpty() throws Exception {
        var searchJson = new JSONObject("{\"code\":200,\"result\":{\"songs\":[{\"id\":1330348068,\"name\":\"起风了\","
                + "\"alia\":[\"原曲：《ヤキモチ》—高桥优\"],\"tns\":[\"Wind Rises\"],"
                + "\"ar\":[{\"name\":\"冯沁苑(买辣椒也用券)\"}],\"al\":{\"id\":74715426,\"name\":\"起风了\"},\"dt\":325868}]}}");
        var searchSongs = NcmSearch.songs(searchJson);
        assertEquals(1, searchSongs.size());
        assertEquals(List.of("原曲：《ヤキモチ》—高桥优", "Wind Rises"), searchSongs.get(0).titleAliases());
        assertEquals(new org.json.JSONArray(List.of("原曲：《ヤキモチ》—高桥优", "Wind Rises")).toString(),
                searchSongs.get(0).json().getJSONArray("alia").toString());

        var detailJson = new JSONObject("{\"code\":200,\"songs\":[{\"id\":108485,\"name\":\"Always Online\","
                + "\"alias\":[\" 《Cries In A Distance》国语版\"],\"artists\":[{\"name\":\"林俊杰\"}],"
                + "\"album\":{\"id\":10770,\"name\":\"JJ陆\"},\"duration\":225013}]}");
        var detailSongs = NcmSearch.songs(detailJson);
        assertEquals(1, detailSongs.size());
        assertEquals(List.of("《Cries In A Distance》国语版"), detailSongs.get(0).titleAliases());

        var emptyAlias = new NcmSearch.Song("1", "Style", "Taylor Swift", "1989", "10", 231000);
        assertFalse(emptyAlias.json().has("alia"));
    }

    @Test public void catalogProvenAliaAndMixedScriptArtistsMatchWhileUnprovenVersionLabelsStayRejected() throws Exception {
        var qiFengLe = new NcmSearch.Song("1330348068", "起风了", "冯沁苑(买辣椒也用券)", "起风了", "74715426", 325868, "",
                List.of("原曲：《ヤキモチ》—高桥优"));
        var acoustic = new NcmSearch.Song("1330346904", "起风了 (Acoustic)", "冯沁苑(买辣椒也用券)", "起风了", "74715426", 321592);
        var instrumental = new NcmSearch.Song("1330346841", "起风了 (伴奏)", "冯沁苑(买辣椒也用券)", "起风了", "74715426", 325868);
        var qiQuery = new ArtworkQuery("起风了 (原曲：《ヤキモチ》—高桥优)", "冯沁苑(买辣椒也用券)", "起风了", 325868, "", 288, 288, 1080, 1080, 20 * 1024 * 1024);
        assertEquals(qiFengLe, NcmSearch.choose(List.of(acoustic, instrumental, qiFengLe), qiQuery, AmIdentity.MatchProfile.STANDARD));
        assertFalse(NcmSearch.accepts(acoustic, qiQuery, AmIdentity.MatchProfile.STANDARD));
        assertFalse(NcmSearch.accepts(instrumental, qiQuery, AmIdentity.MatchProfile.STANDARD));

        var alwaysOnline = new NcmSearch.Song("108485", "Always Online", "林俊杰", "JJ陆", "10770", 225013, "",
                List.of(" 《Cries In A Distance》国语版"));
        var alwaysQuery = new ArtworkQuery("Always Online ( 《Cries In A Distance》国语版)", "林俊杰", "JJ陆", 225013, "", 288, 288, 1080, 1080, 20 * 1024 * 1024);
        assertEquals(alwaysOnline, NcmSearch.choose(List.of(alwaysOnline), alwaysQuery, AmIdentity.MatchProfile.STANDARD));

        // Unproven catalog version labels must remain rejected when the catalog song carries no matching alia.
        var plainSong = new NcmSearch.Song("99", "Song", "Artist", "Album", "9", 200000);
        try {
            NcmSearch.choose(List.of(plainSong), new ArtworkQuery("Song (国语版)", "Artist", "Album", 200000, "", 288, 288, 1080, 1080, 20 * 1024 * 1024),
                    AmIdentity.MatchProfile.STANDARD);
            fail();
        } catch (AmFailure expected) { assertEquals("catalog_match_unconfirmed", expected.reason); }

        var suDi = new NcmSearch.Song("167691", "天龙八部之宿敌", "许嵩", "天龙八部之宿敌", "16936", 263340, "",
                List.of("网游《天龙八部3》主题曲"));
        assertEquals(suDi, NcmSearch.choose(List.of(suDi),
                new ArtworkQuery("天龙八部之宿敌 (网游《天龙八部3》主题曲)", "许嵩", "天龙八部之宿敌", 263340, "", 288, 288, 1080, 1080, 20 * 1024 * 1024),
                AmIdentity.MatchProfile.STANDARD));

        var wuJiaPo = new NcmSearch.Song("1891431677", "武家坡2021", "龍猛寺寬度", "武家坡 2021", "135516634", 263571, "",
                List.of("薛平贵与王宝钏"));
        assertEquals(wuJiaPo, NcmSearch.choose(List.of(wuJiaPo),
                new ArtworkQuery("武家坡2021 (薛平贵与王宝钏)", "龍猛寺寬度", "武家坡 2021", 263571, "", 288, 288, 1080, 1080, 20 * 1024 * 1024),
                AmIdentity.MatchProfile.STANDARD));

        var daoDaiAlbum = new NcmSearch.Song("209936", "倒带", "蔡依林", "城堡", "21343", 266147, "",
                List.of("电视剧《求婚事务所》片尾曲"));
        var daoDaiComp = new NcmSearch.Song("4876202", "倒带", "蔡依林", "求婚事务所 电视原声带", "489986", 266147);
        var daoDaiDj = new NcmSearch.Song("2613688196", "倒带(DJ版)", "DJ阿智", "倒带(DJ阿智Remix)", "243904263", 220332);
        var daoDaiQuery = new ArtworkQuery("倒带", "JOLIN蔡依林", "城堡", 266147, "", 288, 288, 1080, 1080, 20 * 1024 * 1024);
        assertEquals(daoDaiAlbum, NcmSearch.choose(List.of(daoDaiDj, daoDaiComp, daoDaiAlbum), daoDaiQuery, AmIdentity.MatchProfile.STANDARD));
        assertFalse(NcmSearch.accepts(daoDaiDj, daoDaiQuery, AmIdentity.MatchProfile.STANDARD));
    }

    @Test public void fineDurationTieBreaksAndMultiStageSearchHandlesBuriedAndAliasedAlbums() throws Exception {
        var liuNianMain = new NcmSearch.Song("299513", "流年", "王菲", "王菲", "29692", 276973);
        var liuNianLiveComp = new NcmSearch.Song("299008", "流年", "王菲", "阿菲正传", "29654", 274200);
        var liuNianQuery = new ArtworkQuery("流年", "王菲", "王菲2001", 276973, "", 288, 288, 1080, 1080, 20 * 1024 * 1024);
        assertEquals(liuNianMain, NcmSearch.choose(List.of(liuNianLiveComp, liuNianMain), liuNianQuery, AmIdentity.MatchProfile.STANDARD));

        // Even with durationMs=0, album-narrowed search settles the compilation tie cleanly.
        var liuNianZeroDuration = new ArtworkQuery("流年", "王菲", "王菲2001", 0, "", 288, 288, 1080, 1080, 20 * 1024 * 1024);
        var liuNianCalls = new java.util.ArrayList<String>();
        var resolvedLiuNian = NcmSearch.resolve(term -> {
            liuNianCalls.add(term);
            if ("流年".equals(term)) return List.of(liuNianMain, liuNianLiveComp);
            assertEquals("流年 王菲2001", term);
            return List.of(liuNianMain);
        }, liuNianZeroDuration, AmIdentity.MatchProfile.STANDARD);
        assertEquals(liuNianMain, resolvedLiuNian);
        assertEquals(List.of("流年", "流年 王菲2001"), liuNianCalls);

        // Normal Stage 1 hit with matching album performs only 1 search request.
        var singleCallCount = new java.util.ArrayList<String>();
        var shape = song("460043702", "Ed Sheeran", "÷ (Deluxe)", "35150843", 233712);
        assertEquals(shape, NcmSearch.resolve(term -> {
            singleCallCount.add(term);
            return List.of(shape);
        }, query("Ed Sheeran", "÷ (Deluxe)", 233712), AmIdentity.MatchProfile.STANDARD));
        assertEquals(1, singleCallCount.size());

        // Buried song ("青花瓷") falls back to Stage 2 ("青花瓷 我很忙") in 2 calls.
        var qingHuaCi = new NcmSearch.Song("185811", "青花瓷", "周杰伦", "我很忙", "18886", 239000);
        var qingHuaCover = new NcmSearch.Song("259138", "青花瓷", "刘芳", "再醉一次", "25819", 268878);
        var qhcCalls = new java.util.ArrayList<String>();
        var qhcResolved = NcmSearch.resolve(term -> {
            qhcCalls.add(term);
            return "青花瓷".equals(term) ? List.of(qingHuaCover) : List.of(qingHuaCi);
        }, new ArtworkQuery("青花瓷", "周杰伦", "我很忙", 239000, "", 288, 288, 1080, 1080, 20 * 1024 * 1024), AmIdentity.MatchProfile.STANDARD);
        assertEquals(qingHuaCi, qhcResolved);
        assertEquals(List.of("青花瓷", "青花瓷 我很忙"), qhcCalls);

        // Common title without album falls back cleanly to Stage 3 ("Stay Rihanna").
        var stay = new NcmSearch.Song("55", "Stay", "Rihanna", "Unapologetic", "88", 240000);
        var stayCalls = new java.util.ArrayList<String>();
        var stayResolved = NcmSearch.resolve(term -> {
            stayCalls.add(term);
            return "Stay".equals(term) ? List.of() : List.of(stay);
        }, new ArtworkQuery("Stay", "Rihanna", "", 240000, "", 288, 288, 1080, 1080, 20 * 1024 * 1024), AmIdentity.MatchProfile.STANDARD);
        assertEquals(stay, stayResolved);
        assertEquals(List.of("Stay", "Stay Rihanna"), stayCalls);

        // Non-match transport/network failure stops immediately without extra fallback queries.
        var abortCalls = new java.util.ArrayList<String>();
        try {
            NcmSearch.resolve(term -> {
                abortCalls.add(term);
                throw new AmFailure(Status.RETRY_LATER, "network_io", 5_000);
            }, qhcQueryOrSample(), AmIdentity.MatchProfile.STANDARD);
            fail();
        } catch (AmFailure expected) {
            assertEquals("network_io", expected.reason);
            assertEquals(1, abortCalls.size());
        }
    }

    private static ArtworkQuery qhcQueryOrSample() {
        return new ArtworkQuery("青花瓷", "周杰伦", "我很忙", 239000, "", 288, 288, 1080, 1080, 20 * 1024 * 1024);
    }

    @Test public void bilingualTitleMatchesTranslationAndFallsBackInResolve() throws Exception {
        var query = new ArtworkQuery("Jumping Machine (跳楼机)", "LBI利比", "Jumping Machine (跳楼机) - EP",
                201643, "", 288, 288, 1080, 1080, 20 * 1024 * 1024);
        var catalogSong = new NcmSearch.Song("1", "跳楼机", "LBI利比", "跳楼机", "10", 201643);
        assertEquals("跳楼机", AmIdentity.translationAlias(query.title));
        assertEquals("", AmIdentity.translationAlias("特别的人 (Live)"));
        assertEquals("", AmIdentity.translationAlias("Song (中文版)"));
        assertTrue(NcmSearch.accepts(catalogSong, query, AmIdentity.MatchProfile.STANDARD));
        assertEquals(catalogSong, NcmSearch.choose(List.of(catalogSong), query, AmIdentity.MatchProfile.STANDARD));

        var searches = new java.util.ArrayList<String>();
        var resolved = NcmSearch.resolve(term -> {
            searches.add(term);
            return "跳楼机 LBI利比".equals(term) ? List.of(catalogSong) : List.of();
        }, query, AmIdentity.MatchProfile.STANDARD);
        assertEquals(catalogSong, resolved);
        assertEquals(List.of("Jumping Machine", "Jumping Machine Jumping Machine (跳楼机) - EP", "Jumping Machine LBI利比", "跳楼机 LBI利比"), searches);
    }
}
