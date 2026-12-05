package io.github.aimindseye.sablehealthbridge.core

/** In-memory comparison only; neither a readback nor an authorization to import. */
enum class RingRepeatAssessment {
    FIRST_READ,
    INCOMPLETE,
    DAY_OR_CLOCK_CHANGED,
    VALUES_CHANGED,
    EXACT_DECODED_STEPS_AND_PULSE_MATCH,
}

fun assessRingRepeat(
    previous: RingDayPreview?,
    current: RingDayPreview,
    bothComplete: Boolean,
): RingRepeatAssessment =
    when {
        previous == null -> RingRepeatAssessment.FIRST_READ
        !bothComplete -> RingRepeatAssessment.INCOMPLETE
        previous.day != current.day -> RingRepeatAssessment.DAY_OR_CLOCK_CHANGED
        previous.steps.sortedBy { it.slot } != current.steps.sortedBy { it.slot } -> RingRepeatAssessment.VALUES_CHANGED
        previous.pulse.sortedBy { it.slot } != current.pulse.sortedBy { it.slot } -> RingRepeatAssessment.VALUES_CHANGED
        else -> RingRepeatAssessment.EXACT_DECODED_STEPS_AND_PULSE_MATCH
    }
