package io.github.aimindseye.sablehealthbridge.core

import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** Future full days only. These declarations are owner assertions, not verified hardware IDs. */
data class R99Cutover(
    val firstStart: Instant,
    val zone: String,
    val samsung: Boolean,
    val fitbit: Boolean,
) {
    init {
        val selected = ZoneId.of(zone)
        require(
            firstStart
                .atZone(selected)
                .toLocalDate()
                .atStartOfDay(selected)
                .toInstant() == firstStart,
        )
    }

    fun allows(
        start: Instant,
        selectedZone: ZoneId,
    ): Boolean = selectedZone.id == zone && start >= firstStart

    fun encode(): String = "${firstStart.epochSecond}|$zone|${if (samsung) 1 else 0}|${if (fitbit) 1 else 0}"

    companion object {
        private const val FIELD_COUNT = 4
        private const val SAMSUNG_INDEX = 2
        private const val FITBIT_INDEX = 3

        fun begin(
            now: Instant,
            zone: ZoneId,
            samsung: Boolean,
            fitbit: Boolean,
        ): R99Cutover =
            R99Cutover(
                now
                    .atZone(zone)
                    .toLocalDate()
                    .plusDays(1)
                    .atStartOfDay(zone)
                    .toInstant(),
                zone.id,
                samsung,
                fitbit,
            )

        fun decode(value: String): R99Cutover {
            val fields = value.split('|')
            require(fields.size == FIELD_COUNT && fields.drop(SAMSUNG_INDEX).all { it == "0" || it == "1" })
            val result =
                R99Cutover(
                    Instant.ofEpochSecond(fields[0].toLong()),
                    fields[1],
                    fields[SAMSUNG_INDEX] == "1",
                    fields[FITBIT_INDEX] == "1",
                )
            require(result.encode() == value)
            return result
        }
    }
}

enum class R99DeviceKind { WATCH, BAND, OTHER }

data class R99Source(
    val origin: String,
    val manufacturer: String?,
    val model: String?,
    val kind: R99DeviceKind,
    val deviceRecorded: Boolean,
)

private val samsungBrands = setOf("samsung", "samsung electronics")
private val samsungModels = setOf("galaxy watch7", "galaxy watch 7", "galaxy watch ultra")
private val fitbitWriters = setOf("com.fitbit.FitbitMobile", "com.google.fitbit")
private val fitbitBrands = setOf("fitbit", "google")

/** Incomplete, relayed, unknown or ring-like records always hold, even with an owner declaration. */
fun r99Independent(
    cutover: R99Cutover,
    source: R99Source,
): Boolean {
    if (!source.deviceRecorded) return false
    val brand = source.manufacturer?.trim()?.lowercase(Locale.ROOT)
    val model = source.model?.trim()?.lowercase(Locale.ROOT)
    return when (source.origin) {
        "com.sec.android.app.shealth" ->
            cutover.samsung && source.kind == R99DeviceKind.WATCH && brand in samsungBrands && model in samsungModels
        in fitbitWriters ->
            cutover.fitbit && source.kind == R99DeviceKind.BAND && brand in fitbitBrands && model == "fitbit air"
        else -> false
    }
}

/** Counts include all Bridge-owned records, not all origins. No extra/missing own records are allowed. */
fun r99OwnedMatches(
    expected: Int,
    owned: Int,
    exact: Int,
    after: Boolean,
): Boolean = expected > 0 && if (after) owned == expected && exact == expected else owned == 0 && exact == 0
