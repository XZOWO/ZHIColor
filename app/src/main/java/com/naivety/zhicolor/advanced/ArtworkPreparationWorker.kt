package com.naivety.zhicolor.advanced

import android.graphics.Bitmap
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import java.util.concurrent.atomic.AtomicReference

/** Pixel comparison and ownership copies never execute on the SystemUI frame thread. */
internal class ArtworkPreparationCoordinator<T : Any>(
    initialBitmap: T?,
    initialTrack: String,
    private val onPrepared: (Long, T?, String) -> Unit,
    private val ops: Ops<T>,
) {
    internal interface Ops<T : Any> {
        fun postWorker(task: Runnable)
        fun removeWorkerCallbacks(task: Runnable)
        fun postMain(task: Runnable)
        fun quit()
        fun isRecycled(bitmap: T): Boolean
        fun generationId(bitmap: T): Int
        fun copy(bitmap: T): T?
        fun recycle(bitmap: T)
        fun samePixels(first: T, second: T): Boolean
    }

    private var cachedBitmap: T? = initialBitmap
    private var cachedTrack = initialTrack
    @Volatile private var closed = false
    @Volatile private var newestTicket = 0L
    private data class Request<T : Any>(val ticket: Long, val bitmap: T, val generation: Int, val track: String)
    private val pending = AtomicReference<Request<T>?>(null)

    private val prepare: Runnable = Runnable {
        val request = pending.getAndSet(null)
        if (request != null && !closed && request.ticket == newestTicket) {
            val prepared = runCatching {
                val incoming = request.bitmap
                if (ops.isRecycled(incoming) || ops.generationId(incoming) != request.generation) {
                    return@runCatching null
                }
                val previous = cachedBitmap
                // Normalize hardware-backed metadata into owned software pixels before samePixels.
                val copy = ops.copy(incoming) ?: return@runCatching null
                // A mutable metadata bitmap may have changed while it was being copied.
                if (ops.isRecycled(incoming) || ops.generationId(incoming) != request.generation) {
                    ops.recycle(copy)
                    null
                } else {
                    val unchanged = previous != null && !ops.isRecycled(previous) && cachedTrack == request.track &&
                        ops.samePixels(previous, copy)
                    if (unchanged) { ops.recycle(copy); previous } else copy
                }
            }.getOrNull()
            if (prepared != null) {
                if (!closed && request.ticket == newestTicket) {
                    cachedBitmap = prepared
                    cachedTrack = request.track
                    ops.postMain {
                        if (!closed && request.ticket == newestTicket) onPrepared(request.ticket, prepared, request.track)
                    }
                } else {
                    if (prepared !== cachedBitmap) ops.recycle(prepared)
                    if (!closed) {
                        ops.postMain {
                            if (!closed) onPrepared(request.ticket, null, request.track)
                        }
                    }
                }
            } else if (!closed) {
                ops.postMain {
                    if (!closed) onPrepared(request.ticket, null, request.track)
                }
            }
        } else if (request != null && !closed) {
            ops.postMain {
                if (!closed) onPrepared(request.ticket, null, request.track)
            }
        }
    }

    fun prepare(ticket: Long, bitmap: T, generation: Int, track: String) {
        if (closed) return
        newestTicket = ticket
        pending.set(Request(ticket, bitmap, generation, track))
        ops.removeWorkerCallbacks(prepare)
        ops.postWorker(prepare)
    }

    fun close() {
        if (closed) return
        closed = true
        pending.set(null)
        ops.removeWorkerCallbacks(prepare)
        ops.quit()
    }
}

