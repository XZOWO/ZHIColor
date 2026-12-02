package com.naivety.zhicolor.bridge.systemui.artwork;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Package-name filter for dynamic artwork playback.
 * Dynamic cover activates independently of lyrics takeover, so non-music apps (audiobooks, podcasts,
 * radio, reading, video, browsers, social feeds, SystemUI, self) are excluded by default while
 * allowing users to customize per-app exclusions or restore individual default-excluded packages.
 */
public final class ArtworkAppFilterPolicy {
    public static final Set<String> DEFAULT_EXCLUDED_PACKAGES = Collections.unmodifiableSet(new LinkedHashSet<>(java.util.List.of(
            // Audiobooks / Podcasts / Radio / Reading
            "com.ximalaya.ting.android",
            "com.ximalaya.ting.lite",
            "com.ximalaya.ting.kid",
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
            "com.kmxs.reader",
            "com.chaozh.iReaderFree",
            "com.baidu.yuedu",
            "com.fanqie.novel",
            "com.audible.application",
            "au.com.shiftyjelly.pocketcasts",
            "com.bambuna.podcastaddict",
            "com.google.android.apps.podcasts",
            "de.danoeh.antennapod",
            "com.castbox.audiobook.radio.podcast",
            "com.overdrive.mobile.android.libby",
            "com.storytel.app",
            // Video / Short Video / Streaming Media
            "tv.danmaku.bili",
            "com.bilibili.app.in",
            "tv.danmaku.bilibilihd",
            "com.ss.android.ugc.aweme",
            "com.ss.android.ugc.aweme.lite",
            "com.zhiliaoapp.musically",
            "com.smile.gifmaker",
            "com.kuaishou.nebula",
            "com.qiyi.video",
            "com.tencent.qqlive",
            "com.youku.phone",
            "com.hunantv.imgo.activity",
            "com.google.android.youtube",
            "com.netflix.mediaclient",
            "org.videolan.vlc",
            "com.mxtech.videoplayer.ad",
            "com.mxtech.videoplayer.pro",
            "is.xyz.mpv",
            // Social / Browsers / Internal
            "com.xingin.xhs",
            "com.sina.weibo",
            "com.tencent.mm",
            "com.tencent.mobileqq",
            "com.android.chrome",
            "org.mozilla.firefox",
            "com.quark.browser",
            "com.UCMobile",
            "com.heytap.browser",
            "com.coloros.browser",
            "com.android.systemui",
            "com.naivety.zhicolor"
    )));

    private ArtworkAppFilterPolicy() {}

    public static String normalizePackage(String packageName) {
        if (packageName == null) return "";
        String trimmed = packageName.trim();
        if (trimmed.isEmpty() || trimmed.length() > 256) return "";
        return trimmed;
    }

    public static boolean isDefaultExcluded(String packageName) {
        String pkg = normalizePackage(packageName);
        if (pkg.isEmpty()) return false;
        if (DEFAULT_EXCLUDED_PACKAGES.contains(pkg)) return true;
        String lower = pkg.toLowerCase(Locale.ROOT);
        for (String item : DEFAULT_EXCLUDED_PACKAGES) {
            if (item.equalsIgnoreCase(lower)) return true;
        }
        return false;
    }

    public static boolean isExcluded(
            String packageName,
            Set<String> userExcluded,
            Set<String> userAllowedDefaults) {
        String pkg = normalizePackage(packageName);
        if (pkg.isEmpty()) return false;
        if (userExcluded != null && userExcluded.contains(pkg)) return true;
        if (isDefaultExcluded(pkg)) {
            return userAllowedDefaults == null || !userAllowedDefaults.contains(pkg);
        }
        return false;
    }

    public static Set<String> sanitizePackages(Iterable<String> raw) {
        if (raw == null) return Set.of();
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String item : raw) {
            String normalized = normalizePackage(item);
            if (!normalized.isEmpty()) out.add(normalized);
        }
        return out.isEmpty() ? Set.of() : Collections.unmodifiableSet(out);
    }

    public static Set<String> effectiveExcluded(Set<String> userExcluded, Set<String> userAllowedDefaults) {
        LinkedHashSet<String> out = new LinkedHashSet<>(DEFAULT_EXCLUDED_PACKAGES);
        if (userAllowedDefaults != null) {
            for (String allowed : userAllowedDefaults) {
                String clean = normalizePackage(allowed);
                out.removeIf(item -> item.equalsIgnoreCase(clean));
            }
        }
        if (userExcluded != null) {
            for (String added : userExcluded) {
                String clean = normalizePackage(added);
                if (!clean.isEmpty()) out.add(clean);
            }
        }
        return Collections.unmodifiableSet(out);
    }
}
