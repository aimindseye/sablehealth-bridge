package io.github.aimindseye.sablehealthbridge

import android.content.ContentResolver
import android.net.Uri
import io.github.aimindseye.sablehealthbridge.core.BackupCipher
import io.github.aimindseye.sablehealthbridge.core.BackupPayload

internal class BackupFiles(
    private val resolver: ContentResolver,
    private val app: String,
    private val store: LocalBackupStore,
) {
    fun export(
        uri: Uri,
        password: CharArray,
    ) {
        backupStage(BackupExportStage.DESTINATION) { require(uri.scheme == ContentResolver.SCHEME_CONTENT) }
        val values = backupStage(BackupExportStage.SNAPSHOT) { store.snapshot().also(store::validate) }
        val plain = backupStage(BackupExportStage.PAYLOAD) { BackupPayload.encode(app, values) }
        val encrypted =
            try {
                backupStage(BackupExportStage.ENCRYPTION) { BackupCipher.encrypt(plain, password) }
            } finally {
                plain.fill(0)
            }
        backupStage(BackupExportStage.DESTINATION) {
            requireNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(encrypted) }
        }
        backupStage(BackupExportStage.READBACK) {
            check(read(uri).contentEquals(encrypted))
            check(inspect(uri, password) == values)
        }
    }

    fun inspect(
        uri: Uri,
        password: CharArray,
    ): Map<String, String> {
        require(uri.scheme == ContentResolver.SCHEME_CONTENT)
        val plain = BackupCipher.decrypt(read(uri), password)
        return try {
            BackupPayload.decode(app, plain).also(store::validate)
        } finally {
            plain.fill(0)
        }
    }

    private fun read(uri: Uri): ByteArray {
        val input = requireNotNull(resolver.openInputStream(uri))
        return input.use(BackupPayload::boundedRead)
    }
}
