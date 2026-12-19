package com.naivety.zhicolor.bridge;

import static com.naivety.zhicolor.bridge.LyricAuxiliaryMode.*;
import static org.junit.Assert.*;

import com.naivety.zhicolor.bridge.render.ZhiToolLyricMotion;
import org.junit.Test;

public final class LyricAuxiliaryMotionTest {
    private static final float EPS = 0.0001f;
    private static final long DURATION = 680L;
    private final LyricAuxiliaryMotion motion = new LyricAuxiliaryMotion();

    private void start(LyricAuxiliaryMode from, LyricAuxiliaryMode to) {
        motion.select(from, 0, 0, false);
        assertTrue(motion.select(to, 0, DURATION, true));
    }

    @Test public void singleLanesUseTheSameCurveAndNeverBlur() {
        for (LyricAuxiliaryMode mode : new LyricAuxiliaryMode[]{TRANSLATION, ROMANIZATION}) {
            start(OFF, mode);
            for (int step = 0; step <= 10; step++) {
                assertEquals(step < 10, motion.advance(step * DURATION / 10));
                float amount = ZhiToolLyricMotion.easeOutCubic(step / 10f);
                assertEquals(mode.translation ? amount : 0f, motion.translation, EPS);
                assertEquals(mode.romanization ? amount : 0f, motion.romanization, EPS);
                assertEquals(0f, motion.translationBlur + motion.romanizationBlur, EPS);
            }
            start(mode, OFF);
            assertTrue(motion.advance(DURATION / 2));
            assertEquals(0.125f, motion.translation + motion.romanization, EPS);
            assertFalse(motion.advance(DURATION));
            assertEquals(0f, motion.translation + motion.romanization, EPS);
        }
    }

    @Test public void swappingLanesSharesOneSlotAndCrossfadesThroughBlur() {
        start(TRANSLATION, ROMANIZATION);
        for (int i = 1; i < 10; i++) {
            assertTrue(motion.advance(i * DURATION / 10));
            assertEquals(1f, motion.translation + motion.romanization, EPS);
            assertEquals(0f, motion.translationOffset(motion.romanization * 80), EPS);
            assertTrue(motion.romanizationBlur > 0f);
            assertEquals(motion.romanizationBlur, motion.translationBlur, EPS);
        }
        assertFalse(motion.advance(DURATION));
        assertEquals(0f, motion.translationBlur + motion.romanizationBlur, EPS);
    }

    @Test public void addingTranslationKeepsPhoneticTextSharpAndInPlace() {
        start(ROMANIZATION, BOTH);
        assertTrue(motion.advance(120));
        assertEquals(1f, motion.romanization, EPS);
        assertEquals(0f, motion.romanizationBlur, EPS);
        assertEquals(72f, motion.translationOffset(72), EPS);
        assertTrue(motion.translationBlur > 0.5f);
        assertFalse(motion.advance(DURATION));
        assertEquals(1f, motion.translation, EPS);
        assertEquals(0f, motion.translationBlur, EPS);
    }

    @Test public void removingPhoneticsMovesClearTranslationUpGradually() {
        start(BOTH, TRANSLATION);
        assertTrue(motion.advance(120));
        assertEquals(1f, motion.translation, EPS);
        assertEquals(0f, motion.translationBlur, EPS);
        assertTrue(motion.romanizationBlur > 0.5f);
        float offset = motion.translationOffset(72f * motion.romanization);
        assertTrue(offset > 0f && offset < 72f);
        assertFalse(motion.advance(DURATION));
        assertEquals(0f, motion.translationOffset(0), EPS);
    }

    @Test public void repeatingSelectionDoesNotRestartTheClock() {
        start(TRANSLATION, ROMANIZATION);
        assertTrue(motion.advance(64));
        float old = motion.translation;
        assertFalse(motion.select(ROMANIZATION, 300, DURATION, true));
        assertEquals(old, motion.translation, EPS);
        assertFalse(motion.advance(DURATION));
        assertEquals(1f, motion.romanization, EPS);
    }

    @Test public void rapidTapsRetargetWithoutJumpingAndLastTapWins() {
        start(TRANSLATION, ROMANIZATION);
        long now = 0L;
        for (LyricAuxiliaryMode mode : new LyricAuxiliaryMode[]{BOTH, TRANSLATION, ROMANIZATION, BOTH}) {
            now += 64;
            assertTrue(motion.advance(now));
            float t = motion.translation, r = motion.romanization;
            float tb = motion.translationBlur, rb = motion.romanizationBlur;
            float offset = motion.translationOffset(r * 80f);
            motion.select(mode, now, DURATION, true);
            assertTrue(motion.advance(now));
            assertEquals(t, motion.translation, EPS);
            assertEquals(r, motion.romanization, EPS);
            assertEquals(tb, motion.translationBlur, EPS);
            assertEquals(rb, motion.romanizationBlur, EPS);
            assertEquals(offset, motion.translationOffset(r * 80f), EPS);
        }
        assertFalse(motion.advance(now + DURATION));
        assertEquals(2f, motion.translation + motion.romanization, EPS);
        assertEquals(0f, motion.translationBlur + motion.romanizationBlur, EPS);
    }

    @Test public void immediateAndAodFinishBothChannelsWithoutLeavingBlur() {
        start(TRANSLATION, ROMANIZATION);
        motion.advance(100L);
        motion.finish();
        assertFalse(motion.running());
        assertEquals(1f, motion.romanization, EPS);
        assertEquals(0f, motion.translation + motion.translationBlur + motion.romanizationBlur, EPS);
        motion.select(BOTH, 200L, DURATION, true);
        motion.advance(300L);
        motion.select(BOTH, 300L, 0L, false);
        assertFalse(motion.running());
        assertEquals(2f, motion.translation + motion.romanization, EPS);
        assertEquals(0f, motion.translationBlur + motion.romanizationBlur, EPS);
    }

    @Test public void reducedMotionStillInterpolatesBothLanesWithoutBlur() {
        motion.select(TRANSLATION, 0, 0, false);
        motion.select(ROMANIZATION, 0, 420, false);
        assertTrue(motion.advance(100));
        assertTrue(motion.translation > 0f && motion.romanization > 0f);
        assertEquals(0f, motion.translationBlur + motion.romanizationBlur, EPS);
        assertFalse(motion.advance(420));
    }
}