/** Android Bitmap wrapper for [ArtworkPreparationCoordinator]. */
internal class ArtworkPreparationWorker(
    initialBitmap: Bitmap?,
    initialTrack: String,
    onPrepared: (Long, Bitmap?, String) -> Unit,
) {
    internal companion object {
        internal const val VISUAL_THUMB_SIZE = 16
        private const val VISUAL_MEAN_DIFF_THRESHOLD = 14f
        private const val VISUAL_OUTLIER_CHANNEL_THRESHOLD = 32f
        private const val VISUAL_OUTLIER_FRACTION_THRESHOLD = 0.15f
        private const val ASPECT_RATIO_TOLERANCE = 0.12f

        internal fun isAspectRatioCompatible(w1: Int, h1: Int, w2: Int, h2: Int): Boolean {
            if (w1 <= 0 || h1 <= 0 || w2 <= 0 || h2 <= 0) return false
            val r1 = w1.toFloat() / h1.toFloat()
            val r2 = w2.toFloat() / h2.toFloat()
            return kotlin.math.abs(r1 - r2) <= ASPECT_RATIO_TOLERANCE
        }

        internal fun areThumbnailsVisuallyEquivalent(
            firstPixels: IntArray,
            secondPixels: IntArray,
        ): Boolean {
            val expectedCount = VISUAL_THUMB_SIZE * VISUAL_THUMB_SIZE
            if (firstPixels.size != expectedCount || secondPixels.size != expectedCount) {
                return false
            }
            var totalDiff = 0f
            var outliers = 0
            for (i in 0 until expectedCount) {
                val p1 = firstPixels[i]
                val p2 = secondPixels[i]
                val da = kotlin.math.abs(((p1 ushr 24) and 0xFF) - ((p2 ushr 24) and 0xFF))
                val dr = kotlin.math.abs(((p1 ushr 16) and 0xFF) - ((p2 ushr 16) and 0xFF))
                val dg = kotlin.math.abs(((p1 ushr 8) and 0xFF) - ((p2 ushr 8) and 0xFF))
                val db = kotlin.math.abs((p1 and 0xFF) - (p2 and 0xFF))
                val diff = (dr + dg + db + da) * 0.25f
                totalDiff += diff
                if (diff > VISUAL_OUTLIER_CHANNEL_THRESHOLD) {
                    outliers++
                }
            }
            val meanDiff = totalDiff / expectedCount.toFloat()
            val outlierFraction = outliers.toFloat() / expectedCount.toFloat()
            return meanDiff <= VISUAL_MEAN_DIFF_THRESHOLD &&
                outlierFraction <= VISUAL_OUTLIER_FRACTION_THRESHOLD
        }

        internal fun extractVisualThumb(bitmap: Bitmap): IntArray? {
            if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
            return runCatching {
                val software = if (bitmap.config == Bitmap.Config.HARDWARE) {
                    bitmap.copy(Bitmap.Config.ARGB_8888, false)
                } else {
                    bitmap
                } ?: return@runCatching null
                val scaled = try {
                    if (software.width == VISUAL_THUMB_SIZE && software.height == VISUAL_THUMB_SIZE) {
                        software
                    } else {
                        Bitmap.createScaledBitmap(software, VISUAL_THUMB_SIZE, VISUAL_THUMB_SIZE, true)
                    }
                } finally {
                    if (software !== bitmap && !software.isRecycled) {
                        // Recycle copy only if a newly scaled bitmap was created below
                    }
                }
                try {
                    val pixels = IntArray(VISUAL_THUMB_SIZE * VISUAL_THUMB_SIZE)
                    val argb = if (scaled.config != Bitmap.Config.ARGB_8888) {
                        scaled.copy(Bitmap.Config.ARGB_8888, false)
                    } else {
                        scaled
                    } ?: return@runCatching null
                    try {
                        argb.getPixels(
                            pixels,
                            0,
                            VISUAL_THUMB_SIZE,
                            0,
                            0,
                            VISUAL_THUMB_SIZE,
                            VISUAL_THUMB_SIZE,
                        )
                    } finally {
                        if (argb !== scaled && argb !== software && argb !== bitmap && !argb.isRecycled) {
                            argb.recycle()
                        }
                    }
                    pixels
                } finally {
                    if (scaled !== software && scaled !== bitmap && !scaled.isRecycled) {
                        scaled.recycle()
                    }
                    if (software !== bitmap && !software.isRecycled) {
                        software.recycle()
                    }
                }
            }.getOrNull()
        }
    }

    private class AndroidBitmapOps : ArtworkPreparationCoordinator.Ops<Bitmap> {
        private val thread = HandlerThread("ZHIColor-ArtworkPrepare").apply { start() }
        private val worker = Handler(thread.looper)
        private val main = Handler(Looper.getMainLooper())
        override fun postWorker(task: Runnable) { worker.post(task) }
        override fun removeWorkerCallbacks(task: Runnable) { worker.removeCallbacks(task) }
        override fun postMain(task: Runnable) { main.post(task) }
        override fun quit() { thread.quitSafely() }
        override fun isRecycled(bitmap: Bitmap): Boolean = bitmap.isRecycled
        override fun generationId(bitmap: Bitmap): Int = bitmap.generationId
        override fun copy(bitmap: Bitmap): Bitmap? = bitmap.copy(Bitmap.Config.ARGB_8888, false)
        override fun recycle(bitmap: Bitmap) { bitmap.recycle() }
        override fun samePixels(first: Bitmap, second: Bitmap): Boolean {
            if (first === second) return true
            if (first.isRecycled || second.isRecycled) return false
            if (first.width == second.width && first.height == second.height && first.sameAs(second)) {
                return true
            }
            val firstMax = kotlin.math.max(first.width, first.height)
            val secondMax = kotlin.math.max(second.width, second.height)
            if (firstMax in 1 until 96 && secondMax >= 192) {
                return false
            }
            if (!isAspectRatioCompatible(first.width, first.height, second.width, second.height)) {
                return false
            }
            val thumbA = extractVisualThumb(first) ?: return false
            val thumbB = extractVisualThumb(second) ?: return false
            return areThumbnailsVisuallyEquivalent(thumbA, thumbB)
        }
    }

    private val coordinator = ArtworkPreparationCoordinator(
        initialBitmap = initialBitmap,
        initialTrack = initialTrack,
        onPrepared = onPrepared,
        ops = AndroidBitmapOps(),
    )

    fun prepare(ticket: Long, bitmap: Bitmap, generation: Int, track: String) =
        coordinator.prepare(ticket, bitmap, generation, track)

    fun close() = coordinator.close()
}
