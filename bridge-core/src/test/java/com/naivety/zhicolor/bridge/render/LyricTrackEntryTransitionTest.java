package com.naivety.zhicolor.bridge.render;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.naivety.zhicolor.bridge.HomeCardLyricBridge;
import com.naivety.zhicolor.bridge.LyricWaitingDotsPolicy;

import org.junit.Test;

public final class LyricTrackEntryTransitionTest {
    @Test
    public void centeredLoadingDotsRenderLargerCenteredWaveAndBreath() {
        LyricTrackEntryTransition transition = new LyricTrackEntryTransition();
        LyricTrackEntryTransition.DotsSample sample = new LyricTrackEntryTransition.DotsSample();

        transition.updateLoadingState(true, "com.apple.android.music|song-1", 1_000L, true);
        assertTrue(transition.isLoading());

        assertTrue(transition.sampleDotsOverlay(
                1_240L,
                500f,
                320f,
                0f,
                0f,
                1f,
                null,
                true,
                sample));
        assertTrue(sample.visible);
        assertEquals(-1, sample.suppressTargetRowIndex);
        assertEquals(500f, sample.pivotX, 0.01f);
        assertEquals(320f, sample.centerY, 0.01f);
        assertTrue(sample.groupScale > 1.5f);
        for (float opacity : sample.opacities) {
            assertTrue(opacity >= 0.25f && opacity <= 0.60f);
        }
    }

    @Test
    public void arrivalWithIntroWaitingDotsMorphsSmoothlyToTargetRowAndSuppressesDuplicateDraw() {
        LyricTrackEntryTransition transition = new LyricTrackEntryTransition();
        LyricTrackEntryTransition.DotsSample sample = new LyricTrackEntryTransition.DotsSample();

        transition.updateLoadingState(true, "com.apple.android.music|intro-track", 1_000L, true);
        assertTrue(transition.sampleDotsOverlay(
                1_300L, 500f, 320f, 500f, 320f, 1f, null, true, sample));
        float initialScale = sample.groupScale;

        transition.onLyricsArrived(0, 1_300L, true);
        assertTrue(transition.isMorphingToIntroRow());
        assertEquals(0, transition.morphTargetRowIndex());

        float[] targetOpacities = new float[]{0.85f, 0.50f, 0.25f};
        assertTrue(transition.sampleDotsOverlay(
                1_580L,
                500f,
                320f,
                180f,
                120f,
                1.08f,
                targetOpacities,
                true,
                sample));
        assertTrue(sample.visible);
        assertEquals(0, sample.suppressTargetRowIndex);
        assertTrue(sample.pivotX < 500f && sample.pivotX > 150f);
        assertTrue(sample.centerY < 320f && sample.centerY > 100f);
        assertTrue(sample.groupScale < initialScale);

        assertFalse(transition.sampleDotsOverlay(
                1_300L + LyricTrackEntryTransition.MORPH_TO_INTRO_DOTS_MS,
                500f,
                320f,
                180f,
                120f,
                1.08f,
                targetOpacities,
                true,
                sample));
        assertFalse(sample.visible);
        assertFalse(transition.isActive());
    }

    @Test
    public void arrivalWithoutIntroDotsAndTimeoutBothShrinkAndFadeCenteredDotsOut() {
        LyricTrackEntryTransition noIntro = new LyricTrackEntryTransition();
        LyricTrackEntryTransition.DotsSample sample = new LyricTrackEntryTransition.DotsSample();
        noIntro.updateLoadingState(true, "com.apple.android.music|direct-track", 1_000L, true);
        noIntro.onLyricsArrived(-1, 1_300L, true);
        assertTrue(noIntro.isFadingOutCenter());

        assertTrue(noIntro.sampleDotsOverlay(1_390L, 500f, 320f, 0f, 0f, 1f, null, true, sample));
        assertTrue(sample.visible);
        assertEquals(-1, sample.suppressTargetRowIndex);
        assertEquals(500f, sample.pivotX, 0.01f);
        assertEquals(320f, sample.centerY, 0.01f);
        float midSum = sample.opacities[0] + sample.opacities[1] + sample.opacities[2];
        assertTrue(midSum > 0f);
        assertFalse(noIntro.sampleDotsOverlay(
                1_300L + LyricTrackEntryTransition.CENTER_FADE_OUT_MS,
                500f,
                320f,
                0f,
                0f,
                1f,
                null,
                true,
                sample));
        assertFalse(sample.visible);

        LyricTrackEntryTransition timedOut = new LyricTrackEntryTransition();
        timedOut.updateLoadingState(true, "com.apple.android.music|no-lyric-track", 2_000L, true);
        timedOut.updateLoadingState(false, "com.apple.android.music|no-lyric-track", 5_000L, true);
        assertTrue(timedOut.isFadingOutCenter());
        assertTrue(timedOut.sampleDotsOverlay(5_080L, 500f, 320f, 0f, 0f, 1f, null, true, sample));
        assertTrue(sample.visible);
    }

