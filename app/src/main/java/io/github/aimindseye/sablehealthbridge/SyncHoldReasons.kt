package io.github.aimindseye.sablehealthbridge

import io.github.aimindseye.sablehealthbridge.core.AutomaticSleepAction

private const val HOLD_COUNT = 6
private const val CONFLICT_INDEX = 3
private const val SEEN_INDEX = 4
private const val UNCERTAIN_INDEX = 5

internal data class SyncHoldReasons(
    val deferred: Int = 0,
    val source: Int = 0,
    val existing: Int = 0,
    val conflict: Int = 0,
    val seen: Int = 0,
    val uncertain: Int = 0,
) {
    private fun counts() = listOf(deferred, source, existing, conflict, seen, uncertain)

    fun encode(): String = counts().joinToString(",")

    fun description(): String =
        counts()
            .zip(
                listOf(
                    "source deferred or overlapping",
                    "source not ready",
                    "existing change needs review",
                    "conflict needs review",
                    "previously verified; not reinserted",
                    "unconfirmed write",
                ),
            ).filter { it.first > 0 }
            .joinToString(" · ") { "${it.first} ${it.second}" }

    fun record(action: AutomaticSleepAction): SyncHoldReasons =
        when (action) {
            AutomaticSleepAction.HOLD_SOURCE -> copy(source = source + 1)
            AutomaticSleepAction.HOLD_EXISTING_CHANGE -> copy(existing = existing + 1)
            AutomaticSleepAction.HOLD_CONFLICT -> copy(conflict = conflict + 1)
            AutomaticSleepAction.HOLD_PREVIOUSLY_SEEN -> copy(seen = seen + 1)
            AutomaticSleepAction.HOLD_UNRESOLVED_ATTEMPT -> copy(uncertain = uncertain + 1)
            else -> error("Not a held action")
        }
}

/** Legacy or malformed reason metadata is unknown; never infer a reason from the held total. */
internal fun decodeHoldReasons(
    raw: String?,
    held: Int,
): SyncHoldReasons? {
    if (raw == null || raw == "-") return null
    return runCatching {
        val counts = raw.split(',').map(String::toInt)
        require(counts.size == HOLD_COUNT && counts.all { it >= 0 })
        require(counts.sumOf { it.toLong() } == held.toLong())
        SyncHoldReasons(
            counts[0],
            counts[1],
            counts[2],
            counts[CONFLICT_INDEX],
            counts[SEEN_INDEX],
            counts[UNCERTAIN_INDEX],
        )
    }.getOrNull()
}
