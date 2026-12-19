package com.naivety.zhicolor.home

/**
 * Computes visual presentation delay for UID loopback frames so beats align in phase
 * with the active physical output route (particularly Bluetooth A2DP / LE Audio).
 */
internal object AudioLatencyCompensationPolicy {
    // Submix MonoPipe (~62ms) + half 2048-frame analysis window (~21ms) + GL/Surface pipeline (~32ms).
    const val LOOPBACK_PIPELINE_BASELINE_MS = 115
    const val MAX_COMPENSATION_DELAY_MS = 450
    const val A2DP_MIN_VALID_REPORTED_MS = 140
    const val A2DP_FALLBACK_OUTPUT_MS = 220
    const val BLE_MIN_VALID_REPORTED_MS = 80
    const val BLE_FALLBACK_OUTPUT_MS = 140

    const val DEVICE_TYPE_BLUETOOTH_A2DP = 8
    const val DEVICE_TYPE_BLE_HEADSET = 26
    const val DEVICE_TYPE_BLE_SPEAKER = 27
    const val DEVICE_TYPE_BLE_BROADCAST = 30

    fun resolveLoopbackDelayMs(deviceType: Int, reportedOutputLatencyMs: Int?): Long {
        val reported = reportedOutputLatencyMs?.takeIf { it in 1..2_000 }
        val effectiveOutputMs = when (deviceType) {
            DEVICE_TYPE_BLUETOOTH_A2DP ->
                if (reported != null && reported >= A2DP_MIN_VALID_REPORTED_MS) {
                    reported
                } else {
                    A2DP_FALLBACK_OUTPUT_MS
                }
            DEVICE_TYPE_BLE_HEADSET, DEVICE_TYPE_BLE_SPEAKER, DEVICE_TYPE_BLE_BROADCAST ->
                if (reported != null && reported >= BLE_MIN_VALID_REPORTED_MS) {
                    reported
                } else {
                    BLE_FALLBACK_OUTPUT_MS
                }
            else -> reported ?: 0
        }
        return (effectiveOutputMs - LOOPBACK_PIPELINE_BASELINE_MS)
            .coerceIn(0, MAX_COMPENSATION_DELAY_MS)
            .toLong()
    }
}
