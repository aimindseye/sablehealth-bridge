package io.github.aimindseye.sablehealthbridge

import android.content.SharedPreferences
import io.github.aimindseye.sablehealthbridge.core.M4Summary
import io.github.aimindseye.sablehealthbridge.core.M6ActivityRow
import io.github.aimindseye.sablehealthbridge.core.M7RecoveryRow
import java.time.Instant
import java.time.LocalDate

private const val SUMMARY_LIMIT = 7

internal data class M4Cached(
    val summary: M4Summary,
    val status: M4Status,
)

internal class M4CacheStore(
    private val prefs: SharedPreferences,
    private val current: () -> M4Consent?,
    private val isCurrent: (M4Consent) -> Boolean,
    private val report: () -> M4Report,
) {
    fun save(
        consent: M4Consent,
        summaries: List<M4Summary>,
        activity: List<M6ActivityRow> = emptyList(),
        recovery: List<M7RecoveryRow> = emptyList(),
    ) = synchronized(m4StateLock) {
        check(isCurrent(consent))
        require(summaries.size in 1..SUMMARY_LIMIT && summaries.map { it.day }.distinct().size == summaries.size)
        val rows = org.json.JSONArray()
        for (summary in summaries) {
            rows.put(
                org.json
                    .JSONObject()
                    .put("day", summary.day.toString())
                    .put("zone", summary.zone)
                    .put("retrieved", summary.retrieved.toString())
                    .put("steps", summary.steps ?: org.json.JSONObject.NULL),
            )
        }
        val value =
            org.json
                .JSONObject()
                .put("binding", consent.binding)
                .put("generation", consent.generation)
                .put("rows", rows)
                .put("activity", m6EncodeRows(activity))
                .put("recovery", m7EncodeRows(recovery))
                .put("policy", 1)
        prefs.m4Commit { putString("cache", value.toString()) }
    }

    fun activity(): List<M6ActivityRow> =
        synchronized(m4StateLock) {
            m6CachedActivity(prefs.getString("cache", null), current(), report().status)
        }

    fun recovery(): List<M7RecoveryRow> =
        synchronized(m4StateLock) {
            m7CachedRecovery(prefs.getString("cache", null), current(), report().status)
        }

    fun cached(): List<M4Cached> =
        synchronized(m4StateLock) {
            val consent = current() ?: return@synchronized emptyList()
            val raw = prefs.getString("cache", null) ?: return@synchronized emptyList()
            runCatching {
                val value = org.json.JSONObject(raw)
                require(
                    value.getInt("policy") == 1 &&
                        value.getString("binding") == consent.binding &&
                        value.getString("generation") == consent.generation,
                )
                val rows = value.getJSONArray("rows")
                require(rows.length() in 1..SUMMARY_LIMIT)
                val status = report().status
                List(rows.length()) { index ->
                    val row = rows.getJSONObject(index)
                    val summary =
                        M4Summary(
                            LocalDate.parse(row.getString("day")),
                            row.getString("zone"),
                            if (row.isNull("steps")) null else row.getLong("steps"),
                            Instant.parse(row.getString("retrieved")),
                        )
                    M4Cached(summary, status)
                }
            }.getOrDefault(emptyList())
        }
}
