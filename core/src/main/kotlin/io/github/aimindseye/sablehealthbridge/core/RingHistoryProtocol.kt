package io.github.aimindseye.sablehealthbridge.core

import java.time.LocalDate

private const val FRAME_SIZE = 16
private const val CHECKSUM_INDEX = FRAME_SIZE - 1
private const val BYTE_MASK = 0xff
private const val BYTE_BITS = 8
private const val EPOCH_BYTES = 4
private const val MAX_EPOCH = 0xffffffffL
private const val MAX_PERCENT = 100
private const val MAX_DAY_OFFSET = 7
private const val BATTERY = 0x03
private const val STEPS = 0x43
private const val PULSE = 0x15
private const val STEP_REQUEST_SLOT_MINUTES = 0x0f
private const val STEP_SLOT_COUNT = 96
private const val PULSE_SLOT_COUNT = 288
private const val PULSE_PACKET_COUNT = 24
private const val PULSE_SLOT_MINUTES = 5
private const val STEP_HEADER = 0xf0
private const val NO_DATA = 0xff
private const val YEAR_BASE = 2000
private const val BCD_BASE = 16
private const val DECIMAL_BASE = 10
private const val MAX_DECIMAL_DIGIT = 9
private const val STEP_YEAR_INDEX = 1
private const val STEP_MONTH_INDEX = 2
private const val STEP_DAY_INDEX = 3
private const val STEP_SLOT_INDEX = 4
private const val STEP_SEQUENCE_INDEX = 5
private const val STEP_TOTAL_INDEX = 6
private const val STEP_COUNT_INDEX = 9
private const val STEP_DISTANCE_INDEX = 11
private const val HEADER_COUNT_INDEX = 2
private const val PULSE_CADENCE_INDEX = 3
private const val PULSE_EPOCH_INDEX = 2
private const val PULSE_FIRST_VALUE_INDEX = 6
private const val PULSE_NEXT_VALUE_INDEX = 2
internal const val RING_MIN_PULSE = 20
internal const val RING_MAX_PULSE = 250
internal const val RING_MAX_STEP_SLOT = STEP_SLOT_COUNT - 1
internal const val RING_MAX_PULSE_SLOT = PULSE_SLOT_COUNT - 1

/** Read-only stock command UART. No arbitrary command constructor is exposed. */
object RingHistoryProtocol {
    fun batteryRequest(): ByteArray = packet(BATTERY, emptyList())

    fun stepsRequest(daysAgo: Int): ByteArray {
        require(daysAgo in 0..MAX_DAY_OFFSET)
        return packet(STEPS, listOf(daysAgo, STEP_REQUEST_SLOT_MINUTES, 0, RING_MAX_STEP_SLOT, 1))
    }

    fun pulseRequest(epochSeconds: Long): ByteArray {
        require(epochSeconds in 0..MAX_EPOCH)
        return packet(PULSE, List(EPOCH_BYTES) { ((epochSeconds shr (BYTE_BITS * it)) and BYTE_MASK.toLong()).toInt() })
    }

    fun checked(
        frame: ByteArray,
        command: Int,
    ): List<Int> {
        require(frame.size == FRAME_SIZE)
        val bytes = frame.map { it.toInt() and BYTE_MASK }
        require(bytes.first() == command && bytes.last() == (bytes.take(CHECKSUM_INDEX).sum() and BYTE_MASK))
        return bytes
    }

    fun battery(frame: ByteArray): RingBattery {
        val bytes = checked(frame, BATTERY)
        require(bytes[1] in 0..MAX_PERCENT && bytes[HEADER_COUNT_INDEX] in 0..1)
        return RingBattery(bytes[1], bytes[HEADER_COUNT_INDEX] == 1)
    }

    private fun packet(
        command: Int,
        payload: List<Int>,
    ): ByteArray {
        val bytes = (listOf(command) + payload).toMutableList()
        while (bytes.size < CHECKSUM_INDEX) bytes.add(0)
        bytes.add(bytes.sum() and BYTE_MASK)
        return bytes.map(Int::toByte).toByteArray()
    }
}

data class RingBattery(
    val percent: Int,
    val charging: Boolean,
)

