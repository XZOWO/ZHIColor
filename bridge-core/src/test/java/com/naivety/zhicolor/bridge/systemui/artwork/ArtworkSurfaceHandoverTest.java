package com.naivety.zhicolor.bridge.systemui.artwork;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArtworkSurfaceHandoverTest {
    private static final ArtworkRequestStamp LARGE = new ArtworkRequestStamp(3, 1, 1, 2, 1, 1, 1, 1);
    private static final ArtworkRequestStamp CARD = new ArtworkRequestStamp(3, 1, 1, 4, 1, 1, 2, 1);

    @Test public void sameSongSurvivesBothGeometryGapsAndTheNewSurfaceEpoch() {
        for (String reason : new String[] {"geometry_transition", "hidden", "no_bounds", "eligible"}) {
            assertTrue(reason, ArtworkSurfaceHandover.mayRetain(LARGE, CARD, reason, 1100));
            assertTrue(reason, ArtworkSurfaceHandover.mayRetain(CARD, LARGE, reason, 430));
        }
    }

    @Test public void realLifecycleChangesAndUnverifiedEffectsNeverRetainPlayback() {
        for (String reason : new String[] {"paused", "screen_off", "display_off", "keyguard_open",
                "bridge_off", "detached", "binding_not_ready", "native_transition", "shape_profile", "image_effect"}) {
            assertFalse(reason, ArtworkSurfaceHandover.mayRetain(LARGE, CARD, reason, 100));
        }
    }

    @Test public void songSessionPluginChangeAndExpiredHoldRejectLateFrames() {
        assertFalse(ArtworkSurfaceHandover.mayRetain(LARGE, null, "hidden", 100));
        assertFalse(ArtworkSurfaceHandover.mayRetain(LARGE,
                new ArtworkRequestStamp(3, 1, 1, 4, 1, 2, 2, 1), "hidden", 100));
        assertFalse(ArtworkSurfaceHandover.mayRetain(LARGE,
                new ArtworkRequestStamp(3, 1, 1, 4, 2, 1, 2, 1), "hidden", 100));
        assertFalse(ArtworkSurfaceHandover.mayRetain(LARGE,
                new ArtworkRequestStamp(3, 1, 2, 4, 1, 1, 2, 1), "hidden", 100));
        assertFalse(ArtworkSurfaceHandover.mayRetain(LARGE, CARD, "hidden", -1));
        assertFalse(ArtworkSurfaceHandover.mayRetain(LARGE, CARD, "hidden", ArtworkSurfaceHandover.MAX_HOLD_MS));
    }

    @Test public void transitionUsesANewLeaseWithoutRevivingTheRejectedDisplayLease() {
        ArtworkRenderGuard display = new ArtworkRenderGuard(LARGE, () -> null, () -> false);
        assertFalse(display.permits());
        ArtworkRenderGuard hold = new ArtworkRenderGuard(LARGE, () -> LARGE,
                () -> ArtworkSurfaceHandover.mayRetain(LARGE, CARD, "geometry_transition", 26));
        assertTrue(hold.permits());
        assertFalse(display.permits());
        hold.close();
        assertFalse(hold.permits());
    }

    @Test public void onlyASettledPauseOnTheSameHostMayFreezePausedFrame() {
        assertTrue(ArtworkSurfaceHandover.mayFreezePaused(LARGE, LARGE, "paused", true));
        assertTrue(ArtworkSurfaceHandover.mayFadeToStatic(LARGE, LARGE, "paused", true));
        assertFalse(ArtworkSurfaceHandover.mayFreezePaused(LARGE, LARGE, "paused", false));
        assertFalse(ArtworkSurfaceHandover.mayFreezePaused(LARGE, CARD, "paused", true));
        assertFalse(ArtworkSurfaceHandover.mayFreezePaused(LARGE, null, "paused", true));
        for (String reason : new String[] {"eligible", "screen_off", "display_off", "keyguard_open",
                "bridge_off", "detached", "binding_not_ready", "geometry_transition", "native_transition"}) {
            assertFalse(reason, ArtworkSurfaceHandover.mayFreezePaused(LARGE, LARGE, reason, true));
        }
    }

    @Test public void changedSongSessionPluginProviderOrConfigurationCannotKeepThePausedFrame() {
        for (ArtworkRequestStamp changed : new ArtworkRequestStamp[] {
                new ArtworkRequestStamp(3, 1, 1, 2, 1, 2, 1, 1),
                new ArtworkRequestStamp(3, 1, 1, 2, 2, 1, 1, 1),
                new ArtworkRequestStamp(3, 1, 2, 2, 1, 1, 1, 1),
                new ArtworkRequestStamp(3, 2, 1, 2, 1, 1, 1, 1),
                new ArtworkRequestStamp(3, 1, 1, 2, 1, 1, 1, 2)}) {
            assertFalse(ArtworkSurfaceHandover.mayFreezePaused(LARGE, changed, "paused", true));
        }
    }

    @Test public void revokedPauseLeaseCannotReviveAfterRapidSongChanges() {
        ArtworkRequestStamp[] live = { LARGE };
        ArtworkRenderGuard frozen = new ArtworkRenderGuard(LARGE, () -> live[0],
                () -> ArtworkSurfaceHandover.mayFreezePaused(LARGE, live[0], "paused", true));
        assertTrue(frozen.permits());
        live[0] = new ArtworkRequestStamp(3, 1, 1, 2, 1, 2, 1, 1);
        assertFalse(frozen.permits());
        live[0] = LARGE;
        assertFalse(frozen.permits());
    }
}
