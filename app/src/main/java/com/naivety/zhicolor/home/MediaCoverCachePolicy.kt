package com.naivety.zhicolor.home

/** Fingerprint and incremental cover transfer policy between SystemUI and the home repository. */
internal object MediaCoverCachePolicy {
    private const val FNV_OFFSET_BASIS = -3750763034362895579L // 0xcbf29ce484222325
    private const val FNV_PRIME = 1099511628211L

    data class CoverResolution(val cover: ByteArray?, val coverHash: Long)

    fun hashBytes(bytes: ByteArray?): Long {
        if (bytes == null || bytes.isEmpty()) return 0L
        var hash = FNV_OFFSET_BASIS
        for (byte in bytes) {
            hash = hash xor (byte.toLong() and 0xffL)
            hash *= FNV_PRIME
        }
        return if (hash == 0L) 1L else hash
    }

    fun shouldOmitCover(coverHash: Long, knownCoverHash: Long): Boolean =
        coverHash != 0L && coverHash == knownCoverHash

    fun resolveIncomingCover(
        previous: ByteArray?,
        previousHash: Long,
        incomingBytes: ByteArray?,
        incomingHash: Long,
        coverUnchanged: Boolean,
        presence: MediaPresencePolicy,
        clearStaleOnTrackChange: Boolean = false,
    ): CoverResolution {
        if (coverUnchanged && previous != null && incomingHash != 0L && incomingHash == previousHash) {
            return CoverResolution(previous, previousHash)
        }
        if (incomingBytes != null) {
            val resolved = presence.artwork(previous, incomingBytes)
            val hash = if (incomingHash != 0L) incomingHash else hashBytes(resolved)
            return CoverResolution(resolved, hash)
        }
        if (clearStaleOnTrackChange && !coverUnchanged) {
            return CoverResolution(null, 0L)
        }
        val resolved = presence.artwork(previous, null)
        return if (resolved == null || coverUnchanged) {
            CoverResolution(resolved, 0L)
        } else {
            CoverResolution(resolved, previousHash)
        }
    }
}
