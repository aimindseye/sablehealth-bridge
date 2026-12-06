package io.github.aimindseye.sablehealthbridge

import org.junit.Test

class M8R94AuditLinesTest {
    @Test
    fun metadataCountsAreAdvisoryAndDoNotChangeMigration() {
        val window =
            M8AuditWindow(
                bridgeRecords = 0,
                otherRecords = 3,
                unknownRecords = 0,
                bridgeExpectedRecords = 0,
                reportedColmi = 1,
                reportedOther = 1,
                reportedIncomplete = 1,
            )
        val audit = M8RingAudit(2, 1, 0, 3, window = window)
        val lines = m8AuditLines(audit)
        check("Reported COLMI R02 ring records: 1" in lines)
        check("Other reported make/model records: 1" in lines)
        check("Incomplete device attribution records: 1" in lines)
        check("Device metadata is not verified wearable identity or write clearance" in lines)
        check(ringMigrationAssessment(audit) == RingMigrationAssessment.OTHER_OR_UNKNOWN_ORIGIN_PRESENT)
        val incomplete = unavailableRingAudit(M8AuditStatus.TIMEOUT).copy(window = M8AuditWindow(1, 0))
        check(m8AuditLines(incomplete).none { it.contains("attribution records") })
        check(ringMigrationAssessment(incomplete) == RingMigrationAssessment.AUDIT_INCOMPLETE)
    }
}
