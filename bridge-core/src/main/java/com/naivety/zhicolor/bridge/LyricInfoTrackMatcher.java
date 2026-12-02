package com.naivety.zhicolor.bridge;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

final class LyricInfoTrackMatcher {
    private static final Pattern ANY_LRC_TIME_TAG =
            Pattern.compile("[\\[<][0-9]{1,3}:[0-9]{2}(?:[.:][0-9]{1,3})?[\\]>]");
    private static final Pattern LRC_TITLE_TAG = Pattern.compile(
            "(?im)^\\s*\\[ti\\s*:(.*?)]\\s*$");
    private static final Pattern LRC_ARTIST_TAG = Pattern.compile(
            "(?im)^\\s*\\[ar\\s*:(.*?)]\\s*$");
    private static final Pattern TITLE_ARTIST_SEPARATOR = Pattern.compile(
            "\\s+[-–—]\\s+");
    private static final Pattern PLAYER_PACKAGE = Pattern.compile(
            "[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)+");

    private LyricInfoTrackMatcher() {
    }

    static boolean payloadMatchesTrack(
            LyricInfoContract.Payload payload,
            String title,
            String artist) {
        if (payload == null || isEmpty(title)) {
            return false;
        }
        String actualKey = TrackIdentity.buildKey(title, artist);
        String payloadTrackHintKey = normalizePayloadTrackHintKey(payload);
        boolean trackKeyMatched = !isEmpty(payloadTrackHintKey)
                && (TrackIdentity.matchesHintKey(payloadTrackHintKey, actualKey)
                || isLiveLyricInTitleForHintKey(payload, payloadTrackHintKey, title, artist));
        if (!isEmpty(payload.trackKey)
                && !trackKeyMatched) {
            return false;
        }

        // A Provider stable key is authoritative. Ordinary lyric text must never veto an
        // already matched identity merely because an early line happens to contain "A - B".
        if (trackKeyMatched) {
            return true;
        }

        String lyricHintKey = inferTrackHintKey(firstNonEmpty(payload.rawLyric, payload.lyric));
        boolean lyricHintMatched = !isEmpty(lyricHintKey)
                && (TrackIdentity.matchesHintKey(lyricHintKey, actualKey)
                || isLiveLyricInTitleForHintKey(payload, lyricHintKey, title, artist));
        if (!isEmpty(lyricHintKey)
                && !lyricHintMatched) {
            return false;
        }

        if (lyricHintMatched) {
            return true;
        }

        if (isEmpty(payload.songName)) {
            // Identity-less timed text is bound to the observed SystemUI metadata when accepted.
            // It cannot independently authorize retaining a model for an arbitrary later track.
            return false;
        }
        String payloadNameKey = TrackIdentity.buildKey(payload.songName, payload.artist);
        return TrackIdentity.matchesHintKey(payloadNameKey, actualKey)
                || isLiveLyricInTitleForHintKey(payload, payloadNameKey, title, artist);
    }

