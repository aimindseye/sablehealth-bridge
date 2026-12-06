package io.github.aimindseye.sablehealthbridge

import io.github.aimindseye.sablehealthbridge.core.RingBattery
import io.github.aimindseye.sablehealthbridge.core.RingBigData
import io.github.aimindseye.sablehealthbridge.core.RingBigDecoder
import io.github.aimindseye.sablehealthbridge.core.RingDay
import io.github.aimindseye.sablehealthbridge.core.RingDayPreview
import io.github.aimindseye.sablehealthbridge.core.RingHistoryProtocol
import io.github.aimindseye.sablehealthbridge.core.RingOxygenHour
import io.github.aimindseye.sablehealthbridge.core.RingPulseDecoder
import io.github.aimindseye.sablehealthbridge.core.RingRepeatAssessment
import io.github.aimindseye.sablehealthbridge.core.RingSleepDay
import io.github.aimindseye.sablehealthbridge.core.RingStepsDecoder
import io.github.aimindseye.sablehealthbridge.core.ringBigRequest
import io.github.aimindseye.sablehealthbridge.core.ringOxygen
import io.github.aimindseye.sablehealthbridge.core.ringSleep
import kotlinx.coroutines.CancellationException
import java.time.Instant
import java.time.temporal.ChronoUnit

private const val HISTORY_DAY_LIMIT = 7

internal interface RingReadPort {
    suspend fun <T : Any> command(
        request: ByteArray,
        decode: (ByteArray) -> T?,
    ): T

    suspend fun <T : Any> big(
        request: ByteArray,
        decode: (ByteArray) -> T?,
    ): T

    suspend fun revision(): String
}

internal data class RingReadResult(
    val battery: RingBattery,
    val firmware: String,
    val day: RingDayPreview,
    val sleep: List<RingSleepDay>?,
    val oxygen: List<RingOxygenHour>?,
    val stepsComplete: Boolean = true,
    val pulseComplete: Boolean = true,
    val parity: M8ParityRead? = null,
    val audit: M8RingAudit? = null,
    val readId: String? = null,
    val repeatAssessment: RingRepeatAssessment = RingRepeatAssessment.FIRST_READ,
    val importAttempted: Boolean = false,
)

internal suspend fun readRingHistory(
    port: RingReadPort,
    day: RingDay,
    now: Instant,
): RingReadResult {
    val ago = ChronoUnit.DAYS.between(day.date, now.atZone(day.zone).toLocalDate()).toInt()
    require(ago in 1..HISTORY_DAY_LIMIT && day.eligible(now))
    val battery = port.command(RingHistoryProtocol.batteryRequest(), RingHistoryProtocol::battery)
    val firmware = optional { port.revision() } ?: "Unavailable"
    val steps = optional { port.command(RingHistoryProtocol.stepsRequest(ago), RingStepsDecoder(day.date)::accept) }
    val pulse =
        optional {
            port.command(
                RingHistoryProtocol.pulseRequest(day.start.epochSecond),
                RingPulseDecoder(day.start.epochSecond)::accept,
            )
        }
    val sleep = optional { ringSleep(readBig(port, RingBigData.SLEEP)) }
    val oxygen = optional { ringOxygen(readBig(port, RingBigData.OXYGEN)) }
    return RingReadResult(
        battery,
        firmware,
        RingDayPreview(day, steps.orEmpty(), pulse.orEmpty()),
        sleep,
        oxygen,
        stepsComplete = steps != null,
        pulseComplete = pulse != null,
    )
}

private suspend fun readBig(
    port: RingReadPort,
    type: RingBigData,
): List<Int> = port.big(ringBigRequest(type), RingBigDecoder(type)::accept)

private suspend fun <T> optional(read: suspend () -> T): T? =
    try {
        read()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
