package io.github.aimindseye.sablehealthbridge

import io.github.aimindseye.sablehealthbridge.core.M8ParityProtocol
import io.github.aimindseye.sablehealthbridge.core.RingDay
import io.github.aimindseye.sablehealthbridge.core.RingHrSettings
import io.github.aimindseye.sablehealthbridge.core.RingHrvPreview
import io.github.aimindseye.sablehealthbridge.core.RingHrvPreviewDecoder
import kotlinx.coroutines.CancellationException
import java.time.Instant

internal data class M8ParityRead(
    val settings: RingHrSettings?,
    val hrv: RingHrvPreview?,
)

/** Additional bounded foreground reads only on the documented R02 firmware family. */
internal suspend fun readRingHistoryWithParity(
    port: RingReadPort,
    day: RingDay,
    now: Instant,
): RingReadResult {
    val result = readRingHistory(port, day, now)
    return result.copy(parity = readM8Parity(port, result.firmware))
}

internal suspend fun readM8Parity(
    port: RingReadPort,
    firmware: String,
): M8ParityRead? {
    if (firmware !in setOf("RY02_3.00.38_250403", "3.00.38")) return null
    val settings = parityOptional { port.command(M8ParityProtocol.settingsRequest(), M8ParityProtocol::settings) }
    val hrv = parityOptional { port.command(M8ParityProtocol.hrvRequest(), RingHrvPreviewDecoder()::accept) }
    return M8ParityRead(settings, hrv)
}

private suspend fun <T> parityOptional(read: suspend () -> T): T? =
    try {
        read()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
