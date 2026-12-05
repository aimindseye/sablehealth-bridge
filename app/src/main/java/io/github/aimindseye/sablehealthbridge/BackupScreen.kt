package io.github.aimindseye.sablehealthbridge

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private const val BACKUP_INPUT_LIMIT = 128

@Composable
internal fun BackupScreen(
    session: BackupSession,
    files: BackupFiles,
    fileName: String,
    changed: () -> Unit,
    close: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    BackHandler(enabled = session.busy) {}
    val save =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/octet-stream"),
        ) { uri ->
            if (uri == null) {
                session.clearSecrets()
            } else {
                scope.launch {
                    session.transfer(true) { password ->
                        files.export(uri, password)
                        null
                    }
                }
            }
        }
    val open =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) {
                session.clearSecrets()
            } else {
                scope.launch {
                    session.transfer(false) { password -> files.inspect(uri, password) }
                }
            }
        }
    DisposableEffect(session) {
        onDispose {
            session.clearSecrets()
            session.clearPreview()
        }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("Backup & restore", style = MaterialTheme.typography.titleLarge)
            Text(
                "Encrypted settings and write-safety history. Stop all sync first. " +
                    "Health Connect, credentials and registration are separate.",
            )
            BackupPasswordFields(session)
            BackupAction("Create encrypted backup", session.canSave) { save.launch(fileName) }
            BackupAction("Open encrypted backup", session.canOpen) { open.launch(arrayOf("*/*")) }
            Text(session.message, modifier = Modifier.testTag("backup-status"))
            BackupCategories(session)
            BackupAction("Back to Settings", !session.busy, close)
        }
    }
    BackupRestoreDialog(session) { category ->
        scope.launch { session.restore(category, changed) }
    }
}

@Composable
private fun BackupRestoreDialog(
    session: BackupSession,
    restore: (BackupCategory) -> Unit,
) {
    session.pending?.let { category ->
        AlertDialog(
            onDismissRequest = { session.pending = null },
            title = { Text("Restore ${category.title}?") },
            text = { Text("Restore this category. ${category.note}") },
            confirmButton = {
                TextButton(onClick = { restore(category) }) { Text("Restore") }
            },
            dismissButton = { TextButton(onClick = { session.pending = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun BackupPasswordFields(session: BackupSession) {
    OutlinedTextField(
        value = session.password,
        onValueChange = { session.password = it.take(BACKUP_INPUT_LIMIT) },
        label = { Text("Passphrase (12+ characters)") },
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        enabled = !session.busy,
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("backup-password"),
    )
    OutlinedTextField(
        value = session.confirmation,
        onValueChange = { session.confirmation = it.take(BACKUP_INPUT_LIMIT) },
        label = { Text("Confirm passphrase for export") },
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        enabled = !session.busy,
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("backup-confirmation"),
    )
}

@Composable
private fun BackupCategories(session: BackupSession) {
    if (session.preview != null) {
        session.categories.filter { session.preview?.containsKey(it.id + "/") == true }.forEach { category ->
            BackupAction("Restore ${category.title}", !session.busy) { session.pending = category }
            Text(category.note, style = MaterialTheme.typography.bodySmall)
        }
        BackupAction("Discard restore preview", !session.busy, session::clearPreview)
    }
}

@Composable
internal fun BackupAction(
    label: String,
    enabled: Boolean = true,
    action: () -> Unit,
) {
    TextButton(onClick = action, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(label)
    }
}
