package io.github.aimindseye.sablehealthbridge

import android.content.Context
import io.github.aimindseye.sablehealthbridge.core.M4Entry
import io.github.aimindseye.sablehealthbridge.core.M4Journal
import io.github.aimindseye.sablehealthbridge.core.M4Summary
import io.github.aimindseye.sablehealthbridge.core.m4JournalTransition
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

internal data class M4Consent(val generation: String, val salt: String, val binding: String, val oxygen: Boolean, val energy: Boolean, val initial: Boolean)
internal enum class M4Status { OFF, READY, RUNNING, COMPLETE, AUTH_REQUIRED, PERMISSION_REQUIRED, ACCOUNT_CHANGED, INCOMPLETE, UNCERTAIN }
internal data class M4Report(val status: M4Status, val finished: Long, val inserted: Int, val existing: Int, val held: Int, val samsung: Int, val other: Int)
internal data class M4Cached(val summary: M4Summary, val status: M4Status)
private val m4StateLock = Any()
private const val JOURNAL_LIMIT = 100000

/** Consent generation and journal are separate from the sleep sync settings. No tokens or raw payloads persist. */
internal class M4State(context: Context) {
    private val prefs = context.getSharedPreferences("sbr_m4_sync", Context.MODE_PRIVATE)
    private val journal = context.getSharedPreferences("sbr_m4_journal", Context.MODE_PRIVATE)

    fun salt(): String = synchronized(m4StateLock) {
        prefs.getString("salt", null) ?: UUID.randomUUID().toString().also {
            check(prefs.edit().putString("salt", it).commit())
        }
    }

    fun bind(binding: String) = synchronized(m4StateLock) {
        require(binding.matches(Regex("[a-f0-9]{64}")))
        val previous = prefs.getString("binding", null)
        require(previous == null || previous == binding)
        check(prefs.edit().putString("binding", binding).commit())
    }

    fun current(): M4Consent? = synchronized(m4StateLock) {
        val generation = prefs.getString("generation", null) ?: return@synchronized null
        val binding = prefs.getString("binding", null) ?: return@synchronized null
        val salt = prefs.getString("salt", null) ?: return@synchronized null
        M4Consent(generation, salt, binding, prefs.getBoolean("oxygen", false), prefs.getBoolean("energy", false), !prefs.getBoolean("initial", false))
    }

    fun isCurrent(consent: M4Consent): Boolean = current()?.generation == consent.generation

    fun enable(binding: String, oxygen: Boolean, energy: Boolean): M4Consent = synchronized(m4StateLock) {
        check(current() == null)
        bind(binding)
        check(prefs.edit().putString("generation", UUID.randomUUID().toString()).putBoolean("oxygen", oxygen).putBoolean("energy", energy)
            .putBoolean("initial", false).putString("status", M4Status.READY.name).commit())
        requireNotNull(current())
    }

    /** Preserve binding and reservations even on stop; reauthorization cannot silently change accounts. */
    fun stop() = synchronized(m4StateLock) {
        check(prefs.edit().remove("generation").putString("status", M4Status.OFF.name).remove("cache").commit())
    }

    fun report(): M4Report = synchronized(m4StateLock) {
        M4Report(M4Status.entries.firstOrNull { it.name == prefs.getString("status", null) } ?: M4Status.OFF,
            prefs.getLong("finished", 0), prefs.getInt("inserted", 0), prefs.getInt("existing", 0),
            prefs.getInt("held", 0), prefs.getInt("samsung", 0), prefs.getInt("other", 0))
    }

