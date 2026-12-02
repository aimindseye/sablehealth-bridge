package io.github.aimindseye.sablehealthbridge.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

object ProtocolCases {
    fun cases(): Map<String, () -> Unit> =
        linkedMapOf(
            "battery and allowlisted packet shapes" to CommandCases::battery,
            "step history with complete sequence and date" to CommandCases::steps,
            "pulse history with 288 slots" to CommandCases::pulse,
            "malformed command frame rejection" to CommandCases::badCommand,
            "step invalid sequence and empty history" to CommandCases::badSteps,
            "pulse invalid header and timestamp" to CommandCases::badPulse,
            "split big data framing" to HistoryCases::bigData,
            "invalid big data and CRC" to HistoryCases::badBig,
            "sleep bounds and signed clock" to HistoryCases::sleep,
            "oxygen hourly range semantics" to HistoryCases::oxygen,
            "closed days, conflicts and DST" to HistoryCases::days,
        )
}

private object CommandCases {
    private fun frame(vararg prefix: Int): ByteArray {
        val bytes = prefix.toList().toMutableList()
        while (bytes.size < 15) bytes.add(0)
        bytes.add(bytes.sum() and 255)
        return bytes.map(Int::toByte).toByteArray()
    }

    fun battery() {
        check(RingHistoryProtocol.batteryRequest().contentEquals(frame(3)))
        check(RingHistoryProtocol.stepsRequest(7).contentEquals(frame(0x43, 7, 15, 0, 95, 1)))
        check(RingHistoryProtocol.pulseRequest(0x12345678L).contentEquals(frame(0x15, 0x78, 0x56, 0x34, 0x12)))
        check(RingHistoryProtocol.battery(frame(3, 100, 1)) == RingBattery(100, true))
        check(RingHistoryProtocol.battery(frame(3, 0, 0)) == RingBattery(0, false))
    }

    private val date = LocalDate.of(2026, 11, 30)
    private val epoch = date.atStartOfDay(ZoneOffset.UTC).toEpochSecond()

    fun steps() {
        val decoder = RingStepsDecoder(date)
        check(decoder.accept(frame(0x43, 240, 2, 1)) == null)
        check(decoder.accept(frame(0x43, 0x26, 0x11, 0x30, 4, 0, 2, 0, 0, 44, 1, 12)) == null)
        val data = decoder.accept(frame(0x43, 0x26, 0x11, 0x30, 95, 1, 2, 0, 0, 5, 0, 2))
        check(data == listOf(RingStepSlot(4, 300, 12), RingStepSlot(95, 5, 2)))
        check(runCatching { decoder.accept(frame(0x43, 255)) }.isFailure)
    }

    fun pulse() {
        val decoder = RingPulseDecoder(epoch)
        check(decoder.accept(frame(0x15, 0, 24, 5)) == null)
        val ts = IntArray(4) { ((epoch shr (8 * it)) and 255).toInt() }
        check(decoder.accept(frame(0x15, 1, *ts, 72)) == null)
        for (i in 2..22) check(decoder.accept(frame(0x15, i)) == null)
        check(decoder.accept(frame(0x15, 23)) == listOf(RingPulseSlot(0, 72)))
        check(runCatching { decoder.accept(frame(0x15, 255)) }.isFailure)
    }

    fun badCommand() {
        check(runCatching { RingHistoryProtocol.battery(byteArrayOf(3)) }.isFailure)
        check(runCatching { RingHistoryProtocol.battery(frame(4)) }.isFailure)
        val bad = frame(3, 50, 1)
        bad[15] = 0
        check(runCatching { RingHistoryProtocol.battery(bad) }.isFailure)
        check(runCatching { RingHistoryProtocol.battery(frame(3, 101)) }.isFailure)
        check(runCatching { RingHistoryProtocol.battery(frame(3, 50, 2)) }.isFailure)
        for (day in listOf(-1, 8)) check(runCatching { RingHistoryProtocol.stepsRequest(day) }.isFailure)
        for (ts in listOf(-1L, 0x100000000L)) check(runCatching { RingHistoryProtocol.pulseRequest(ts) }.isFailure)
    }

    fun badSteps() {
        check(RingStepsDecoder(date).accept(frame(0x43, 255)).orEmpty().isEmpty())
        check(runCatching { RingStepsDecoder(date).accept(frame(0x43, 240, 0)) }.isFailure)
        val invalidFrames =
            listOf(
                frame(0x43, 0x26, 0x11, 0x29, 0, 0, 1),
                frame(0x43, 0x26, 0x11, 0x30, 96, 0, 1),
                frame(0x43, 0x26, 0x11, 0x30, 0, 1, 1),
                frame(0x43, 0x26, 0x11, 0x30, 0, 0, 2),
                frame(0x43, 0xfa, 0x11, 0x30, 0, 0, 1),
            )
        for (invalid in invalidFrames) {
            val d = RingStepsDecoder(date)
            d.accept(frame(0x43, 240, 1))
            check(runCatching { d.accept(invalid) }.isFailure)
        }
        val d = RingStepsDecoder(date)
        d.accept(frame(0x43, 240, 2))
        d.accept(frame(0x43, 0x26, 0x11, 0x30, 0, 0, 2))
        check(runCatching { d.accept(frame(0x43, 0x26, 0x11, 0x30, 0, 1, 2)) }.isFailure)
    }

