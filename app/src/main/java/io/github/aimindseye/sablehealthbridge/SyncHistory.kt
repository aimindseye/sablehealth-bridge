package io.github.aimindseye.sablehealthbridge

private const val MAX_SYNC_HISTORY = 5
private const val LEGACY_FIELDS = 5
private const val HISTORY_FIELDS = 8

/** Aggregate run metadata only, without sleep times, durations, account names or record IDs. */
internal fun appendSyncHistory(
    previous: List<SyncReport>,
    report: SyncReport,
): String =
    (listOf(report) + previous)
        .take(MAX_SYNC_HISTORY)
        .joinToString("\n") {
            listOf(
                it.status.name,
                it.finishedAt,
                it.imported,
                it.verified,
                it.held,
                it.trigger.name,
                it.sourceHeld ?: "-",
                it.policyHeld ?: "-",
            ).joinToString("|")
        }

internal fun parseSyncHistory(raw: String): List<SyncReport> =
    raw
        .lineSequence()
        .take(MAX_SYNC_HISTORY)
        .mapNotNull(::parseSyncReport)
        .toList()

internal fun syncTrigger(raw: String?): SyncTrigger =
    SyncTrigger.entries.firstOrNull { it.name == raw } ?: SyncTrigger.UNKNOWN

private fun parseSyncReport(line: String): SyncReport? =
    runCatching {
        val fields = line.split('|')
        require(fields.size == LEGACY_FIELDS || fields.size == HISTORY_FIELDS)
        val status = SyncStatus.valueOf(fields[0])
        val finished = fields[1].toLong()
        val counts = fields.subList(2, LEGACY_FIELDS).map(String::toInt)
        require(finished > 0 && counts.all { it >= 0 })
        val reasons = if (fields.size == HISTORY_FIELDS) heldReasons(fields, counts[2]) else null to null
        SyncReport(status, counts[0], counts[1], counts[2], finished, syncTrigger(fields.getOrNull(5)), reasons.first, reasons.second)
    }.getOrNull()

private fun heldReasons(
    fields: List<String>,
    held: Int,
): Pair<Int?, Int?> {
    val source = fields[6].takeUnless { it == "-" }?.toInt()
    val policy = fields[7].takeUnless { it == "-" }?.toInt()
    require((source == null) == (policy == null))
    if (source != null && policy != null) {
        require(source >= 0 && policy >= 0 && source.toLong() + policy == held.toLong())
    }
    return source to policy
}
