package io.github.aimindseye.sablehealthbridge

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import io.github.aimindseye.sablehealthbridge.core.BackupCipher
import io.github.aimindseye.sablehealthbridge.core.BackupPayload
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupFilesTest {
    @Test
    fun selectedDocumentRoundTripAndTamperRefusal() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("backup-file-test", Context.MODE_PRIVATE)
        prefs
            .edit()
            .clear()
            .putString("appearance", "dark")
            .commit()
        val store =
            PreferenceBackupStore(
                listOf(
                    BackupGroup(
                        BackupCategory("ui", "Appearance", "Fixture"),
                        prefs,
                        { key -> if (key == "appearance") backupString { it in setOf("dark", "light") } else null },
                    ),
                ),
            )
        val file = File.createTempFile("backup-test", ".bin", context.cacheDir)
        try {
            val provider = BackupTestProvider(file)
            provider.attachInfo(
                context,
                ProviderInfo().apply {
                    authority = "backup.fixture"
                    packageName = context.packageName
                    applicationInfo = context.applicationInfo
                    exported = false
                },
            )
            ShadowContentResolver.registerProviderInternal("backup.fixture", provider)
            val uri = Uri.parse("content://backup.fixture/file")
            val password = UUID.randomUUID().toString().toCharArray()
            val files = BackupFiles(context.contentResolver, "fixture", store)
            files.export(uri, password)
            val data = files.inspect(uri, password)
            check(data == store.snapshot())
            check(runCatching { files.inspect(uri, "wrong passphrase".toCharArray()) }.isFailure)
            val foreign = BackupFiles(context.contentResolver, "foreign", store)
            check(runCatching { foreign.inspect(uri, password) }.isFailure)
            check(runCatching { files.export(Uri.fromFile(file), password) }.isFailure)
            check(runCatching { files.inspect(Uri.fromFile(file), password) }.isFailure)
            val encrypted = file.readBytes()
            encrypted[encrypted.lastIndex] = (encrypted.last().toInt() xor 1).toByte()
            file.writeBytes(encrypted)
            check(runCatching { files.inspect(uri, password) }.isFailure)
            check(store.snapshot() == data)
        } finally {
            file.delete()
        }
    }

    @Test
    fun authenticatedButDifferentDocumentCannotPassExportVerification() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("backup-reopen-fixture", Context.MODE_PRIVATE)
        prefs
            .edit()
            .clear()
            .putString("appearance", "dark")
            .commit()
        val store =
            PreferenceBackupStore(
                listOf(
                    BackupGroup(
                        BackupCategory("ui", "Appearance", "Fixture"),
                        prefs,
                        { field -> if (field == "appearance") backupString { it in setOf("dark", "light") } else null },
                    ),
                ),
            )
        val file = File.createTempFile("backup-original", ".bin", context.cacheDir)
        val alternate = File.createTempFile("backup-alternate", ".bin", context.cacheDir)
        val password = UUID.randomUUID().toString().toCharArray()
        try {
            val different = mapOf("ui/" to "1", "ui/appearance" to "light")
            alternate.writeBytes(BackupCipher.encrypt(BackupPayload.encode("fixture", different), password))
            val provider = BackupTestProvider(file, alternate)
            provider.attachInfo(
                context,
                ProviderInfo().apply {
                    authority = "backup.reopen.fixture"
                    packageName = context.packageName
                    applicationInfo = context.applicationInfo
                    exported = false
                },
            )
            ShadowContentResolver.registerProviderInternal("backup.reopen.fixture", provider)
            val uri = Uri.parse("content://backup.reopen.fixture/file")
            val files = BackupFiles(context.contentResolver, "fixture", store)
            val failure = runCatching { files.export(uri, password) }.exceptionOrNull()
            check(failure is IllegalStateException && provider.reads == 2)
            check(prefs.getString("appearance", null) == "dark")
        } finally {
            password.fill('\u0000')
            file.delete()
            alternate.delete()
        }
    }
}

private class BackupTestProvider(
    private val file: File,
    private val alternate: File? = null,
) : ContentProvider() {
    var reads = 0
        private set

    override fun onCreate() = true

    override fun openFile(
        uri: Uri,
        mode: String,
    ): ParcelFileDescriptor {
        if (mode == "r") reads++
        val selected = if (mode == "r" && reads >= 2) alternate ?: file else file
        return ParcelFileDescriptor.open(selected, ParcelFileDescriptor.parseMode(mode))
    }

    override fun getType(uri: Uri) = "application/octet-stream"

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ): Uri? = null

    override fun delete(
        uri: Uri,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0
}
