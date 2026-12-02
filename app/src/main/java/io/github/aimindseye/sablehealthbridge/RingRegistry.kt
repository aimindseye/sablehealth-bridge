package io.github.aimindseye.sablehealthbridge

import android.content.Context
import java.util.UUID

internal data class RegisteredRing(
    val address: String,
    val id: String,
)

/** Local, unexported preference. No BLE address is shown, logged or backed up. */
internal class RingRegistry(
    context: Context,
) {
    private val prefs = context.getSharedPreferences("sbr_ring_registry", Context.MODE_PRIVATE)

    fun get(): RegisteredRing? {
        val address = prefs.getString("address", null)
        val id = prefs.getString("id", null)
        if (address == null || id == null) return null
        return RegisteredRing(address, id).takeIf {
            address.matches(Regex("[0-9A-F]{2}(:[0-9A-F]{2}){5}")) && id.matches(Regex("[0-9a-f-]{36}"))
        }
    }

    fun register(address: String) {
        require(address.matches(Regex("[0-9A-F]{2}(:[0-9A-F]{2}){5}")))
        val current = get()
        check(current == null || current.address == address) { "Forget previous registration first" }
        val id = current?.id ?: UUID.randomUUID().toString()
        val editor = prefs.edit()
        editor.putString("address", address)
        editor.putString("id", id)
        check(editor.commit())
    }

    fun forget() {
        check(prefs.edit().clear().commit())
    }
}
