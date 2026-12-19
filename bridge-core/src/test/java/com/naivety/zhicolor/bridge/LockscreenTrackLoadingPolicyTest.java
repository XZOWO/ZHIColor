package com.naivety.zhicolor.bridge;

import static com.naivety.zhicolor.bridge.LockscreenTrackLoadingPolicy.DOTS;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class LockscreenTrackLoadingPolicyTest {
    private static final String APPLE = "com.apple.android.music";
    private static final String NETEASE = "com.netease.cloudmusic";
    private static final String A = "a|artist";
    private static final String B = "b|artist";
    private static final String FULL = "[00:01.00]One\n[00:02.00]Two\n[00:03.00]Three\n[00:04.00]Four";

    private final LockscreenTrackLoadingPolicy policy = new LockscreenTrackLoadingPolicy();

    private long startWait() {
        assertFalse(policy.onRealLyricsAccepted(APPLE));
        long deadline = policy.begin(APPLE, B, true, 100L);
        assertEquals(6_100L, deadline);
        return deadline;
    }

    @Test
    public void firstBlankCardDuringSwitchImmediatelyHasFourInvisibleTimedRows() {
        long deadline = startWait();
        String waiting = policy.cardLyrics(APPLE, true, null, false, null);
        assertEquals(DOTS, waiting);
        String[] rows = waiting.split("\n");
        assertEquals(4, rows.length);
        for (int i = 0; i < rows.length; i++) {
            assertTrue(LyricInfoContract.containsTimedLrc(rows[i]));
            assertTrue(rows[i].startsWith("[00:" + i + "0.00]"));
            String text = rows[i].substring(rows[i].indexOf(']') + 1);
            assertTrue(LyricTextSanitizer.isLoadingDotsMarker(text));
            assertTrue(LyricTextSanitizer.isPlaceholderOnly(text));
            assertFalse(LyricTextSanitizer.isWaitingDotsMarker(text));
        }
        assertFalse(LyricTextSanitizer.isLoadingDotsMarker(LyricTextSanitizer.WAITING_DOTS_MARKER));
        assertTrue(policy.matchesDeadline(APPLE, B, deadline));
    }

    @Test
    public void oneToThreeTimedRowsGetOnlyMissingTailRowsForThePlugin() {
        String[] rows = FULL.split("\n");
        String shortLyrics = "";
        for (int count = 1; count <= 3; count++) {
            shortLyrics += (count == 1 ? "" : "\n") + rows[count - 1];
            String padded = policy.cardLyrics(APPLE, true, shortLyrics, true, shortLyrics);
            assertTrue(padded.startsWith(shortLyrics + "\n"));
            String[] result = padded.split("\n");
            assertEquals(4, result.length);
            for (int i = count; i < result.length; i++) {
                assertTrue(LyricInfoContract.containsTimedLrc(result[i]));
                assertTrue(LyricTextSanitizer.isLoadingDotsMarker(
                        result[i].substring(result[i].indexOf(']') + 1)));
                if (i > count) assertTrue(result[i].compareTo(result[i - 1]) > 0);
            }
            assertNull(policy.cardLyrics(APPLE, true, padded, true, shortLyrics));
        }
    }

    @Test
    public void headersWhitespaceAndEmptyTimedRowsDoNotMeetTheFourRowThreshold() {
        String lyrics = "[ti:Song]\r\n[ar:Artist]\r\n\r\n[00:01.00]First\r\n[00:02.00]   \r\n[00:03.00]Last";
        String padded = policy.cardLyrics(APPLE, true, "", false, lyrics);
        assertTrue(padded.startsWith(lyrics + "\n"));
        assertEquals(2, padded.substring(lyrics.length() + 1).split("\n").length);
        assertNull(policy.cardLyrics(APPLE, true, padded, true, lyrics));
    }

    @Test
    public void fourOrMoreSupportedRowsStayUntouchedAndUnsupportedCardCanBeReactivated() {
        assertNull(policy.cardLyrics(APPLE, true, FULL, true, FULL));
        assertNull(policy.cardLyrics(APPLE, true, FULL + "\n[00:05.00]Five", true, FULL));
        assertEquals(FULL, policy.cardLyrics(APPLE, true, FULL, false, FULL));
    }

    @Test
    public void cachedAndReformattedLoadingMarkersYieldToBoundLyrics() {
        String old = "[00:00.000]" + LyricTextSanitizer.LOADING_DOTS_MARKER;
        for (String missing : new String[] {"  \r\n", old, DOTS.replace("\n", "\r\n"), old + "\n"}) {
            assertTrue(LockscreenTrackLoadingPolicy.isMissing(missing));
            assertEquals(FULL, policy.cardLyrics(APPLE, true, missing, true, FULL));
        }
        assertFalse(LockscreenTrackLoadingPolicy.isMissing(
                "[00:00.00]" + LyricTextSanitizer.WAITING_DOTS_MARKER));
        assertFalse(LockscreenTrackLoadingPolicy.isMissing(old + "\n" + FULL));
    }

    @Test
    public void noMatchingModelAndNoWaitLeaveNativeCardAlone() {
        assertNull(policy.cardLyrics(APPLE, true, null, false, null));
        assertNull(policy.cardLyrics(APPLE, true, "[00:01.00]Native", false, ""));
        String untimed = "[ti:Song]\nPlain text";
        assertNull(policy.cardLyrics(APPLE, true, untimed, true, untimed));
    }

    @Test
    public void duplicateMissingUpdatesKeepTheInitialDeadlineAndCoverOldRows() {
        long deadline = startWait();
        for (long now : new long[] {101L, 3_900L, deadline - 1L}) {
            assertEquals(0L, policy.begin(APPLE, B, true, now));
            assertEquals(DOTS, policy.cardLyrics(APPLE, true, "", false, null));
            assertEquals(DOTS, policy.cardLyrics(APPLE, true, FULL, true, FULL));
            assertTrue(policy.matchesDeadline(APPLE, B, deadline));
        }
        assertTrue(policy.onTimeoutFired(APPLE, B, deadline));
    }

    @Test
    public void rapidSkipsAndRevisitIgnoreOldTimerAndOldRetry() {
        long first = startWait();
        long next = policy.begin(APPLE, A, true, 300L);
        long revisit = policy.begin(APPLE, B, true, 500L);
        assertEquals(6_300L, next);
        assertEquals(6_500L, revisit);
        assertFalse(policy.onTimeoutFired(APPLE, B, first));
        assertFalse(policy.onTimeoutFired(APPLE, A, next));
        assertEquals(0L, policy.retryReadyPayload(APPLE, B, first, first, true));
        assertEquals(B, policy.activeTrackKey());
        assertTrue(policy.matchesDeadline(APPLE, B, revisit));
        assertEquals(DOTS, policy.cardLyrics(APPLE, true, null, false, null));
    }

    @Test
    public void expirySurvivesSurfaceDismissalAndPositionUpdatesUntilNextTrack() {
        long deadline = startWait();
        assertTrue(policy.onTimeoutFired(APPLE, B, deadline));
        assertFalse(policy.onTimeoutFired(APPLE, B, deadline));
        assertFalse(policy.isLoading());
        assertNull(policy.cardLyrics(APPLE, true, null, false, null));
        policy.clearWait();
        assertEquals(0L, policy.begin(APPLE, B, true, deadline + 100L));
        assertTrue(policy.begin(APPLE, A, true, deadline + 200L) > 0L);
        assertTrue(policy.begin(APPLE, B, true, deadline + 300L) > 0L);
    }

    @Test
    public void realLyricsAfterExpiryCanRestoreTheCard() {
        long deadline = startWait();
        assertTrue(policy.onTimeoutFired(APPLE, B, deadline));
        assertFalse(policy.onRealLyricsAccepted(APPLE));
        assertEquals(FULL, policy.cardLyrics(APPLE, true, null, false, FULL));
        assertNull(policy.cardLyrics(APPLE, true, FULL, true, FULL));
    }

    @Test
    public void matchingLyricsReplaceDotsAndSurviveLateBlankCards() {
        long deadline = startWait();
        assertTrue(policy.onRealLyricsAccepted(APPLE));
        assertFalse(policy.isLoading());
        assertFalse(policy.onTimeoutFired(APPLE, B, deadline));
        assertEquals(FULL, policy.cardLyrics(APPLE, true, null, false, FULL));
        assertEquals(FULL, policy.cardLyrics(APPLE, true, "", true, FULL));
        assertEquals(FULL, policy.cardLyrics(APPLE, true, DOTS, true, FULL));
        assertNull(policy.cardLyrics(APPLE, true, FULL, true, FULL));
    }

    @Test
    public void onlyReadyPayloadAtCurrentDeadlineGetsOneRetry() {
        long due = startWait();
        assertEquals(0L, policy.retryReadyPayload(APPLE, A, due, due, true));
        assertEquals(0L, policy.retryReadyPayload(NETEASE, B, due, due, true));
        assertEquals(0L, policy.retryReadyPayload(APPLE, B, due, due - 1L, true));
        assertEquals(0L, policy.retryReadyPayload(APPLE, B, due, due, false));
        long retry = policy.retryReadyPayload(APPLE, B, due, due, true);
        assertEquals(due + 1_200L, retry);
        assertFalse(policy.onTimeoutFired(APPLE, B, due));
        assertEquals(DOTS, policy.cardLyrics(APPLE, true, null, false, null));
        assertEquals(0L, policy.retryReadyPayload(APPLE, B, retry, retry, true));
        assertTrue(policy.onTimeoutFired(APPLE, B, retry));
        assertFalse(policy.isLoading());
    }

    @Test
    public void deliveryDuringRetryCancelsExpiryAndNextSongGetsItsOwnRetry() {
        long due = startWait();
        long retry = policy.retryReadyPayload(APPLE, B, due, due, true);
        assertTrue(policy.onRealLyricsAccepted(APPLE));
        assertFalse(policy.onTimeoutFired(APPLE, B, retry));
        long next = policy.begin(APPLE, A, true, retry);
        assertTrue(policy.retryReadyPayload(APPLE, A, next, next, true) > next);
    }

    @Test
    public void explicitExitLeavesCoverAloneAndCancelsPendingTimeout() {
        long due = startWait();
        assertNull(policy.cardLyrics(APPLE, false, null, false, FULL));
        policy.clearWait();
        assertFalse(policy.isLoading());
        assertEquals("", policy.activeTrackKey());
        assertFalse(policy.onTimeoutFired(APPLE, B, due));
        assertEquals(0L, policy.begin(APPLE, A, false, 200L));
        assertNull(policy.cardLyrics(APPLE, false, "", false, FULL));
        assertTrue(policy.begin(APPLE, A, true, 300L) > 0L);
    }

    @Test
    public void missingIdentityOrUnknownPlayerCannotStartOrDisplaceWait() {
        assertFalse(policy.onRealLyricsAccepted(null));
        assertFalse(policy.onRealLyricsAccepted(""));
        assertEquals(0L, policy.begin(APPLE, B, true, 10L));
        long due = startWait();
        for (String invalid : new String[] {null, "", "|", "|artist"}) {
            assertEquals(0L, policy.begin(APPLE, invalid, true, 200L));
        }
        assertEquals(0L, policy.begin(NETEASE, B, true, 300L));
        assertTrue(policy.matchesDeadline(APPLE, B, due));
        assertNull(policy.cardLyrics(NETEASE, true, null, false, null));
    }

    @Test
    public void sameTrackAndDeadlineOnDifferentPlayersAreIndependent() {
        policy.onRealLyricsAccepted(NETEASE);
        long first = startWait();
        long second = policy.begin(NETEASE, B, true, 100L);
        assertEquals(first, second);
        assertFalse(policy.isLoadingForPackage(APPLE));
        assertTrue(policy.isLoadingForPackage(NETEASE));
        assertFalse(policy.onTimeoutFired(APPLE, B, first));
        assertTrue(policy.onTimeoutFired(NETEASE, B, second));
        assertTrue(policy.begin(APPLE, B, true, second + 100L) > 0L);
    }

    @Test
    public void fullResetRequiresNewRealLyricsBeforeAnotherWait() {
        long deadline = startWait();
        policy.reset();
        assertFalse(policy.isLoading());
        assertFalse(policy.onTimeoutFired(APPLE, B, deadline));
        assertEquals(0L, policy.begin(APPLE, A, true, 200L));
        assertFalse(policy.onRealLyricsAccepted(APPLE));
        assertTrue(policy.begin(APPLE, A, true, 300L) > 0L);
    }
}
