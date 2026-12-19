package com.bookshelf.videoplayer.core

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Stores the private folder PIN as a salted PBKDF2 hash, never as the PIN itself. */
object PinHasher {
    const val ITERATIONS = 60_000
    const val MIN_LENGTH = 4
    const val MAX_LENGTH = 8

    fun isValidPin(pin: String): Boolean = pin.length in MIN_LENGTH..MAX_LENGTH && pin.all { it in '0'..'9' }

    fun newSalt(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return Base64.getEncoder().encodeToString(bytes)
    }

    fun hash(pin: String, salt: String, iterations: Int = ITERATIONS): String {
        val spec = PBEKeySpec(pin.toCharArray(), Base64.getDecoder().decode(salt), iterations, 256)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded
        spec.clearPassword()
        return Base64.getEncoder().encodeToString(key)
    }

    fun verify(pin: String, salt: String, expectedHash: String, iterations: Int = ITERATIONS): Boolean {
        if (pin.isEmpty() || salt.isEmpty() || expectedHash.isEmpty()) return false
        val actual = hash(pin, salt, iterations)
        return MessageDigest.isEqual(actual.toByteArray(), expectedHash.toByteArray())
    }
}