    @Test
    public void staggeredUpwardEntrySpringLeadsWithTopRowAndSettlesCleanly() {
        int inApp0 = LyricTrackEntryTransition.computeInAppEntryCarryPx(0, 600, 3f);
        int inApp1 = LyricTrackEntryTransition.computeInAppEntryCarryPx(1, 600, 3f);
        assertTrue(inApp0 > 300 && inApp1 > inApp0);

        int lockRising0 = LyricTrackEntryTransition.computeLockscreenEntryCarryPx(0, 900, 3f, true);
        int lockRising1 = LyricTrackEntryTransition.computeLockscreenEntryCarryPx(1, 900, 3f, true);
        int lockStatic0 = LyricTrackEntryTransition.computeLockscreenEntryCarryPx(0, 900, 3f, false);
        assertTrue(lockRising0 > 0 && lockRising1 > lockRising0);
        assertTrue(lockStatic0 > lockRising0);

        long duration = LyricTrackEntryTransition.MORPH_TO_INTRO_DOTS_MS;
        long d0 = 0L;
        long d1 = LyricTrackEntryTransition.LOCKSCREEN_STEP_DELAY_MS;
        long d2 = 2L * LyricTrackEntryTransition.LOCKSCREEN_STEP_DELAY_MS;
        float ty0At120 = LyricTrackEntryTransition.sampleEntryTranslationY(
                inApp0, 120L, duration, d0, 0.76f, 0.72f);
        float ty1At120 = LyricTrackEntryTransition.sampleEntryTranslationY(
                inApp0, 120L, duration, d1, 0.76f, 0.72f);
        float ty2At120 = LyricTrackEntryTransition.sampleEntryTranslationY(
                inApp0, 120L, duration, d2, 0.76f, 0.72f);
        assertTrue(ty0At120 < ty1At120 && ty1At120 < ty2At120);

        float settled = LyricTrackEntryTransition.sampleEntryTranslationY(
                inApp0, duration + d2, duration, d2, 0.76f, 0.72f);
        assertEquals(0f, settled, 0.001f);

        assertEquals(0f, LyricTrackEntryTransition.sampleEntryAlpha(20L, 40L), 0.001f);
        assertEquals(1f, LyricTrackEntryTransition.sampleEntryAlpha(300L, 40L), 0.001f);
    }

    @Test
    public void canonicalTrackKeyAndSongMatcherRejectStaleTrackLyrics() {
        String keyWithoutId = HomeCardLyricBridge.buildCanonicalTrackKey(
                "com.apple.android.music", "去年夏天", "王大毛", null, null);
        String keyWithId = HomeCardLyricBridge.buildCanonicalTrackKey(
                "com.apple.android.music", "去年夏天", "王大毛", "song-999", "去年夏天");
        assertEquals(keyWithoutId, keyWithId);

        String otherKey = HomeCardLyricBridge.buildCanonicalTrackKey(
                "com.apple.android.music", "我好想你", "苏打绿", "song-1000", "我好想你");
        assertNotEquals(keyWithId, otherKey);

        assertTrue(HomeCardLyricBridge.doesSongMatchTrack("去年夏天", "王大毛", "去年夏天", "王大毛"));
        assertTrue(HomeCardLyricBridge.doesSongMatchTrack(
                "Anti-Hero (Explicit)", "Taylor Swift", "Anti-Hero", "Taylor Swift"));
        assertFalse(HomeCardLyricBridge.doesSongMatchTrack("去年夏天", "王大毛", "我好想你", "苏打绿"));
        assertTrue(HomeCardLyricBridge.doesSongMatchTrack("去年夏天", "王大毛", null, null));
    }

