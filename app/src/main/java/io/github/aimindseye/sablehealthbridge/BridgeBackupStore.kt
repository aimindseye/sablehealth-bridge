package io.github.aimindseye.sablehealthbridge

import android.content.Context

private const val LEGACY_BACKUP_HISTORY_FIELDS = 5

internal fun bridgeBackupStore(context: Context): LocalBackupStore {
    val configuration = bridgeConfigurationBackupStore(context)
    return M8RecoveryBackupStore(configuration, context)
}

private fun bridgeConfigurationBackupStore(context: Context): LocalBackupStore {
    val ui = context.getSharedPreferences("sbr_ui", Context.MODE_PRIVATE)
    val sync = syncPreferences(context)
    val idle = { require(!sync.contains("generation")) { "Disable automatic sync before restoring this category" } }
    return PreferenceBackupStore(
        listOf(
            BackupGroup(
                BackupCategory("ui", "Appearance", "Preserves theme only; setup stays local"),
                ui,
                ::bridgeAppearanceField,
            ),
            BackupGroup(
                BackupCategory("device", "Phone profile", "Restore only to a compatible phone"),
                ui,
                ::bridgeDeviceField,
            ),
            BackupGroup(
                BackupCategory(
                    "sync",
                    "Sync interval",
                    "Disable automatic sync first; fresh authorization required to enable",
                ),
                sync,
                { key -> if (key == "minutes") backupInteger { it in syncIntervals } else null },
                beforeRestore = idle,
            ),
            BackupGroup(
                BackupCategory("history", "Sync history", "Aggregate previous runs only; disable automatic sync first"),
                sync,
                { key -> if (key == "history") backupString(::validBackupHistory) else null },
                beforeRestore = idle,
            ),
        ),
        settingsLock,
    )
}

private fun validBackupHistory(value: String): Boolean {
    if (value.isEmpty()) return true
    val lines = value.lines()
    val reports = parseSyncHistory(value)
    return lines.size == reports.size &&
        lines.zip(reports).all { (line, report) ->
            val canonical = appendSyncHistory(emptyList(), report)
            line == canonical || line == canonical.split('|').take(LEGACY_BACKUP_HISTORY_FIELDS).joinToString("|")
        }
}

private fun bridgeAppearanceField(key: String): BackupField? =
    if (key == "appearance") backupString { value -> BridgeAppearance.entries.any { it.name == value } } else null

private fun bridgeDeviceField(key: String): BackupField? =
    if (key == "device") backupString { value -> BridgeDevice.entries.any { it.name == value } } else null
