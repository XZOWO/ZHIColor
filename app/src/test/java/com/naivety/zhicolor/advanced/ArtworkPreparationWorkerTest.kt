package com.naivety.zhicolor.advanced

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkPreparationWorkerTest {
    private data class FakeBitmap(
        val pixelTag: Int,
        var gen: Int = 1,
        var recycled: Boolean = false,
    )

    private class ImmediateOps(
        var failCopy: Boolean = false,
        var mutateGenerationDuringCopy: Boolean = false,
    ) : ArtworkPreparationCoordinator.Ops<FakeBitmap> {
        val copies = mutableListOf<FakeBitmap>()
        override fun postWorker(task: Runnable) { task.run() }
        override fun removeWorkerCallbacks(task: Runnable) {}
        override fun postMain(task: Runnable) { task.run() }
        override fun quit() {}
        override fun isRecycled(bitmap: FakeBitmap): Boolean = bitmap.recycled
        override fun generationId(bitmap: FakeBitmap): Int = bitmap.gen
        override fun copy(bitmap: FakeBitmap): FakeBitmap? {
            if (mutateGenerationDuringCopy) {
                bitmap.gen++
            }
            if (failCopy) return null
            return FakeBitmap(bitmap.pixelTag, bitmap.gen, false).also { copies += it }
        }
        override fun recycle(bitmap: FakeBitmap) { bitmap.recycled = true }
        override fun samePixels(first: FakeBitmap, second: FakeBitmap): Boolean = first.pixelTag == second.pixelTag
    }

    @Test
    fun invokesCallbackWithNullWhenCopyFailsOrGenerationChangesSoQueuedRevisionNeverStalls() {
        val callbacks = mutableListOf<Triple<Long, FakeBitmap?, String>>()
        val ops = ImmediateOps(failCopy = true)
        val coordinator = ArtworkPreparationCoordinator<FakeBitmap>(
            initialBitmap = null,
            initialTrack = "",
            onPrepared = { ticket, bitmap, track -> callbacks += Triple(ticket, bitmap, track) },
            ops = ops,
        )

        val incoming = FakeBitmap(pixelTag = 10, gen = 1, recycled = false)
        coordinator.prepare(1L, incoming, 1, "pkg\u0000track1")
        assertEquals(1, callbacks.size)
        assertEquals(1L, callbacks[0].first)
        assertNull(callbacks[0].second)
        assertEquals("pkg\u0000track1", callbacks[0].third)

        // Generation race during copy must recycle temporary copy and still notify callback with null.
        callbacks.clear()
        ops.failCopy = false
        ops.mutateGenerationDuringCopy = true
        coordinator.prepare(2L, incoming, 1, "pkg\u0000track1")
        assertEquals(1, callbacks.size)
        assertEquals(2L, callbacks[0].first)
        assertNull(callbacks[0].second)
        assertTrue(ops.copies.last().recycled)

        // Recycled incoming bitmap also delivers null callback without hanging.
        callbacks.clear()
        ops.mutateGenerationDuringCopy = false
        val recycledIncoming = FakeBitmap(pixelTag = 11, gen = 2, recycled = true)
        coordinator.prepare(3L, recycledIncoming, 2, "pkg\u0000track2")
        assertEquals(1, callbacks.size)
        assertEquals(3L, callbacks[0].first)
        assertNull(callbacks[0].second)
    }

    @Test
    fun preparesOwnedCopyAndReusesUnchangedBitmapOnSameTrack() {
        val callbacks = mutableListOf<Triple<Long, FakeBitmap?, String>>()
        val ops = ImmediateOps()
        val coordinator = ArtworkPreparationCoordinator<FakeBitmap>(
            initialBitmap = null,
            initialTrack = "",
            onPrepared = { ticket, bitmap, track -> callbacks += Triple(ticket, bitmap, track) },
            ops = ops,
        )

        val incoming = FakeBitmap(pixelTag = 77, gen = 5)
        coordinator.prepare(1L, incoming, 5, "pkg\u0000songA")
        val firstPrepared = callbacks.single().second
        assertNotNull(firstPrepared)

        callbacks.clear()
        coordinator.prepare(2L, FakeBitmap(pixelTag = 77, gen = 6), 6, "pkg\u0000songA")
        val secondPrepared = callbacks.single().second
        assertSame(firstPrepared, secondPrepared)
        assertTrue(ops.copies.last().recycled)

        callbacks.clear()
        coordinator.prepare(3L, FakeBitmap(pixelTag = 88, gen = 7), 7, "pkg\u0000songB")
        val thirdPrepared = callbacks.single().second
        assertNotNull(thirdPrepared)
        assertEquals(88, thirdPrepared!!.pixelTag)
    }

    @Test
    fun visualThumbnailEquivalenceToleratesCoverResizeAndRejectsDistinctArtwork() {
        assertTrue(ArtworkPreparationWorker.isAspectRatioCompatible(363, 363, 104, 104))
        assertFalse(ArtworkPreparationWorker.isAspectRatioCompatible(100, 200, 200, 100))
        assertFalse(ArtworkPreparationWorker.isAspectRatioCompatible(0, 100, 100, 100))

        val count = ArtworkPreparationWorker.VISUAL_THUMB_SIZE * ArtworkPreparationWorker.VISUAL_THUMB_SIZE
        val base = IntArray(count) { i -> (0xFF shl 24) or ((i and 0xFF) shl 16) or (0x40 shl 8) or 0x80 }
        val slightlyResampled = IntArray(count) { i ->
            val r = ((i and 0xFF) + 3).coerceAtMost(255)
            (0xFF shl 24) or (r shl 16) or (0x43 shl 8) or 0x7D
        }
        val completelyDifferent = IntArray(count) { (0xFF shl 24) or (0x10 shl 16) or (0xE0 shl 8) or 0x10 }

        assertTrue(ArtworkPreparationWorker.areThumbnailsVisuallyEquivalent(base, base.clone()))
        assertTrue(ArtworkPreparationWorker.areThumbnailsVisuallyEquivalent(base, slightlyResampled))
        assertFalse(ArtworkPreparationWorker.areThumbnailsVisuallyEquivalent(base, completelyDifferent))
        assertFalse(ArtworkPreparationWorker.areThumbnailsVisuallyEquivalent(IntArray(4), base))
    }
}