    @Test
    public void fastArrivalAfterRenderedFrameAndLateFadeOutRetargetStillMorphWithoutDualDots() {
        // 1. Even if lyrics arrive 16ms (< 60ms) after a centered loading frame was rendered,
        // it must morph smoothly to row 0 with suppressTargetRowIndex == 0.
        LyricTrackEntryTransition fast = new LyricTrackEntryTransition();
        LyricTrackEntryTransition.DotsSample sample = new LyricTrackEntryTransition.DotsSample();
        fast.updateLoadingState(true, "com.apple.android.music|fast-intro", 1_000L, true);
        assertTrue(fast.sampleDotsOverlay(1_016L, 500f, 320f, 0f, 0f, 1f, null, true, sample));
        fast.onLyricsArrived(0, 1_016L, true);
        assertTrue(fast.isMorphingToIntroRow());
        assertTrue(fast.sampleDotsOverlay(
                1_200L, 500f, 320f, 120f, 90f, 1.05f, new float[]{0.1f, 0.1f, 0.1f}, true, sample));
        assertEquals(0, sample.suppressTargetRowIndex);
        assertTrue(sample.pivotX < 500f && sample.centerY < 320f);

        // 2. If loading timed out and centered dots are mid-fade when lyrics with intro dots arrive,
        // retarget smoothly into MODE_MORPH_TO_INTRO_ROW so two sets of dots never coexist.
        LyricTrackEntryTransition late = new LyricTrackEntryTransition();
        late.updateLoadingState(true, "com.apple.android.music|late-intro", 2_000L, true);
        assertTrue(late.sampleDotsOverlay(2_300L, 500f, 320f, 0f, 0f, 1f, null, true, sample));
        late.updateLoadingState(false, "com.apple.android.music|late-intro", 5_000L, true);
        assertTrue(late.isFadingOutCenter());
        late.onLyricsArrived(0, 5_060L, true);
        assertTrue(late.isMorphingToIntroRow());
        assertTrue(late.sampleDotsOverlay(
                5_200L, 500f, 320f, 120f, 90f, 1.05f, new float[]{0.1f, 0.1f, 0.1f}, true, sample));
        assertEquals(0, sample.suppressTargetRowIndex);
        assertTrue(sample.visible);
    }

    @Test
    public void preEnteredWaitingDotsKeepEntryLinearFullWithoutDippingToZero() {
        LyricWaitingDotsPolicy.DotFrameState normal = LyricWaitingDotsPolicy.evaluateDots(
                0L, 12_000L, 50L, true, true, false);
        LyricWaitingDotsPolicy.DotFrameState preEntered = LyricWaitingDotsPolicy.evaluateDots(
                0L, 12_000L, 50L, true, true, true);
        assertTrue(normal.opacities[0] < LyricWaitingDotsPolicy.UNLIT_DOT_ALPHA * 0.5f);
        for (int i = 0; i < LyricWaitingDotsPolicy.DOT_COUNT; i++) {
            assertEquals(LyricWaitingDotsPolicy.UNLIT_DOT_ALPHA, preEntered.opacities[i], 0.001f);
        }
        assertTrue(preEntered.anyVisible);
    }

