package io.github.aimindseye.sablehealthbridge.core

import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class R99CutoverTest {
    private val now = Instant.parse("2026-12-06T18:00:00Z")
    private val zone = ZoneId.of("America/New_York")
    private val cutover = R99Cutover.begin(now, zone, true, true)
    private val watch = R99Source("com.sec.android.app.shealth", "Samsung", "Galaxy Watch7", R99DeviceKind.WATCH, true)
    private val band = R99Source("com.fitbit.FitbitMobile", "Fitbit", "Fitbit Air", R99DeviceKind.BAND, true)

    @Test
    fun startsAfterWholeCurrentDay() {
        check(cutover.firstStart == Instant.parse("2026-12-07T05:00:00Z"))
        check(!cutover.allows(cutover.firstStart.minusSeconds(1), zone))
        check(cutover.allows(cutover.firstStart, zone))
        check(cutover.allows(cutover.firstStart.plusSeconds(86400), zone))
        check(!cutover.allows(cutover.firstStart, ZoneOffset.UTC))
        val spring = R99Cutover.begin(Instant.parse("2026-03-07T12:00:00Z"), zone, false, false)
        check(spring.firstStart == Instant.parse("2026-03-08T05:00:00Z"))
    }

    @Test
    fun canonicalConsentEncodingAndCorruptStateRefusal() {
        check(R99Cutover.decode(cutover.encode()) == cutover)
        for (samsung in listOf(false, true)) {
            for (fitbit in listOf(false, true)) {
                val item = R99Cutover.begin(now, ZoneOffset.UTC, samsung, fitbit)
                check(R99Cutover.decode(item.encode()) == item)
            }
        }
        val malformed = listOf("", "1|Z|0|1", "0|not-a-zone|0|1", "0|Z|2|0", "00|Z|0|0", "0|Z|0|0|extra")
        malformed.forEach { check(runCatching { R99Cutover.decode(it) }.isFailure) }
    }

    @Test
    fun explicitOwnerDeclarationsAndCompleteMetadataRequired() {
        check(r99Independent(cutover, watch))
        check(r99Independent(cutover, band))
        check(r99Independent(cutover, watch.copy(manufacturer = "Samsung Electronics", model = "Galaxy Watch Ultra")))
        check(r99Independent(cutover, watch.copy(model = "Galaxy Watch 7")))
        check(r99Independent(cutover, band.copy(origin = "com.google.fitbit", manufacturer = "Google")))
        check(!r99Independent(cutover.copy(samsung = false), watch))
        check(!r99Independent(cutover.copy(fitbit = false), band))
        val rejected =
            listOf(
                watch.copy(origin = ""),
                watch.copy(origin = "nodomain.freeyourgadget.gadgetbridge"),
                watch.copy(origin = "com.espruino.gadgetbridge.banglejs"),
                watch.copy(origin = "io.github.aimindseye.sablehealthbridge"),
                watch.copy(manufacturer = null),
                watch.copy(model = null),
                watch.copy(model = "Unknown Galaxy Watch"),
                watch.copy(manufacturer = "Other"),
                watch.copy(kind = R99DeviceKind.OTHER),
                watch.copy(deviceRecorded = false),
                band.copy(kind = R99DeviceKind.WATCH),
                band.copy(manufacturer = "Other"),
                band.copy(model = "COLMI R02"),
                band.copy(model = null),
                band.copy(deviceRecorded = false),
            )
        rejected.forEach { check(!r99Independent(cutover, it)) }
    }

    @Test
    fun ownReadbackRequiresExactCountNotAbsenceOfForeignOrigins() {
        check(r99OwnedMatches(17, 0, 0, false))
        check(!r99OwnedMatches(17, 1, 0, false))
        check(!r99OwnedMatches(17, 0, 1, false))
        check(r99OwnedMatches(17, 17, 17, true))
        check(!r99OwnedMatches(17, 18, 17, true))
        check(!r99OwnedMatches(17, 17, 16, true))
        check(!r99OwnedMatches(0, 0, 0, true))
    }
}
