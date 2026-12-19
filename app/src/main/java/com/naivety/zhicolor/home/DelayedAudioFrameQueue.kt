package com.naivety.zhicolor.home

/**
 * Bounded FIFO queue holding loopback capture frames until their scheduled presentation time,
 * stamping monotonically increasing fresh delivery timestamps so downstream freshness gates hold.
 */
internal class DelayedAudioFrameQueue<T>(
    private val maxBufferedFrames: Int = DEFAULT_MAX_BUFFERED_FRAMES,
) {
    data class ReadyItem<T>(val payload: T, val alignedTimestampNanos: Long)
    private data class Entry<T>(val dueAtNanos: Long, val payload: T)

    private val capacity = maxBufferedFrames.coerceAtLeast(1)
    private val queue = ArrayDeque<Entry<T>>(capacity)
    private var lastDeliveredNanos = 0L

    val isEmpty: Boolean get() = queue.isEmpty()
    val size: Int get() = queue.size

    fun enqueue(capturedAtNanos: Long, delayMs: Long, payload: T) {
        val clampedDelayMs = delayMs.coerceIn(
            0L,
            AudioLatencyCompensationPolicy.MAX_COMPENSATION_DELAY_MS.toLong(),
        )
        val due = capturedAtNanos + clampedDelayMs * 1_000_000L
        val prevQueued = queue.lastOrNull()?.dueAtNanos
        val minDue = if (prevQueued != null) {
            maxOf(lastDeliveredNanos + 1L, prevQueued + 1_000_000L)
        } else {
            lastDeliveredNanos + 1L
        }
        val dueAtNanos = maxOf(due, minDue)
        while (queue.size >= capacity) {
            queue.removeFirst()
        }
        queue.addLast(Entry(dueAtNanos, payload))
    }

    fun drainReady(nowNanos: Long): List<ReadyItem<T>> {
        if (queue.isEmpty() || queue.first().dueAtNanos > nowNanos) return emptyList()
        val minFresh = (nowNanos - MAX_DELIVERY_LAG_NANOS).coerceAtLeast(1L)
        val ready = ArrayList<ReadyItem<T>>(queue.size)
        while (queue.isNotEmpty() && queue.first().dueAtNanos <= nowNanos) {
            val entry = queue.removeFirst()
            var aligned = entry.dueAtNanos.coerceIn(minFresh, nowNanos)
            if (aligned <= lastDeliveredNanos) {
                if (lastDeliveredNanos < nowNanos) {
                    aligned = lastDeliveredNanos + 1L
                } else {
                    continue
                }
            }
            lastDeliveredNanos = aligned
            ready.add(ReadyItem(entry.payload, aligned))
        }
        return ready
    }

    fun nextDueDelayMillis(nowNanos: Long): Long? {
        val head = queue.firstOrNull() ?: return null
        val remainingNanos = head.dueAtNanos - nowNanos
        if (remainingNanos <= 0L) return 0L
        return ((remainingNanos + 999_999L) / 1_000_000L).coerceAtLeast(1L)
    }

    fun clear() {
        queue.clear()
        lastDeliveredNanos = 0L
    }

    private companion object {
        const val DEFAULT_MAX_BUFFERED_FRAMES = 16
        const val MAX_DELIVERY_LAG_NANOS = 300_000_000L
    }
}
