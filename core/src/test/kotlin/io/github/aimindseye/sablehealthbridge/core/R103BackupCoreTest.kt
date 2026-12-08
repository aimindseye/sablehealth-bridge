package io.github.aimindseye.sablehealthbridge.core

import org.junit.Test
import java.util.UUID

class R103BackupCoreTest {
    @Test
    fun populatedHistorySurvivesEncryptedRoundTripAboveOldLimits() {
        val rows =
            (0 until 3000).associate {
                "cloud:m4-v1-" + it.toString(16).padStart(64, '0') to
                    ("a".repeat(64) + if (it % 2 == 0) ":RESERVED" else ":CONFIRMED")
            } + mapOf("ring:day_1796342400" to "RESERVED")
        val fields = encodeM8Recovery(rows) + ("ui/" to "1")
        val plain = BackupPayload.encode("bridge.fixture", fields)
        check(plain.size > 131_072)
        val password = UUID.randomUUID().toString().toCharArray()
        val encrypted = BackupCipher.encrypt(plain, password)
        val restored = BackupPayload.decode("bridge.fixture", BackupCipher.decrypt(encrypted, password))
        check(restored == fields)
        check(decodeM8Recovery(restored.filterKeys { it.startsWith("recovery/") }) == rows)
        val wrong = (password.concatToString() + "x").toCharArray()
        check(runCatching { BackupCipher.decrypt(encrypted, wrong) }.isFailure)
    }

    @Test
    fun capacityRejectsWithoutDroppingRows() {
        val rows =
            (0 until 24_000).associate {
                "cloud:m4-v1-" + it.toString(16).padStart(64, '0') to "a".repeat(64) + ":CONFIRMED"
            }
        check(runCatching { encodeM8Recovery(rows) }.exceptionOrNull() is M8RecoveryCapacityException)
        check(rows.size == 24_000)
    }
}
