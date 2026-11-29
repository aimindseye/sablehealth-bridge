package io.github.aimindseye.sablehealthbridge

private const val MAX_SYNC_HISTORY = 5
private const val LEGACY_FIELDS = 5
private const val HISTORY_FIELDS = 7
private const val TRIGGER_FIELD = 5
private const val HOLD_FIELD = 6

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
                it.holds?.encode() ?: "-",
            ).joinToString("|")
        }

internal fun parseSyncHistory(raw: String): List<SyncReport> =
    raw
        .lineSequence()
        .take(MAX_SYNC_HISTORY)
        .mapNotNull(::parseSyncReport)
        .toList()

internal fun syncTrigger(raw: String?): SyncTrigger = SyncTrigger.entries.firstOrNull { it.name == raw } ?: SyncTrigger.UNKNOWN

private fun parseSyncReport(line: String): SyncReport? =
    runCatching {
        val fields = line.split('|')
        require(fields.size == LEGACY_FIELDS || fields.size == HISTORY_FIELDS)
        val status = SyncStatus.valueOf(fields[0])
        val finished = fields[1].toLong()
        val counts = fields.subList(2, LEGACY_FIELDS).map(String::toInt)
        require(finished > 0 && counts.all { it >= 0 })
        SyncReport(
            status,
            counts[0],
            counts[1],
            counts[2],
            finished,
            syncTrigger(fields.getOrNull(TRIGGER_FIELD)),
            decodeHoldReasons(fields.getOrNull(HOLD_FIELD), counts[2]),
        )
    }.getOrNull()
