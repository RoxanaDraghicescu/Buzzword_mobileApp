package com.example.buzzword.auth

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.buzzword.data.AppDatabase
import com.example.buzzword.data.User
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Sign up, sign in, sign out, and who is signed in. Everything is on the phone: the accounts are in the same
 * Room database as the messages, and "who is signed in" is kept in SharedPreferences, so it survives closing the app.
 */
class AuthViewModel(application: Application) : AndroidViewModel(application) {

    sealed interface AuthState {
        data object Checking : AuthState // reading who was signed in (a split second at start)
        data object SignedOut : AuthState
        data class SignedIn(val user: User) : AuthState
    }

    private val users = AppDatabase.getInstance(application).userDao()
    private val prefs = application.getSharedPreferences("buzzword", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow<AuthState>(AuthState.Checking)
    val state: StateFlow<AuthState> = _state.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _working = MutableStateFlow(false) // true while hashing (the button shows a spinner)
    val working: StateFlow<Boolean> = _working.asStateFlow()

    init {
        // Still signed in from last time?
        viewModelScope.launch {
            val id = prefs.getLong(KEY_USER_ID, NO_USER)
            val user = if (id == NO_USER) null else users.findById(id)
            _state.value = if (user != null) AuthState.SignedIn(user) else AuthState.SignedOut
        }
    }

    fun signUp(email: String, password: String, repeat: String) {
        val cleanEmail = AuthRules.normalizeEmail(email)
        AuthRules.checkSignUp(cleanEmail, password, repeat)?.let { _error.value = it; return }
        work {
            if (users.findByEmail(cleanEmail) != null) {
                _error.value = "An account with this email already exists"
                return@work
            }
            val salt = PasswordHasher.newSalt()
            val hash = withContext(Dispatchers.Default) { PasswordHasher.hash(password, salt) } // slow on purpose
            val user = User(email = cleanEmail, passwordHash = hash, salt = salt)
            val id = try {
                users.add(user)
            } catch (e: SQLiteConstraintException) { // the unique index caught it (e.g. two taps at once)
                _error.value = "An account with this email already exists"
                return@work
            }
            signedIn(user.copy(id = id))
        }
    }

    fun signIn(email: String, password: String) {
        val cleanEmail = AuthRules.normalizeEmail(email)
        AuthRules.checkSignIn(cleanEmail, password)?.let { _error.value = it; return }
        work {
            val user = users.findByEmail(cleanEmail)
            val ok = user != null &&
                    withContext(Dispatchers.Default) { PasswordHasher.verify(password, user.salt, user.passwordHash) }
            if (!ok || user == null) {
                // The same message for "no such email" and "wrong password": it doesn't tell a stranger which emails exist.
                _error.value = "Wrong email or password"
                return@work
            }
            signedIn(user)
        }
    }

    fun signOut() {
        prefs.edit().remove(KEY_USER_ID).apply()
        _error.value = null
        _state.value = AuthState.SignedOut
    }

    fun clearError() {
        _error.value = null
    }

    private fun signedIn(user: User) {
        prefs.edit().putLong(KEY_USER_ID, user.id).apply() // remembered after closing the app
        _error.value = null
        _state.value = AuthState.SignedIn(user)
    }

    /** Runs a sign up / sign in in the background, with the spinner on. */
    private fun work(block: suspend () -> Unit) {
        viewModelScope.launch {
            _error.value = null
            _working.value = true
            try {
                block()
            } finally {
                _working.value = false
            }
        }
    }

    private companion object {
        const val KEY_USER_ID = "signed_in_user_id"
        const val NO_USER = -1L
    }
}