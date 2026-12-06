package io.github.aimindseye.sablehealthbridge

/** Selected-day classification only: no result authorizes an insertion. */
internal enum class RingMigrationAssessment {
    AUDIT_INCOMPLETE,
    NO_NATIVE_RECORDS,
    NO_VISIBLE_RECORDS,
    EXACT_BRIDGE_RECORDS_PRESENT,
    OTHER_OR_UNKNOWN_ORIGIN_PRESENT,
    UNRESOLVED_BRIDGE_RECORDS,
}

internal fun ringMigrationAssessment(audit: M8RingAudit?): RingMigrationAssessment {
    val window = audit?.window
    return if (audit != null && window != null && audit.status == M8AuditStatus.COMPLETE) {
        classifyMigrationWindow(audit, window)
    } else {
        RingMigrationAssessment.AUDIT_INCOMPLETE
    }
}

private fun classifyMigrationWindow(
    audit: M8RingAudit,
    window: M8AuditWindow,
): RingMigrationAssessment {
    val bridge = window.bridgeRecords
    val other = window.otherRecords
    val unknown = window.unknownRecords
    val owned = window.bridgeExpectedRecords
    return when {
        bridge == null || other == null -> RingMigrationAssessment.AUDIT_INCOMPLETE
        unknown == null || owned == null -> RingMigrationAssessment.AUDIT_INCOMPLETE
        audit.expected <= 0 -> RingMigrationAssessment.NO_NATIVE_RECORDS
        other > 0 || unknown > 0 -> RingMigrationAssessment.OTHER_OR_UNKNOWN_ORIGIN_PRESENT
        audit.overlapping == 0 && bridge == 0 && owned == 0 -> RingMigrationAssessment.NO_VISIBLE_RECORDS
        exactBridgeMigration(audit, bridge, owned) -> RingMigrationAssessment.EXACT_BRIDGE_RECORDS_PRESENT
        else -> RingMigrationAssessment.UNRESOLVED_BRIDGE_RECORDS
    }
}

private fun exactBridgeMigration(
    audit: M8RingAudit,
    bridge: Int,
    owned: Int,
): Boolean =
    listOf(bridge, owned, audit.overlapping, audit.exactColmi).all { it == audit.expected } &&
        audit.duplicateCandidates == 0
