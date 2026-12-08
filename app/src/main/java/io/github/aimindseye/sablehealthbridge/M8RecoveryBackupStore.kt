package io.github.aimindseye.sablehealthbridge

import android.content.Context
import android.content.SharedPreferences
import io.github.aimindseye.sablehealthbridge.core.M8RecoveryCapacityException
import io.github.aimindseye.sablehealthbridge.core.decodeM8Recovery
import io.github.aimindseye.sablehealthbridge.core.encodeM8Recovery
import io.github.aimindseye.sablehealthbridge.core.mergeM8RecoveryRow

internal const val M8_RECOVERY_PREFS = "sbr_m8_recovery"
private const val RECOVERY_CATEGORY = "recovery"

/** Preserve safety history without transplanting an account binding, registration or active consent. */
internal class M8RecoveryBackupStore(
    private val base: LocalBackupStore,
    context: Context,
) : LocalBackupStore {
    private val sleep = syncPreferences(context)
    private val cloud = context.getSharedPreferences("sbr_m4_sync", Context.MODE_PRIVATE)
    private val cloudJournal = context.getSharedPreferences("sbr_m4_journal", Context.MODE_PRIVATE)
    private val ring = context.getSharedPreferences(M8_RING_PREFS, Context.MODE_PRIVATE)
    private val ringJournal = context.getSharedPreferences(M8_RING_JOURNAL, Context.MODE_PRIVATE)
    private val archived = context.getSharedPreferences(M8_RECOVERY_PREFS, Context.MODE_PRIVATE)

    override val categories =
        base.categories +
            BackupCategory(
                RECOVERY_CATEGORY,
                "Write-safety history",
                "Merge first; stop sync. Prior attempts stay held. Cloud write history is archived, not rebound.",
            )

    override fun snapshot(): Map<String, String> =
        locked {
            ensureStopped()
            val settings = backupStage(BackupExportStage.SETTINGS) { base.snapshot() }
            val rows = backupStage(BackupExportStage.JOURNAL) { collect() }
            val archive =
                backupStage(BackupExportStage.JOURNAL) {
                    try {
                        encodeM8Recovery(rows)
                    } catch (_: M8RecoveryCapacityException) {
                        throw BackupExportFailure(BackupExportStage.CAPACITY)
                    }
                }
            settings + archive
        }

    override fun validate(values: Map<String, String>) {
        base.validate(settings(values))
        recovery(values)
    }

    override fun restore(
        category: String,
        values: Map<String, String>,
    ) = locked {
        validate(values)
        ensureStopped()
        val rows = recovery(values)
        if (category == RECOVERY_CATEGORY) {
            require(values.containsKey("recovery/")) { "Legacy settings file has no write-safety history" }
            restoreRows(rows)
        } else {
            val existing = collect()
            val safe =
                rows.all { (key, value) ->
                    existing[key]?.let { mergeM8RecoveryRow(key, it, value) == it } == true
                }
            check(safe) {
                "Restore write-safety history first"
            }
            base.restore(category, settings(values))
        }
    }

    private fun settings(values: Map<String, String>) = values.filterKeys { !it.startsWith("recovery/") }

    private fun recovery(values: Map<String, String>): Map<String, String> {
        val fields = values.filterKeys { it.startsWith("recovery/") }
        return if (fields.isEmpty()) emptyMap() else decodeM8Recovery(fields)
    }

    private fun ensureStopped() {
        val active =
            when {
                sleep.contains("generation") -> BackupExportStage.SLEEP_ACTIVE
                cloud.contains("generation") -> BackupExportStage.CLOUD_ACTIVE
                ring.contains("generation") -> BackupExportStage.RING_ACTIVE
                else -> null
            }
        if (active != null) throw BackupExportFailure(active)
    }

    private fun collect(): Map<String, String> {
        val result = mutableMapOf<String, String>()
        addRows(result, sleep.all.filterKeys { it.startsWith("seen_") }, "sleep:")
        addRows(result, ringJournal.all, "ring:")
        addRows(result, archived.all, "cloud:")
        addRows(result, cloudJournal.all, "cloud:")
        return result
    }

    private fun restoreRows(rows: Map<String, String>) {
        val current = collect()
        val merged = rows.mapValues { (key, value) -> mergeM8RecoveryRow(key, current[key], value) }
        writeRows(archived, merged, "cloud:")
        writeRows(sleep, merged, "sleep:")
        writeRows(ringJournal, merged, "ring:")
    }

    private fun <T> locked(action: () -> T): T =
        synchronized(settingsLock) {
            synchronized(m4StateLock) { synchronized(m8RingLock, action) }
        }
}

private fun addRows(
    result: MutableMap<String, String>,
    rows: Map<String, *>,
    prefix: String,
) {
    for ((key, value) in rows) {
        val qualified = prefix + key
        result[qualified] = mergeM8RecoveryRow(qualified, result[qualified], value as String)
    }
}

private fun writeRows(
    prefs: SharedPreferences,
    rows: Map<String, String>,
    prefix: String,
) {
    val editor = prefs.edit()
    rows.filterKeys { it.startsWith(prefix) }.forEach { (key, value) ->
        editor.putString(key.removePrefix(prefix), value)
    }
    check(editor.commit())
}
