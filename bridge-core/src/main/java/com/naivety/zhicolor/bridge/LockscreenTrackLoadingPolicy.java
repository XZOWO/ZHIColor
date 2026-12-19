package com.naivety.zhicolor.bridge;

import java.util.HashSet;
import java.util.Set;

/** Holds the lyric page only for a bounded change of track on a known lyric player. */
final class LockscreenTrackLoadingPolicy {
    private static final long DELIVERY_GRACE_MS = 1_200L;
    private static final String MARKER = LyricTextSanitizer.LOADING_DOTS_MARKER;

    // ColorOS 17 discards a non-empty list of <= 3 lines immediately. Keep all four rows
    // invisible and the first one current for the entire wait, including delivery grace.
    static final String DOTS = "[00:00.00]" + MARKER + "\n[00:10.00]" + MARKER
            + "\n[00:20.00]" + MARKER + "\n[00:30.00]" + MARKER;

    private final Set<String> eligiblePackages = new HashSet<>();
    private String activePackage = "";
    private String activeTrackKey = "";
    private String expiredPackage = "";
    private String expiredTrackKey = "";
    private long deadlineUptimeMs;
    private boolean deliveryRetried;

    /** Only a new wait arms a timer. Duplicate updates never extend the current wait. */
    synchronized long begin(String pkg, String key, boolean visible, long now) {
        if (!visible || !eligiblePackages.contains(pkg) || key == null || key.isEmpty()
                || key.startsWith("|") || (pkg.equals(expiredPackage) && key.equals(expiredTrackKey))
                || (pkg.equals(activePackage) && key.equals(activeTrackKey))) return 0L;
        expiredPackage = "";
        expiredTrackKey = "";
        activePackage = pkg;
        activeTrackKey = key;
        deliveryRetried = false;
        deadlineUptimeMs = now + LyricRuntimeHandoffPolicy.MAX_WAIT_MILLIS;
        return deadlineUptimeMs;
    }

    synchronized boolean matchesDeadline(String pkg, String key, long deadline) {
        return isLoadingForPackage(pkg) && activeTrackKey.equals(key) && deadline == deadlineUptimeMs;
    }

    synchronized long retryReadyPayload(
            String pkg, String key, long expectedDeadline, long now, boolean ready) {
        if (!ready || deliveryRetried || !matchesDeadline(pkg, key, expectedDeadline)
                || now < deadlineUptimeMs) return 0L;
        deliveryRetried = true;
        deadlineUptimeMs = now + DELIVERY_GRACE_MS;
        return deadlineUptimeMs;
    }

    synchronized boolean onTimeoutFired(String pkg, String key, long deadline) {
        if (!matchesDeadline(pkg, key, deadline)) return false;
        expiredPackage = pkg;
        expiredTrackKey = key;
        clearWait();
        return true;
    }

    synchronized boolean onRealLyricsAccepted(String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        eligiblePackages.add(pkg);
        boolean wasLoading = isLoadingForPackage(pkg);
        expiredPackage = "";
        expiredTrackKey = "";
        clearWait();
        return wasLoading;
    }

    synchronized void clearWait() {
        activePackage = "";
        activeTrackKey = "";
        deadlineUptimeMs = 0L;
    }

    synchronized void reset() {
        clearWait();
        eligiblePackages.clear();
        expiredPackage = "";
        expiredTrackKey = "";
    }

    synchronized boolean isLoading() {
        return !activePackage.isEmpty();
    }

    synchronized boolean isLoadingForPackage(String pkg) {
        return isLoading() && activePackage.equals(pkg);
    }

    synchronized String activeTrackKey() {
        return activeTrackKey;
    }

    /** Null leaves the card unchanged. A late blank card must not remove matching real lyrics. */
    synchronized String cardLyrics(String pkg, boolean visible, String nativeLyrics,
                                   boolean supported, String boundLyrics) {
        if (!visible) return null;
        if (isLoadingForPackage(pkg)) return DOTS;
        if (boundLyrics == null || boundLyrics.isEmpty()) return null;
        String display = isMissing(nativeLyrics) ? boundLyrics : nativeLyrics;
        String padded = padShortLyrics(display);
        return supported && padded.equals(nativeLyrics) ? null : padded;
    }

    // A cached single marker or reformatted loading rows carry no real lyric text.
    static boolean isMissing(String lyrics) {
        if (lyrics == null || lyrics.trim().isEmpty() || DOTS.equals(lyrics)) return true;
        if (!lyrics.contains(MARKER)) return false;
        for (String line : lyrics.split("\n")) {
            String row = line.trim();
            if (row.isEmpty()) continue;
            if (row.startsWith("[") && LyricInfoContract.containsTimedLrc(row)) {
                row = row.substring(row.indexOf(']') + 1);
            }
            if (!LyricTextSanitizer.isLoadingDotsMarker(row)) return false;
        }
        return true;
    }

    // Only the plugin needs the minimum row count. Never insert rows before a real lyric,
    // modify the renderer model, or count LRC headers and blank rows as timed lyrics.
    static String padShortLyrics(String lyrics) {
        int count = 0;
        for (int start = 0; start < lyrics.length();) {
            int end = lyrics.indexOf('\n', start);
            if (end < 0) end = lyrics.length();
            String row = lyrics.substring(start, end).trim();
            if (row.startsWith("[")) {
                int close = row.indexOf(']');
                if (close > 0 && close + 1 < row.length()
                        && LyricInfoContract.containsTimedLrc(row) && ++count >= 4) return lyrics;
            }
            start = end + 1;
        }
        if (count == 0) return lyrics;
        StringBuilder out = new StringBuilder(lyrics);
        for (int i = count; i < 4; i++) out.append("\n[999:5").append(i).append(".00]").append(MARKER);
        return out.toString();
    }
}
