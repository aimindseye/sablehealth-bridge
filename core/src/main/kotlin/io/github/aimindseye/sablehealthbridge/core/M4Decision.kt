package io.github.aimindseye.sablehealthbridge.core

enum class M4Journal { ABSENT, RESERVED, CONFIRMED }

enum class M4Decision { INSERT, EXISTING, HOLD_CONFLICT, HOLD_UNCERTAIN, HOLD_CHANGED, HOLD_UNQUALIFIED }

data class M4Local(
    val observation: M4Observation,
    val ownKey: String?,
    val exact: Boolean = true,
)

data class M4DecisionContext(
    val binding: String,
    val journal: M4Journal,
    val fingerprintMatches: Boolean,
    val energyQualified: Boolean = false,
)

/** Exact equivalent foreign records are not reimported. Conflicting records are held. */
fun m4Decision(
    point: M4Observation,
    local: List<M4Local>,
    context: M4DecisionContext,
): M4Decision {
    val key = point.key(context.binding)
    val matches = local.filter { point.overlaps(it.observation) || it.ownKey == key }
    val previous = context.journal != M4Journal.ABSENT
    return when {
        point.metric == M4Metric.ENERGY && !context.energyQualified -> M4Decision.HOLD_UNQUALIFIED
        matches.size > 1 || matches.any { conflicts(point, key, it) } -> M4Decision.HOLD_CONFLICT
        previous && !context.fingerprintMatches -> M4Decision.HOLD_CHANGED
        matches.isNotEmpty() -> M4Decision.EXISTING
        previous -> M4Decision.HOLD_UNCERTAIN
        else -> M4Decision.INSERT
    }
}

private fun conflicts(
    point: M4Observation,
    key: String,
    local: M4Local,
): Boolean {
    val wrongIdentity = local.ownKey != null && local.ownKey != key
    return !local.exact || local.observation != point || wrongIdentity
}