    fun badPulse() {
        check(RingPulseDecoder(epoch).accept(frame(0x15, 255)).orEmpty().isEmpty())
        check(runCatching { RingPulseDecoder(epoch).accept(frame(0x15, 0, 23, 5)) }.isFailure)
        val d = RingPulseDecoder(epoch)
        d.accept(frame(0x15, 0, 24, 5))
        check(runCatching { d.accept(frame(0x15, 2)) }.isFailure)
        check(runCatching { d.accept(frame(0x15, 1)) }.isFailure)
    }
}

private object HistoryCases {
    private val date = LocalDate.of(2026, 11, 30)

    private fun bigFrame(
        type: RingBigData,
        data: List<Int>,
    ): ByteArray {
        val crc = ringCrc(data)
        val header = listOf(188, type.id, data.size and 255, data.size shr 8, crc and 255, crc shr 8)
        return (header + data).map(Int::toByte).toByteArray()
    }

    fun bigData() {
        check(ringCrc("123456789".map(Char::code)) == 0x4b37)
        for (kind in RingBigData.entries) {
            val bytes = ringBigRequest(kind).map { it.toInt() and 255 }
            check(bytes == listOf(188, kind.id, 0, 0, 255, 255))
            val data = listOf(1, 2, 3)
            val frame = bigFrame(kind, data)
            for (split in 1 until frame.size) {
                val decoder = RingBigDecoder(kind)
                check(decoder.accept(frame.copyOfRange(0, split)) == null)
                check(decoder.accept(frame.copyOfRange(split, frame.size)) == data)
            }
        }
    }

    fun badBig() {
        val kind = RingBigData.SLEEP
        val frame = bigFrame(kind, listOf(1, 2, 3))
        val bad = frame.copyOf().also { it[it.lastIndex] = 4 }
        check(runCatching { RingBigDecoder(kind).accept(bad) }.isFailure)
        check(runCatching { RingBigDecoder(RingBigData.OXYGEN).accept(frame) }.isFailure)
        check(runCatching { RingBigDecoder(kind).accept(frame + 0.toByte()) }.isFailure)
        check(runCatching { RingBigDecoder(kind).accept(ByteArray(8199)) }.isFailure)
        check(runCatching { RingBigDecoder(kind).accept(byteArrayOf()) }.isFailure)
    }

    fun sleep() {
        check(ringSleep(listOf(0)).isEmpty())
        val data = listOf(1, 0, 8, 196, 255, 60, 0, 2, 60, 3, 60)
        val day = ringSleep(data).single()
        check(day.startMinute == -60 && day.endMinute == 60)
        check(day.phases == listOf(RingSleepPhase(2, 60), RingSleepPhase(3, 60)))
        val badStage = data.toMutableList().also { it[7] = 8 }
        val invalid = listOf(emptyList(), listOf(9), data.dropLast(1), data + 1, badStage)
        for (bad in invalid) {
            check(runCatching { ringSleep(bad) }.isFailure)
        }
    }

    fun oxygen() {
        val data = MutableList(49) { 0 }
        data[1] = 98
        data[2] = 95
        check(ringOxygen(data) == listOf(RingOxygenHour(0, 0, 95, 98)))
        check(ringOxygen(emptyList()).isEmpty())
        check(runCatching { ringOxygen(data + data) }.isFailure)
        check(runCatching { ringOxygen(data.dropLast(1)) }.isFailure)
        data[2] = 99
        check(runCatching { ringOxygen(data) }.isFailure)
    }

    fun days() {
        val day = RingDay(date, ZoneOffset.UTC)
        val now = Instant.parse("2026-12-01T12:00:00Z")
        val preview = RingDayPreview(day, listOf(RingStepSlot(0, 10, 1)), listOf(RingPulseSlot(5, 80)))
        check(preview.count() == 2 && canImportRingDay(preview, now, false, true))
        check(!canImportRingDay(preview, now, true, true))
        check(!canImportRingDay(preview, now, false, false))
        check(!canImportRingDay(preview, day.start, false, true))
        check(!canImportRingDay(preview, now.plusSeconds(864000), false, true))
        check(!canImportRingDay(RingDayPreview(day, emptyList(), emptyList()), now, false, true))
        check(day.overlaps(day.start.minusSeconds(1), day.start.plusSeconds(1)))
        check(!day.overlaps(day.start.minusSeconds(1), day.start))
        check(!day.overlaps(day.end, day.end.plusSeconds(1)))
        val dst = RingDay(LocalDate.of(2026, 11, 1), ZoneId.of("America/New_York"))
        check(!dst.eligible(Instant.parse("2026-11-02T12:00:00Z")))
        check(runCatching { preview.copy(steps = preview.steps + preview.steps) }.isFailure)
        check(runCatching { preview.copy(pulse = listOf(RingPulseSlot(288, 80))) }.isFailure)
    }
}
