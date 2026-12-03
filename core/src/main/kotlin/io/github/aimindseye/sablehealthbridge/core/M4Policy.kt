package io.github.aimindseye.sablehealthbridge.core

import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

const val M4_METRICS_SCOPE = "https://www.googleapis.com/auth/googlehealth.health_metrics_and_measurements.readonly"
const val M4_ACTIVITY_SCOPE = "https://www.googleapis.com/auth/googlehealth.activity_and_fitness.readonly"
val m4Scopes = setOf(M4_METRICS_SCOPE, M4_ACTIVITY_SCOPE)

fun m4ScopeAccepted(scopes: Collection<String>, access: String?): Boolean =
    !access.isNullOrBlank() && access.none(Char::isWhitespace) && scopes.containsAll(m4Scopes) && (scopes.toSet() - m4Scopes - SLEEP_SCOPE).isEmpty()

private const val MAX_OFFSET = 64800
private const val MAX_ENERGY = 1000000.0
private const val MAX_HOURS = 24L
private const val MAX_LOOKBACK = 14L
private const val MAX_PAGES = 128
private const val MAX_CURSOR = 8192
private const val MAX_POINTS = 50000
private const val FRESH_MINUTES = 120L

enum class M4Metric(val wire: String, val unit: String) {
    OXYGEN("oxygen-saturation", "percent"),
    ENERGY("active-energy-burned", "kcal"),
}

data class M4Window(val start: Instant, val end: Instant) {
    init { require(start < end && Duration.between(start, end) <= Duration.ofDays(MAX_LOOKBACK + 1)) }
}

fun m4Window(now: Instant, zone: ZoneId, days: Long = 7): M4Window {
    require(days in 1..MAX_LOOKBACK)
    val start = now.atZone(zone).toLocalDate().minusDays(days - 1).atStartOfDay(zone).toInstant()
    return M4Window(start, now)
}

fun m4Offset(raw: String): ZoneOffset {
    require(raw.matches(Regex("-?[0-9]{1,5}s")))
    val seconds = raw.dropLast(1).toInt()
    require(seconds in -MAX_OFFSET..MAX_OFFSET)
    return ZoneOffset.ofTotalSeconds(seconds)
}

data class M4Observation(
    val metric: M4Metric,
    val start: Instant,
    val end: Instant,
    val startOffset: ZoneOffset,
    val endOffset: ZoneOffset,
    val value: Double,
) {
    init {
        require(value.isFinite())
        when (metric) {
            M4Metric.OXYGEN -> require(start == end && startOffset == endOffset && value in 0.0..100.0)
            M4Metric.ENERGY -> require(start < end && Duration.between(start, end) <= Duration.ofHours(MAX_HOURS) && value in 0.0..MAX_ENERGY)
        }
    }
    fun within(window: M4Window): Boolean = start >= window.start && start < window.end && end <= window.end
}

fun m4FitbitSource(platform: String?, displayName: String?, method: String?): Boolean =
    platform == "FITBIT" && displayName == "Fitbit Air" && method == "PASSIVELY_MEASURED"

fun m4Hash(vararg fields: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
    fields.forEach { value ->
        val bytes = value.toByteArray(Charsets.UTF_8)
        digest.update(bytes.size.toString().toByteArray(Charsets.US_ASCII))
        digest.update(0.toByte())
        digest.update(bytes)
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

fun M4Observation.key(binding: String): String =
    "m4-v1-" + m4Hash(binding, "FITBIT", "Fitbit Air", metric.wire, start.toString(), end.toString())

fun M4Observation.fingerprint(binding: String): String =
    m4Hash(key(binding), startOffset.id, endOffset.id, value.toString())

fun M4Observation.overlaps(other: M4Observation): Boolean =
    metric == other.metric && when (metric) {
        M4Metric.OXYGEN -> start == other.start
        M4Metric.ENERGY -> start < other.end && other.start < end
    }

/** Collapse exact repeats and reject whole conflicting groups (no invented samples). */
fun m4Unique(points: List<M4Observation>): List<M4Observation> {
    val sorted = points.distinct().sortedWith(compareBy<M4Observation> { it.metric }.thenBy { it.start }.thenBy { it.end })
    val result = mutableListOf<M4Observation>()
    var i = 0
    while (i < sorted.size) {
        var end = sorted[i].end
        var j = i + 1
        while (j < sorted.size && sorted[j].metric == sorted[i].metric) {
            val overlaps = if (sorted[i].metric == M4Metric.OXYGEN) sorted[j].start == end else sorted[j].start < end
            if (!overlaps) break
            if (sorted[j].end > end) end = sorted[j].end
            j++
        }
        if (j == i + 1) result.add(sorted[i])
        i = j
    }
    return result
}

data class M4Page<T>(val points: List<T>, val next: String?)

fun <T> m4Pages(fetch: (String?) -> M4Page<T>): List<T> {
    var cursor: String? = null
    val seen = mutableSetOf<String>()
    val points = mutableListOf<T>()
    repeat(MAX_PAGES) {
        val page = fetch(cursor)
        require(page.points.size <= MAX_POINTS - points.size) { "M4 record limit" }
        points.addAll(page.points)
        val next = page.next ?: return points
        require(next.isNotBlank() && next.length <= MAX_CURSOR && seen.add(next)) { "M4 invalid continuation" }
        cursor = next
    }
    error("M4 page limit")
}

enum class M4Journal { ABSENT, RESERVED, CONFIRMED }
enum class M4Decision { INSERT, EXISTING, HOLD_CONFLICT, HOLD_UNCERTAIN, HOLD_CHANGED, HOLD_UNQUALIFIED }

data class M4Local(val observation: M4Observation, val ownKey: String?, val exact: Boolean = true)

/** Exact equivalent foreign records are not reimported. A different value or interval at the same time is held. */
fun m4Decision(
    point: M4Observation,
    local: List<M4Local>,
    binding: String,
    journal: M4Journal,
    fingerprintMatches: Boolean,
    energyQualified: Boolean = false,
): M4Decision {
    if (point.metric == M4Metric.ENERGY && !energyQualified) return M4Decision.HOLD_UNQUALIFIED
    val key = point.key(binding)
    val matches = local.filter { point.overlaps(it.observation) || it.ownKey == key }
    if (matches.size > 1 || matches.any { !it.exact || it.observation != point || (it.ownKey != null && it.ownKey != key) }) return M4Decision.HOLD_CONFLICT
    if (journal != M4Journal.ABSENT && !fingerprintMatches) return M4Decision.HOLD_CHANGED
    if (matches.isNotEmpty()) return M4Decision.EXISTING
    if (journal != M4Journal.ABSENT) return M4Decision.HOLD_UNCERTAIN
    return M4Decision.INSERT
}

enum class M4Freshness { FRESH, STALE, EMPTY, PARTIAL, ERROR, DENIED }

data class M4Summary(val day: LocalDate, val zone: String, val steps: Long?, val retrieved: Instant) {
    init { require(steps == null || steps >= 0); ZoneId.of(zone) }
    fun freshness(now: Instant): M4Freshness = when {
        retrieved > now -> M4Freshness.ERROR
        Duration.between(retrieved, now) > Duration.ofMinutes(FRESH_MINUTES) -> M4Freshness.STALE
        steps == null -> M4Freshness.EMPTY
        else -> M4Freshness.FRESH
    }
}