    @Test
    public void rapidTrackSkipFromActiveSlotDotsReturnsSmoothlyToCenterAndHandoffsMidFlight() {
        LyricTrackEntryTransition transition = new LyricTrackEntryTransition();
        LyricTrackEntryTransition.DotsSample sample = new LyricTrackEntryTransition.DotsSample();
        LyricTrackEntryTransition.DotSnapshot slotOrigin = new LyricTrackEntryTransition.DotSnapshot();
        slotOrigin.valid = true;
        slotOrigin.pivotX = 120f;
        slotOrigin.centerY = 96f;
        slotOrigin.groupScale = 1.04f;
        slotOrigin.opacities[0] = 0.88f;
        slotOrigin.opacities[1] = 0.42f;
        slotOrigin.opacities[2] = 0.20f;

        // Song A active intro dots -> Song B loading: glides seamlessly from (120, 96) toward center (500, 320).
        transition.updateLoadingState(true, "pkg|song-b", 1_000L, true, slotOrigin);
        assertTrue(transition.isLoading());

        assertTrue(transition.sampleDotsOverlay(1_000L, 500f, 320f, 0f, 0f, 1f, null, true, sample));
        assertEquals(120f, sample.pivotX, 0.5f);
        assertEquals(96f, sample.centerY, 0.5f);
        assertEquals(1.04f, sample.groupScale, 0.05f);

        assertTrue(transition.sampleDotsOverlay(1_140L, 500f, 320f, 0f, 0f, 1f, null, true, sample));
        float midReturnX = sample.pivotX;
        float midReturnY = sample.centerY;
        float midReturnScale = sample.groupScale;
        assertTrue(midReturnX > 130f && midReturnX < 500f);
        assertTrue(midReturnY > 105f && midReturnY < 320f);
        assertTrue(midReturnScale > 1.05f);

        // Song B lyrics arrive WITH intro dots while still returning to center -> morph starts from live mid-air point!
        transition.onLyricsArrived(0, 1_140L, true, null);
        assertTrue(transition.isMorphingToIntroRow());
        assertTrue(transition.sampleDotsOverlay(
                1_140L, 500f, 320f, 160f, 110f, 1.0f, new float[]{0.3f, 0.3f, 0.3f}, true, sample));
        assertEquals(midReturnX, sample.pivotX, 1.5f);
        assertEquals(midReturnY, sample.centerY, 1.5f);
        assertEquals(0, sample.suppressTargetRowIndex);

        // Halfway into Song B morph, user rapidly skips to Song C (loading) -> arcs from live mid-morph back to center!
        assertTrue(transition.sampleDotsOverlay(
                1_300L, 500f, 320f, 160f, 110f, 1.0f, new float[]{0.3f, 0.3f, 0.3f}, true, sample));
        float midMorphX = sample.pivotX;
        float midMorphY = sample.centerY;
        transition.updateLoadingState(true, "pkg|song-c", 1_300L, true, null);
        assertTrue(transition.isLoading());
        assertTrue(transition.sampleDotsOverlay(1_300L, 500f, 320f, 0f, 0f, 1f, null, true, sample));
        assertEquals(midMorphX, sample.pivotX, 1.0f);
        assertEquals(midMorphY, sample.centerY, 1.0f);

        // Song C lyrics arrive WITHOUT intro dots -> smoothly dissolves from live coordinates rather than snapping!
        assertTrue(transition.sampleDotsOverlay(1_400L, 500f, 320f, 0f, 0f, 1f, null, true, sample));
        float preFadeX = sample.pivotX;
        float preFadeY = sample.centerY;
        transition.onLyricsArrived(-1, 1_400L, true, null);
        assertTrue(transition.isFadingOutCenter());
        assertTrue(transition.sampleDotsOverlay(1_440L, 500f, 320f, 0f, 0f, 1f, null, true, sample));
        assertEquals(preFadeX, sample.pivotX, 1.5f);
        assertEquals(preFadeY, sample.centerY, 1.5f);
    }