    fun report(consent: M4Consent, report: M4Report) = synchronized(m4StateLock) {
        if (!isCurrent(consent)) return@synchronized
        val editor = prefs.edit().putString("status", report.status.name).putLong("finished", report.finished)
            .putInt("inserted", report.inserted).putInt("existing", report.existing).putInt("held", report.held)
            .putInt("samsung", report.samsung).putInt("other", report.other)
        if (report.finished > 0) {
            val prior = history().take(9)
            val rows = org.json.JSONArray()
            for (entry in listOf(report) + prior) {
                rows.put(org.json.JSONObject().put("status", entry.status.name).put("finished", entry.finished)
                    .put("inserted", entry.inserted).put("existing", entry.existing).put("held", entry.held)
                    .put("samsung", entry.samsung).put("other", entry.other))
            }
            editor.putString("history", rows.toString())
        }
        if (report.status == M4Status.COMPLETE) {
            editor.putBoolean("initial", true).putLong("last_success", report.finished)
        }
        if (report.status in setOf(M4Status.ACCOUNT_CHANGED, M4Status.AUTH_REQUIRED, M4Status.PERMISSION_REQUIRED, M4Status.UNCERTAIN)) {
            editor.remove("generation").remove("cache")
        }
        check(editor.commit())
    }

    fun history(): List<M4Report> = synchronized(m4StateLock) {
        runCatching {
            val rows = org.json.JSONArray(prefs.getString("history", "[]"))
            require(rows.length() <= 10)
            List(rows.length()) { index ->
                val row = rows.getJSONObject(index)
                M4Report(M4Status.valueOf(row.getString("status")), row.getLong("finished"), row.getInt("inserted"),
                    row.getInt("existing"), row.getInt("held"), row.getInt("samsung"), row.getInt("other"))
            }
        }.getOrDefault(emptyList())
    }

    fun lastSuccess(): Long = prefs.getLong("last_success", 0)

    fun journal(key: String): M4Entry? = synchronized(m4StateLock) {
        val value = journal.getString(key, null) ?: return@synchronized null
        val pieces = value.split(':')
        require(pieces.size == 2 && pieces[0].matches(Regex("[a-f0-9]{64}")))
        val state = M4Journal.valueOf(pieces[1])
        require(state != M4Journal.ABSENT)
        M4Entry(key, pieces[0], state)
    }

    fun record(consent: M4Consent, entries: List<M4Entry>) = synchronized(m4StateLock) {
        check(isCurrent(consent))
        check(entries.map { it.key }.distinct().size == entries.size)
        check(journal.all.size + entries.count { !journal.contains(it.key) } <= JOURNAL_LIMIT)
        val editor = journal.edit()
        for (entry in entries) {
            require(entry.key.matches(Regex("m4-v1-[a-f0-9]{64}")) && entry.fingerprint.matches(Regex("[a-f0-9]{64}")))
            check(m4JournalTransition(journal(entry.key), entry))
            editor.putString(entry.key, "${entry.fingerprint}:${entry.state.name}")
        }
        check(editor.commit())
    }

    fun save(consent: M4Consent, summaries: List<M4Summary>) = synchronized(m4StateLock) {
        check(isCurrent(consent))
        require(summaries.size in 1..7 && summaries.map { it.day }.distinct().size == summaries.size)
        val rows = org.json.JSONArray()
        for (summary in summaries) {
            rows.put(org.json.JSONObject().put("day", summary.day.toString()).put("zone", summary.zone)
                .put("retrieved", summary.retrieved.toString()).put("steps", summary.steps ?: org.json.JSONObject.NULL))
        }
        val value = org.json.JSONObject().put("binding", consent.binding).put("generation", consent.generation)
            .put("rows", rows).put("policy", 1)
        check(prefs.edit().putString("cache", value.toString()).commit())
    }

    fun cached(): List<M4Cached> = synchronized(m4StateLock) {
        val consent = current() ?: return@synchronized emptyList()
        val raw = prefs.getString("cache", null) ?: return@synchronized emptyList()
        runCatching {
            val value = org.json.JSONObject(raw)
            require(value.getInt("policy") == 1 && value.getString("binding") == consent.binding && value.getString("generation") == consent.generation)
            val rows = value.getJSONArray("rows")
            require(rows.length() in 1..7)
            val status = report().status
            List(rows.length()) { index ->
                val row = rows.getJSONObject(index)
                val summary = M4Summary(LocalDate.parse(row.getString("day")), row.getString("zone"),
                    if (row.isNull("steps")) null else row.getLong("steps"), Instant.parse(row.getString("retrieved")))
                M4Cached(summary, status)
            }
        }.getOrDefault(emptyList())
    }
}
