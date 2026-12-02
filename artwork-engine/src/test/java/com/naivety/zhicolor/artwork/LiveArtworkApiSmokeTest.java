package com.naivety.zhicolor.artwork;

import java.net.URI;
import java.util.List;
import org.junit.Assume;
import org.junit.Test;
import static org.junit.Assert.*;
import com.naivety.zhicolor.artwork.contract.ArtworkContract;
import com.naivety.zhicolor.artwork.contract.ArtworkQuery;

/** Opt-in live network smoke verification invoked with -Dzhicolor.liveApiTest=true. */
public class LiveArtworkApiSmokeTest {
    private static boolean liveEnabled() {
        return Boolean.getBoolean("zhicolor.liveApiTest")
                || "1".equals(System.getenv("ZHICOLOR_LIVE_API_TEST"));
    }

    @Test
    public void appleMusicPublicCatalogPageAndMotionHlsParseLive() throws Exception {
        Assume.assumeTrue(liveEnabled());
        AmNetwork network = new AmNetwork(() -> true);
        AmNetwork.Task task = new AmNetwork.Task();
        List<AmPage.AlbumHit> hits = AmCatalog.searchAlbums(
                (uri, limit) -> network.text(uri, limit, task),
                "1989 (Taylor's Version)",
                "us");
        assertFalse("Apple Music search should return album hits", hits.isEmpty());

        AmPage.Album motionAlbum = null;
        for (int i = 0; i < Math.min(hits.size(), 5); i++) {
            AmPage.AlbumHit hit = hits.get(i);
            AmPage.Album candidate = AmPage.album(
                    network.text(AmCatalog.pageUri("us", hit.id()), 3 * 1024 * 1024, task),
                    hit.id());
            if (candidate.master() != null) {
                motionAlbum = candidate;
                break;
            }
        }
        assertNotNull("Expected an animated Apple Music album with motion master playlist", motionAlbum);
        assertFalse(motionAlbum.tracks().isEmpty());

        ArtworkQuery query = new ArtworkQuery(
                motionAlbum.tracks().get(0).title(),
                motionAlbum.tracks().get(0).artist(),
                motionAlbum.tracks().get(0).album(),
                motionAlbum.tracks().get(0).durationMs(),
                "",
                1080, 1080,
                ArtworkContract.MAX_RESOLUTION, ArtworkContract.MAX_RESOLUTION,
                ArtworkContract.MAX_FILE_BYTES);
        String masterText = network.text(motionAlbum.master(), 256 * 1024, task);
        List<AmHls.Variant> variants = AmHls.variants(motionAlbum.master(), masterText, query);
        assertFalse("Expected at least one 1080x1080 AVC SDR variant", variants.isEmpty());

        AmHls.Variant selected = variants.get(0);
        String childText = network.text(selected.uri(), 256 * 1024, task);
        AmHls.FilePlan plan = AmHls.filePlan(selected.uri(), childText, ArtworkContract.MAX_FILE_BYTES);
        assertNotNull(plan.uri());
        assertTrue(plan.bytes() > 0 && plan.bytes() <= ArtworkContract.MAX_FILE_BYTES);
        System.out.println("LIVE_AM_OK albumId=" + motionAlbum.id()
                + " tracks=" + motionAlbum.tracks().size()
                + " variants=" + variants.size()
                + " bytes=" + plan.bytes()
                + " durationSec=" + plan.durationSeconds());
    }

    @Test
    public void neteasePublicSearchAndQrKeyEndpointRespondLive() throws Exception {
        Assume.assumeTrue(liveEnabled());
        AmNetwork network = new AmNetwork(
                () -> true,
                reason -> {},
                uri -> (java.net.HttpURLConnection) uri.toURL().openConnection(),
                AmNetwork::stageBudgetMs,
                NcmProtocol::validateApi);
        AmNetwork.Task task = new AmNetwork.Task();
        NcmApi api = new NcmApi(network, epoch -> {});

        List<NcmSearch.Song> songs = api.search("晴天", task);
        assertFalse("NetEase cloudsearch should return songs", songs.isEmpty());
        NcmSearch.Song first = songs.get(0);
        assertFalse(first.id().isEmpty());
        assertFalse(first.title().isEmpty());

        NcmApi.Qr qr = api.qr(task);
        assertFalse("NetEase QR key should be non-empty", qr.key().isEmpty());
        assertTrue("NetEase QR url should use HTTPS", qr.url().startsWith("https://"));

        URI qrUri = URI.create(qr.url());
        assertNotNull(qrUri.getHost());
        boolean[][] matrix = NcmQrGenerator.encodeMatrix(qr.url(), 200);
        assertTrue(matrix.length >= 200);

        System.out.println("LIVE_NCM_OK searchCount=" + songs.size()
                + " sampleSongId=" + first.id()
                + " qrMatrix=" + matrix.length);
    }
}
