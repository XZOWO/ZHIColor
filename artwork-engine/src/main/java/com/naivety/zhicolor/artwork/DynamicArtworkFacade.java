package com.naivety.zhicolor.artwork;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.ConnectivityManager;
import android.net.Uri;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import com.naivety.zhicolor.artwork.contract.ArtworkResult.Status;

/** Public facade exposing dynamic artwork settings, bindings, cache, local import, and NetEase QR login to the app UI. */
public final class DynamicArtworkFacade {
    public static final String PREFERENCES = "am_artwork";
    public static final int MIN_CACHE_LIMIT_MB = AmSettings.MIN_CACHE_LIMIT_MB;
    public static final int MAX_CACHE_LIMIT_MB = AmSettings.MAX_CACHE_LIMIT_MB;
    public static final int DEFAULT_CACHE_LIMIT_MB = AmSettings.DEFAULT_CACHE_LIMIT_MB;
    public static final List<String> MARKET_PRESETS = List.of(
            "us", "cn", "jp", "gb", "hk", "tw", "kr", "sg",
            "ca", "au", "de", "fr", "it", "es", "br", "mx");

    public static final class ArtworkOperationException extends Exception {
        public final String code;
        public final String detail;

        public ArtworkOperationException(String code, String detail) {
            super(detail == null || detail.isEmpty() ? code : code + ": " + detail);
            this.code = code == null ? "unknown_error" : code;
            this.detail = detail == null ? "" : detail;
        }
    }

    public record MarketProbeResult(String country, boolean reachable, long latencyMs) {}

    public record NeteaseStatus(boolean enabled, boolean loggedIn, boolean expired,
            String nickname, String uid, long refreshedAt) {}

    public record QrSession(String key, String url, long epoch) {}

    public enum QrPollState { WAITING, SCANNED, CONFIRMED, EXPIRED }

    public record QrPollResult(QrPollState state, NeteaseStatus status) {}

    public enum CacheSource { UNKNOWN, AM, NETEASE, BOTH }

    public record CachedVideoItem(File file, long sizeBytes, CacheSource source) {}

    public record CacheStats(int count, long totalBytes, long budgetBytes, List<CachedVideoItem> items) {}

    public enum RecentOutcome { MATCHED, BOUND, NO_MOTION, UNMATCHED, EDITIONS, FAILED }

    public record RecentAlbumItem(String album, String artist, RecentOutcome outcome, String title) {}

    public enum SearchSource { AM, NETEASE }

    public record SearchCandidate(SearchSource source, String country, String id, String title, String artist,
            String detail, String artworkUrl, boolean explicit, String songId, String albumId, String songTitle) {}

    public record AlbumBinding(String localAlbum, String localArtist, String country, String albumId, String title,
            String artist, String songId, boolean local, boolean netease, String thumbnailScope) {}

    public record ImportedVideoInfo(String id, String name, int width, int height, long durationMs, long bytes,
            boolean cropped) {}

    private DynamicArtworkFacade() {}

    public static String normalizeCountryCode(String code) {
        if (code == null) return null;
        String trimmed = code.trim().toLowerCase(Locale.ROOT);
        return trimmed.matches("[a-z]{2}") ? trimmed : null;
    }

    public static int clampCacheLimitMb(int mb) {
        return Math.max(MIN_CACHE_LIMIT_MB, Math.min(MAX_CACHE_LIMIT_MB, mb));
    }

    public static boolean isValidCacheLimitMb(int mb) {
        return mb >= MIN_CACHE_LIMIT_MB && mb <= MAX_CACHE_LIMIT_MB;
    }

    public static String normalizeMatchLevel(String level) {
        if ("strict".equals(level) || "loose".equals(level)) return level;
        return "standard";
    }

    public static boolean isEnabled(Context context) {
        return AmSettings.enabled(context);
    }

    public static void setEnabled(Context context, boolean enabled) {
        AmSettings.prefs(context).edit().putBoolean("enabled", enabled).apply();
    }

    public static String getCountry(Context context) {
        return AmSettings.country(context);
    }