    /**
     * Returns {@code true} when incoming SystemUI metadata represents the active track in
     * live-lyric-in-title mode (e.g. NetEase Cloud Music Bluetooth/car lyrics setting
     * {@code title = <lyric line>} and {@code artist = <Song Title>} or {@code <Song - Artist>})
     * rather than a real track change.
     */
    static boolean isLiveLyricInTitleMutation(
            LyricInfoContract.Payload payload,
            String stableTitle,
            String stableArtist,
            String incomingTitle,
            String incomingArtist) {
        if (TrackIdentity.isBlankDisplayText(incomingTitle)) {
            return false;
        }
        String actualKey = TrackIdentity.buildKey(incomingTitle, incomingArtist);
        if (!TrackIdentity.isBlankDisplayText(stableTitle)) {
            String stableKey = TrackIdentity.buildKey(stableTitle, stableArtist);
            if (TrackIdentity.matchesHintKey(stableKey, actualKey)) {
                return false;
            }
            if (TrackIdentity.isLiveLyricInTitleIdentity(
                    stableTitle,
                    stableArtist,
                    incomingTitle,
                    incomingArtist)) {
                return true;
            }
            if (payload != null
                    && TrackIdentity.isLiveLyricInTitleCandidateNeedingTextCheck(
                            stableTitle,
                            stableArtist,
                            incomingTitle,
                            incomingArtist)
                    && payloadContainsLyricLine(payload, incomingTitle)) {
                return true;
            }
        }
        if (payload != null) {
            String payloadHintKey = normalizePayloadTrackHintKey(payload);
            if (isEmpty(payloadHintKey)) {
                payloadHintKey = isEmpty(payload.songName)
                        ? inferTrackHintKey(firstNonEmpty(payload.rawLyric, payload.lyric))
                        : TrackIdentity.buildKey(payload.songName, payload.artist);
            }
            if (!isEmpty(payloadHintKey)) {
                if (TrackIdentity.matchesHintKey(payloadHintKey, actualKey)) {
                    return false;
                }
                return isLiveLyricInTitleForHintKey(
                        payload,
                        payloadHintKey,
                        incomingTitle,
                        incomingArtist);
            }
        }
        return false;
    }

    static boolean isLiveLyricInTitleForHintKey(
            LyricInfoContract.Payload payload,
            String hintKey,
            String incomingTitle,
            String incomingArtist) {
        if (isEmpty(hintKey) || isEmpty(incomingTitle)) {
            return false;
        }
        String[] expected = TrackIdentity.splitKey(hintKey);
        String expectedTitle = expected[0];
        String expectedArtist = expected[1];
        if (TrackIdentity.isLiveLyricInTitleIdentity(
                expectedTitle,
                expectedArtist,
                incomingTitle,
                incomingArtist)) {
            return true;
        }
        return payload != null
                && TrackIdentity.isLiveLyricInTitleCandidateNeedingTextCheck(
                        expectedTitle,
                        expectedArtist,
                        incomingTitle,
                        incomingArtist)
                && payloadContainsLyricLine(payload, incomingTitle);
    }

    static boolean payloadContainsLyricLine(
            LyricInfoContract.Payload payload,
            String candidateLine) {
        if (payload == null) {
            return false;
        }
        String normQuery = normalizeCompactLyricText(candidateLine);
        if (normQuery.isEmpty()) {
            return false;
        }
        if (timedTextContainsLine(payload.lyric, normQuery)) {
            return true;
        }
        if (timedTextContainsLine(payload.translationLyric, normQuery)) {
            return true;
        }
        return !isEmpty(payload.rawLyric)
                && !payload.rawLyric.equals(payload.lyric)
                && timedTextContainsLine(payload.rawLyric, normQuery);
    }

