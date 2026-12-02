package com.naivety.zhicolor.ui.components.motion

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PredictiveBackWindowCompatTest {
    @Test fun syncsWindowAttributesOnlyOnAndroid17AndAbove() {
        listOf(31, 33, 34, 35, 36).forEach { sdkInt ->
            assertFalse(PredictiveBackWindowCompat.shouldSyncWindowAttributesAfterAttach(sdkInt))
        }
        assertTrue(PredictiveBackWindowCompat.shouldSyncWindowAttributesAfterAttach(37))
        assertTrue(PredictiveBackWindowCompat.shouldSyncWindowAttributesAfterAttach(38))
    }
}