    public static boolean setCountry(Context context, String country) {
        String normalized = normalizeCountryCode(country);
        if (normalized == null) return false;
        AmSettings.prefs(context).edit().putString("country", normalized).apply();
        return true;
    }

    public static String getMatchLevel(Context context) {
        return AmSettings.matchLevel(context);
    }

    public static void setMatchLevel(Context context, String level) {
        AmSettings.prefs(context).edit().putString("matchLevel", normalizeMatchLevel(level)).apply();
    }

    public static boolean isMeteredAllowed(Context context) {
        return AmSettings.prefs(context).getBoolean("metered", false);
    }

    public static void setMeteredAllowed(Context context, boolean allowed) {
        AmSettings.prefs(context).edit().putBoolean("metered", allowed).apply();
    }

    public static int getCacheLimitMb(Context context) {
        return AmSettings.cacheLimitMb(context);
    }

    public static void setCacheLimitMb(Context context, int mb) {
        int clamped = clampCacheLimitMb(mb);
        AmSettings.prefs(context).edit().putInt("cacheLimitMb", clamped).apply();
        Context app = context.getApplicationContext();
        try {
            AmCache.get(app != null ? app : context).cleanup();
        } catch (RuntimeException ignored) { /* cache directory not yet created */ }
    }

    public static boolean isNeteaseEnabled(Context context) {
        return NcmSession.enabled(context);
    }

    public static void setNeteaseEnabled(Context context, boolean enabled) {
        NcmSession.enable(context, enabled);
    }

    public static boolean isNeteaseExpired(Context context) {
        return AmSettings.prefs(context).getBoolean("neteaseExpired", false);
    }

    public static boolean isDebugEnabled(Context context) {
        return AmSettings.prefs(context).getBoolean("debug", false);
    }

    public static void setDebugEnabled(Context context, boolean enabled) {
        AmSettings.prefs(context).edit().putBoolean("debug", enabled).apply();
    }

    public static boolean isNetworkConnected(Context context) {
        return AmSettings.connected(context);
    }