    private static boolean timedTextContainsLine(String timedText, String normQuery) {
        if (isEmpty(timedText)) {
            return false;
        }
        for (String rawLine : splitRawLyricLines(timedText)) {
            String plain = ANY_LRC_TIME_TAG.matcher(rawLine).replaceAll("");
            String normLine = normalizeCompactLyricText(plain);
            if (normLine.isEmpty()) {
                continue;
            }
            if (normLine.equals(normQuery)) {
                return true;
            }
            if (normQuery.length() >= 4
                    && normLine.length() >= 4
                    && (normLine.contains(normQuery) || normQuery.contains(normLine))) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeCompactLyricText(String value) {
        if (isEmpty(value)) {
            return "";
        }
        String nfkc = Normalizer.normalize(value, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        StringBuilder compact = new StringBuilder(nfkc.length());
        for (int i = 0; i < nfkc.length(); i++) {
            char ch = nfkc.charAt(i);
            if (Character.isLetterOrDigit(ch)) {
                compact.append(ch);
            }
        }
        return compact.toString();
    }

    /**
     * provider-core publishes TrackIdentity.buildStableKey as
     * {@code id|title|artist|durationSeconds}. Bridge's display matcher uses
     * {@code title|artist}; normalize the standard Provider form before applying the strict
     * track gate instead of treating the leading id as a title.
     */
    static String normalizePayloadTrackHintKey(String trackKey) {
        if (isEmpty(trackKey)) {
            return "";
        }
        String[] parts = trackKey.split("\\|", -1);
        if (parts.length != 4 || !isNonNegativeLong(parts[3])) {
            return trackKey;
        }
        return TrackIdentity.buildKey(parts[1], parts[2]);
    }

    private static String normalizePayloadTrackHintKey(LyricInfoContract.Payload payload) {
        String trackKey = payload.trackKey;
        if (!isEmpty(trackKey)
                && ("lyricon".equals(payload.provider) || "lyricon".equals(payload.source))) {
            // LyriconPayloadEncoder emits player|songId|title|artist, unlike provider-core's
            // id|title|artist|duration. Match the known fields first so a literal pipe in
            // a title, artist or song id does not move the identity boundaries.
            String suffix = '|' + nullToEmpty(payload.songId) + '|'
                    + nullToEmpty(payload.songName) + '|' + nullToEmpty(payload.artist);
            int packageEnd = trackKey.length() - suffix.length();
            if (packageEnd > 0 && trackKey.endsWith(suffix)
                    && PLAYER_PACKAGE.matcher(trackKey.substring(0, packageEnd)).matches()) {
                return TrackIdentity.buildKey(payload.songName, payload.artist);
            }
            String[] parts = trackKey.split("\\|", -1);
            if (parts.length == 4 && PLAYER_PACKAGE.matcher(parts[0]).matches()) {
                return TrackIdentity.buildKey(parts[2], parts[3]);
            }
        }
        return normalizePayloadTrackHintKey(trackKey);
    }

    private static boolean isNonNegativeLong(String value) {
        if (isEmpty(value)) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            if (!Character.isDigit(value.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    static String inferTrackHintKey(String rawLyric) {
        if (isEmpty(rawLyric)) {
            return "";
        }
        java.util.regex.Matcher titleTag = LRC_TITLE_TAG.matcher(rawLyric);
        java.util.regex.Matcher artistTag = LRC_ARTIST_TAG.matcher(rawLyric);
        String taggedTitle = titleTag.find() ? titleTag.group(1).trim() : "";
        String taggedArtist = artistTag.find() ? artistTag.group(1).trim() : "";
        if (!isEmpty(taggedTitle)) {
            return TrackIdentity.buildLrcHintKey(taggedTitle, taggedArtist);
        }

        int checked = 0;
        for (String rawLine : splitRawLyricLines(rawLyric)) {
            if (checked++ >= 8) {
                break;
            }
            String text = ANY_LRC_TIME_TAG.matcher(rawLine).replaceAll("").trim();
            if (isEmpty(text) || text.length() > 160) {
                continue;
            }
            java.util.regex.Matcher separator = TITLE_ARTIST_SEPARATOR.matcher(text);
            if (!separator.find() || separator.start() <= 0 || separator.end() >= text.length()) {
                continue;
            }
            String title = text.substring(0, separator.start()).trim();
            String artist = text.substring(separator.end()).trim();
            artist = artist.replaceFirst("\\s*[\\(（].*$", "").trim();
            if (!isEmpty(title) && !isEmpty(artist)) {
                return TrackIdentity.buildKey(title, artist);
            }
        }
        return "";
    }

    private static String[] splitRawLyricLines(String rawLyric) {
        return rawLyric.replace("\r\n", "\n").replace('\r', '\n').split("\n");
    }

    private static String firstNonEmpty(String first, String second) {
        return isEmpty(first) ? nullToEmpty(second) : first;
    }

    private static boolean isEmpty(String value) {
        return value == null || value.isEmpty();
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
