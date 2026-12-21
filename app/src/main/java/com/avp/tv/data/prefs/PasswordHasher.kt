package com.avp.tv.data.prefs

import java.security.MessageDigest
import java.security.NoSuchAlgorithmException
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlin.io.encoding.Base64

/**
 * Hashes the local app-lock password at rest. Deliberately slow: call it off the main thread.
 *
 * Values written by older versions were plain text, so [verify] still accepts them; the caller
 * migrates them to a hash after a successful unlock.
 */
object PasswordHasher {
    private class Scheme(val prefix: String, val algorithm: String)

    private val sha256 = Scheme("pbkdf2", "PBKDF2WithHmacSHA256")
    // Android only has the SHA-256 variant from API 26. Android 7 Fire TVs use this one.
    private val sha1 = Scheme("pbkdf2-sha1", "PBKDF2WithHmacSHA1")
    private val schemes = listOf(sha256, sha1)

    private const val ITERATIONS = 120_000
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16

    fun isHashed(value: String): Boolean = schemes.any { value.startsWith(it.prefix + "$") }

    fun hash(password: String): String = hash(password, SecretKeyFactory::getInstance)

    internal fun hash(password: String, factory: (String) -> SecretKeyFactory): String {
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val (scheme, keys) = try {
            sha256 to factory(sha256.algorithm)
        } catch (_: NoSuchAlgorithmException) {
            sha1 to factory(sha1.algorithm)
        }
        return listOf(
            scheme.prefix,
            ITERATIONS.toString(),
            Base64.encode(salt),
            Base64.encode(derive(keys, password, salt, ITERATIONS))
        ).joinToString("$")
    }

    fun verify(password: String, stored: String): Boolean {
        if (stored.isBlank()) return false
        if (!isHashed(stored)) return MessageDigest.isEqual(password.toByteArray(), stored.toByteArray())

        val parts = stored.split("$")
        if (parts.size != 4) return false
        val scheme = schemes.firstOrNull { it.prefix == parts[0] } ?: return false
        val iterations = parts[1].toIntOrNull()?.takeIf { it > 0 } ?: return false
        return runCatching {
            val keys = SecretKeyFactory.getInstance(scheme.algorithm)
            MessageDigest.isEqual(Base64.decode(parts[3]), derive(keys, password, Base64.decode(parts[2]), iterations))
        }.getOrDefault(false)
    }

    private fun derive(keys: SecretKeyFactory, password: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, KEY_BITS)
        return try {
            keys.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
