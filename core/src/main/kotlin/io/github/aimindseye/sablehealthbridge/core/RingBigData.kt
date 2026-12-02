package io.github.aimindseye.sablehealthbridge.core

private const val HISTORY_MAGIC = 0xbc
private const val SLEEP_REQUEST_ID = 0x27
private const val OXYGEN_REQUEST_ID = 0x2a
private const val HEADER_BYTES = 6
private const val MAX_PAYLOAD_BYTES = 8192
private const val BYTE_MASK = 0xff
private const val BYTE_BITS = 8
private const val SIZE_OFFSET = 2
private const val CRC_OFFSET = 4
private const val CRC_INITIAL = 0xffff
private const val CRC_POLYNOMIAL = 0xa001
private const val MAX_DAYS = 8
private const val MAX_DAY_OFFSET = MAX_DAYS - 1
private const val SLEEP_RECORD_HEADER = 6
private const val SLEEP_TIME_BYTES = 4
private const val SLEEP_LENGTH_OFFSET = 1
private const val SLEEP_START_OFFSET = 2
private const val SLEEP_END_OFFSET = 4
private const val SLEEP_DAY_PREFIX = 2
private const val STAGE_PAIR_BYTES = 2
private const val MAX_STAGE = 5
private const val OXYGEN_HOURS = 24
private const val OXYGEN_PAIR_BYTES = 2
private const val OXYGEN_DAY_BYTES = 1 + OXYGEN_HOURS * OXYGEN_PAIR_BYTES
private const val MAX_PERCENT = 100

/** Historical data only. Requests are fixed, not a general-purpose UART writer. */
enum class RingBigData(
    val id: Int,
) {
    SLEEP(SLEEP_REQUEST_ID),
    OXYGEN(OXYGEN_REQUEST_ID),
}

fun ringBigRequest(type: RingBigData): ByteArray = byteArrayOf(HISTORY_MAGIC.toByte(), type.id.toByte(), 0, 0, -1, -1)

/** One bounded response, split across notifications; reject trailing bytes or bad CRC. */
class RingBigDecoder(
    private val type: RingBigData,
) {
    private val buffer = ArrayList<Int>()

    fun accept(chunk: ByteArray): List<Int>? {
        require(chunk.isNotEmpty() && buffer.size + chunk.size <= MAX_PAYLOAD_BYTES + HEADER_BYTES)
        buffer.addAll(chunk.map { it.toInt() and BYTE_MASK })
        if (buffer.size < HEADER_BYTES) return null
        require(buffer[0] == HISTORY_MAGIC && buffer[1] == type.id)
        val size = little(buffer, SIZE_OFFSET)
        require(size <= MAX_PAYLOAD_BYTES && buffer.size <= size + HEADER_BYTES)
        return if (buffer.size == size + HEADER_BYTES) validatedPayload() else null
    }

    private fun validatedPayload(): List<Int> {
        val payload = buffer.drop(HEADER_BYTES)
        require(ringCrc(payload) == little(buffer, CRC_OFFSET))
        return payload
    }
}

fun ringCrc(payload: List<Int>): Int {
    var crc = CRC_INITIAL
    for (value in payload) {
        crc = crc xor value
        repeat(BYTE_BITS) { crc = if (crc and 1 != 0) (crc shr 1) xor CRC_POLYNOMIAL else crc shr 1 }
    }
    return crc
}

data class RingSleepPhase(
    val type: Int,
    val minutes: Int,
)

data class RingSleepDay(
    val daysAgo: Int,
    val startMinute: Int,
    val endMinute: Int,
    val phases: List<RingSleepPhase>,
)

data class RingOxygenHour(
    val daysAgo: Int,
    val hour: Int,
    val min: Int,
    val max: Int,
)

/** Wire times and stage values stay as reported; no Health Connect conversion yet. */
fun ringSleep(payload: List<Int>): List<RingSleepDay> {
    require(payload.isNotEmpty() && payload[0] in 0..MAX_DAYS)
    var offset = 1
    val days =
        List(payload[0]) {
            require(offset + SLEEP_RECORD_HEADER <= payload.size)
            val ago = payload[offset]
            val length = payload[offset + SLEEP_LENGTH_OFFSET]
            val next = offset + length + SLEEP_DAY_PREFIX
            require(ago in 0..MAX_DAY_OFFSET && length >= SLEEP_TIME_BYTES && length % STAGE_PAIR_BYTES == 0)
            require(next <= payload.size)
            val start = little(payload, offset + SLEEP_START_OFFSET).toShort().toInt()
            val end = little(payload, offset + SLEEP_END_OFFSET).toShort().toInt()
            val stages =
                (offset + SLEEP_RECORD_HEADER until next step STAGE_PAIR_BYTES).map {
                    require(payload[it] in 0..MAX_STAGE && payload[it + 1] > 0)
                    RingSleepPhase(payload[it], payload[it + 1])
                }
            offset = next
            RingSleepDay(ago, start, end, stages)
        }
    require(offset == payload.size && days.map { it.daysAgo }.distinct().size == days.size)
    return days
}

/** Retain hourly ranges. Never synthesize a point-in-time oxygen measurement. */
fun ringOxygen(payload: List<Int>): List<RingOxygenHour> {
    require(payload.size % OXYGEN_DAY_BYTES == 0 && payload.size <= MAX_DAYS * OXYGEN_DAY_BYTES)
    val days = payload.chunked(OXYGEN_DAY_BYTES)
    require(days.map { it.first() }.distinct().size == days.size)
    return days.flatMap { day ->
        require(day[0] in 0..MAX_DAY_OFFSET)
        (0 until OXYGEN_HOURS).mapNotNull { hour ->
            val index = 1 + hour * OXYGEN_PAIR_BYTES
            val max = day[index]
            val min = day[index + 1]
            if (max == 0 && min == 0) {
                null
            } else {
                require(min in 1..MAX_PERCENT && max in min..MAX_PERCENT)
                RingOxygenHour(day[0], hour, min, max)
            }
        }
    }
}

private fun little(
    b: List<Int>,
    offset: Int,
): Int = b[offset] or (b[offset + 1] shl BYTE_BITS)
