package io.github.aimindseye.sablehealthbridge

import org.junit.Test

class RingMigrationAssessmentTest {
    private val exact = M8RingAudit(2, 2, 0, 2, window = M8AuditWindow(1, 1, 2, 0, 0, 2))

    @Test
    fun incompleteAndEmptyWindowsAreNotExistingRecordProof() {
        check(ringMigrationAssessment(null) == RingMigrationAssessment.AUDIT_INCOMPLETE)
        check(ringMigrationAssessment(exact.copy(window = null)) == RingMigrationAssessment.AUDIT_INCOMPLETE)
        val failed = exact.copy(status = M8AuditStatus.PAGE_LIMIT_REACHED)
        check(ringMigrationAssessment(failed) == RingMigrationAssessment.AUDIT_INCOMPLETE)
        val missing = exact.copy(window = M8AuditWindow())
        check(ringMigrationAssessment(missing) == RingMigrationAssessment.AUDIT_INCOMPLETE)
        val empty = M8RingAudit(2, 0, 0, 0, window = M8AuditWindow(1, 1, 0, 0, 0, 0))
        check(ringMigrationAssessment(empty) == RingMigrationAssessment.NO_VISIBLE_RECORDS)
        check(ringMigrationAssessment(empty.copy(expected = 0)) == RingMigrationAssessment.NO_NATIVE_RECORDS)
    }

    @Test
    fun ownOriginRequiresEveryIdentityAndNoDuplicatesOrOtherRecords() {
        check(ringMigrationAssessment(exact) == RingMigrationAssessment.EXACT_BRIDGE_RECORDS_PRESENT)
        val w = checkNotNull(exact.window)
        val foreign = exact.copy(window = w.copy(otherRecords = 1))
        val unknown = exact.copy(window = w.copy(unknownRecords = 1))
        check(ringMigrationAssessment(foreign) == RingMigrationAssessment.OTHER_OR_UNKNOWN_ORIGIN_PRESENT)
        check(ringMigrationAssessment(unknown) == RingMigrationAssessment.OTHER_OR_UNKNOWN_ORIGIN_PRESENT)
        val conflicts =
            listOf(
                exact.copy(window = w.copy(bridgeExpectedRecords = 1)),
                exact.copy(window = w.copy(bridgeRecords = 3)),
                exact.copy(overlapping = 3),
                exact.copy(exactColmi = 1),
                exact.copy(duplicateCandidates = 1),
            )
        for (bad in conflicts) {
            check(ringMigrationAssessment(bad) == RingMigrationAssessment.UNRESOLVED_BRIDGE_RECORDS)
        }
    }
}
