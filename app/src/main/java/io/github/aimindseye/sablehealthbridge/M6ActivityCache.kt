package io.github.aimindseye.sablehealthbridge

import android.database.Cursor
import android.database.MatrixCursor
import io.github.aimindseye.sablehealthbridge.core.M6ActivityRow
import io.github.aimindseye.sablehealthbridge.core.M6Metric
import io.github.aimindseye.sablehealthbridge.core.M6_ACTIVITY_POLICY
import io.github.aimindseye.sablehealthbridge.core.m6ValidateRows
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate

internal fun m6EncodeRows(rows: List<M6ActivityRow>): JSONArray {
    m6ValidateRows(rows)
    val encoded = JSONArray()
    rows.forEach { row ->
        encoded.put(
            JSONObject()
                .put("metric", row.metric.name)
                .put("day", row.day.toString())
                .put("zone", row.zone)
                .put("value", row.value)
                .put("retrieved", row.retrieved.toString()),
        )
    }
    return encoded
}

internal fun m6CachedActivity(
    raw: String?,
    consent: M4Consent?,
    status: M4Status,
): List<M6ActivityRow> {
    val summaryOnly = consent?.let { !it.oxygen && !it.energy } == true
    val completeSummary = summaryOnly && status == M4Status.COMPLETE
    if (raw == null || consent == null || !completeSummary) {
        return emptyList()
    }
    return runCatching {
        val cache = JSONObject(raw)
        require(cache.getInt("policy") == 1 && cache.getString("binding") == consent.binding)
        require(cache.getString("generation") == consent.generation)
        val rows = cache.optJSONArray("activity") ?: JSONArray()
        require(rows.length() <= M6_MAX_ACTIVITY_ROWS)
        List(rows.length()) { index -> m6DecodeCachedRow(rows.getJSONObject(index)) }.also(::m6ValidateRows)
    }.getOrDefault(emptyList())
}

private const val M6_MAX_ACTIVITY_ROWS = 35
private const val M6_SCHEMA = 2

private fun m6DecodeCachedRow(row: JSONObject): M6ActivityRow =
    M6ActivityRow(
        M6Metric.valueOf(row.getString("metric")),
        LocalDate.parse(row.getString("day")),
        row.getString("zone"),
        (row.get("value") as? Number ?: error("Numeric value required")).toDouble(),
        Instant.parse(row.getString("retrieved")),
    )

internal fun m6ActivityCursor(
    state: M4State,
    now: Instant,
): Cursor =
    synchronized(m4StateLock) {
        val cursor = MatrixCursor(summaryColumns)
        val success = state.lastSuccess()
        state.cacheStore
            .activity()
            .filter { it.fresh(now) && success in it.retrieved.toEpochMilli()..now.toEpochMilli() }
            .forEach { row ->
                cursor.addRow(
                    arrayOf<Any?>(
                        M6_SCHEMA,
                        row.metric.wire,
                        row.day.toString(),
                        row.zone,
                        M6_ACTIVITY_POLICY,
                        row.metric.unit,
                        row.retrieved.toString(),
                        row.value,
                        "FRESH",
                        M4Status.COMPLETE.name,
                        success,
                    ),
                )
            }
        cursor
    }
