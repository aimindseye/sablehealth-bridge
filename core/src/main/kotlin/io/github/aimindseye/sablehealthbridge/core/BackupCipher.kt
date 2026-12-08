package io.github.aimindseye.sablehealthbridge.core

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Version 1: fixed KDF cost, random salt and nonce, authenticated header and payload. */
object BackupCipher {
    private val magic = "SABLE".encodeToByteArray() + byteArrayOf(1)
    private const val SALT_SIZE = 16
    private const val NONCE_SIZE = 12
    private const val TAG_BITS = 128
    private const val KEY_BITS = 256
    private const val ROUNDS = 600_000
    private const val HEADER_SIZE = 34
    private const val TAG_BYTES = TAG_BITS / Byte.SIZE_BITS
    private const val MIN_SIZE = HEADER_SIZE + TAG_BYTES
    const val MAX_BYTES = 4_194_304
    private const val MIN_PASSWORD = 12
    private const val MAX_PASSWORD = 128

    fun encrypt(
        plain: ByteArray,
        password: CharArray,
    ): ByteArray {
        require(plain.size <= MAX_BYTES - MIN_SIZE)
        val random = SecureRandom()
        val salt = ByteArray(SALT_SIZE).also(random::nextBytes)
        val nonce = ByteArray(NONCE_SIZE).also(random::nextBytes)
        val header = magic + salt + nonce
        return header + cipher(Cipher.ENCRYPT_MODE, password, header).doFinal(plain)
    }

    fun decrypt(
        data: ByteArray,
        password: CharArray,
    ): ByteArray {
        require(data.size in MIN_SIZE..MAX_BYTES)
        val header = data.copyOfRange(0, HEADER_SIZE)
        require(header.copyOfRange(0, magic.size).contentEquals(magic))
        return cipher(Cipher.DECRYPT_MODE, password, header).doFinal(data, HEADER_SIZE, data.size - HEADER_SIZE)
    }

    private fun cipher(
        mode: Int,
        password: CharArray,
        header: ByteArray,
    ): Cipher {
        require(password.size in MIN_PASSWORD..MAX_PASSWORD)
        val salt = header.copyOfRange(magic.size, magic.size + SALT_SIZE)
        val nonce = header.copyOfRange(magic.size + SALT_SIZE, HEADER_SIZE)
        val spec = PBEKeySpec(password, salt, ROUNDS, KEY_BITS)
        val key =
            try {
                SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            } finally {
                spec.clearPassword()
            }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
                updateAAD(header)
            }
        } finally {
            key.fill(0)
        }
    }
}
