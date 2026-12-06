package io.github.aimindseye.sablehealthbridge.core

/** Device metadata is descriptive, not a proof of physical identity or write clearance. */
enum class RingReportedDevice {
    COLMI_R02,
    OTHER_MODEL,
    INCOMPLETE,
}

fun ringReportedDevice(
    manufacturer: String?,
    model: String?,
    ringType: Boolean,
): RingReportedDevice =
    when {
        manufacturer.isNullOrBlank() || model.isNullOrBlank() -> RingReportedDevice.INCOMPLETE
        manufacturer.trim().equals("COLMI", ignoreCase = true) && model.trim().equals("R02", ignoreCase = true) ->
            if (ringType) RingReportedDevice.COLMI_R02 else RingReportedDevice.INCOMPLETE
        else -> RingReportedDevice.OTHER_MODEL
    }
