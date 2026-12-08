package io.github.aimindseye.sablehealthbridge.core

import org.junit.Test

class RingReportedDeviceTest {
    @Test
    fun missingOrConflictingMetadataIsIncomplete() {
        check(ringReportedDevice(null, "R02", true) == RingReportedDevice.INCOMPLETE)
        check(ringReportedDevice(" ", "R02", true) == RingReportedDevice.INCOMPLETE)
        check(ringReportedDevice("COLMI", null, true) == RingReportedDevice.INCOMPLETE)
        check(ringReportedDevice("COLMI", " ", true) == RingReportedDevice.INCOMPLETE)
        check(ringReportedDevice("COLMI", "R02", false) == RingReportedDevice.INCOMPLETE)
    }

    @Test
    fun descriptiveOnlyClassification() {
        check(ringReportedDevice(" colmi ", "r02", true) == RingReportedDevice.COLMI_R02)
        check(ringReportedDevice("COLMI", "R03", true) == RingReportedDevice.OTHER_MODEL)
        check(ringReportedDevice("Samsung", "Watch7", false) == RingReportedDevice.OTHER_MODEL)
    }
}
