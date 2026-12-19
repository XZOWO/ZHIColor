package com.naivety.zhicolor.home

import android.content.Context
import android.os.Process as AndroidProcess
import android.util.Log
import java.io.DataInputStream
import java.io.IOException

/** Primary UID playback loopback capture via root helper; falls back to Visualizer when unavailable. */
internal class RootPlaybackCapture(
    context: Context,
    private val playerUid: Int,
    private val onFrame: (List<Float>, Float, Float, BackgroundAudioFrame, Int) -> Unit,
    private val onEnded: (EndReason) -> Unit,
) : AutoCloseable {
    enum class EndReason {
        CLOSED,
        SU_UNAVAILABLE,
        START_FAILED,
        STREAM_ENDED,
    }

    private val apk = context.applicationInfo.sourceDir
    @Volatile private var closed = false
    @Volatile private var process: Process? = null

    fun start() {
        Thread({
            var handshakeComplete = false
            var endReason = EndReason.START_FAILED
            try {
                if (closed) return@Thread
                require(playerUid >= 10000)
                val quotedApk = "'" + apk.replace("'", "'\"'\"'") + "'"
                val command = "CLASSPATH=$quotedApk exec /system/bin/app_process /system/bin " +
                    "com.naivety.zhicolor.home.PlaybackCaptureProcess $playerUid " + AndroidProcess.myPid()
                val child = try {
                    ProcessBuilder("su", "-c", command).start()
                } catch (_: IOException) {
                    endReason = EndReason.SU_UNAVAILABLE
                    if (!closed) Log.i(TAG, "Root su unavailable; using Visualizer")
                    return@Thread
                }
                process = child
                if (closed) { close(); return@Thread }
                Thread({
                    runCatching {
                        child.errorStream.bufferedReader().use { lines ->
                            lines.lineSequence().forEach { Log.d(TAG, it.take(512)) }
                        }
                    }
                }, "ZHIColor-loopback-error").apply { isDaemon = true; start() }
                DataInputStream(child.inputStream.buffered()).use { input ->
                    check(input.readInt() == PlaybackCaptureProcess.MAGIC_V3)
                    handshakeComplete = true
                    while (!closed) {
                        val bands = List(SpectrumBands.COUNT) { input.readFloat() }
                        val rms = input.readFloat()
                        val peak = input.readFloat()
                        val background = BackgroundAudioFrame(
                            input.readFloat(),
                            input.readFloat(),
                            input.readFloat(),
                            input.readFloat(),
                            input.readLong(),
                            true,
                        )
                        val outputLatencyMs = input.readInt().coerceIn(0, 2_000)
                        check(bands.all { it.isFinite() && it in 0f..1f } && rms.isFinite() && rms in 0f..1f && peak.isFinite() && peak in 0f..1f)
                        check(listOf(background.low, background.mid, background.high).all { it.isFinite() && it in 0f..1f } && background.level.isFinite() && background.level >= 0f && background.timestampNanos > 0L)
                        if (!closed) onFrame(bands, rms, peak, background, outputLatencyMs)
                    }
                }
            } catch (error: Exception) {
                if (!closed) {
                    endReason = if (handshakeComplete) EndReason.STREAM_ENDED else EndReason.START_FAILED
                    Log.w(TAG, "Playback loopback ended uid=$playerUid", error)
                }
            } finally {
                val wasClosed = closed
                close()
                val reportedReason = when {
                    wasClosed -> EndReason.CLOSED
                    handshakeComplete -> EndReason.STREAM_ENDED
                    else -> endReason
                }
                onEnded(reportedReason)
            }
        }, "ZHIColor-loopback-read").apply { isDaemon = true; start() }
    }

    @Synchronized override fun close() {
        closed = true
        val child = process ?: return
        process = null
        // EOF wakes the helper's owner monitor and unregisters its temporary AudioPolicy.
        runCatching { child.outputStream.close() }
        Thread({
            runCatching {
                if (!child.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) child.destroy()
            }
        }, "ZHIColor-loopback-close").apply { isDaemon = true; start() }
    }
    private companion object { const val TAG = "ZHIColorSpectrum" }
}
