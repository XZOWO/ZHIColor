package com.naivety.zhicolor.bridge.render;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public final class LyricColorCrossfadeControllerTest {

    @Test
    public void initialTargetSnapsWithoutAnimation() {
        LyricColorCrossfadeController controller = new LyricColorCrossfadeController();
        assertFalse(controller.isInitialized());

        boolean changed = controller.setTarget(
                0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFD68A, 1f, 1000L, true);
        assertTrue(changed);
        assertTrue(controller.isInitialized());
        assertFalse(controller.isAnimating(1000L));
        assertEquals(0xFFFFFFFF, controller.currentPrimaryArgb());
        assertEquals(0xFFFFFFFF, controller.currentBaseArgb());
        assertEquals(0xFFFFD68A, controller.currentGlowArgb());
        assertEquals(1f, controller.currentGlowScale(), 0.001f);
    }

    @Test
    public void subsequentTargetCrossfadesSmoothlyOverDuration() {
        LyricColorCrossfadeController controller = new LyricColorCrossfadeController(480L);
        controller.setTarget(0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFD68A, 1f, 1000L, false);

        boolean started = controller.setTarget(
                0xFF181B20, 0xFF181B20, 0xFF6A5834, 0f, 1000L, true);
        assertTrue(started);
        assertTrue(controller.isAnimating(1000L));
        assertEquals(0xFFFFFFFF, controller.currentPrimaryArgb());

        boolean midChanged = controller.sample(1240L);
        assertTrue(midChanged);
        assertTrue(controller.isAnimating(1240L));
        int midR = (controller.currentPrimaryArgb() >>> 16) & 0xFF;
        assertTrue("Midpoint red channel should be strictly between white and charcoal: " + midR,
                midR > 0x18 && midR < 0xFF);
        assertTrue("Midpoint glow scale should interpolate between 0 and 1",
                controller.currentGlowScale() > 0.05f && controller.currentGlowScale() < 0.95f);

        boolean endChanged = controller.sample(1480L);
        assertTrue(endChanged);
        assertFalse(controller.isAnimating(1480L));
        assertEquals(0xFF181B20, controller.currentPrimaryArgb());
        assertEquals(0xFF181B20, controller.currentBaseArgb());
        assertEquals(0xFF6A5834, controller.currentGlowArgb());
        assertEquals(0f, controller.currentGlowScale(), 0.001f);
    }

    @Test
    public void midFlightRetargetPreservesVisualContinuity() {
        LyricColorCrossfadeController controller = new LyricColorCrossfadeController(480L);
        controller.setTarget(0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFD68A, 1f, 0L, false);
        controller.setTarget(0xFF181B20, 0xFF181B20, 0xFF404040, 0f, 0L, true);

        controller.sample(200L);
        int liveMidColor = controller.currentPrimaryArgb();
        assertNotEquals(0xFFFFFFFF, liveMidColor);
        assertNotEquals(0xFF181B20, liveMidColor);

        // Reverse back toward white mid-flight: must start from liveMidColor, not jump to charcoal.
        assertTrue(controller.setTarget(0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFD68A, 1f, 200L, true));
        assertEquals(liveMidColor, controller.currentPrimaryArgb());

        controller.sample(680L);
        assertFalse(controller.isAnimating(680L));
        assertEquals(0xFFFFFFFF, controller.currentPrimaryArgb());
        assertEquals(1f, controller.currentGlowScale(), 0.001f);
    }

    @Test
    public void nonAnimatedUpdateSnapsImmediately() {
        LyricColorCrossfadeController controller = new LyricColorCrossfadeController(480L);
        controller.setTarget(0xFF181B20, 0xFF181B20, 0xFF444444, 0f, 100L, false);
        controller.setTarget(0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFD68A, 1f, 200L, true);
        controller.sample(300L);
        assertTrue(controller.isAnimating(300L));

        assertTrue(controller.setTarget(0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFD68A, 1f, 320L, false));
        assertFalse(controller.isAnimating(320L));
        assertEquals(0xFFFFFFFF, controller.currentPrimaryArgb());
        assertEquals(1f, controller.currentGlowScale(), 0.001f);
    }
}
