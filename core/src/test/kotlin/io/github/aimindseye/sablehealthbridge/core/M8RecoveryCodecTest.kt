package io.github.aimindseye.sablehealthbridge.core

import org.junit.Test

class M8RecoveryCodecTest {
    private val sleep = "sleep:seen_sb-r1-" + "a".repeat(64)
    private val ring = "ring:day_1796342400"
    private val cloud = "cloud:m4-v1-" + "b".repeat(64)
    private val fingerprint = "c".repeat(64)

    @Test
    fun roundTripAndConservativeMerge() {
        val rows = mapOf(sleep to "PREVIOUSLY_CONFIRMED", ring to "RESERVED", cloud to "$fingerprint:CONFIRMED")
        check(decodeM8Recovery(encodeM8Recovery(rows)) == rows)
        check(decodeM8Recovery(encodeM8Recovery(emptyMap())).isEmpty())
        check(mergeM8RecoveryRow(sleep, null, "PREVIOUSLY_CONFIRMED") == "PREVIOUSLY_CONFIRMED")
        check(mergeM8RecoveryRow(sleep, "PREVIOUSLY_CONFIRMED", "UNRESOLVED_ATTEMPT") == "UNRESOLVED_ATTEMPT")
        check(mergeM8RecoveryRow(ring, "CONFIRMED", "RESERVED") == "RESERVED")
        check(mergeM8RecoveryRow(ring, "CONFIRMED", "CONFIRMED") == "CONFIRMED")
        check(mergeM8RecoveryRow(cloud, "$fingerprint:CONFIRMED", "$fingerprint:RESERVED") == "$fingerprint:RESERVED")
        val conflict = "d".repeat(64) + ":CONFIRMED"
        check(runCatching { mergeM8RecoveryRow(cloud, conflict, "$fingerprint:RESERVED") }.isFailure)
    }

    @Test
    fun refusesUnknownAndIncompletePayloads() {
        val fields = encodeM8Recovery(mapOf(ring to "RESERVED"))
        listOf(
            emptyMap(),
            fields + ("recovery/2" to "missing"),
            fields + ("recovery/0" to "salt|private"),
            fields + ("recovery/0" to "$ring|RESERVED\n$ring|CONFIRMED"),
            fields + ("recovery/0" to "malformed"),
            fields + ("recovery/0" to "x".repeat(8001)),
            fields + ("recovery/0" to ""),
            fields + ("recovery/" to "2"),
        ).forEach { check(runCatching { decodeM8Recovery(it) }.isFailure) }
        check(!validM8RecoveryRow(sleep, "UNSEEN"))
        check(!validM8RecoveryRow(cloud, "private"))
        check(!validM8RecoveryRow(ring, "bad"))
        check(runCatching { mergeM8RecoveryRow(ring, "bad", "RESERVED") }.isFailure)
        check(runCatching { encodeM8Recovery(mapOf("binding" to "secret")) }.isFailure)
        val large =
            (0..40_000).associate {
                "sleep:seen_sb-r1-" + it.toString(16).padStart(64, '0') to "UNRESOLVED_ATTEMPT"
            }
        check(runCatching { encodeM8Recovery(large) }.isFailure)
        val multi = large.entries.take(200).associate { it.toPair() }
        check(decodeM8Recovery(encodeM8Recovery(multi)) == multi)
    }
}
