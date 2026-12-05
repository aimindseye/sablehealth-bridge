package io.github.aimindseye.sablehealthbridge

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BridgeBackupStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun consentAndSecretsNeverTransfer() {
        val ui = context.getSharedPreferences("sbr_ui", Context.MODE_PRIVATE)
        val prefs = syncPreferences(context)
        seedSettings(ui, prefs)
        val store = bridgeBackupStore(context)
        check(runCatching { store.snapshot() }.isFailure)
        prefs.edit().remove("generation").commit()
        val data = store.snapshot()
        prefs.edit().putString("generation", "old-generation").commit()
        check(
            data.keys ==
                setOf(
                    "ui/",
                    "ui/appearance",
                    "device/",
                    "device/device",
                    "sync/",
                    "sync/minutes",
                    "history/",
                    "history/history",
                    "recovery/",
                ),
        )
        check(runCatching { store.restore("sync", data) }.isFailure)
        check(runCatching { store.restore("history", data) }.isFailure)
        prefs.edit().clear().commit()
        ui.edit().clear().commit()
        listOf("ui", "device", "sync", "history").forEach { store.restore(it, data) }
        check(prefs.getInt("minutes", 0) == 60 && SyncSettings(prefs).current() == null)
        check(prefs.all.keys == setOf("minutes", "history"))
        check(SyncSettings(prefs).history().single().finishedAt == 123L)
        check(ui.getString("appearance", "") == "DARK" && !ui.getBoolean("setup_seen", false))
        listOf(
            "ui/appearance" to "bad",
            "device/device" to "bad",
            "sync/minutes" to "17",
            "history/history" to "bad",
            "sync/binding" to "forbidden",
        ).forEach { invalid -> check(runCatching { store.validate(data + invalid) }.isFailure) }
    }

    private fun seedSettings(
        ui: SharedPreferences,
        prefs: SharedPreferences,
    ) {
        ui
            .edit()
            .clear()
            .putString("appearance", "DARK")
            .putString("device", "TITAN_2")
            .putBoolean("setup_seen", true)
            .commit()
        prefs
            .edit()
            .clear()
            .putString("generation", "old-generation")
            .putString("salt", "salt")
            .putString("binding", "binding")
            .putInt("minutes", 60)
            .putString("status", "READY")
            .putString("history", "COMPLETE|123|1|2|0")
            .putBoolean("initial_complete", true)
            .commit()
    }
}
