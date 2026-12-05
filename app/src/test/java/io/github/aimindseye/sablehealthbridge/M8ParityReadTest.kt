package io.github.aimindseye.sablehealthbridge

import io.github.aimindseye.sablehealthbridge.core.M8ParityProtocol
import io.github.aimindseye.sablehealthbridge.core.RingBattery
import io.github.aimindseye.sablehealthbridge.core.RingBigData
import io.github.aimindseye.sablehealthbridge.core.RingDay
import io.github.aimindseye.sablehealthbridge.core.RingDayPreview
import io.github.aimindseye.sablehealthbridge.core.RingHrSettings
import io.github.aimindseye.sablehealthbridge.core.RingHrvBucket
import io.github.aimindseye.sablehealthbridge.core.RingHrvPreview
import io.github.aimindseye.sablehealthbridge.core.RingOxygenHour
import io.github.aimindseye.sablehealthbridge.core.RingSleepDay
import io.github.aimindseye.sablehealthbridge.core.RingSleepPhase
import io.github.aimindseye.sablehealthbridge.core.ringBigRequest
import io.github.aimindseye.sablehealthbridge.core.ringCrc
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class M8ParityReadTest {
    @Test
    fun readOnlyAllowlistRejectsSettingsWritesAndOtherSelectors() {
        check(allowedRingCommand(M8ParityProtocol.settingsRequest()))
        check(allowedRingCommand(M8ParityProtocol.hrvRequest()))
        check(!allowedRingCommand(frame(22, 2, 1, 60)))
        check(!allowedRingCommand(frame(57, 1)))
        check(!allowedRingCommand(frame(22, 1, 1)))
    }

    @Test
    fun firmwareGateAndIndependentFailuresAndCancellation() =
        runBlocking {
            val port = Fixture()
            check(readM8Parity(port, "Unavailable") == null && port.calls == 0)
            val good = requireNotNull(readM8Parity(port, "RY02_3.00.38_250403"))
            check(good.settings == RingHrSettings(true, 60))
            check(good.hrv == RingHrvPreview(5, listOf(RingHrvBucket(0, 40))))
            port.failSettings = true
            val partial = requireNotNull(readM8Parity(port, "3.00.38"))
            check(partial.settings == null && partial.hrv == good.hrv)
            port.failHrv = true
            val missing = requireNotNull(readM8Parity(port, "3.00.38"))
            check(missing.settings == null && missing.hrv == null)
            port.cancel = true
            check(runCatching { readM8Parity(port, "3.00.38") }.exceptionOrNull() is CancellationException)
        }

    @Test
    fun foregroundReadAddsDiagnosticsWithoutChangingHistory() =
        runBlocking {
            val now = Instant.parse("2026-12-05T12:00:00Z")
            val day = RingDay(LocalDate.of(2026, 12, 4), ZoneOffset.UTC)
            val result = readRingHistoryWithParity(Fixture(), day, now)
            check(result.day.day == day && result.stepsComplete && result.pulseComplete)
            check(result.day.count() == 0 && result.sleep == emptyList<RingSleepDay>())
            check(result.parity?.settings == RingHrSettings(true, 60))
        }

    @Test
    fun detailsKeepWireCoordinatesAndExplicitMissingState() {
        val day = RingDay(LocalDate.of(2026, 12, 4), ZoneOffset.UTC)
        val result =
            RingReadResult(
                RingBattery(90, false),
                "3.00.38",
                RingDayPreview(day, emptyList(), emptyList()),
                null,
                null,
            )
        val missing = m8ParityLines(result, 1)
        check(missing.any { it == "HR logging settings: Unverified" })
        val populated =
            result.copy(
                sleep = listOf(RingSleepDay(1, -60, 60, listOf(RingSleepPhase(2, 120)))),
                oxygen = listOf(RingOxygenHour(1, 4, 95, 99), RingOxygenHour(2, 5, 90, 92)),
                parity = M8ParityRead(RingHrSettings(true, 60), RingHrvPreview(5, listOf(RingHrvBucket(0, 40)))),
            )
        val lines = m8ParityLines(populated, 1)
        check(lines.contains("Start -60; end 60"))
        check(lines.contains("2:120m"))
        check(lines.contains("Hour 4: 95–99%") && lines.none { it.contains("Hour 5:") })
        check(lines.contains("0:40") && lines.any { it.contains("no verified date or RMSSD") })
        val empty = m8ParityLines(populated.copy(sleep = emptyList(), oxygen = emptyList()), 1)
        check(empty.contains("No selected-day record") && empty.contains("No selected-day ranges"))
        val disabled =
            populated.copy(
                parity = M8ParityRead(RingHrSettings(false, 60), RingHrvPreview(null, emptyList())),
            )
        check(m8ParityLines(disabled, 1).any { it.contains("HR logging: Off") })
    }

    private class Fixture : RingReadPort {
        var calls = 0
        var failSettings = false
        var failHrv = false
        var cancel = false

        override suspend fun <T : Any> command(
            request: ByteArray,
            decode: (ByteArray) -> T?,
        ): T {
            calls++
            if (cancel) throw CancellationException()
            val command = request[0].toInt() and 255
            return when (command) {
                3 -> requireNotNull(decode(frame(3, 90)))
                0x43, 0x15 -> requireNotNull(decode(frame(command, 255)))
                22 -> {
                    check(request.contentEquals(M8ParityProtocol.settingsRequest()) && !failSettings)
                    requireNotNull(decode(frame(22, 1, 1, 60)))
                }
                else -> {
                    check(request.contentEquals(M8ParityProtocol.hrvRequest()) && !failHrv)
                    check(decode(frame(57, 0, 1, 5)) == null)
                    requireNotNull(decode(frame(57, 1, 0, 40)))
                }
            }
        }

        override suspend fun <T : Any> big(
            request: ByteArray,
            decode: (ByteArray) -> T?,
        ): T {
            val data = if (request.contentEquals(ringBigRequest(RingBigData.SLEEP))) listOf(0) else emptyList()
            val crc = ringCrc(data)
            val header = listOf(188, request[1].toInt() and 255, data.size, 0, crc and 255, crc shr 8)
            return requireNotNull(decode((header + data).map(Int::toByte).toByteArray()))
        }

        override suspend fun revision(): String = "3.00.38"
    }
}

private fun frame(vararg values: Int): ByteArray =
    ByteArray(16).apply {
        values.forEachIndexed { index, value -> this[index] = value.toByte() }
        this[15] = (values.sum() and 255).toByte()
    }
