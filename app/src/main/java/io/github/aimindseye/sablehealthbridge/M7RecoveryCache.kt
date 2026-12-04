package io.github.aimindseye.sablehealthbridge

import android.database.Cursor
import android.database.MatrixCursor
import io.github.aimindseye.sablehealthbridge.core.M7RecoveryMetric
import io.github.aimindseye.sablehealthbridge.core.M7RecoveryRow
import io.github.aimindseye.sablehealthbridge.core.M7_RECOVERY_MAX_ROWS
import io.github.aimindseye.sablehealthbridge.core.M7_RECOVERY_POLICY
import io.github.aimindseye.sablehealthbridge.core.m7ValidateRows
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate

private const val M7_SCHEMA = 3

internal fun m7EncodeRows(rows: List<M7RecoveryRow>): JSONArray {
    m7ValidateRows(rows)
    return JSONArray().apply {
        rows.forEach { row ->
            put(
                JSONObject()
                    .put("metric", row.metric.name)
                    .put("day", row.day.toString())
                    .put("zone", row.zone)
                    .put("value", row.value)
                    .put("retrieved", row.retrieved.toString()),
            )
        }
    }
}

internal fun m7CachedRecovery(
    raw: String?,
    consent: M4Consent?,
    status: M4Status,
): List<M7RecoveryRow> {
    val summaryOnly = consent?.let { !it.oxygen && !it.energy } == true
    val completeSummary = summaryOnly && status == M4Status.COMPLETE
    if (raw == null || consent == null || !completeSummary) return emptyList()
    return runCatching {
        val cache = JSONObject(raw)
        require(cache.getInt("policy") == 1 && cache.getString("binding") == consent.binding)
        require(cache.getString("generation") == consent.generation)
        val rows = cache.optJSONArray("recovery") ?: JSONArray()
        require(rows.length() <= M7_RECOVERY_MAX_ROWS)
        List(rows.length()) { index -> m7DecodeCachedRow(rows.getJSONObject(index)) }.also(::m7ValidateRows)
    }.getOrDefault(emptyList())
}

private fun m7DecodeCachedRow(row: JSONObject): M7RecoveryRow =
    M7RecoveryRow(
        M7RecoveryMetric.valueOf(row.getString("metric")),
        LocalDate.parse(row.getString("day")),
        row.getString("zone"),
        (row.get("value") as? Number ?: error("Numeric recovery value required")).toDouble(),
        Instant.parse(row.getString("retrieved")),
    )

internal fun m7RecoveryCursor(
    state: M4State,
    now: Instant,
): Cursor =
    synchronized(m4StateLock) {
        val cursor = MatrixCursor(summaryColumns)
        val success = state.lastSuccess()
        state.cacheStore
            .recovery()
            .filter { it.fresh(now) && success in it.retrieved.toEpochMilli()..now.toEpochMilli() }
            .forEach { row ->
                cursor.addRow(
                    arrayOf<Any?>(
                        M7_SCHEMA,
                        row.metric.wire,
                        row.day.toString(),
                        row.zone,
                        M7_RECOVERY_POLICY,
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
