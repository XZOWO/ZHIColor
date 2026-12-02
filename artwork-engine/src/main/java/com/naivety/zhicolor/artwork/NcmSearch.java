package com.naivety.zhicolor.artwork;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;
import com.naivety.zhicolor.artwork.contract.ArtworkQuery;
import com.naivety.zhicolor.artwork.contract.ArtworkResult.Status;

final class NcmSearch {
    @FunctionalInterface
    interface SearchFn {
        List<Song> search(String term) throws AmFailure;
    }

    record Song(String id, String title, String artist, String album, String albumId, long durationMs,
            String artwork, List<String> titleAliases) {
        Song {
            titleAliases = titleAliases == null ? List.of() : List.copyOf(titleAliases);
        }
        Song(String id, String title, String artist, String album, String albumId, long durationMs) {
            this(id, title, artist, album, albumId, durationMs, "", List.of());
        }
        Song(String id, String title, String artist, String album, String albumId, long durationMs, String artwork) {
            this(id, title, artist, album, albumId, durationMs, artwork, List.of());
        }
        AmIdentity.Track track() { return new AmIdentity.Track(id, albumId, title, artist, album, durationMs); }
        JSONObject json() throws Exception {
            JSONObject obj = new JSONObject().put("id", id).put("name", title).put("artist", artist)
                    .put("album", album).put("albumId", albumId).put("duration", durationMs);
            if (!titleAliases.isEmpty()) obj.put("alia", new JSONArray(titleAliases));
            return obj;
        }
    }
    record Input(String terms, String songId, boolean netease) {}
    private static final Pattern SHARE = Pattern.compile("分享\\s*(.+?)的单曲[《「](.+?)[》」]", Pattern.DOTALL);
    private static final Pattern TRAILING_PARENS = Pattern.compile("\\s*[(\\[【][^()\\[\\]【】]*[)\\]】]\\s*$");
    private static final Pattern NATIVE_BRACKET_ALIAS = Pattern.compile("\\([^()]*\\)|\\[[^\\[\\]]*\\]|【[^【】]*】");
    private static final Pattern LATIN_OR_DIGIT = Pattern.compile("[a-zA-Z0-9]");
    private NcmSearch() {}
    /** Share text already carries the identity, so a short URL need not be visited. */
    static Input input(String text) throws AmFailure {
        text = text.trim();
        Matcher share = SHARE.matcher(text);
        if (share.find()) return new Input(share.group(2).trim() + " " + share.group(1).trim(), "", true);
        if (!text.matches("(?is)^https?://.*")) return new Input(text, "", false);
        try {
            URI uri = URI.create(text);
            if (!"music.163.com".equals(uri.getHost())) {
                if ("163cn.tv".equals(uri.getHost())) throw new AmFailure(Status.UNSUPPORTED, "netease_share_text_required");
                return new Input(text, "", false);
            }
            if (uri.getUserInfo() != null || uri.getPort() != -1) throw new IllegalArgumentException();
            String part = uri.getFragment() == null ? uri.getRawQuery() : URI.create(uri.getFragment()).getRawQuery();
            String path = uri.getFragment() == null ? uri.getPath() : URI.create(uri.getFragment()).getPath();
            if (!List.of("/song", "/m/song", "/song/").contains(path) || part == null) throw new IllegalArgumentException();
            for (String pair : part.split("&")) {
                String[] kv = pair.split("=", 2);
                if (kv.length == 2 && kv[0].equals("id")) {
                    String id = URLDecoder.decode(kv[1], "UTF-8");
                    if (id.matches("[0-9]{1,20}")) return new Input("", id, true);
                }
            }
        } catch (AmFailure failure) { throw failure; }
        catch (Exception invalid) { /* reject malformed song URLs */ }
        throw new AmFailure(Status.UNSUPPORTED, "netease_invalid_link");
    }
    static List<Song> songs(JSONObject response) throws AmFailure {
        try {
            JSONArray songs = response.optJSONArray("songs");
            if (songs == null && response.optJSONObject("result") != null) songs = response.getJSONObject("result").optJSONArray("songs");
            if (songs == null) {
                JSONObject result = response.optJSONObject("result");
                if (result != null && result.optInt("songCount", -1) == 0) return List.of();
                throw new IllegalArgumentException();
            }
            List<Song> list = new ArrayList<>();
            for (int i = 0; i < Math.min(songs.length(), 50); i++) {
                JSONObject song = songs.optJSONObject(i);
                if (song == null) continue;
                JSONObject album = song.optJSONObject("al");
                if (album == null) album = song.optJSONObject("album");
                JSONArray artists = song.optJSONArray("ar");
                if (artists == null) artists = song.optJSONArray("artists");
                StringBuilder credit = new StringBuilder();
                if (artists != null) for (int j = 0; j < Math.min(artists.length(), 20); j++) {
                    JSONObject artist = artists.optJSONObject(j);
                    if (artist == null || artist.optString("name").isEmpty()) continue;
                    if (credit.length() > 0) credit.append('/');
                    credit.append(artist.optString("name"));
                }
                Song item = new Song(song.optString("id"), song.optString("name"), credit.toString(),
                        album == null ? "" : album.optString("name"), album == null ? "" : album.optString("id"),
                        song.optLong("dt", song.optLong("duration")),
                        album == null ? "" : NcmArtwork.thumbnailUrl(album.optString("picUrl"), AmPage.ARTWORK_PX),
                        parseTitleAliases(song));
                if (valid(item)) list.add(item);
            }
            return list;
        } catch (Exception changed) { throw new AmFailure(Status.RETRY_LATER, "netease_search_schema", 60_000); }
    }
    private static List<String> parseTitleAliases(JSONObject song) {
        JSONArray alia = song.optJSONArray("alia");
        if (alia == null) alia = song.optJSONArray("alias");
        JSONArray tns = song.optJSONArray("tns");
        Set<String> out = new LinkedHashSet<>();
        collectAliasGroup(alia, 6, out);
        collectAliasGroup(tns, 4, out);
        return out.isEmpty() ? List.of() : List.copyOf(out);
    }
    private static void collectAliasGroup(JSONArray array, int maxItems, Set<String> out) {
        if (array == null || out.size() >= 8) return;
        List<String> group = new ArrayList<>();
        for (int i = 0; i < Math.min(array.length(), maxItems); i++) {
            String raw = array.optString(i, "");
            if (raw.isBlank()) continue;
            String trimmed = raw.trim();
            if (trimmed.length() > 256) continue;
            group.add(trimmed);
            if (out.size() < 8) out.add(trimmed);
        }
        if (group.size() >= 2 && out.size() < 8) {
            String joined = String.join(" ", group);
            if (joined.length() <= 256) out.add(joined);
        }
    }
    static boolean valid(Song song) {
        if (!song.id().matches("[0-9]{1,20}") || !song.albumId().matches("[0-9]{1,20}")
                || song.title().isBlank() || song.artist().isBlank() || song.album().isBlank()
                || song.title().length() > 512 || song.artist().length() > 512 || song.album().length() > 512
                || song.durationMs() <= 0 || song.durationMs() > 86_400_000) return false;
        for (String alias : song.titleAliases()) {
            if (alias == null || alias.length() > 512) return false;
        }
        return true;
    }
    /** A song endpoint needs a song title, not the Apple album query or a concatenated credit list. */
    static String searchTerm(ArtworkQuery query) {
        return AmIdentity.aliasBase(query.title);
    }
    static String bareSearchTitle(String title) {
        String base = AmIdentity.aliasBase(title).trim();
        if (base.isEmpty()) return "";
        String stripped = TRAILING_PARENS.matcher(base).replaceFirst("").trim();
        return stripped.isEmpty() ? base : stripped;
    }
    private static String artistSearchKeyword(String artist) {
        String lead = AmIdentity.leadCredit(artist);
        if (lead.isEmpty()) return "";
        Matcher matcher = NATIVE_BRACKET_ALIAS.matcher(lead);
        StringBuffer buffer = new StringBuffer();
        while (matcher.find()) {
            String alias = matcher.group(0);
            matcher.appendReplacement(buffer,
                    LATIN_OR_DIGIT.matcher(alias).find() ? Matcher.quoteReplacement(alias) : "");
        }
        matcher.appendTail(buffer);
        String stripped = buffer.toString().trim();
        return stripped.isEmpty() ? lead : stripped;
    }
    private static boolean albumMatches(String queryAlbum, String songAlbum, AmIdentity.MatchProfile profile) {
        return !queryAlbum.isEmpty() && (AmIdentity.normalize(queryAlbum).equals(AmIdentity.normalize(songAlbum))
                || AmIdentity.albumClose(queryAlbum, songAlbum, profile));
    }
    static Song resolve(SearchFn search, ArtworkQuery query, AmIdentity.MatchProfile profile) throws AmFailure {
        if (query.title.isEmpty() || query.artist.isEmpty()) {
            throw new AmFailure(Status.AMBIGUOUS, "identity_fields_missing");
        }
        Map<String, Song> pool = new LinkedHashMap<>();
        Set<String> tried = new LinkedHashSet<>();
        Song fallbackMatch = null;
        AmFailure lastFailure = null;

        String primary = searchTerm(query).trim();
        if (!primary.isEmpty() && tried.add(primary)) {
            for (Song item : search.search(primary)) pool.putIfAbsent(item.id(), item);
            try {
                Song chosen = choose(List.copyOf(pool.values()), query, profile);
                if (query.album.isEmpty() || albumMatches(query.album, chosen.album(), profile)) return chosen;
                fallbackMatch = chosen;
            } catch (AmFailure failure) {
                if (!"catalog_match_unconfirmed".equals(failure.reason)
                        && !"multiple_catalog_matches".equals(failure.reason)) throw failure;
                lastFailure = failure;
            }
        } else {
            lastFailure = new AmFailure(Status.RETRY_LATER, "catalog_match_unconfirmed", 60_000);
        }

        String bare = bareSearchTitle(query.title);
        if (!query.album.isEmpty() && !AmIdentity.normalize(bare).equals(AmIdentity.normalize(query.album))) {
            String albumTerm = (bare + " " + query.album.trim()).trim();
            if (!albumTerm.isEmpty() && tried.add(albumTerm)) {
                List<Song> albumHits = search.search(albumTerm);
                for (Song item : albumHits) pool.putIfAbsent(item.id(), item);
                try {
                    Song chosen = choose(List.copyOf(pool.values()), query, profile);
                    if (albumMatches(query.album, chosen.album(), profile) || fallbackMatch == null) return chosen;
                    fallbackMatch = chosen;
                } catch (AmFailure failure) {
                    if ("multiple_catalog_matches".equals(failure.reason)) {
                        try { return choose(albumHits, query, profile); }
                        catch (AmFailure narrowedFailure) {
                            if (!"catalog_match_unconfirmed".equals(narrowedFailure.reason)
                                    && !"multiple_catalog_matches".equals(narrowedFailure.reason)) {
                                throw narrowedFailure;
                            }
                            lastFailure = narrowedFailure;
                        }
                    } else if (!"catalog_match_unconfirmed".equals(failure.reason)) {
                        throw failure;
                    } else {
                        lastFailure = failure;
                    }
                }
            }
        }
        if (fallbackMatch != null) return fallbackMatch;

        String artistKey = artistSearchKeyword(query.artist);
        if ("catalog_match_unconfirmed".equals(lastFailure.reason)) {
            String artistTerm = (bare + " " + artistKey).trim();
            if (!artistKey.isEmpty() && tried.add(artistTerm)) {
                for (Song item : search.search(artistTerm)) pool.putIfAbsent(item.id(), item);
                try { return choose(List.copyOf(pool.values()), query, profile); }
                catch (AmFailure failure) {
                    if (!"catalog_match_unconfirmed".equals(failure.reason)) throw failure;
                    lastFailure = failure;
                }
            }
        }

        if ("catalog_match_unconfirmed".equals(lastFailure.reason) && !bare.isEmpty() && tried.add(bare)) {
            for (Song item : search.search(bare)) pool.putIfAbsent(item.id(), item);
            try { return choose(List.copyOf(pool.values()), query, profile); }
            catch (AmFailure failure) {
                if (!"catalog_match_unconfirmed".equals(failure.reason)) throw failure;
                lastFailure = failure;
            }
        }

        String translation = AmIdentity.translationAlias(query.title);
        if ("catalog_match_unconfirmed".equals(lastFailure.reason) && !translation.isEmpty()) {
            String translationArtistTerm = (translation + " " + artistKey).trim();
            if (!artistKey.isEmpty() && tried.add(translationArtistTerm)) {
                for (Song item : search.search(translationArtistTerm)) pool.putIfAbsent(item.id(), item);
                try { return choose(List.copyOf(pool.values()), query, profile); }
                catch (AmFailure failure) {
                    if (!"catalog_match_unconfirmed".equals(failure.reason)) throw failure;
                    lastFailure = failure;
                }
            }
            if ("catalog_match_unconfirmed".equals(lastFailure.reason) && tried.add(translation)) {
                for (Song item : search.search(translation)) pool.putIfAbsent(item.id(), item);
                return choose(List.copyOf(pool.values()), query, profile);
            }
        }
        throw lastFailure;
    }
    static Song choose(List<Song> songs, ArtworkQuery query, AmIdentity.MatchProfile profile) throws AmFailure {
        if (query.title.isEmpty() || query.artist.isEmpty()) throw new AmFailure(Status.AMBIGUOUS, "identity_fields_missing");
        java.util.Map<String, Song> candidates = new java.util.TreeMap<>();
        for (Song song : songs) if (valid(song) && accepts(song, query, profile)) candidates.putIfAbsent(song.id(), song);
        Song best = null;
        int bestScore = -1;
        boolean tied = false;
        for (Song song : candidates.values()) {
            int score = score(song, query, profile);
            if (score > bestScore) { best = song; bestScore = score; tied = false; }
            else if (score == bestScore) tied = true;
        }
        if (best == null) throw new AmFailure(Status.RETRY_LATER, "catalog_match_unconfirmed", 60_000);
        if (tied) throw new AmFailure(Status.AMBIGUOUS, "multiple_catalog_matches");
        return best;
    }
    /** Optional player album/duration help disambiguate; neither is a prerequisite for a song ID. */
    private static int score(Song song, ArtworkQuery query, AmIdentity.MatchProfile profile) {
        int score = 0;
        if (AmIdentity.sameArtists(query.artist, query.title, song.artist(), song.title())) score += 32;
        else if (AmIdentity.sharesLeadArtist(query.artist, query.title, song.artist(), song.title())) score += 16;
        if (!query.album.isEmpty()) {
            if (AmIdentity.normalize(query.album).equals(AmIdentity.normalize(song.album()))) score += 16;
            else if (AmIdentity.albumClose(query.album, song.album(), profile)) score += 8;
        }
        if (exactTitleMatch(song, query)) score += 4;
        if (query.durationMs > 0 && song.durationMs() > 0) {
            long delta = Math.abs(song.durationMs() - query.durationMs);
            if (delta <= 500) score += 3;
            else if (delta <= profile.exactDeltaMs) score += 2;
            else if (delta <= profile.albumDeltaMs) score += 1;
        }
        return score;
    }
    private static boolean exactTitleMatch(Song song, ArtworkQuery query) {
        String queryNorm = AmIdentity.normalize(query.title);
        return !queryNorm.isEmpty()
                && (queryNorm.equals(AmIdentity.normalize(song.title())) || annotatedTitleMatches(song, query));
    }
    static boolean titleMatches(Song song, ArtworkQuery query) {
        String queryCore = AmIdentity.coreTitle(AmIdentity.aliasBase(query.title));
        if (queryCore.isEmpty()) return false;
        String songCore = AmIdentity.coreTitle(AmIdentity.aliasBase(song.title()));
        if (queryCore.equals(songCore)) return true;
        String queryTranslation = AmIdentity.coreTitle(AmIdentity.translationAlias(query.title));
        if (!queryTranslation.isEmpty() && queryTranslation.equals(songCore)) return true;
        String songTranslation = AmIdentity.coreTitle(AmIdentity.translationAlias(song.title()));
        if (!songTranslation.isEmpty() && queryCore.equals(songTranslation)) return true;
        return annotatedTitleMatches(song, query);
    }
    static boolean annotatedTitleMatches(Song song, ArtworkQuery query) {
        if (song.titleAliases().isEmpty()) return false;
        String queryNorm = AmIdentity.normalize(query.title);
        String queryCore = AmIdentity.coreTitle(query.title);
        if (queryNorm.isEmpty()) return false;
        for (String alias : song.titleAliases()) {
            if (combinedTitleEquals(song.title() + " " + alias, queryNorm, queryCore)) return true;
        }
        return song.titleAliases().size() > 1
                && combinedTitleEquals(song.title() + " " + String.join(" ", song.titleAliases()), queryNorm, queryCore);
    }
    private static boolean combinedTitleEquals(String combined, String queryNorm, String queryCore) {
        return queryNorm.equals(AmIdentity.normalize(combined))
                || (!queryCore.isEmpty() && queryCore.equals(AmIdentity.coreTitle(combined)));
    }
    /** Keep recording labels, credited artists, and catalog-proven alia/tns annotations. */
    static boolean accepts(Song song, ArtworkQuery query, AmIdentity.MatchProfile profile) {
        return titleMatches(song, query)
                && (AmIdentity.sameArtists(query.artist, query.title, song.artist(), song.title())
                    || AmIdentity.sharesLeadArtist(query.artist, query.title, song.artist(), song.title())
                    || AmIdentity.namesOverlap(query.artist, query.title, song.artist(), song.title()));
    }
    static String albumKey(Song song, ArtworkQuery query) {
        return albumKey(song.album(), song.albumId(), query.maxWidth, query.maxHeight, query.maxFileBytes);
    }
    static String albumKey(String album, String albumId, int maxWidth, int maxHeight, long maxFileBytes) {
        return AmCache.hash("netease-album-native-v2\n" + AmIdentity.normalize(album) + "\n" + albumId
                + "\n" + maxWidth + "x" + maxHeight + "\n" + maxFileBytes);
    }
    /** The endpoint answers for one song; its absence/failure cannot exclude every song on an album. */
    static String failureKey(Song song, ArtworkQuery query) {
        return AmCache.hash("netease-song-failure-v1\n" + song.id() + "\n" + albumKey(song, query));
    }
    static String queryKey(ArtworkQuery query, String level) {
        return AmCache.hash("netease-query-v4\n" + level + "\n" + AmIdentity.normalize(AmIdentity.aliasBase(query.title)) + "\n"
                + AmIdentity.normalizeArtist(query.artist) + "\n" + AmIdentity.normalize(query.album) + "\n" + query.durationMs);
    }
}
