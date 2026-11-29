package io.github.aimindseye.sablehealthbridge

import io.github.aimindseye.sablehealthbridge.core.AutomaticSleepAction

private const val HOLD_COUNT = 6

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
                    "previously imported",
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
    val counts = raw.split(',').mapNotNull(String::toIntOrNull)
    if (counts.size != HOLD_COUNT || raw.split(',').size != HOLD_COUNT) return null
    if (counts.any { it < 0 } || counts.sumOf(Int::toLong) != held.toLong()) return null
    return SyncHoldReasons(counts[0], counts[1], counts[2], counts[3], counts[4], counts[5])
}
