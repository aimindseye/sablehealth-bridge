package io.github.aimindseye.sablehealthbridge

/** Fixed labels only. Never echo arbitrary device names, account IDs or application strings. */
internal object Provenance {
    fun writer(value: String?): String =
        when (value) {
            "com.fitbit.FitbitMobile", "com.google.fitbit" -> "Google Health"
            "com.sec.android.app.shealth" -> "Samsung Health"
            "io.github.aimindseye.sablehealthbridge" -> "Sable Health Bridge"
            "nodomain.freeyourgadget.gadgetbridge", "com.espruino.gadgetbridge.banglejs" -> "Gadgetbridge"
            null, "" -> "MISSING"
            else -> "OTHER"
        }

    fun device(
        manufacturer: String?,
        model: String?,
    ): String {
        val maker = manufacturer?.trim()?.lowercase().orEmpty()
        val name = model?.trim()?.lowercase().orEmpty()
        return when (maker) {
            "fitbit" -> if (name in setOf("air", "fitbit air")) "Fitbit Air" else "Fitbit - model unverified"
            "samsung" -> samsung(name)
            "colmi" -> if (name in setOf("r02", "colmi r02")) "COLMI R02" else "COLMI - model unverified"
            "" -> if (name.isEmpty()) "MISSING" else "UNKNOWN"
            else -> "UNKNOWN"
        }
    }

    private fun samsung(name: String): String =
        when (name) {
            "galaxy watch ultra", "samsung galaxy watch ultra" -> "Galaxy Watch Ultra"
            "galaxy watch7", "galaxy watch 7", "samsung galaxy watch7" -> "Galaxy Watch 7"
            else -> "Samsung - model unverified"
        }

    fun category(
        value: String?,
        allowed: Set<String>,
    ): String =
        when {
            value.isNullOrBlank() -> "MISSING"
            value in allowed -> value
            else -> "OTHER"
        }
}
