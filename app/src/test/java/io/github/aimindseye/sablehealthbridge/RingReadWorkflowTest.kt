package io.github.aimindseye.sablehealthbridge

import io.github.aimindseye.sablehealthbridge.core.RingBigData
import io.github.aimindseye.sablehealthbridge.core.RingDay
import io.github.aimindseye.sablehealthbridge.core.ringBigRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class RingReadWorkflowTest {
    private val now = Instant.parse("2026-12-01T12:00:00Z")
    private val day = RingDay(LocalDate.of(2026, 11, 30), ZoneOffset.UTC)

    @Test
    fun closedDayReadAndOptionalHistoryFailure() =
        runBlocking {
            val port = Fixture()
            val result = readRingHistory(port, day, now)
            check(result.battery.percent == 90 && result.day.day == day)
            check(result.day.steps.isEmpty() && result.day.pulse.isEmpty())
            check(result.firmware == "Unavailable" && result.sleep == null && result.oxygen == null)
            check(port.calls == listOf(3, 0x43, 0x15, 0x27, 0x2a))
            check(runCatching { readRingHistory(port, day.copy(date = day.date.plusDays(1)), now) }.isFailure)
        }

    @Test
    fun cancellationIsNeverTranslatedToMissingData() =
        runBlocking {
            val port = Fixture()
            port.cancel = true
            check(runCatching { readRingHistory(port, day, now) }.exceptionOrNull() is CancellationException)
        }

    private class Fixture : RingReadPort {
        val calls = mutableListOf<Int>()
        var cancel = false

        override suspend fun <T : Any> command(
            request: ByteArray,
            decode: (ByteArray) -> T?,
        ): T {
            val id = request[0].toInt() and 255
            calls.add(id)
            val frame = ByteArray(16)
            frame[0] = id.toByte()
            frame[1] = if (id == 3) 90 else -1
            frame[15] = ((id + (frame[1].toInt() and 255)) and 255).toByte()
            return requireNotNull(decode(frame))
        }

        override suspend fun <T : Any> big(
            request: ByteArray,
            decode: (ByteArray) -> T?,
        ): T {
            check(RingBigData.entries.any { request.contentEquals(ringBigRequest(it)) })
            calls.add(request[1].toInt() and 255)
            if (cancel) throw CancellationException()
            error("fixture unavailable")
        }

        override suspend fun revision(): String = error("fixture unavailable")
    }
}
