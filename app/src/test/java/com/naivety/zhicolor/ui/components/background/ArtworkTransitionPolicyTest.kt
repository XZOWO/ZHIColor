package com.naivety.zhicolor.ui.components.background

import org.junit.Assert.*
import org.junit.Test

class ArtworkTransitionPolicyTest {
    @Test fun firstImageDoesNotInventAPreviousTrack() {
        assertFalse(ArtworkTransitionPolicy.restart(false, true, true, true, true))
    }
    @Test fun sameSongRefreshDoesNotStartAWave() {
        assertFalse(ArtworkTransitionPolicy.restart(true, false, false, true, true))
    }
    @Test fun placeholderAndFinalCoverContinueTheExistingWave() {
        assertFalse(ArtworkTransitionPolicy.restart(true, true, false, true, false))
    }
    @Test fun realNextSongCanInterruptWithoutAnArbitraryCooldown() {
        assertTrue(ArtworkTransitionPolicy.restart(true, true, true, true, false))
        assertTrue(ArtworkTransitionPolicy.restart(true, false, true, true, false))
    }
    @Test fun artworkArrivingAfterCompletionStillUpdatesVisually() {
        assertTrue(ArtworkTransitionPolicy.restart(true, true, false, true, true))
    }
    @Test fun callersWithoutTrackIdentityRetainExistingBehavior() {
        assertTrue(ArtworkTransitionPolicy.restart(true, true, false, false, false))
    }
    @Test fun waveStartsWhenDecodedCoverArrivesAfterTrackChange() {
        val atTrackChange = ArtworkTransitionPolicy.resolveWaveUpload(
            hasPresentedArtwork = true,
            running = true,
            artworkChanged = false,
            restartTransition = true,
            awaitingDistinctArtwork = false,
            currentTransition = 1f,
        )
        assertEquals(0f, atTrackChange.transition, 1e-4f)
        assertTrue(atTrackChange.awaitingDistinctArtwork)

        val onLateCoverArrival = ArtworkTransitionPolicy.resolveWaveUpload(
            hasPresentedArtwork = true,
            running = true,
            artworkChanged = true,
            restartTransition = false,
            awaitingDistinctArtwork = atTrackChange.awaitingDistinctArtwork,
            currentTransition = 0.25f,
        )
        assertEquals(0f, onLateCoverArrival.transition, 1e-4f)
        assertFalse(onLateCoverArrival.awaitingDistinctArtwork)

        val placeholderToHdUpgrade = ArtworkTransitionPolicy.resolveWaveUpload(
            hasPresentedArtwork = true,
            running = true,
            artworkChanged = true,
            restartTransition = false,
            awaitingDistinctArtwork = false,
            currentTransition = 0.40f,
        )
        assertEquals(0.40f, placeholderToHdUpgrade.transition, 1e-4f)
        assertFalse(placeholderToHdUpgrade.awaitingDistinctArtwork)
    }
}
