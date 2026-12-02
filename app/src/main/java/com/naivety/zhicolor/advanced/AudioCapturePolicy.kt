package com.naivety.zhicolor.advanced

internal data class PlaybackCaptureRequest(
    val sessionId: Int,
    val route: String,
    val trackKey: String,
    val playerPackage: String,
)

/** Requests are leases: a retiring screen cannot stop a newer visible consumer. */
internal class AudioCapturePolicy<K> {
    private val requests = LinkedHashMap<K, PlaybackCaptureRequest>()
    private val bandDemand = LinkedHashMap<K, Boolean>()
    private fun matchesCapture(a: PlaybackCaptureRequest, b: PlaybackCaptureRequest): Boolean =
        a.sessionId == b.sessionId && a.route == b.route && a.playerPackage == b.playerPackage

    val selected: PlaybackCaptureRequest?
        get() {
            val latest = requests.values.lastOrNull() ?: return null
            if (latest.trackKey.isNotEmpty()) return latest
            return requests.values.lastOrNull { it.trackKey.isNotEmpty() && matchesCapture(it, latest) } ?: latest
        }

    val needsSpectrumBands: Boolean
        get() = selected != null && requests.keys.any { owner -> receives(owner) && bandDemand[owner] != false }

    fun update(owner: K, request: PlaybackCaptureRequest?, needsBands: Boolean = true) {
        val activeRequest = request?.takeIf { it.sessionId > 0 }
        // Heartbeats and recomposition do not steal priority from a later subscriber.
        if (requests[owner] == activeRequest) {
            if (activeRequest == null) bandDemand.remove(owner)
            else bandDemand[owner] = needsBands
            return
        }
        requests.remove(owner)
        bandDemand.remove(owner)
        if (activeRequest != null) {
            requests[owner] = activeRequest
            bandDemand[owner] = needsBands
        }
    }

    fun receives(owner: K): Boolean {
        val req = requests[owner] ?: return false
        val active = selected ?: return false
        return if (req.trackKey.isEmpty()) matchesCapture(req, active) else req == active
    }
}

internal object AudioFramePolicy {
    const val MAX_AGE_MS = 500L
    const val LEASE_MS = 15_000L
    const val BAND_COUNT = 48

    fun accepts(expectedGeneration: Long, generation: Long, now: Long, captured: Long,
                bands: FloatArray, loudness: Float): Boolean =
        generation == expectedGeneration && captured <= now && now - captured <= MAX_AGE_MS &&
            bands.size == BAND_COUNT && bands.all { it.isFinite() && it in 0f..1f } &&
            loudness.isFinite() && loudness in 0f..1f
}
