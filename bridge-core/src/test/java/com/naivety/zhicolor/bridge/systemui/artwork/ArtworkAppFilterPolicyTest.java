package com.naivety.zhicolor.bridge.systemui.artwork;

import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.*;

public class ArtworkAppFilterPolicyTest {
    @Test
    public void excludesBuiltInAudiobooksPodcastsVideoBrowsersAndSelf() {
        for (String pkg : new String[] {
                "com.ximalaya.ting.android",
                "com.ximalaya.ting.lite",
                "fm.qingting.qtradio",
                "com.bubei.tingshu",
                "cn.xs.fm",
                "cn.kuwo.tingshu",
                "com.luojilab.player",
                "xyz.cosmos.app",
                "com.tencent.wehear",
                "com.tencent.weread",
                "com.qidian.QDReader",
                "com.dragon.read",
                "com.audible.application",
                "tv.danmaku.bili",
                "com.ss.android.ugc.aweme",
                "com.google.android.youtube",
                "org.videolan.vlc",
                "com.xingin.xhs",
                "com.android.chrome",
                "com.android.systemui",
                "com.naivety.zhicolor"
        }) {
            assertTrue("Expected default exclusion for " + pkg,
                    ArtworkAppFilterPolicy.isExcluded(pkg, Set.of(), Set.of()));
        }
    }

    @Test
    public void allowsMusicAppsUnlessExplicitlyExcludedByUser() {
        for (String musicPkg : new String[] {
                "com.apple.android.music",
                "com.netease.cloudmusic",
                "com.tencent.qqmusic",
                "com.kugou.android",
                "com.spotify.music",
                "com.salt.music"
        }) {
            assertFalse(ArtworkAppFilterPolicy.isExcluded(musicPkg, Set.of(), Set.of()));
            assertTrue(ArtworkAppFilterPolicy.isExcluded(musicPkg, Set.of(musicPkg), Set.of()));
        }
    }

    @Test
    public void allowsUserToOverrideSpecificDefaultExcludedPackage() {
        assertTrue(ArtworkAppFilterPolicy.isExcluded("com.ximalaya.ting.android", Set.of(), Set.of()));
        assertFalse(ArtworkAppFilterPolicy.isExcluded(
                "com.ximalaya.ting.android",
                Set.of(),
                Set.of("com.ximalaya.ting.android")));
        Set<String> effective = ArtworkAppFilterPolicy.effectiveExcluded(
                Set.of("com.example.custom"),
                Set.of("com.ximalaya.ting.android"));
        assertFalse(effective.contains("com.ximalaya.ting.android"));
        assertTrue(effective.contains("com.example.custom"));
    }

    @Test
    public void ignoresBlankNullAndOversizedPackageNames() {
        assertEquals("", ArtworkAppFilterPolicy.normalizePackage(null));
        assertEquals("", ArtworkAppFilterPolicy.normalizePackage("   "));
        assertEquals("", ArtworkAppFilterPolicy.normalizePackage("a".repeat(300)));
        assertFalse(ArtworkAppFilterPolicy.isExcluded(null, Set.of(), Set.of()));
        assertFalse(ArtworkAppFilterPolicy.isExcluded("   ", Set.of(), Set.of()));
    }
}
