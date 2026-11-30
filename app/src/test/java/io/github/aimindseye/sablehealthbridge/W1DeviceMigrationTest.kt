package io.github.aimindseye.sablehealthbridge

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class W1DeviceMigrationTest {
    @Test
    fun retiredProfilesMigrateWithoutResettingSetupOrAppearance() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("w1-device-migration", Context.MODE_PRIVATE)
        listOf("Q25", "P26", "unknown").forEach { retired ->
            prefs
                .edit()
                .clear()
                .putString("device", retired)
                .putString("appearance", "DARK")
                .putBoolean("setup_seen", true)
                .commit()
            val ui = BridgeUiPreferences(prefs)
            assertEquals(BridgeDevice.AUTO, ui.device)
            assertEquals("AUTO", prefs.getString("device", null))
            assertEquals(BridgeAppearance.DARK, ui.appearance)
            assertFalse(ui.setupPending)
            ui.chooseDevice(BridgeDevice.S25_ULTRA)
            assertEquals(BridgeDevice.S25_ULTRA, BridgeUiPreferences(prefs).device)
        }
        prefs.edit().clear().commit()
        assertEquals(BridgeDevice.AUTO, BridgeUiPreferences(prefs).device)
    }
}
