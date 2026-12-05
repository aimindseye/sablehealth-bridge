package io.github.aimindseye.sablehealthbridge.core

import org.junit.Test

class M8ParityProtocolTest {
    @Test
    fun exactReadOnlyRequestsAndSettings() {
        check(M8ParityProtocol.settingsRequest().contentEquals(frame(22, 1)))
        check(M8ParityProtocol.hrvRequest().contentEquals(frame(57, 0)))
        check(M8ParityProtocol.settings(frame(22, 1, 1, 60)) == RingHrSettings(true, 60))
        check(M8ParityProtocol.settings(frame(22, 1, 2, 5)) == RingHrSettings(false, 5))
        listOf(frame(22, 2, 1, 5), frame(22, 1, 3, 5), frame(22, 1, 1, 0), frame(57, 1)).forEach {
            check(runCatching { M8ParityProtocol.settings(it) }.isFailure)
        }
    }

    @Test
    fun hrvPagesKeepOffsetsAndDoNotInventMeasurements() {
        val decoder = RingHrvPreviewDecoder()
        check(decoder.accept(frame(57, 0, 2, 5)) == null)
        check(decoder.accept(frame(57, 1, 0, 0, 30, 255)) == null)
        val result = decoder.accept(frame(57, 2, 20, 42))
        check(result == RingHrvPreview(5, listOf(RingHrvBucket(1, 30), RingHrvBucket(20, 42))))
        check(runCatching { decoder.accept(frame(57, 2, 20, 42)) }.isFailure)
        check(RingHrvPreviewDecoder().accept(frame(57, 255)) == RingHrvPreview(null, emptyList()))
        check(RingHrvPreviewDecoder().accept(frame(57, 0, 0)) == RingHrvPreview(null, emptyList()))
    }

    @Test
    fun malformedPagesNeverProduceAQualifiedPreview() {
        for (header in listOf(frame(57, 1, 2, 5), frame(57, 0, 25, 5), frame(57, 0, 1, 0))) {
            check(runCatching { RingHrvPreviewDecoder().accept(header) }.isFailure)
        }
        val damaged = frame(57, 0, 1, 5).apply { this[15] = 0 }
        check(runCatching { RingHrvPreviewDecoder().accept(damaged) }.isFailure)
        for (page in listOf(frame(57, 2, 12, 40), frame(57, 255), frame(57, 1, 250, 40))) {
            val decoder = RingHrvPreviewDecoder()
            check(decoder.accept(frame(57, 0, 1, 10)) == null)
            check(runCatching { decoder.accept(page) }.isFailure)
        }
        val decoder = RingHrvPreviewDecoder()
        check(decoder.accept(frame(57, 0, 2, 5)) == null)
        check(decoder.accept(frame(57, 1, 0, 40)) == null)
        check(runCatching { decoder.accept(frame(57, 2, 1, 40)) }.isFailure)
    }

    private fun frame(vararg values: Int): ByteArray =
        ByteArray(16).apply {
            values.forEachIndexed { index, value -> this[index] = value.toByte() }
            this[15] = (values.sum() and 255).toByte()
        }
}
