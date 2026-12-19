package com.naivety.zhicolor.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaCoverCachePolicyTest {
    @Test fun hashBytesIsDeterministicNonZeroAndDistinct() {
        assertEquals(0L, MediaCoverCachePolicy.hashBytes(null))
        assertEquals(0L, MediaCoverCachePolicy.hashBytes(ByteArray(0)))

        val a = byteArrayOf(10, 20, 30, 40)
        val b = byteArrayOf(10, 20, 31, 40)
        val hashA = MediaCoverCachePolicy.hashBytes(a)
        val hashB = MediaCoverCachePolicy.hashBytes(b)
        assertNotEquals(0L, hashA)
        assertNotEquals(0L, hashB)
        assertEquals(hashA, MediaCoverCachePolicy.hashBytes(a.copyOf()))
        assertNotEquals(hashA, hashB)
    }

    @Test fun shouldOmitCoverOnlyWhenNonZeroHashesMatch() {
        assertFalse(MediaCoverCachePolicy.shouldOmitCover(0L, 0L))
        assertFalse(MediaCoverCachePolicy.shouldOmitCover(1234L, 0L))
        assertFalse(MediaCoverCachePolicy.shouldOmitCover(0L, 1234L))
        assertFalse(MediaCoverCachePolicy.shouldOmitCover(1234L, 5678L))
        assertTrue(MediaCoverCachePolicy.shouldOmitCover(1234L, 1234L))
    }

    @Test fun resolveIncomingCoverPreservesIdentityReplacesUpdatesAndHealsDesync() {
        val policy = MediaPresencePolicy()
        val first = byteArrayOf(1, 2, 3, 4)
        val firstHash = MediaCoverCachePolicy.hashBytes(first)

        // Unchanged signal retains exact array instance without reallocating or copying.
        val unchanged = MediaCoverCachePolicy.resolveIncomingCover(
            previous = first,
            previousHash = firstHash,
            incomingBytes = null,
            incomingHash = firstHash,
            coverUnchanged = true,
            presence = policy,
        )
        assertSame(first, unchanged.cover)
        assertEquals(firstHash, unchanged.coverHash)

        // Loading gap keeps previous cover and preserves hash.
        val loadingGap = MediaCoverCachePolicy.resolveIncomingCover(
            previous = first,
            previousHash = firstHash,
            incomingBytes = null,
            incomingHash = 0L,
            coverUnchanged = false,
            presence = policy,
        )
        assertSame(first, loadingGap.cover)
        assertEquals(firstHash, loadingGap.coverHash)

        // Desync (bridge omitted cover while client lacks matching cover) forces hash reset to 0L.
        val desync = MediaCoverCachePolicy.resolveIncomingCover(
            previous = null,
            previousHash = 0L,
            incomingBytes = null,
            incomingHash = firstHash,
            coverUnchanged = true,
            presence = policy,
        )
        assertNull(desync.cover)
        assertEquals(0L, desync.coverHash)

        // Legacy/new incoming cover updates cover and records hash.
        val next = byteArrayOf(5, 6, 7, 8)
        val replaced = MediaCoverCachePolicy.resolveIncomingCover(
            previous = first,
            previousHash = firstHash,
            incomingBytes = next,
            incomingHash = 0L,
            coverUnchanged = false,
            presence = policy,
        )
        assertSame(next, replaced.cover)
        assertEquals(MediaCoverCachePolicy.hashBytes(next), replaced.coverHash)

        // Foreground resume onto a new track without incoming cover clears Song A's stale cover.
        val clearedOnTrackChange = MediaCoverCachePolicy.resolveIncomingCover(
            previous = first,
            previousHash = firstHash,
            incomingBytes = null,
            incomingHash = 0L,
            coverUnchanged = false,
            presence = policy,
            clearStaleOnTrackChange = true,
        )
        assertNull(clearedOnTrackChange.cover)
        assertEquals(0L, clearedOnTrackChange.coverHash)
    }
}
