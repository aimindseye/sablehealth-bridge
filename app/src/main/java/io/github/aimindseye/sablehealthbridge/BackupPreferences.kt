package io.github.aimindseye.sablehealthbridge

import android.content.SharedPreferences

/** A category is restored atomically to one preference file; unrelated keys are untouched. */
internal class BackupGroup(
    val category: BackupCategory,
    private val prefs: SharedPreferences,
    private val field: (String) -> BackupField?,
    private val crossCheck: (Map<String, String>) -> Unit = {},
    private val beforeRestore: () -> Unit = {},
) {
    fun capture(): Map<String, String> =
        prefs.all
            .mapNotNull { (key, value) ->
                val rule = field(key)
                if (rule != null && value != null) key to backupText(value, rule.kind) else null
            }.toMap()
            .also(::validate)

    fun validate(values: Map<String, String>) {
        values.forEach { (key, value) ->
            val rule = requireNotNull(field(key))
            require(rule.accepts(value))
        }
        crossCheck(values)
    }

    fun restore(values: Map<String, String>) {
        validate(values)
        beforeRestore()
        val editor = prefs.edit()
        prefs.all.keys
            .filter { field(it) != null }
            .forEach { editor.remove(it) }
        values.forEach { (key, value) -> editor.putBackupField(key, value, requireNotNull(field(key)).kind) }
        check(editor.commit())
    }
}

internal class PreferenceBackupStore(
    private val groups: List<BackupGroup>,
    private val lock: Any = Any(),
) : LocalBackupStore {
    override val categories = groups.map { it.category }

    override fun snapshot(): Map<String, String> =
        synchronized(lock) {
            groups
                .flatMap { group ->
                    val prefix = group.category.id + "/"
                    listOf(prefix to "1") + group.capture().map { (key, value) -> prefix + key to value }
                }.toMap()
        }

    override fun validate(values: Map<String, String>) {
        require(values.keys.all { '/' in it })
        val grouped = values.keys.map { it.substringBefore('/') }.toSet()
        require(grouped == categories.map { it.id }.toSet())
        groups.forEach { group ->
            require(values[group.category.id + "/"] == "1")
            group.validate(entries(group.category.id, values))
        }
    }

    override fun restore(
        category: String,
        values: Map<String, String>,
    ) = synchronized(lock) {
        validate(values)
        groups.single { it.category.id == category }.restore(entries(category, values))
    }

    private fun entries(
        category: String,
        values: Map<String, String>,
    ): Map<String, String> {
        val prefix = "$category/"
        return values.filterKeys { it.startsWith(prefix) && it != prefix }.mapKeys { it.key.removePrefix(prefix) }
    }
}

internal fun backupString(accepts: (String) -> Boolean) = BackupField(BackupKind.STRING, accepts)

internal fun backupInteger(accepts: (Int) -> Boolean) =
    BackupField(BackupKind.INTEGER) { value -> value.toIntOrNull()?.let(accepts) == true }

internal fun backupBoolean() = BackupField(BackupKind.BOOLEAN) { it == "true" || it == "false" }
