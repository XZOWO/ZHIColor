package com.naivety.zhicolor.advanced

import org.junit.Assert.*
import org.junit.Test

class AudioCapturePolicyTest {
    private val song = PlaybackCaptureRequest(32, "speaker", "song-a", "player")

    @Test fun activityAndLockscreenShareSameCaptureAndEitherCanRetire() {
        val policy = AudioCapturePolicy<String>()
        policy.update("activity", song)
        policy.update("lockscreen", song)
        assertTrue(policy.receives("activity"))
        assertTrue(policy.receives("lockscreen"))
        policy.update("activity", null)
        assertEquals(song, policy.selected)
        assertTrue(policy.receives("lockscreen"))
        policy.update("lockscreen", null)
        assertNull(policy.selected)
    }

    @Test fun oldScreenHeartbeatDoesNotRevertNewTrackOrRoute() {
        val policy = AudioCapturePolicy<String>()
        val next = song.copy(route = "bluetooth", trackKey = "song-b")
        policy.update("activity", song)
        policy.update("lockscreen", next)
        policy.update("activity", song)
        assertEquals(next, policy.selected)
        assertFalse(policy.receives("activity"))
        policy.update("activity", null)
        assertEquals(next, policy.selected)
    }

    @Test fun invalidSessionDoesNotDisplaceWorkingConsumer() {
        val policy = AudioCapturePolicy<String>()
        policy.update("lockscreen", song)
        policy.update("preview", song.copy(sessionId = 0))
        assertEquals(song, policy.selected)
        assertFalse(policy.receives("preview"))
    }

    @Test fun lateFramesCannotReanimatePreviousTrack() {
        val silence = FloatArray(48)
        assertTrue(AudioFramePolicy.accepts(2, 2, 1000, 990, silence, 0f))
        assertFalse(AudioFramePolicy.accepts(2, 1, 1000, 990, silence, .5f))
        assertFalse(AudioFramePolicy.accepts(2, 2, 1000, 499, silence, .5f))
        assertFalse(AudioFramePolicy.accepts(2, 2, 1000, 1001, silence, .5f))
    }

    @Test fun invalidWireValuesDoNotReachRenderer() {
        assertFalse(AudioFramePolicy.accepts(1, 1, 10, 10, FloatArray(47), 0f))
        assertFalse(AudioFramePolicy.accepts(1, 1, 10, 10, FloatArray(48) { Float.NaN }, 0f))
        assertFalse(AudioFramePolicy.accepts(1, 1, 10, 10, FloatArray(48), Float.POSITIVE_INFINITY))
        assertFalse(AudioFramePolicy.accepts(1, 1, 10, 10, FloatArray(48) { 1.01f }, 0f))
    }

    @Test fun needsSpectrumBandsTracksActiveConsumersWithoutDisruptingSharedCapture() {
        val policy = AudioCapturePolicy<String>()
        assertFalse(policy.needsSpectrumBands)

        // Lockscreen v2 alone does not need 48-band Hann FFT.
        policy.update("lockscreen-v2", song, needsBands = false)
        assertEquals(song, policy.selected)
        assertFalse(policy.needsSpectrumBands)

        // Opening Home screen on the same session enables bands without disturbing selection.
        policy.update("home", song, needsBands = true)
        assertEquals(song, policy.selected)
        assertTrue(policy.receives("lockscreen-v2"))
        assertTrue(policy.receives("home"))
        assertTrue(policy.needsSpectrumBands)

        // Retiring Home drops back to background-only while Lockscreen stays selected.
        policy.update("home", null, needsBands = false)
        assertEquals(song, policy.selected)
        assertTrue(policy.receives("lockscreen-v2"))
        assertFalse(policy.needsSpectrumBands)

        // A stale non-selected owner requesting bands does not keep bands enabled for a newer track's v2 client.
        val nextTrack = song.copy(trackKey = "song-b")
        policy.update("home-old", song, needsBands = true)
        policy.update("lockscreen-v2", nextTrack, needsBands = false)
        assertEquals(nextTrack, policy.selected)
        assertFalse(policy.receives("home-old"))
        assertFalse(policy.needsSpectrumBands)

        // Legacy v1 listener enables bands.
        policy.update("lockscreen-v1", nextTrack, needsBands = true)
        assertTrue(policy.needsSpectrumBands)

        policy.update("home-old", null, needsBands = false)
        policy.update("lockscreen-v2", null, needsBands = false)
        policy.update("lockscreen-v1", null, needsBands = false)
        assertNull(policy.selected)
        assertFalse(policy.needsSpectrumBands)
    }

    @Test fun sessionScopedFluidCloudSharesCaptureWithHomeAndLockscreen() {
        val policy = AudioCapturePolicy<String>()
        val fluidCloud = song.copy(trackKey = "")

        // Fluid Cloud alone drives capture and requires spectrum bands.
        policy.update("fluid-cloud", fluidCloud, needsBands = true)
        assertEquals(fluidCloud, policy.selected)
        assertTrue(policy.receives("fluid-cloud"))
        assertTrue(policy.needsSpectrumBands)

        // Home joins on same session+route+package -> both receive; Home trackKey selected.
        policy.update("home", song, needsBands = true)
        assertEquals(song, policy.selected)
        assertTrue(policy.receives("home"))
        assertTrue(policy.receives("fluid-cloud"))
        assertTrue(policy.needsSpectrumBands)

        // Fluid Cloud renews after Lockscreen v2 -> Lockscreen keeps priority, both receive, bands enabled.
        policy.update("home", null, needsBands = false)
        policy.update("fluid-cloud", null, needsBands = false)
        policy.update("lockscreen-v2", song, needsBands = false)
        policy.update("fluid-cloud", fluidCloud, needsBands = true)
        assertEquals(song, policy.selected)
        assertTrue(policy.receives("lockscreen-v2"))
        assertTrue(policy.receives("fluid-cloud"))
        assertTrue(policy.needsSpectrumBands)

        // When Fluid Cloud stops, Lockscreen v2 continues receiving without FFT bands.
        policy.update("fluid-cloud", null, needsBands = false)
        assertEquals(song, policy.selected)
        assertTrue(policy.receives("lockscreen-v2"))
        assertFalse(policy.needsSpectrumBands)
    }
}
