package io.github.aimindseye.sablehealthbridge.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream

/** The app schema separately validates every key and value before any restore. */
object BackupPayload {
    private const val MAX_FIELDS = 512
    private const val MAX_KEY = 256
    private const val MAX_VALUE = 8192
    private const val BUFFER_SIZE = 4096

    fun encode(
        app: String,
        values: Map<String, String>,
    ): ByteArray {
        require(values.size <= MAX_FIELDS)
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use { output ->
            output.writeUTF(app)
            output.writeInt(values.size)
            values.toSortedMap().forEach { (key, value) ->
                validateField(key, value)
                output.writeUTF(key)
                output.writeUTF(value)
                require(buffer.size() <= BackupCipher.MAX_BYTES)
            }
        }
        return buffer.toByteArray()
    }

    fun decode(
        app: String,
        plain: ByteArray,
    ): Map<String, String> {
        require(plain.size <= BackupCipher.MAX_BYTES)
        return DataInputStream(ByteArrayInputStream(plain)).use { input ->
            require(input.readUTF() == app)
            val count = input.readInt()
            require(count in 0..MAX_FIELDS)
            val result = mutableMapOf<String, String>()
            repeat(count) {
                val key = input.readUTF()
                val value = input.readUTF()
                validateField(key, value)
                require(result.put(key, value) == null)
            }
            require(input.read() == -1)
            result.toMap()
        }
    }

    fun boundedRead(input: InputStream): ByteArray {
        val result = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(count > 0 && result.size() + count <= BackupCipher.MAX_BYTES)
            result.write(buffer, 0, count)
        }
        return result.toByteArray()
    }

    private fun validateField(
        key: String,
        value: String,
    ) {
        require(key.isNotBlank() && key.length <= MAX_KEY && value.length <= MAX_VALUE)
    }
}
