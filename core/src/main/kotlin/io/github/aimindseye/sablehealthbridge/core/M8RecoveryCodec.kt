package io.github.aimindseye.sablehealthbridge.core

private const val CHUNK_SIZE = 8000
private const val MAX_RECOVERY_CHARS = 3_200_000
private const val PREFIX = "recovery/"
private val sleepKey = Regex("sleep:seen_sb-r1-[a-f0-9]{64}")
private val ringKey = Regex("ring:day_-?[0-9]{1,12}")
private val cloudKey = Regex("cloud:m4-v1-[a-f0-9]{64}")
private val cloudValue = Regex("[a-f0-9]{64}:(RESERVED|CONFIRMED)")

class M8RecoveryCapacityException : IllegalArgumentException("Recovery archive too large; do not reset")

/** No token, salt, account binding, Bluetooth address, raw metric or permission is archived. */
fun validM8RecoveryRow(
    key: String,
    value: String,
): Boolean =
    when {
        sleepKey.matches(key) -> value in setOf("PREVIOUSLY_CONFIRMED", "UNRESOLVED_ATTEMPT")
        ringKey.matches(key) -> value in setOf("RESERVED", "CONFIRMED")
        cloudKey.matches(key) -> cloudValue.matches(value)
        else -> false
    }

/** An uncertain reservation takes precedence. Conflicting fingerprints require manual reconciliation. */
fun mergeM8RecoveryRow(
    key: String,
    current: String?,
    restored: String,
): String {
    require(validM8RecoveryRow(key, restored))
    if (current == null || current == restored) return restored
    require(validM8RecoveryRow(key, current))
    return when {
        sleepKey.matches(key) -> "UNRESOLVED_ATTEMPT"
        ringKey.matches(key) -> "RESERVED"
        else -> {
            require(current.substringBefore(':') == restored.substringBefore(':'))
            restored.substringBefore(':') + ":RESERVED"
        }
    }
}

fun encodeM8Recovery(rows: Map<String, String>): Map<String, String> {
    val length = rows.entries.sumOf { it.key.length.toLong() + it.value.length + 2 }
    if (length > MAX_RECOVERY_CHARS + 1L) throw M8RecoveryCapacityException()
    val text =
        rows.toSortedMap().entries.joinToString("\n") { (key, value) ->
            require(validM8RecoveryRow(key, value))
            "$key|$value"
        }
    if (text.length > MAX_RECOVERY_CHARS) throw M8RecoveryCapacityException()
    return mapOf(PREFIX to "1") +
        text.chunked(CHUNK_SIZE).mapIndexed { index, part ->
            "$PREFIX$index" to part
        }
}

fun decodeM8Recovery(fields: Map<String, String>): Map<String, String> {
    require(fields[PREFIX] == "1")
    val chunks = fields - PREFIX
    require(chunks.size <= MAX_RECOVERY_CHARS / CHUNK_SIZE)
    require(chunks.values.all { it.isNotEmpty() && it.length <= CHUNK_SIZE })
    val text = (0 until chunks.size).joinToString("") { requireNotNull(chunks["$PREFIX$it"]) }
    require(text.length <= MAX_RECOVERY_CHARS)
    if (text.isEmpty()) return emptyMap()
    val result = mutableMapOf<String, String>()
    for (row in text.lines()) {
        val parts = row.split('|')
        require(parts.size == 2 && validM8RecoveryRow(parts[0], parts[1]))
        require(result.put(parts[0], parts[1]) == null)
    }
    require(encodeM8Recovery(result) == fields)
    return result
}
