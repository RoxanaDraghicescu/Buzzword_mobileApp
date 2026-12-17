package com.example.buzzword.auth

/** The rules for the Sign up / Sign in form. Plain functions, so they are tested with JUnit. */
object AuthRules {
    const val MIN_PASSWORD_LENGTH = 6
    private val EMAIL = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$") // something@something.something

    /** Emails are compared in lowercase and without spaces around, so "Ana@X.ro " = "ana@x.ro". */
    fun normalizeEmail(email: String): String = email.trim().lowercase()

    fun isValidEmail(email: String): Boolean = EMAIL.matches(email)

    /** Returns the error to show, or null if the form is fine. */
    fun checkSignUp(email: String, password: String, repeat: String): String? = when {
        !isValidEmail(email) -> "Enter a valid email address"
        password.length < MIN_PASSWORD_LENGTH -> "The password needs at least $MIN_PASSWORD_LENGTH characters"
        password != repeat -> "The passwords don't match"
        else -> null
    }

    fun checkSignIn(email: String, password: String): String? = when {
        email.isBlank() || password.isEmpty() -> "Enter your email and password"
        else -> null
    }
}