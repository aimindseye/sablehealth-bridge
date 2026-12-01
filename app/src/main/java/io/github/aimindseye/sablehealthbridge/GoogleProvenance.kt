package io.github.aimindseye.sablehealthbridge

import org.json.JSONObject
import java.net.URLEncoder
import java.time.Instant
import java.time.temporal.ChronoUnit

private const val PROVENANCE_BASE = "https://health.googleapis.com/v4/users/me/dataTypes/sleep/dataPoints"
private const val PROVENANCE_DAYS = 7L
private const val PROVENANCE_PAGE_LIMIT = 4
private const val PROVENANCE_PAGE_SIZE = 25
private const val PROVENANCE_CURSOR_LIMIT = 8192

internal fun provenanceUrl(
    route: ProvenanceRoute,
    now: Instant,
    cursor: String,
): String {
    val from = now.minus(PROVENANCE_DAYS, ChronoUnit.DAYS)
    val params =
        mutableMapOf(
            "filter" to "sleep.interval.end_time >= \"$from\" AND sleep.interval.end_time < \"$now\"",
            "pageSize" to PROVENANCE_PAGE_SIZE.toString(),
        )
    route.family?.let { params["dataSourceFamily"] = "users/me/dataSourceFamilies/$it" }
    if (cursor.isNotEmpty()) params["pageToken"] = cursor
    return PROVENANCE_BASE + route.suffix + "?" +
        params.entries.joinToString("&") { (key, value) ->
            "$key=${URLEncoder.encode(value, "UTF-8")}"
        }
}

private val platforms =
    setOf(
        "FITBIT",
        "HEALTH_CONNECT",
        "HEALTH_KIT",
        "FIT",
        "FITBIT_WEB_API",
        "NEST",
        "GOOGLE_WEB_API",
        "GOOGLE_PARTNER_INTEGRATION",
    )
private val factors =
    setOf(
        "FITNESS_BAND",
        "WATCH",
        "PHONE",
        "RING",
        "CHEST_STRAP",
        "SCALE",
        "TABLET",
        "HEAD_MOUNTED",
        "SMART_DISPLAY",
    )
private val methods =
    setOf(
        "MANUAL",
        "PASSIVELY_MEASURED",
        "ACTIVELY_MEASURED",
        "DERIVED",
        "UNKNOWN",
    )

internal fun provenanceLabel(point: JSONObject): String {
    val source = point.optJSONObject("dataSource")
    val device = source?.optJSONObject("device")
    val app = source?.optJSONObject("application")
    val platform = Provenance.category(source?.optString("platform"), platforms)
    val writer = Provenance.writer(app?.optString("packageName"))
    val name = Provenance.device(device?.optString("manufacturer"), device?.optString("displayName"))
    val type = Provenance.category(device?.optString("formFactor"), factors)
    val method = Provenance.category(source?.optString("recordingMethod"), methods)
    return "platform=$platform app=$writer device=$name type=$type method=$method"
}

internal fun provenanceRouteReport(
    route: ProvenanceRoute,
    now: Instant,
    fetch: (String) -> JSONObject,
): String {
    val labels = sortedSetOf<String>()
    val seen = mutableSetOf<String>()
    var cursor = ""
    repeat(PROVENANCE_PAGE_LIMIT) {
        val page = fetch(provenanceUrl(route, now, cursor))
        check(!page.has("error"))
        val records = page.optJSONArray("dataPoints")
        if (page.has("dataPoints")) check(records != null)
        check((records?.length() ?: 0) <= PROVENANCE_PAGE_SIZE)
        if (records != null) {
            repeat(records.length()) { labels.add(provenanceLabel(records.getJSONObject(it))) }
        }
        cursor = page.optString("nextPageToken")
        if (cursor.isEmpty()) return report(route, "COMPLETE", labels)
        check(cursor.length <= PROVENANCE_CURSOR_LIMIT && seen.add(cursor))
    }
    return report(route, "PARTIAL", labels)
}

private fun report(
    route: ProvenanceRoute,
    status: String,
    labels: Set<String>,
): String = "${route.name}: $status\n" + labels.joinToString("\n").ifEmpty { "NO_RECORDS" }

internal fun googleProvenance(
    now: Instant,
    fetch: (String) -> JSONObject,
): String =
    ProvenanceRoute.entries.joinToString("\n\n") { route ->
        try {
            provenanceRouteReport(route, now, fetch)
        } catch (failure: kotlinx.coroutines.CancellationException) {
            throw failure
        } catch (_: Exception) {
            "${route.name}: READ_ERROR"
        }
    }
