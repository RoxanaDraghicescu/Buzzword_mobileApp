package com.example.buzzword

import com.example.buzzword.auth.AuthRules
import com.example.buzzword.auth.PasswordHasher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs on the computer: the password hashing and the form rules. */
class AuthTest {

    @Test
    fun samePasswordAndSalt_giveTheSameHash() {
        val salt = PasswordHasher.newSalt()
        assertEquals(PasswordHasher.hash("secret1", salt), PasswordHasher.hash("secret1", salt))
    }

    @Test
    fun samePassword_differentSalt_giveDifferentHashes() {
        assertNotEquals(
            PasswordHasher.hash("secret1", PasswordHasher.newSalt()),
            PasswordHasher.hash("secret1", PasswordHasher.newSalt()),
        )
    }

    @Test
    fun theHash_doesNotContainThePassword() {
        val hash = PasswordHasher.hash("secret1", PasswordHasher.newSalt())
        assertFalse(hash.contains("secret1"))
    }

    @Test
    fun verify_acceptsTheRightPassword_andRefusesAWrongOne() {
        val salt = PasswordHasher.newSalt()
        val hash = PasswordHasher.hash("secret1", salt)
        assertTrue(PasswordHasher.verify("secret1", salt, hash))
        assertFalse(PasswordHasher.verify("secret2", salt, hash))
    }

    @Test
    fun emails_areComparedInLowercase() {
        assertEquals("ana@x.ro", AuthRules.normalizeEmail("  Ana@X.ro "))
    }

    @Test
    fun signUp_rules() {
        assertEquals("Enter a valid email address", AuthRules.checkSignUp("ana", "secret1", "secret1"))
        assertEquals("The password needs at least 6 characters", AuthRules.checkSignUp("ana@x.ro", "abc", "abc"))
        assertEquals("The passwords don't match", AuthRules.checkSignUp("ana@x.ro", "secret1", "secret2"))
        assertNull(AuthRules.checkSignUp("ana@x.ro", "secret1", "secret1"))
    }
}