    public static boolean isMeteredNetwork(Context context) {
        try {
            ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
            return manager != null && manager.isActiveNetworkMetered();
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    public static MarketProbeResult probeMarket(String country) {
        String normalized = normalizeCountryCode(country);
        if (normalized == null) return new MarketProbeResult("", false, 0L);
        AmMarketProbe.Result result = AmMarketProbe.measure(normalized);
        return new MarketProbeResult(normalized, result.reachable(), result.latencyMs());
    }

    public static NeteaseStatus getNeteaseStatus(Context context, boolean verifyOnline) {
        Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        boolean enabled = NcmSession.enabled(app);
        NcmSession.Session saved = NcmSession.read(app);
        boolean expired = AmSettings.prefs(app).getBoolean("neteaseExpired", false);
        if (!enabled || saved == null) {
            return new NeteaseStatus(enabled, false, expired, "", "", 0L);
        }
        if (verifyOnline && AmSettings.connected(app)) {
            final long savedEpoch = saved.epoch();
            try {
                NcmApi api = new NcmApi(app, () -> NcmSession.enabled(app)
                        && NcmSession.epoch() == savedEpoch && AmSettings.connected(app));
                AmNetwork.Task task = new AmNetwork.Task();
                NcmSession.Session current = saved;
                if (System.currentTimeMillis() - current.refreshedAt() >= 86_400_000L) {
                    current = api.refresh(current, task);
                }
                current = api.account(current, task);
                NcmSession.save(app, current, savedEpoch);
                saved = current;
            } catch (Exception ignored) {
                NcmSession.Session reread = NcmSession.read(app);
                if (reread == null) {
                    return new NeteaseStatus(enabled, false, AmSettings.prefs(app).getBoolean("neteaseExpired", false), "", "", 0L);
                }
                saved = reread;
            }
        }
        return new NeteaseStatus(enabled, true, false, saved.nickname(), saved.uid(), saved.refreshedAt());
    }

    public static void logoutNetease(Context context) {
        NcmSession.logout(context);
    }

    public static QrSession createNeteaseQr(Context context) throws ArtworkOperationException {
        Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        if (!NcmSession.enabled(app)) {
            throw new ArtworkOperationException("netease_source_disabled", "");
        }
        long epoch = NcmSession.epoch();
        NcmApi api = new NcmApi(app, () -> NcmSession.enabled(app)
                && NcmSession.epoch() == epoch && AmSettings.connected(app));
        try {
            NcmApi.Qr qr = api.qr(new AmNetwork.Task());
            return new QrSession(qr.key(), qr.url(), epoch);
        } catch (AmFailure failure) {
            throw toException(failure);
        } catch (Exception error) {
            throw new ArtworkOperationException("qr_create_failed", error.getClass().getSimpleName());
        }
    }

    public static QrPollResult pollNeteaseQr(Context context, QrSession qr) throws ArtworkOperationException {
        Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        if (!NcmSession.enabled(app) || NcmSession.epoch() != qr.epoch()) {
            throw new ArtworkOperationException("netease_source_disabled", "");
        }
        NcmApi api = new NcmApi(app, () -> NcmSession.enabled(app)
                && NcmSession.epoch() == qr.epoch() && AmSettings.connected(app));
        AmNetwork.Task task = new AmNetwork.Task();
        try {
            NcmApi.QrState state = api.check(new NcmApi.Qr(qr.key(), qr.url()), task);
            int code = state.code();
            if (code == 800) {
                return new QrPollResult(QrPollState.EXPIRED, getNeteaseStatus(app, false));
            }
            if (code == 802) {
                return new QrPollResult(QrPollState.SCANNED, getNeteaseStatus(app, false));
            }
            if (code == 803 && NcmProtocol.loggedIn(state.cookie())) {
                NcmSession.Session session = new NcmSession.Session(
                        state.cookie(), "", "", System.currentTimeMillis(), qr.epoch());
                try {
                    session = api.account(session, task);
                } catch (Exception ignored) { /* cookie alone is already usable */ }
                if (!NcmSession.save(app, session, qr.epoch())) {
                    throw new ArtworkOperationException("netease_source_disabled", "");
                }
                return new QrPollResult(QrPollState.CONFIRMED,
                        new NeteaseStatus(true, true, false, session.nickname(), session.uid(), session.refreshedAt()));
            }
            return new QrPollResult(QrPollState.WAITING, getNeteaseStatus(app, false));
        } catch (ArtworkOperationException op) {
            throw op;
        } catch (AmFailure failure) {
            throw toException(failure);
        } catch (Exception error) {
            throw new ArtworkOperationException("qr_poll_failed", error.getClass().getSimpleName());
        }
    }

    public static CacheStats getCacheStats(Context context) {
        Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        List<File> files;
        try {
            files = AmCache.get(app).videos();
        } catch (RuntimeException unavailable) {
            files = List.of();
        }
        Map<String, AmVideoSources.Source> sources;
        try {
            sources = AmCache.get(app).videoSources(files, NcmResolver.cachedAlbumKeys(app));
        } catch (RuntimeException unavailable) {
            sources = Map.of();
        }
        long total = 0L;
        List<CachedVideoItem> items = new ArrayList<>(files.size());
        for (File file : files) {
            long len = file.length();
            total += len;
            AmVideoSources.Source src = sources.getOrDefault(file.getName(), AmVideoSources.Source.UNKNOWN);
            CacheSource mapped = switch (src) {
                case AM -> CacheSource.AM;
                case NETEASE -> CacheSource.NETEASE;
                case BOTH -> CacheSource.BOTH;
                case UNKNOWN -> CacheSource.UNKNOWN;
            };
            items.add(new CachedVideoItem(file, len, mapped));
        }
        return new CacheStats(items.size(), total, AmSettings.cacheLimitBytes(app), List.copyOf(items));
    }

    public static void clearCache(Context context) {
        Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        try {
            AmCache.get(app).clear();
        } catch (RuntimeException ignored) { /* nothing to clear */ }
    }

    public static List<RecentAlbumItem> getRecentAlbums(Context context) {
        List<AmRecentAlbums.Entry> entries = AmRecentAlbums.load(context);
        List<RecentAlbumItem> result = new ArrayList<>(entries.size());
        for (AmRecentAlbums.Entry entry : entries) {
            RecentOutcome outcome = switch (entry.outcome()) {
                case MATCHED -> RecentOutcome.MATCHED;
                case BOUND -> RecentOutcome.BOUND;
                case NO_MOTION -> RecentOutcome.NO_MOTION;
                case UNMATCHED -> RecentOutcome.UNMATCHED;
                case EDITIONS -> RecentOutcome.EDITIONS;
                case FAILED -> RecentOutcome.FAILED;
            };
            result.add(new RecentAlbumItem(entry.album(), entry.artist(), outcome, entry.title()));
        }
        return List.copyOf(result);
    }

    public static void clearRecentAlbums(Context context) {
        AmRecentAlbums.clear(context);
    }

    public static List<AlbumBinding> getBindings(Context context) {
        List<AmBindings.Binding> raw = AmBindings.load(context);
        List<AlbumBinding> result = new ArrayList<>(raw.size());
        for (AmBindings.Binding binding : raw) {
            result.add(toPublicBinding(binding));
        }
        return List.copyOf(result);
    }

    public static List<AlbumBinding> removeBinding(Context context, AlbumBinding target) {
        Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        List<AmBindings.Binding> before = AmBindings.load(app);
        AmBindings.Binding raw = new AmBindings.Binding(
                target.localAlbum(), target.localArtist(), target.country(), target.albumId(),
                target.title(), target.artist(), target.netease() ? "netease" : target.local() ? "local" : "",
                target.songId());
        List<AmBindings.Binding> after = AmBindings.remove(before, raw);
        AmBindings.save(app, after);
        forgetUnused(app, before, after);
        return getBindings(app);
    }

    public static List<SearchCandidate> searchApple(Context context, String query, String country)
            throws ArtworkOperationException {
        String trimmed = query == null ? "" : query.trim();
        if (trimmed.isEmpty()) throw new ArtworkOperationException("empty_query", "");
        String market = normalizeCountryCode(country);
        if (market == null) market = getCountry(context);
        Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        AmNetwork network = new AmNetwork(() -> AmSettings.connected(app),
                reason -> AmSettings.trace(app, "ARTWORK_AM_BINDING_HTTP", reason));
        AmNetwork.Task task = new AmNetwork.Task();
        try {
            if (trimmed.contains("music.apple.com")) {
                AmIdentity.AppleLink link = AmIdentity.link(trimmed);
                AmPage.Album page = AmPage.album(
                        network.text(AmCatalog.pageUri(link.country(), link.albumId()), 3 * 1024 * 1024, task),
                        link.albumId());
                if (page.tracks().isEmpty()) throw new ArtworkOperationException("album_empty", "");
                String title = page.tracks().get(0).album();
                String artist = page.tracks().get(0).artist();
                String artwork = "";
                try {
                    List<AmPage.AlbumHit> lookup = AmPage.albumHits(
                            network.text(AmCatalog.albumLookupUri(link.country(), page.id()), 512 * 1024, task));
                    if (!lookup.isEmpty()) {
                        AmPage.AlbumHit hit = lookup.get(0);
                        title = hit.title();
                        artist = hit.artist();
                        artwork = hit.artwork();
                    }
                } catch (Exception ignored) { /* track table title/artist already available */ }
                return List.of(new SearchCandidate(
                        SearchSource.AM, link.country(), page.id(), title, artist,
                        "", artwork, false, "", page.id(), ""));
            }
            List<AmPage.AlbumHit> hits = AmCatalog.searchAlbums(
                    (uri, limit) -> network.text(uri, limit, task), trimmed, market);
            List<SearchCandidate> result = new ArrayList<>(hits.size());
            for (AmPage.AlbumHit hit : hits) {
                result.add(new SearchCandidate(
                        SearchSource.AM, market, hit.id(), hit.title(), hit.artist(),
                        hit.releaseDay(), hit.artwork(), hit.explicit(), "", hit.id(), ""));
            }
            return List.copyOf(result);
        } catch (ArtworkOperationException op) {
            throw op;
        } catch (AmFailure failure) {
            throw toException(failure);
        } catch (Exception error) {
            throw new ArtworkOperationException("search_failed", error.getClass().getSimpleName());
        }
    }

    public static List<SearchCandidate> searchNetease(Context context, String query) throws ArtworkOperationException {
        String trimmed = query == null ? "" : query.trim();
        if (trimmed.isEmpty()) throw new ArtworkOperationException("empty_query", "");
        Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        if (!NcmSession.enabled(app)) {
            throw new ArtworkOperationException("netease_source_disabled", "");
        }
        long epoch = NcmSession.epoch();
        NcmApi api = new NcmApi(app, () -> NcmSession.enabled(app)
                && NcmSession.epoch() == epoch && AmSettings.connected(app));
        AmNetwork.Task task = new AmNetwork.Task();
        try {
            NcmSearch.Input input = NcmSearch.input(trimmed);
            List<NcmSearch.Song> songs = input.songId().isEmpty()
                    ? api.search(input.terms(), task)
                    : List.of(api.song(input.songId(), task));
            List<SearchCandidate> result = new ArrayList<>(songs.size());
            for (NcmSearch.Song song : songs) {
                result.add(new SearchCandidate(
                        SearchSource.NETEASE, "cn", song.albumId(), song.album(), song.artist(),
                        song.title(), song.artwork(), false, song.id(), song.albumId(), song.title()));
            }
            return List.copyOf(result);
        } catch (AmFailure failure) {
            throw toException(failure);
        } catch (Exception error) {
            throw new ArtworkOperationException("search_failed", error.getClass().getSimpleName());
        }
    }

    public static AlbumBinding confirmAndBind(
            Context context,
            String localAlbum,
            String localArtist,
            SearchCandidate candidate) throws ArtworkOperationException {
        String cleanAlbum = localAlbum == null ? "" : localAlbum.trim();
        String cleanArtist = localArtist == null ? "" : localArtist.trim();
        if (cleanAlbum.isEmpty()) throw new ArtworkOperationException("local_album_required", "");
        Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        AmNetwork.Task task = new AmNetwork.Task();
        try {
            AmBindings.Binding binding;
            if (candidate.source() == SearchSource.NETEASE) {
                NcmSession.Session session = NcmSession.read(app);
                if (!NcmSession.enabled(app) || session == null) {
                    throw new ArtworkOperationException("netease_login_required", "");
                }
                NcmApi api = new NcmApi(app, () -> NcmSession.enabled(app)
                        && NcmSession.epoch() == session.epoch() && AmSettings.connected(app));
                api.cover(session, candidate.songId(), task);
                binding = new AmBindings.Binding(
                        cleanAlbum, cleanArtist, "cn", candidate.albumId(),
                        candidate.title(), candidate.artist(), "netease", candidate.songId());
            } else {
                AmNetwork network = new AmNetwork(() -> AmSettings.connected(app),
                        reason -> AmSettings.trace(app, "ARTWORK_AM_BINDING_HTTP", reason));
                AmPage.Album page = AmPage.album(
                        network.text(AmCatalog.pageUri(candidate.country(), candidate.id()), 3 * 1024 * 1024, task),
                        candidate.id());
                if (page.master() == null) {
                    throw new ArtworkOperationException("no_motion_cover", "");
                }
                binding = new AmBindings.Binding(
                        cleanAlbum, cleanArtist, candidate.country(), candidate.id(),
                        candidate.title(), candidate.artist());
            }
            if (!AmBindings.valid(binding)) {
                throw new ArtworkOperationException("invalid_binding", "");
            }
            List<AmBindings.Binding> before = AmBindings.load(app);
            List<AmBindings.Binding> after = AmBindings.put(before, binding);
            AmBindings.save(app, after);
            AmThumbnails.keep(app, candidate.artworkUrl(), binding.thumbnailScope(), binding.albumId());
            forgetUnused(app, before, after);
            return toPublicBinding(binding);
        } catch (ArtworkOperationException op) {
            throw op;
        } catch (AmFailure failure) {
            throw toException(failure);
        } catch (Exception error) {
            throw new ArtworkOperationException("bind_failed", error.getClass().getSimpleName());
        }
    }

    public static ImportedVideoInfo importAndBindLocalVideo(
            Context context,
            Uri uri,
            String localAlbum,
            String localArtist,
            IntConsumer onProgress,
            BooleanSupplier cancelled) throws ArtworkOperationException {
        String cleanAlbum = localAlbum == null ? "" : localAlbum.trim();
        String cleanArtist = localArtist == null ? "" : localArtist.trim();
        if (cleanAlbum.isEmpty()) throw new ArtworkOperationException("local_album_required", "");
        if (uri == null) throw new ArtworkOperationException("local_unreadable", "");
        Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        try {
            AmLocalVideos.Imported imported = AmLocalVideos.importVideo(
                    app, uri, onProgress != null ? onProgress : pct -> {},
                    cancelled != null ? cancelled : () -> false);
            AmBindings.Binding binding = AmBindings.Binding.local(
                    cleanAlbum, cleanArtist, imported.id(), imported.name());
            if (!AmBindings.valid(binding)) {
                AmLocalVideos.delete(app, imported.id());
                throw new ArtworkOperationException("invalid_binding", "");
            }
            List<AmBindings.Binding> before = AmBindings.load(app);
            List<AmBindings.Binding> after = AmBindings.put(before, binding);
            AmBindings.save(app, after);
            forgetUnused(app, before, after);
            return new ImportedVideoInfo(imported.id(), imported.name(), imported.width(), imported.height(),
                    imported.durationMs(), imported.bytes(), imported.cropped());
        } catch (AmFailure failure) {
            throw toException(failure);
        } catch (ArtworkOperationException op) {
            throw op;
        } catch (Exception error) {
            throw new ArtworkOperationException("local_unreadable", error.getClass().getSimpleName());
        }
    }

    public static Bitmap loadUrlThumbnail(Context context, String url, int sizePx) {
        return AmThumbnails.loadAlbum(context, url, sizePx);
    }

    public static Bitmap loadVideoThumbnail(File file, int sizePx) {
        return AmThumbnails.loadVideo(file, sizePx);
    }

    public static Bitmap loadBindingThumbnail(Context context, AlbumBinding binding, int sizePx) {
        if (binding == null) return null;
        if (binding.local()) {
            return AmThumbnails.loadVideo(AmLocalVideos.file(context, binding.albumId()), sizePx);
        }
        return AmThumbnails.loadBound(context, binding.thumbnailScope(), binding.albumId(), sizePx);
    }

    private static AlbumBinding toPublicBinding(AmBindings.Binding binding) {
        return new AlbumBinding(
                binding.localAlbum(), binding.localArtist(), binding.country(), binding.albumId(),
                binding.title(), binding.artist(), binding.songId(),
                binding.local(), binding.netease(), binding.thumbnailScope());
    }

    private static void forgetUnused(Context context, List<AmBindings.Binding> before, List<AmBindings.Binding> after) {
        for (AmBindings.Binding old : before) {
            boolean retained = false;
            for (AmBindings.Binding kept : after) {
                if (Objects.equals(old.thumbnailScope(), kept.thumbnailScope())
                        && Objects.equals(old.albumId(), kept.albumId())) {
                    retained = true;
                    break;
                }
            }
            if (!retained) {
                AmThumbnails.forget(context, old.thumbnailScope(), old.albumId());
                if (old.local()) AmLocalVideos.delete(context, old.albumId());
            }
        }
    }

    private static ArtworkOperationException toException(AmFailure failure) {
        String code = failure.reason;
        if (failure.status == Status.NO_MOTION && (code == null || code.isEmpty())) {
            code = "no_motion_cover";
        }
        return new ArtworkOperationException(code, failure.detail);
    }
}
