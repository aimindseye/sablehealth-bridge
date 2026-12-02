package io.github.aimindseye.sablehealthbridge

/** Range of stored samples only, never a continuous or clinical estimate. */
internal fun ringPulseSummary(result: RingReadResult): String {
    if (!result.pulseComplete) return "Unverified"
    val pulse = result.day.pulse
    if (pulse.isEmpty()) return "0 stored samples"
    return "${pulse.size} stored samples · ${pulse.minOf { it.bpm }}–${pulse.maxOf { it.bpm }} bpm"
}