data class RingStepSlot(
    val slot: Int,
    val steps: Int,
    val meters: Int,
)

data class RingPulseSlot(
    val slot: Int,
    val bpm: Int,
)

/** Strict sequence parser. A partial or inconsistent history is never importable. */
class RingStepsDecoder(
    private val expectedDate: LocalDate,
) {
    private var expected = -1
    private val slots = mutableListOf<RingStepSlot>()
    private var done = false

    fun accept(frame: ByteArray): List<RingStepSlot>? {
        check(!done)
        val b = RingHistoryProtocol.checked(frame, STEPS)
        if (expected < 0) return header(b)
        val date =
            LocalDate.of(
                YEAR_BASE + decimal(b[STEP_YEAR_INDEX]),
                decimal(b[STEP_MONTH_INDEX]),
                decimal(b[STEP_DAY_INDEX]),
            )
        require(date == expectedDate && b[STEP_SLOT_INDEX] in 0..RING_MAX_STEP_SLOT)
        require(b[STEP_SEQUENCE_INDEX] == slots.size && b[STEP_TOTAL_INDEX] == expected)
        require(slots.none { it.slot == b[STEP_SLOT_INDEX] })
        slots.add(RingStepSlot(b[STEP_SLOT_INDEX], word(b, STEP_COUNT_INDEX), word(b, STEP_DISTANCE_INDEX)))
        done = slots.size == expected
        return slots.toList().takeIf { done }
    }

    private fun header(b: List<Int>): List<RingStepSlot>? {
        if (b[1] == NO_DATA) {
            done = true
            return emptyList()
        }
        require(b[1] == STEP_HEADER && b[HEADER_COUNT_INDEX] in 1..STEP_SLOT_COUNT)
        expected = b[HEADER_COUNT_INDEX]
        return null
    }
}

/** 288 stored slots, 5-minute cadence. Padding is not a measurement. */
class RingPulseDecoder(
    private val expectedEpoch: Long,
) {
    private var sequence = 0
    private val values = mutableListOf<Int>()
    private var done = false

    fun accept(frame: ByteArray): List<RingPulseSlot>? {
        check(!done)
        val b = RingHistoryProtocol.checked(frame, PULSE)
        if (sequence == 0) return header(b)
        require(b[1] == sequence)
        if (sequence == 1) {
            require(epoch(b) == expectedEpoch)
            values.addAll(b.subList(PULSE_FIRST_VALUE_INDEX, CHECKSUM_INDEX))
        } else {
            values.addAll(b.subList(PULSE_NEXT_VALUE_INDEX, CHECKSUM_INDEX))
        }
        sequence++
        done = sequence == PULSE_PACKET_COUNT
        return if (done) samples() else null
    }

    private fun samples(): List<RingPulseSlot> {
        require(values.size >= PULSE_SLOT_COUNT)
        return values.take(PULSE_SLOT_COUNT).mapIndexedNotNull { index, value ->
            require(value == 0 || value in RING_MIN_PULSE..RING_MAX_PULSE)
            if (value == 0) null else RingPulseSlot(index, value)
        }
    }

    private fun header(b: List<Int>): List<RingPulseSlot>? {
        if (b[1] == NO_DATA) {
            done = true
            return emptyList()
        }
        require(b[1] == 0 && b[HEADER_COUNT_INDEX] == PULSE_PACKET_COUNT)
        require(b[PULSE_CADENCE_INDEX] == PULSE_SLOT_MINUTES)
        sequence = 1
        return null
    }

    private fun epoch(b: List<Int>): Long {
        val bytes = b.subList(PULSE_EPOCH_INDEX, PULSE_EPOCH_INDEX + EPOCH_BYTES)
        return bytes.mapIndexed { index, value -> value.toLong() shl (BYTE_BITS * index) }.sum()
    }
}

private fun decimal(b: Int): Int {
    require(b / BCD_BASE <= MAX_DECIMAL_DIGIT && b % BCD_BASE <= MAX_DECIMAL_DIGIT)
    return (b / BCD_BASE) * DECIMAL_BASE + b % BCD_BASE
}

private fun word(
    b: List<Int>,
    index: Int,
): Int = b[index] or (b[index + 1] shl BYTE_BITS)
