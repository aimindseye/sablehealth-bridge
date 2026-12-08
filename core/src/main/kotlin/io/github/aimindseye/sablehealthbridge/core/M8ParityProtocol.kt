package io.github.aimindseye.sablehealthbridge.core

private const val HR_SETTINGS = 0x16
private const val HRV_HISTORY = 0x39
private const val QUERY = 1
private const val ENABLED = 1
private const val DISABLED = 2
private const val FRAME_SIZE = 16
private const val CHECKSUM = FRAME_SIZE - 1
private const val BYTE_MASK = 255
private const val VALUES_PER_PAGE = 12
private const val MINUTES_PER_DAY = 1440
private const val PAGE_LIMIT = 24
private const val OFFSET_INDEX = 2
private const val RANGE_INDEX = 3
private const val NO_DATA = 255

/** Fixed historical read and settings-query only. No arbitrary payload, clock or setting write. */
object M8ParityProtocol {
    fun settingsRequest(): ByteArray = request(HR_SETTINGS, QUERY)

    fun hrvRequest(): ByteArray = request(HRV_HISTORY, 0)

    fun settings(frame: ByteArray): RingHrSettings {
        val bytes = RingHistoryProtocol.checked(frame, HR_SETTINGS)
        require(bytes[1] == QUERY && bytes[OFFSET_INDEX] in setOf(ENABLED, DISABLED))
        require(bytes[RANGE_INDEX] > 0)
        return RingHrSettings(bytes[OFFSET_INDEX] == ENABLED, bytes[RANGE_INDEX])
    }

    private fun request(
        command: Int,
        selector: Int,
    ): ByteArray =
        ByteArray(FRAME_SIZE).apply {
            this[0] = command.toByte()
            this[1] = selector.toByte()
            this[CHECKSUM] = ((command + selector) and BYTE_MASK).toByte()
        }
}

data class RingHrSettings(
    val enabled: Boolean,
    val minutes: Int,
)

/** Slot coordinates and raw proxy values only: no embedded date or verified RMSSD units. */
data class RingHrvBucket(
    val slot: Int,
    val proxy: Int,
)

data class RingHrvPreview(
    val cadence: Int?,
    val buckets: List<RingHrvBucket>,
)

/** Experimental format: every data page includes its own slot offset. Fail closed on ambiguity. */
class RingHrvPreviewDecoder {
    private var pages = -1
    private var cadence = 0
    private var next = 1
    private var lastEnd = 0
    private var finished = false
    private val buckets = mutableListOf<RingHrvBucket>()

    fun accept(frame: ByteArray): RingHrvPreview? {
        check(!finished)
        val bytes = RingHistoryProtocol.checked(frame, HRV_HISTORY)
        if (pages < 0) return header(bytes)
        require(bytes[1] == next)
        val offset = bytes[OFFSET_INDEX]
        require(offset >= lastEnd)
        readPage(bytes, offset)
        lastEnd = offset + VALUES_PER_PAGE
        finished = next++ == pages
        return if (finished) RingHrvPreview(cadence, buckets.toList()) else null
    }

    private fun header(bytes: List<Int>): RingHrvPreview? {
        require(bytes[1] in setOf(0, NO_DATA))
        if (bytes[1] == NO_DATA || bytes[OFFSET_INDEX] == 0) {
            finished = true
            return RingHrvPreview(null, emptyList())
        }
        pages = bytes[OFFSET_INDEX]
        cadence = bytes[RANGE_INDEX]
        require(pages in 1..PAGE_LIMIT && cadence in 1..MINUTES_PER_DAY)
        return null
    }

    private fun readPage(
        bytes: List<Int>,
        offset: Int,
    ) {
        for (i in 0 until VALUES_PER_PAGE) {
            val slot = offset + i
            val value = bytes[RANGE_INDEX + i]
            if (value != 0 && value != NO_DATA) {
                require(slot * cadence < MINUTES_PER_DAY)
                buckets.add(RingHrvBucket(slot, value))
            }
        }
    }
}