    @Test
    public void directTrackSwitchFromSlotDotsWithoutLoadingFrameMorphsOrDissolvesContinuously() {
        LyricTrackEntryTransition.DotSnapshot slotOrigin = new LyricTrackEntryTransition.DotSnapshot();
        slotOrigin.valid = true;
        slotOrigin.pivotX = 140f;
        slotOrigin.centerY = 88f;
        slotOrigin.groupScale = 1.02f;
        slotOrigin.opacities[0] = 0.70f;
        slotOrigin.opacities[1] = 0.30f;
        slotOrigin.opacities[2] = 0.22f;

        // Direct Song A intro dots -> Song B intro dots (no intermediate loading frame).
        LyricTrackEntryTransition toIntro = new LyricTrackEntryTransition();
        LyricTrackEntryTransition.DotsSample sample = new LyricTrackEntryTransition.DotsSample();
        toIntro.onLyricsArrived(0, 2_000L, true, slotOrigin);
        assertTrue(toIntro.isMorphingToIntroRow());
        assertTrue(toIntro.sampleDotsOverlay(
                2_120L, 500f, 320f, 480f, 110f, 1.0f, new float[]{0.2f, 0.2f, 0.2f}, true, sample));
        assertEquals(0, sample.suppressTargetRowIndex);
        assertTrue(sample.pivotX > 140f && sample.pivotX < 480f);

        // Direct Song A intro dots -> Song B without intro dots: fades in place at Song A's coordinates.
        LyricTrackEntryTransition toNoIntro = new LyricTrackEntryTransition();
        toNoIntro.onLyricsArrived(-1, 3_000L, true, slotOrigin);
        assertTrue(toNoIntro.isFadingOutCenter());
        assertTrue(toNoIntro.sampleDotsOverlay(3_060L, 500f, 320f, 0f, 0f, 1f, null, true, sample));
        assertEquals(140f, sample.pivotX, 0.5f);
        assertEquals(88f, sample.centerY, 0.5f);
        assertTrue(sample.groupScale < 1.02f);
    }

    @Test
    public void fastArrivalBeforeFirstLoadingSampleStillHandoffsWhenOriginIsValid() {
        LyricTrackEntryTransition.DotSnapshot slotOrigin = new LyricTrackEntryTransition.DotSnapshot();
        slotOrigin.valid = true;
        slotOrigin.pivotX = 160f;
        slotOrigin.centerY = 104f;
        slotOrigin.groupScale = 1.0f;
        slotOrigin.opacities[0] = 0.8f;
        slotOrigin.opacities[1] = 0.4f;
        slotOrigin.opacities[2] = 0.2f;

        LyricTrackEntryTransition.DotsSample sample = new LyricTrackEntryTransition.DotsSample();

        // 1. Loading started with an outgoing slot-dots origin, and lyrics arrive within 16ms
        // before sampleDotsOverlay ever ran: still morphs/fades instead of resetting to IDLE.
        LyricTrackEntryTransition withOriginReturn = new LyricTrackEntryTransition();
        withOriginReturn.updateLoadingState(true, "pkg|next-intro", 1_000L, true, slotOrigin);
        withOriginReturn.onLyricsArrived(0, 1_016L, true, null);
        assertTrue(withOriginReturn.isMorphingToIntroRow());
        assertTrue(withOriginReturn.sampleDotsOverlay(
                1_120L, 500f, 320f, 200f, 120f, 1.0f, new float[]{0.3f, 0.3f, 0.3f}, true, sample));
        assertTrue(Float.isFinite(sample.pivotX) && sample.pivotX > 150f);

        LyricTrackEntryTransition withOriginFadeOut = new LyricTrackEntryTransition();
        withOriginFadeOut.updateLoadingState(true, "pkg|next-plain", 1_000L, true, slotOrigin);
        withOriginFadeOut.onLyricsArrived(-1, 1_016L, true, null);
        assertTrue(withOriginFadeOut.isFadingOutCenter());

        // 2. Loading started without origin, and a liveOrigin is passed on fast <60ms arrival.
        LyricTrackEntryTransition lateLiveOrigin = new LyricTrackEntryTransition();
        lateLiveOrigin.updateLoadingState(true, "pkg|fast-live", 2_000L, true, null);
        lateLiveOrigin.onLyricsArrived(0, 2_010L, true, slotOrigin);
        assertTrue(lateLiveOrigin.isMorphingToIntroRow());

        // 3. No rendered loading frame, no origin, <60ms elapsed still resets cleanly.
        LyricTrackEntryTransition unrenderedNoOrigin = new LyricTrackEntryTransition();
        unrenderedNoOrigin.updateLoadingState(true, "pkg|no-dots", 3_000L, true, null);
        unrenderedNoOrigin.onLyricsArrived(-1, 3_010L, true, null);
        assertFalse(unrenderedNoOrigin.isActive());
    }
}
