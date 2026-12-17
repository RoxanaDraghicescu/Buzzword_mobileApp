package com.example.buzzword.auth

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Turns a password into a hash, so the password itself is never stored.
 *
 * - Salt: 16 random bytes, different for every account. Two people with the same password get different hashes,
 *   and a list of hashes of common passwords made in advance is useless.
 * - PBKDF2: hashes many thousands of times on purpose, so guessing passwords one by one is slow.
 * - A hash only goes one way: from the hash you can't get the password back. To check a password at sign in,
 *   we hash what was typed (with the same salt) and compare the two hashes.
 */
object PasswordHasher {
    private const val ITERATIONS = 30_000 // slow enough for guessing, fast enough for an old phone
    private const val KEY_BITS = 256
    private const val ALGORITHM = "PBKDF2WithHmacSHA256"

    fun newSalt(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return Base64.getEncoder().encodeToString(bytes)
    }

    fun hash(password: String, salt: String): String {
        val spec = PBEKeySpec(password.toCharArray(), Base64.getDecoder().decode(salt), ITERATIONS, KEY_BITS)
        try {
            val bytes = SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).encoded
            return Base64.getEncoder().encodeToString(bytes)
        } finally {
            spec.clearPassword() // don't leave the password in memory
        }
    }

    /** Sign in: hash the typed password with the account's salt and compare. */
    fun verify(password: String, salt: String, expectedHash: String): Boolean =
        // isEqual takes the same time however many characters match, so the timing gives nothing away
        MessageDigest.isEqual(hash(password, salt).toByteArray(), expectedHash.toByteArray())
}