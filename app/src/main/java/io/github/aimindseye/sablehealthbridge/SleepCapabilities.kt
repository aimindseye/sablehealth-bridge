package io.github.aimindseye.sablehealthbridge

import org.json.JSONObject

private val candidateFields =
    setOf(
        "efficiency",
        "sleepEfficiency",
        "sleepScore",
        "overallSleepScore",
        "restlessness",
        "timeToSoundSleep",
        "sleepingHeartRate",
        "interruptions",
    )

/** Presence/type discovery only: arbitrary field names and values never leave the parser. */
internal fun capabilityReport(sleeps: List<JSONObject>): String {
    val items = sleeps + sleeps.mapNotNull { it.optJSONObject("summary") }
    val labels =
        candidateFields.sorted().map { field ->
            val types = items.filter { it.has(field) }.map { capabilityType(it.opt(field)) }.toSortedSet()
            "$field=${types.joinToString("/").ifEmpty { "NOT_OBSERVED" }}"
        }
    return "Candidate analytics fields (sleep/summary; not validated): ${labels.joinToString()}"
}

internal fun additionalFieldsPresent(
    items: List<JSONObject>,
    known: Set<String>,
): Boolean = items.any { item -> item.keys().asSequence().any { it !in known && it !in candidateFields } }

private fun capabilityType(value: Any?): String =
    when {
        value == null || value == JSONObject.NULL -> "NULL"
        value is Number -> "NUMBER"
        value is String -> "STRING"
        else -> "OTHER"
    }
