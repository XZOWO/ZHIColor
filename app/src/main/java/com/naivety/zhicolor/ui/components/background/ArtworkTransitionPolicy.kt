package com.naivety.zhicolor.ui.components.background

/** A late cover completes its song's in-flight wave; a genuine next song can interrupt it. */
internal object ArtworkTransitionPolicy {
    data class WaveUploadResolution(
        val transition: Float,
        val awaitingDistinctArtwork: Boolean,
    )

    fun restart(hasPresentedArtwork: Boolean, artworkChanged: Boolean, trackChanged: Boolean,
                identifiedTrack: Boolean, complete: Boolean): Boolean {
        if (!hasPresentedArtwork) return false
        if (trackChanged) return true
        return artworkChanged && (!identifiedTrack || complete)
    }

    /**
     * Resolves the post-upload wave progress when `trackChanged` arrives before the new cover
     * bitmap decodes: arms `awaitingDistinctArtwork` at track switch and starts the full `0 -> 1`
     * diagonal wave cleanly as soon as the distinct new artwork arrives.
     */
    fun resolveWaveUpload(
        hasPresentedArtwork: Boolean,
        running: Boolean,
        artworkChanged: Boolean,
        restartTransition: Boolean,
        awaitingDistinctArtwork: Boolean,
        currentTransition: Float,
    ): WaveUploadResolution {
        if (!running || !hasPresentedArtwork) {
            return WaveUploadResolution(transition = 1f, awaitingDistinctArtwork = false)
        }
        if (restartTransition) {
            return WaveUploadResolution(transition = 0f, awaitingDistinctArtwork = !artworkChanged)
        }
        if (artworkChanged && awaitingDistinctArtwork && currentTransition < 1f) {
            return WaveUploadResolution(transition = 0f, awaitingDistinctArtwork = false)
        }
        return WaveUploadResolution(
            transition = currentTransition.coerceIn(0f, 1f),
            awaitingDistinctArtwork = if (currentTransition >= 1f) false else awaitingDistinctArtwork,
        )
    }
}
