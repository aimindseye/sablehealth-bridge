package io.github.aimindseye.sablehealthbridge.core

import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.UUID

class BackupCoreTest {
    private val password = UUID.randomUUID().toString().toCharArray()
    private val app = "test.app"
    private val values = mapOf("ui/" to "1", "ui/appearance" to "dark", "sources/scope" to "a.b\nc.d")

    @Test
    fun encryptedRoundTripAndRandomization() {
        val plain = BackupPayload.encode(app, values)
        val one = BackupCipher.encrypt(plain, password)
        val two = BackupCipher.encrypt(plain, password)
        check(!one.contentEquals(two))
        check(BackupPayload.decode(app, BackupCipher.decrypt(one, password)) == values)
        check(BackupPayload.decode(app, BackupCipher.decrypt(two, password)) == values)
        check(!String(one, Charsets.ISO_8859_1).contains("appearance"))
    }

    @Test
    fun authenticationAndVersionRefuseCorruption() {
        val encrypted = BackupCipher.encrypt(BackupPayload.encode(app, values), password)
        rejects { BackupCipher.decrypt(encrypted, "wrong synthetic passphrase".toCharArray()) }
        listOf(0, 8, 30, encrypted.lastIndex).forEach { index ->
            val altered = encrypted.copyOf()
            altered[index] = (altered[index].toInt() xor 1).toByte()
            rejects { BackupCipher.decrypt(altered, password) }
        }
        rejects { BackupCipher.decrypt(encrypted.copyOf(20), password) }
        rejects { BackupCipher.decrypt(encrypted + byteArrayOf(0), password) }
        rejects { BackupCipher.encrypt(byteArrayOf(), "short".toCharArray()) }
        rejects { BackupCipher.encrypt(byteArrayOf(), CharArray(129)) }
        rejects { BackupCipher.encrypt(ByteArray(BackupCipher.MAX_BYTES), password) }
        rejects { BackupCipher.decrypt(ByteArray(BackupCipher.MAX_BYTES + 1), password) }
    }

    @Test
    fun payloadAppBoundsAndDuplicateChecks() {
        val plain = BackupPayload.encode(app, values)
        rejects { BackupPayload.decode("different.app", plain) }
        rejects { BackupPayload.decode(app, plain + byteArrayOf(1)) }
        rejects { BackupPayload.decode(app, plain.copyOf(plain.size - 1)) }
        rejects { BackupPayload.encode(app, mapOf("" to "value")) }
        rejects { BackupPayload.encode(app, mapOf("x".repeat(257) to "value")) }
        rejects { BackupPayload.encode(app, mapOf("key" to "a".repeat(8193))) }
        rejects { BackupPayload.encode(app, (0..512).associate { "$it" to "x" }) }
        rejects { BackupPayload.decode(app, ByteArray(BackupCipher.MAX_BYTES + 1)) }
        rejects { BackupPayload.encode(app, (0..511).associate { "$it" to "x".repeat(8192) }) }
        rejects { BackupPayload.decode(app, malformed(-1)) }
        rejects { BackupPayload.decode(app, malformed(513)) }
        rejects { BackupPayload.decode(app, malformed(2)) }
        check(BackupPayload.decode(app, BackupPayload.encode(app, emptyMap())).isEmpty())
    }

    @Test
    fun boundedFileRead() {
        val content = ByteArray(BackupCipher.MAX_BYTES) { 1 }
        check(BackupPayload.boundedRead(ByteArrayInputStream(content)).contentEquals(content))
        rejects { BackupPayload.boundedRead(ByteArrayInputStream(content + byteArrayOf(0))) }
        check(BackupPayload.boundedRead(ByteArrayInputStream(byteArrayOf())).isEmpty())
    }

    private fun malformed(count: Int): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { output ->
            output.writeUTF(app)
            output.writeInt(count)
            repeat(2) {
                output.writeUTF("duplicate")
                output.writeUTF("x")
            }
        }
        return bytes.toByteArray()
    }

    private fun rejects(block: () -> Unit) {
        check(runCatching(block).isFailure)
    }
}
