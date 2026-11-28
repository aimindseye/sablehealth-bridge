package io.github.aimindseye.sablehealthbridge

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal enum class BridgeAppearance(
    val label: String,
) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark"),
}

internal enum class BridgeDevice(
    val label: String,
) {
    AUTO("Auto"),
    Q25("Q25"),
    TITAN_2("Titan 2"),
    P26("P26"),
}

/** Presentation settings only. Does not read, grant or modify any synchronization consent. */
internal class BridgeUiPreferences(
    private val store: SharedPreferences,
    existingInstall: Boolean = false,
) {
    val setupPending = !existingInstall && !store.getBoolean("setup_seen", false)

    var appearance by mutableStateOf(
        BridgeAppearance.entries.firstOrNull { it.name == store.getString("appearance", null) }
            ?: BridgeAppearance.SYSTEM,
    )
        private set

    var device by mutableStateOf(
        BridgeDevice.entries.firstOrNull { it.name == store.getString("device", null) }
            ?: BridgeDevice.AUTO,
    )
        private set

    fun completeSetup() {
        store.edit().putBoolean("setup_seen", true).apply()
    }

    fun chooseAppearance(value: BridgeAppearance) {
        appearance = value
        store.edit().putString("appearance", value.name).apply()
    }

    fun chooseDevice(value: BridgeDevice) {
        device = value
        store.edit().putString("device", value.name).apply()
    }
}
