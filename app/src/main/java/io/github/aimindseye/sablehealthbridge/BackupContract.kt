package io.github.aimindseye.sablehealthbridge

import android.content.SharedPreferences

internal enum class BackupKind { STRING, INTEGER, BOOLEAN, STRING_SET }

internal data class BackupField(
    val kind: BackupKind,
    val accepts: (String) -> Boolean,
)

internal data class BackupCategory(
    val id: String,
    val title: String,
    val note: String,
)

internal interface LocalBackupStore {
    val categories: List<BackupCategory>

    fun snapshot(): Map<String, String>

    fun validate(values: Map<String, String>)

    fun restore(
        category: String,
        values: Map<String, String>,
    )
}

internal fun backupText(
    value: Any,
    kind: BackupKind,
): String =
    when (kind) {
        BackupKind.STRING -> value as String
        BackupKind.INTEGER -> (value as Int).toString()
        BackupKind.BOOLEAN -> (value as Boolean).toString()
        BackupKind.STRING_SET -> (value as Set<*>).map { it as String }.sorted().joinToString("\n")
    }

internal fun SharedPreferences.Editor.putBackupField(
    key: String,
    value: String,
    kind: BackupKind,
) {
    when (kind) {
        BackupKind.STRING -> putString(key, value)
        BackupKind.INTEGER -> putInt(key, value.toInt())
        BackupKind.BOOLEAN -> putBoolean(key, value.toBooleanStrict())
        BackupKind.STRING_SET -> putStringSet(key, value.lines().filter(String::isNotEmpty).toSet())
    }
}
