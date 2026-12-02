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
        override fun samePixels(first: Bitmap, second: Bitmap): Boolean =
            first.width == second.width && first.height == second.height && first.sameAs(second)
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
