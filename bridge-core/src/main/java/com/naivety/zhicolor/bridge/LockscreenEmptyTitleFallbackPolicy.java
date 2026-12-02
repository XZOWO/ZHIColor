package com.naivety.zhicolor.bridge;

/**
 * Pure-JVM policy for handling empty/blank lockscreen media titles published by Bluetooth/car
 * lyric players before the first lyric line arrives or on tracks without lyrics.
 *
 * <p>When a live lyric line IS present (non-blank), this policy leaves it completely untouched so
 * lyrics continue to show in the lockscreen title once active. Only when the title is blank does it
 * synthesize the real song title from known provider/session identity or a composite artist label
 * (e.g. {@code "歌名 - 歌手"} / {@code "歌名-歌手"} / {@code "歌手 - 歌名"}).
 */
public final class LockscreenEmptyTitleFallbackPolicy {
    private LockscreenEmptyTitleFallbackPolicy() {
    }

    public static boolean isBlankTitle(CharSequence title) {
        return TrackIdentity.isBlankDisplayText(title);
    }

    /**
     * Resolves a fallback song title ONLY when {@code incomingTitle} is blank.
     *
     * @return non-empty song title to show instead of an empty title bar, or {@code null} when
     *         {@code incomingTitle} already has visible content or no reliable fallback exists.
     */
    public static String resolveFallbackTitle(
            CharSequence incomingTitle,
            CharSequence incomingArtist,
            String providerSongName,
            String providerArtist,
            String lastStableTitle,
            String lastStableArtist) {
        if (!isBlankTitle(incomingTitle)) {
            return null;
        }
        String artist = incomingArtist == null ? "" : incomingArtist.toString().trim();
        String cleanProviderTitle = sanitize(providerSongName);
        String cleanProviderArtist = sanitize(providerArtist);
        String cleanLastTitle = sanitize(lastStableTitle);
        String cleanLastArtist = sanitize(lastStableArtist);

        if (!cleanProviderTitle.isEmpty()
                && artistCompatibleWithTrack(artist, cleanProviderTitle, cleanProviderArtist)) {
            return cleanProviderTitle;
        }
        if (!cleanLastTitle.isEmpty()
                && artistCompatibleWithTrack(artist, cleanLastTitle, cleanLastArtist)) {
            return cleanLastTitle;
        }
        if (!artist.isEmpty()) {
            String extracted = TrackIdentity.extractFallbackTitleFromComposite(
                    artist,
                    !cleanProviderTitle.isEmpty() ? cleanProviderTitle : cleanLastTitle,
                    !cleanProviderArtist.isEmpty() ? cleanProviderArtist : cleanLastArtist);
            if (!isBlankTitle(extracted)) {
                return extracted.trim();
            }
        }
        return null;
    }

    private static boolean artistCompatibleWithTrack(
            String incomingArtist,
            String knownTitle,
            String knownArtist) {
        if (incomingArtist.isEmpty()) {
            return true;
        }
        String hintKey = TrackIdentity.buildKey(knownTitle, knownArtist);
        if (TrackIdentity.compositeArtistMatchesHint(incomingArtist, hintKey)) {
            return true;
        }
        if (TrackIdentity.artistCarriesTrackTitle(incomingArtist, knownTitle)) {
            return true;
        }
        if (!knownArtist.isEmpty()) {
            String directKey = TrackIdentity.buildKey(knownTitle, incomingArtist);
            if (TrackIdentity.matchesHintKey(hintKey, directKey)) {
                return true;
            }
        }
        return false;
    }

    private static String sanitize(String value) {
        if (TrackIdentity.isBlankDisplayText(value)) {
            return "";
        }
        return value.trim();
    }
}
