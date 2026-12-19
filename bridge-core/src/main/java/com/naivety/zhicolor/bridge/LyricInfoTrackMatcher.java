package com.naivety.zhicolor.bridge;

import java.text.Normalizer;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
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
                || isLiveLyricInTitleForHintKey(payload, payloadTrackHintKey, title, artist)
                || isContaminatedHintKeyForTrack(payload, payloadTrackHintKey, title, artist));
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
                || isLiveLyricInTitleForHintKey(payload, payloadNameKey, title, artist)
                || isContaminatedPayloadForTrack(payload, payload.songName, payload.artist, title, artist);
    }

    private static boolean isContaminatedHintKeyForTrack(
            LyricInfoContract.Payload payload,
            String hintKey,
            String actualTitle,
            String actualArtist) {
        if (isEmpty(hintKey)) {
            return false;
        }
        String[] parts = TrackIdentity.splitKey(hintKey);
        return isContaminatedPayloadForTrack(payload, parts[0], parts[1], actualTitle, actualArtist);
    }

    private static boolean isContaminatedPayloadForTrack(
            LyricInfoContract.Payload payload,
            String payloadTitle,
            String payloadArtist,
            String actualTitle,
            String actualArtist) {
        if (payload == null
                || isEmpty(actualTitle)
                || isEmpty(payloadTitle)
                || isEmpty(payloadArtist)) {
            return false;
        }
        if (TrackIdentity.matchesHintKey(
                TrackIdentity.buildKey(payloadTitle, ""),
                TrackIdentity.buildKey(actualTitle, ""))) {
            return false;
        }
        if (!isEmpty(actualArtist) && TrackIdentity.isSameArtist(payloadTitle, actualArtist)) {
            return false;
        }
        String actualKey = TrackIdentity.buildKey(actualTitle, actualArtist);
        boolean artistCarriesTitle = TrackIdentity.compositeArtistMatchesHint(payloadArtist, actualKey)
                || TrackIdentity.isSameArtist(payloadArtist, actualTitle)
                || (isEmpty(actualArtist)
                && TrackIdentity.artistCarriesTrackTitle(payloadArtist, actualTitle));
        return artistCarriesTitle && payloadContainsLyricLine(payload, payloadTitle);
    }

    /** Same tolerance the dynamic artwork identity policy applies to one track's duration. */
    static final long LIVE_LYRIC_DURATION_TOLERANCE_MS = 3_000L;

    /** Which identity a live-lyric-in-title mutation belongs to. */
    enum LiveLyricIdentity {
        /** Not a live-lyric mutation: the incoming title is the track identity. */
        NONE,
        /** A lyric line of the track SystemUI already shows; keep the stable title/artist. */
        STABLE_TRACK,
        /** A lyric line of the named payload's song; take the identity from that payload. */
        PAYLOAD_TRACK
    }

    /**
     * A different host media ID, or a duration that moved by more than the tolerance, is a new
     * track whatever the title text looks like. A missing value on either side is unknown, not a
     * change.
     */
    static boolean hasHardIdentityChange(
            String previousMediaId,
            long previousDurationMs,
            String incomingMediaId,
            long incomingDurationMs) {
        if (!isEmpty(previousMediaId) && !isEmpty(incomingMediaId)
                && !previousMediaId.equals(incomingMediaId)) {
            return true;
        }
        return previousDurationMs > 0L && incomingDurationMs > 0L
                && Math.abs(previousDurationMs - incomingDurationMs)
                > LIVE_LYRIC_DURATION_TOLERANCE_MS;
    }

    static boolean isLiveLyricInTitleMutation(
            LyricInfoContract.Payload boundPayload,
            LyricInfoContract.Payload incomingPayload,
            String stableTitle,
            String stableArtist,
            String incomingTitle,
            String incomingArtist) {
        return classifyLiveLyricInTitle(
                boundPayload,
                incomingPayload,
                stableTitle,
                stableArtist,
                incomingTitle,
                incomingArtist) != LiveLyricIdentity.NONE;
    }

    /**
     * Classifies incoming SystemUI metadata in live-lyric-in-title mode (Bluetooth/car/status-bar
     * lyrics put the current line into the title) against a genuine track change. The text alone
     * cannot see the host media ID or duration: callers veto the result with
     * {@link #hasHardIdentityChange} wherever those are available.
     *
     * @param boundPayload    the payload already bound to {@code stableTitle}/{@code stableArtist},
     *                        or {@code null}
     * @param incomingPayload the payload carried by the incoming metadata, or {@code null}
     */
    static LiveLyricIdentity classifyLiveLyricInTitle(
            LyricInfoContract.Payload boundPayload,
            LyricInfoContract.Payload incomingPayload,
            String stableTitle,
            String stableArtist,
            String incomingTitle,
            String incomingArtist) {
        if (TrackIdentity.isBlankDisplayText(incomingTitle)) {
            return LiveLyricIdentity.NONE;
        }
        String actualKey = TrackIdentity.buildKey(incomingTitle, incomingArtist);
        String incomingIdentity = payloadIdentityHintKey(incomingPayload);
        // A payload naming the incoming title describes a real song, not a lyric line.
        if (!isEmpty(incomingIdentity)
                && TrackIdentity.matchesHintKey(incomingIdentity, actualKey)) {
            return LiveLyricIdentity.NONE;
        }
        if (!TrackIdentity.isBlankDisplayText(stableTitle)) {
            String stableKey = TrackIdentity.buildKey(stableTitle, stableArtist);
            if (TrackIdentity.matchesHintKey(stableKey, actualKey)) {
                return LiveLyricIdentity.NONE;
            }
            if (TrackIdentity.isLiveLyricInTitleIdentity(
                    stableTitle,
                    stableArtist,
                    incomingTitle,
                    incomingArtist)) {
                return LiveLyricIdentity.STABLE_TRACK;
            }
            // Lyric text is evidence only for the track it belongs to. A new song's own payload
            // often contains its title as a line, so it never vouches for the stable track unless
            // it names that track.
            LyricInfoContract.Payload evidence = payloadNamesTrack(incomingPayload, stableKey)
                    ? incomingPayload
                    : payloadCanVouchForBoundTrack(boundPayload, stableKey) ? boundPayload : null;
            if (evidence != null
                    && TrackIdentity.isLiveLyricInTitleCandidateNeedingTextCheck(
                            stableTitle,
                            stableArtist,
                            incomingTitle,
                            incomingArtist)
                    && payloadContainsLyricLine(evidence, incomingTitle)) {
                return LiveLyricIdentity.STABLE_TRACK;
            }
        }
        // The title may instead be a line of the song a payload names, for example a new track
        // that starts while Bluetooth lyrics are already on. The caller then takes that payload's
        // song name, so only a payload that carries one can establish this.
        LyricInfoContract.Payload named = incomingPayload != null ? incomingPayload : boundPayload;
        if (named != null && !TrackIdentity.isBlankDisplayText(named.songName)) {
            String namedKey = TrackIdentity.buildKey(named.songName, named.artist);
            if (!TrackIdentity.matchesHintKey(namedKey, actualKey)
                    && isLiveLyricInTitleForHintKey(named, namedKey, incomingTitle, incomingArtist)) {
                return LiveLyricIdentity.PAYLOAD_TRACK;
            }
        }
        return LiveLyricIdentity.NONE;
    }

    /**
     * The payload's own identity: the Provider stable key, its song name/artist, or a title/artist
     * tag inferred from the lyric text. Empty when the payload carries none of these.
     */
    static String payloadIdentityHintKey(LyricInfoContract.Payload payload) {
        if (payload == null) {
            return "";
        }
        String hint = normalizePayloadTrackHintKey(payload);
        if (!isEmpty(hint)) {
            return hint;
        }
        if (!isEmpty(payload.songName)) {
            return TrackIdentity.buildKey(payload.songName, payload.artist);
        }
        return inferTrackHintKey(firstNonEmpty(payload.rawLyric, payload.lyric));
    }

    private static boolean payloadNamesTrack(LyricInfoContract.Payload payload, String trackKey) {
        String identity = payloadIdentityHintKey(payload);
        return !isEmpty(identity) && TrackIdentity.matchesHintKey(identity, trackKey);
    }

    /**
     * The bound payload was accepted for the stable track. An identity-less one (official JSON
     * without song/artist) is trusted through that binding; a named one must still name it.
     */
    private static boolean payloadCanVouchForBoundTrack(
            LyricInfoContract.Payload boundPayload,
            String stableKey) {
        if (boundPayload == null) {
            return false;
        }
        String identity = payloadIdentityHintKey(boundPayload);
        return isEmpty(identity) || TrackIdentity.matchesHintKey(identity, stableKey);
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

    /**
     * Whether {@code candidateLine} is exactly one line of the payload's lyric, translation or
     * raw lyric, ignoring timestamps, case, spacing and punctuation. Substring matches are not
     * accepted: an album track's title commonly occurs inside another track's lines.
     */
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
        Set<String> lines = lyricLinesOf(payload);
        return lines.contains(normQuery) || matchesNormalizedLyricLine(lines, normQuery);
    }

    private static boolean matchesNormalizedLyricLine(Set<String> lines, String normQuery) {
        if (lines.isEmpty()) {
            return false;
        }
        int queryLen = normQuery.length();
        for (String line : lines) {
            if (line == null || line.isEmpty()) {
                continue;
            }
            if (line.equals(normQuery)) {
                return true;
            }
            int lineLen = line.length();
            if (line.startsWith(normQuery)
                    && queryLen >= 6
                    && (queryLen >= 10 || queryLen * 2 >= lineLen)) {
                return true;
            }
            if (normQuery.startsWith(line) && lineLen >= 6) {
                return true;
            }
        }
        return false;
    }

    private static final class LyricLineIndex {
        final LyricInfoContract.Payload payload;
        final Set<String> lines;

        LyricLineIndex(LyricInfoContract.Payload payload, Set<String> lines) {
            this.payload = payload;
            this.lines = lines;
        }
    }

    // Live-lyric checks run for every metadata and Seedling update while Bluetooth lyrics are on.
    // The bound and the incoming payload are the only ones consulted, so two entries suffice.
    private static volatile LyricLineIndex recentLyricLines;
    private static volatile LyricLineIndex olderLyricLines;

    private static Set<String> lyricLinesOf(LyricInfoContract.Payload payload) {
        LyricLineIndex recent = recentLyricLines;
        if (recent != null && recent.payload == payload) {
            return recent.lines;
        }
        LyricLineIndex older = olderLyricLines;
        if (older != null && older.payload == payload) {
            return older.lines;
        }
        Set<String> lines = new HashSet<>();
        addCompactLines(payload.lyric, lines);
        addCompactLines(payload.translationLyric, lines);
        if (!isEmpty(payload.rawLyric) && !payload.rawLyric.equals(payload.lyric)) {
            addCompactLines(payload.rawLyric, lines);
        }
        LyricLineIndex built = new LyricLineIndex(payload, Collections.unmodifiableSet(lines));
        olderLyricLines = recent;
        recentLyricLines = built;
        return built.lines;
    }

    private static void addCompactLines(String timedText, Set<String> lines) {
        if (isEmpty(timedText)) {
            return;
        }
        for (String rawLine : splitRawLyricLines(timedText)) {
            String normLine = normalizeCompactLyricText(
                    ANY_LRC_TIME_TAG.matcher(rawLine).replaceAll(""));
            if (!normLine.isEmpty()) {
                lines.add(normLine);
            }
        }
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
