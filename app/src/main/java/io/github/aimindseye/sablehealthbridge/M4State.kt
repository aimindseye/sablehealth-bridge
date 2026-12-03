package io.github.aimindseye.sablehealthbridge

import android.content.Context
import java.util.UUID

internal data class M4Consent(
    val generation: String,
    val salt: String,
    val binding: String,
    val oxygen: Boolean,
    val energy: Boolean,
    val initial: Boolean,
)

internal enum class M4Status {
    OFF,
    READY,
    RUNNING,
    COMPLETE,
    AUTH_REQUIRED,
    PERMISSION_REQUIRED,
    ACCOUNT_CHANGED,
    INCOMPLETE,
    UNCERTAIN,
}

internal data class M4Report(
    val status: M4Status,
    val finished: Long,
    val inserted: Int,
    val existing: Int,
    val held: Int,
    val samsung: Int,
    val other: Int,
)

internal val m4StateLock = Any()
private const val HISTORY_LIMIT = 10

/** Consent generation and journal are separate from the sleep sync settings. No tokens or raw payloads persist. */
internal class M4State(
    context: Context,
) {
    private val prefs = context.getSharedPreferences("sbr_m4_sync", Context.MODE_PRIVATE)
    val journalStore = M4JournalStore(context, ::isCurrent)
    val cacheStore = M4CacheStore(prefs, ::current, ::isCurrent, ::report)

    fun salt(): String =
        synchronized(m4StateLock) {
            prefs.getString("salt", null) ?: UUID.randomUUID().toString().also {
                check(prefs.edit().putString("salt", it).commit())
            }
        }

    fun bind(binding: String) =
        synchronized(m4StateLock) {
            require(binding.matches(Regex("[a-f0-9]{64}")))
            val previous = prefs.getString("binding", null)
            require(previous == null || previous == binding)
            check(prefs.edit().putString("binding", binding).commit())
        }

    fun current(): M4Consent? =
        synchronized(m4StateLock) {
            val generation = prefs.getString("generation", null) ?: return@synchronized null
            val binding = prefs.getString("binding", null) ?: return@synchronized null
            val salt = prefs.getString("salt", null) ?: return@synchronized null
            M4Consent(
                generation,
                salt,
                binding,
                prefs.getBoolean("oxygen", false),
                prefs.getBoolean("energy", false),
                !prefs.getBoolean("initial", false),
            )
        }

    fun isCurrent(consent: M4Consent): Boolean = current()?.generation == consent.generation

    fun enable(
        binding: String,
        oxygen: Boolean,
        energy: Boolean,
    ): M4Consent =
        synchronized(m4StateLock) {
            check(current() == null)
            bind(binding)
            check(
                prefs
                    .edit()
                    .putString("generation", UUID.randomUUID().toString())
                    .putBoolean("oxygen", oxygen)
                    .putBoolean("energy", energy)
                    .putBoolean("initial", false)
                    .putString("status", M4Status.READY.name)
                    .commit(),
            )
            requireNotNull(current())
        }

    /** Preserve binding and reservations even on stop; reauthorization cannot silently change accounts. */
    fun stop() =
        synchronized(m4StateLock) {
            check(
                prefs
                    .edit()
                    .remove("generation")
                    .putString("status", M4Status.OFF.name)
                    .remove("cache")
                    .commit(),
            )
        }

    fun report(): M4Report =
        synchronized(m4StateLock) {
            M4Report(
                M4Status.entries.firstOrNull { it.name == prefs.getString("status", null) } ?: M4Status.OFF,
                prefs.getLong("finished", 0),
                prefs.getInt("inserted", 0),
                prefs.getInt("existing", 0),
                prefs.getInt("held", 0),
                prefs.getInt("samsung", 0),
                prefs.getInt("other", 0),
            )
        }

    fun report(
        consent: M4Consent,
        report: M4Report,
    ) = synchronized(m4StateLock) {
        if (!isCurrent(consent)) return@synchronized
        val editor =
            prefs
                .edit()
                .putString("status", report.status.name)
                .putLong("finished", report.finished)
                .putInt("inserted", report.inserted)
                .putInt("existing", report.existing)
                .putInt("held", report.held)
                .putInt("samsung", report.samsung)
                .putInt("other", report.other)
        if (report.finished > 0) {
            val prior = history().take(HISTORY_LIMIT - 1)
            val rows = org.json.JSONArray()
            for (entry in listOf(report) + prior) {
                rows.put(
                    org.json
                        .JSONObject()
                        .put("status", entry.status.name)
                        .put("finished", entry.finished)
                        .put("inserted", entry.inserted)
                        .put("existing", entry.existing)
                        .put("held", entry.held)
                        .put("samsung", entry.samsung)
                        .put("other", entry.other),
                )
            }
            editor.putString("history", rows.toString())
        }
        if (report.status == M4Status.COMPLETE) {
            editor.putBoolean("initial", true).putLong("last_success", report.finished)
        }
        val pauseStatuses =
            setOf(
                M4Status.ACCOUNT_CHANGED,
                M4Status.AUTH_REQUIRED,
                M4Status.PERMISSION_REQUIRED,
                M4Status.UNCERTAIN,
            )
        if (report.status in pauseStatuses) {
            editor.remove("generation").remove("cache")
        }
        check(editor.commit())
    }

    fun history(): List<M4Report> =
        synchronized(m4StateLock) {
            runCatching {
                val rows = org.json.JSONArray(prefs.getString("history", "[]"))
                require(rows.length() <= HISTORY_LIMIT)
                List(rows.length()) { index ->
                    val row = rows.getJSONObject(index)
                    M4Report(
                        M4Status.valueOf(row.getString("status")),
                        row.getLong("finished"),
                        row.getInt("inserted"),
                        row.getInt("existing"),
                        row.getInt("held"),
                        row.getInt("samsung"),
                        row.getInt("other"),
                    )
                }
            }.getOrDefault(emptyList())
        }

    fun lastSuccess(): Long = prefs.getLong("last_success", 0)
}
