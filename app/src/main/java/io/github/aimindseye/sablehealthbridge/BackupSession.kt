package io.github.aimindseye.sablehealthbridge

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MIN_PASSPHRASE = 12
private const val MAX_PASSPHRASE = 128

internal class BackupSession(
    private val store: LocalBackupStore,
) {
    var password by mutableStateOf("")
    var confirmation by mutableStateOf("")
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf("Choose a local file. Keep its passphrase separately.")
        private set
    var preview by mutableStateOf<Map<String, String>?>(null)
        private set
    var pending by mutableStateOf<BackupCategory?>(null)
    val categories get() = store.categories
    val canOpen get() = !busy && password.length in MIN_PASSPHRASE..MAX_PASSPHRASE
    val canSave get() = canOpen && password == confirmation

    fun clearSecrets() {
        password = ""
        confirmation = ""
    }

    fun clearPreview() {
        pending = null
        preview = null
    }

    suspend fun transfer(
        export: Boolean,
        operation: (CharArray) -> Map<String, String>?,
    ) {
        val secret = password.toCharArray()
        clearSecrets()
        clearPreview()
        busy = true
        try {
            preview = withContext(Dispatchers.IO) { operation(secret) }
            message =
                if (export) {
                    "Encrypted backup written and read-back verified."
                } else {
                    "Verified. Choose one category to restore."
                }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: BackupExportFailure) {
            message = "Backup failed [${failure.stage.name}]. ${failure.stage.guidance} No restore was applied."
        } catch (_: Exception) {
            message =
                if (export) {
                    "Backup export failed. Preserve app data; no restore was applied."
                } else {
                    "Backup operation failed. Check passphrase, file, app and storage. No restore was applied."
                }
        } finally {
            secret.fill('\u0000')
            busy = false
        }
    }

    suspend fun restore(
        category: BackupCategory,
        changed: () -> Unit,
    ) {
        val values = preview ?: return
        pending = null
        busy = true
        try {
            withContext(Dispatchers.IO) { store.restore(category.id, values) }
            changed()
            message = "Restored: ${category.title}. Restore another category or return to Settings."
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            message = "Restore refused or storage failed. Check local settings and retry."
        } finally {
            busy = false
        }
    }
}
