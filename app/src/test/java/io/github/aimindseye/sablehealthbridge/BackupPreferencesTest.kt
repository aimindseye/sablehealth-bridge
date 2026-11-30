package io.github.aimindseye.sablehealthbridge

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupPreferencesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val prefs = context.getSharedPreferences("backup-test", Context.MODE_PRIVATE)
    private val group =
        BackupGroup(
            BackupCategory("prefs", "Preferences", "Fixture"),
            prefs,
            { key ->
                when (key) {
                    "str" -> backupString { it in listOf("light", "dark") }
                    "int" -> backupInteger { it > 0 }
                    "bool" -> backupBoolean()
                    "set" -> BackupField(BackupKind.STRING_SET) { it in listOf("a\nb", "", "a") }
                    else -> null
                }
            },
        )
    private val store = PreferenceBackupStore(listOf(group))

    @Test
    fun captureRestoreAndRejectForeignKeys() {
        prefs
            .edit()
            .clear()
            .putString("str", "dark")
            .putInt("int", 30)
            .putBoolean("bool", true)
            .putStringSet("set", setOf("b", "a"))
            .putString("secret", "excluded")
            .commit()
        val data = store.snapshot()
        check(data.size == 5 && data["prefs/set"] == "a\nb")
        check(data.values.none { it == "excluded" })
        prefs
            .edit()
            .putString("str", "light")
            .remove("bool")
            .commit()
        store.restore("prefs", data)
        check(prefs.getString("str", "") == "dark" && prefs.getBoolean("bool", false))
        check(prefs.getInt("int", 0) == 30 && prefs.getStringSet("set", emptySet()) == setOf("a", "b"))
        listOf(
            data + ("prefs/secret" to "x"),
            data + ("foreign/x" to "1"),
            data + ("prefs" to "1"),
            data + ("prefs/int" to "wrong"),
            data + ("prefs/bool" to "maybe"),
            data + ("prefs/str" to "unknown"),
            data - "prefs/",
            data + ("prefs/" to "2"),
        ).forEach { invalid ->
            check(runCatching { store.restore("prefs", invalid) }.isFailure)
            check(store.snapshot() == data)
        }
        check(runCatching { store.restore("unknown", data) }.isFailure)
        store.restore("prefs", mapOf("prefs/" to "1"))
        check(prefs.all.keys == setOf("secret"))
    }

    @Test
    fun sessionValidatesAndDoesNotRestoreBeforeConfirmation() =
        runBlocking {
            prefs
                .edit()
                .clear()
                .putString("str", "dark")
                .commit()
            val data = store.snapshot()
            val session = BackupSession(store)
            val fixturePassphrase = UUID.randomUUID().toString()
            check(!session.canOpen && !session.canSave)
            session.password = fixturePassphrase
            check(session.canOpen && !session.canSave)
            session.confirmation = session.password
            check(session.canSave)
            session.transfer(true) { secret ->
                check(String(secret) == fixturePassphrase)
                null
            }
            check(session.password.isEmpty() && session.confirmation.isEmpty() && session.preview == null)
            session.password = fixturePassphrase
            session.transfer(false) { data }
            check(session.preview == data && session.categories.single().id == "prefs")
            prefs.edit().putString("str", "light").commit()
            check(prefs.getString("str", "") == "light")
            var restored = false
            session.restore(group.category) { restored = true }
            check(restored && prefs.getString("str", "") == "dark")
            session.clearPreview()
            session.restore(group.category) { error("unverified restore") }
            session.password = fixturePassphrase
            session.transfer(false) { error("fixture failure") }
            check(session.message.contains("failed") && session.preview == null && !session.busy)
        }
}
