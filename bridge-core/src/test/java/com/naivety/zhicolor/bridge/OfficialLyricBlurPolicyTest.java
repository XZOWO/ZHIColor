package com.naivety.zhicolor.bridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class OfficialLyricBlurPolicyTest {
    @Test
    public void quantizeBlurEffectModeSmoothlyHandlesSmallRadiiWithoutSnap() {
        assertEquals(0, OfficialLyricBlurPolicy.quantizeBlurEffectMode(Float.NaN, false));
        assertEquals(1, OfficialLyricBlurPolicy.quantizeBlurEffectMode(Float.NaN, true));
        assertEquals(0, OfficialLyricBlurPolicy.quantizeBlurEffectMode(-1f, false));
        assertEquals(0, OfficialLyricBlurPolicy.quantizeBlurEffectMode(0f, false));
        assertEquals(0, OfficialLyricBlurPolicy.quantizeBlurEffectMode(0.15f, false));
        assertEquals(1, OfficialLyricBlurPolicy.quantizeBlurEffectMode(0.15f, true));
        assertEquals(1002, OfficialLyricBlurPolicy.quantizeBlurEffectMode(0.2f, false));
        assertEquals(1006, OfficialLyricBlurPolicy.quantizeBlurEffectMode(0.55f, false));
        assertEquals(1040, OfficialLyricBlurPolicy.quantizeBlurEffectMode(4.0f, false));
    }

    @Test
    public void animatingBlurQuantizationUsesUniformStepsWithoutLowEndSnap() {
        assertEquals(0, OfficialLyricBlurPolicy.quantizeBlurEffectMode(0.15f, false, true));
        assertEquals(1, OfficialLyricBlurPolicy.quantizeBlurEffectMode(0.15f, true, true));
        assertEquals(1002, OfficialLyricBlurPolicy.quantizeBlurEffectMode(0.22f, false, true));
        assertEquals(1004, OfficialLyricBlurPolicy.quantizeBlurEffectMode(0.38f, false, true));
        assertEquals(1015, OfficialLyricBlurPolicy.quantizeBlurEffectMode(1.52f, false, true));
        assertEquals(1020, OfficialLyricBlurPolicy.quantizeBlurEffectMode(1.88f, false, true));
        assertEquals(1040, OfficialLyricBlurPolicy.quantizeBlurEffectMode(4.1f, false, true));
    }

    @Test
    public void parentBlurOnlyDefersPerRowBlurAdjustmentsWhenBothAreBlurred() {
        assertTrue(OfficialLyricBlurPolicy.shouldDeferChildBlurDuringParentBlur(true, 1020, 1030));
        assertFalse(OfficialLyricBlurPolicy.shouldDeferChildBlurDuringParentBlur(false, 1020, 1030));
        assertFalse(OfficialLyricBlurPolicy.shouldDeferChildBlurDuringParentBlur(true, null, 1030));
        assertFalse(OfficialLyricBlurPolicy.shouldDeferChildBlurDuringParentBlur(true, 0, 1030));
        assertFalse(OfficialLyricBlurPolicy.shouldDeferChildBlurDuringParentBlur(true, 1, 1030));
        assertFalse(OfficialLyricBlurPolicy.shouldDeferChildBlurDuringParentBlur(true, 1020, 0));
        assertFalse(OfficialLyricBlurPolicy.shouldDeferChildBlurDuringParentBlur(true, 1020, 1));
    }

    @Test
    public void parentBlurRadiusDeferralThresholdStopsBeforeClearToPreventSnap() {
        assertTrue(OfficialLyricBlurPolicy.isParentBlurRadiusDeferring(12f));
        assertTrue(OfficialLyricBlurPolicy.isParentBlurRadiusDeferring(200f));
        assertFalse(OfficialLyricBlurPolicy.isParentBlurRadiusDeferring(11.9f));
        assertFalse(OfficialLyricBlurPolicy.isParentBlurRadiusDeferring(0.1f));
        assertFalse(OfficialLyricBlurPolicy.isParentBlurRadiusDeferring(0f));
        assertFalse(OfficialLyricBlurPolicy.isParentBlurRadiusDeferring(-1f));
        assertFalse(OfficialLyricBlurPolicy.isParentBlurRadiusDeferring(Float.NaN));
        assertFalse(OfficialLyricBlurPolicy.isParentBlurRadiusDeferring(Float.POSITIVE_INFINITY));

        assertTrue(OfficialLyricBlurPolicy.shouldDeferChildBlurDuringParentBlur(12f, 1020, 1030));
        assertFalse(OfficialLyricBlurPolicy.shouldDeferChildBlurDuringParentBlur(11.9f, 1020, 1030));
    }

    @Test
    public void invalidateFadeDeltaThresholdsSeparateAnimatingFromSettled() {
        assertTrue(OfficialLyricBlurPolicy.shouldInvalidateRowForFadeDelta(false, 1f, 1f, false));
        assertTrue(OfficialLyricBlurPolicy.shouldInvalidateRowForFadeDelta(true, Float.NaN, 1f, false));
        assertTrue(OfficialLyricBlurPolicy.shouldInvalidateRowForFadeDelta(true, 0f, 0.005f, false));
        assertFalse(OfficialLyricBlurPolicy.shouldInvalidateRowForFadeDelta(true, 0.50f, 0.511f, false));
        assertTrue(OfficialLyricBlurPolicy.shouldInvalidateRowForFadeDelta(true, 0.50f, 0.513f, false));
        assertFalse(OfficialLyricBlurPolicy.shouldInvalidateRowForFadeDelta(true, 0.50f, 0.501f, true));
        assertTrue(OfficialLyricBlurPolicy.shouldInvalidateRowForFadeDelta(true, 0.50f, 0.503f, true));
    }

    @Test
    public void missingMorphTargetRespectsGraceWindowBeforeAborting() {
        long grace = OfficialLyricBlurPolicy.MORPH_TARGET_MISS_GRACE_MS;
        assertTrue(OfficialLyricBlurPolicy.shouldAbortMissingMorphTarget(false, 100L, 5_000L, 0L, grace));
        assertFalse(OfficialLyricBlurPolicy.shouldAbortMissingMorphTarget(true, 1_000L, 5_000L, grace - 1L, grace));
        assertTrue(OfficialLyricBlurPolicy.shouldAbortMissingMorphTarget(true, 1_000L, 5_000L, grace, grace));
        assertTrue(OfficialLyricBlurPolicy.shouldAbortMissingMorphTarget(true, 5_000L, 5_000L, 16L, grace));
        assertFalse(OfficialLyricBlurPolicy.shouldAbortMissingMorphTarget(true, 5_000L, 0L, 16L, grace));
    }
}
