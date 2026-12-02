package com.naivety.zhicolor.home

/** Selects the current player's music session without depending on Android framework classes. */
internal object PlaybackSessionPolicy {
    const val USAGE_UNKNOWN = 0
    const val USAGE_MEDIA = 1

    data class Candidate(
        val clientUid: Int,
        val active: Boolean,
        val sessionId: Int,
        val usage: Int,
        val muted: Boolean = false,
    )

    /** Prefers unmuted explicit media usage; falls back through muted media and unknown usage. */
    fun select(playerUid: Int, candidates: Iterable<Candidate>): Int {
        if (playerUid <= 0) return 0
        var mutedMediaSession = 0
        var unmutedUnknownSession = 0
        var mutedUnknownSession = 0
        for (candidate in candidates) {
            if (candidate.clientUid != playerUid || !candidate.active || candidate.sessionId <= 0) continue
            when (candidate.usage) {
                USAGE_MEDIA -> {
                    if (!candidate.muted) return candidate.sessionId
                    if (mutedMediaSession == 0) mutedMediaSession = candidate.sessionId
                }
                USAGE_UNKNOWN -> {
                    if (!candidate.muted) {
                        if (unmutedUnknownSession == 0) unmutedUnknownSession = candidate.sessionId
                    } else if (mutedUnknownSession == 0) {
                        mutedUnknownSession = candidate.sessionId
                    }
                }
            }
        }
        return when {
            mutedMediaSession > 0 -> mutedMediaSession
            unmutedUnknownSession > 0 -> unmutedUnknownSession
            else -> mutedUnknownSession
        }
    }

    /** Formats physical output device IDs while excluding virtual remote-submix loopback ports. */
    fun formatRouteKey(devices: Iterable<Pair<Int, Int>>, remoteSubmixType: Int): String =
        devices.asSequence()
            .filter { (_, type) -> type != remoteSubmixType }
            .map { (id, _) -> id }
            .distinct()
            .sorted()
            .joinToString(",")
}
