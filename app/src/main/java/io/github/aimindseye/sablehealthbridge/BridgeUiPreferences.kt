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
    TITAN_2("Titan 2"),
    S25_ULTRA("Galaxy S25 Ultra"),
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

    var device by mutableStateOf(restoreBridgeDevice(store))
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

internal fun restoreBridgeDevice(store: SharedPreferences): BridgeDevice {
    val saved = store.getString("device", null)
    val device = BridgeDevice.entries.firstOrNull { it.name == saved } ?: BridgeDevice.AUTO
    if (saved != null && saved != device.name) store.edit().putString("device", device.name).apply()
    return device
}
