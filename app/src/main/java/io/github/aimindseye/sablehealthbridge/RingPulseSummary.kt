package io.github.aimindseye.sablehealthbridge

/** Range of stored samples only, never a continuous or clinical estimate. */
internal fun ringPulseSummary(result: RingReadResult): String {
    val pulse = result.day.pulse
    return when {
        !result.pulseComplete -> "Unverified"
        pulse.isEmpty() -> "0 stored samples"
        else -> "${pulse.size} stored samples · ${pulse.minOf { it.bpm }}–${pulse.maxOf { it.bpm }} bpm"
    }
}
