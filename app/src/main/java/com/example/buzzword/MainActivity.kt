package com.example.buzzword

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.buzzword.auth.AuthViewModel
import com.example.buzzword.auth.AuthViewModel.AuthState
import com.example.buzzword.ui.navigation.BuzzwordNavHost
import com.example.buzzword.ui.screens.SignInScreen
import com.example.buzzword.ui.theme.BuzzwordTheme

class MainActivity : ComponentActivity() {

    // From the class diagram: the chat state, shared by all screens.
    private val viewModel: ChatViewModel by viewModels()

    // Week 4: who is signed in (sign up / sign in / sign out).
    private val authViewModel: AuthViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The phone listens to the table through the sensor, so don't let the screen go to sleep while the app is open
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge()
        setContent {
            BuzzwordTheme {
                val authState by authViewModel.state.collectAsStateWithLifecycle()
                // Nobody signed in -> the Sign in screen opens first. Signed in -> the app.
                when (val state = authState) {
                    AuthState.Checking -> Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
                    AuthState.SignedOut -> SignInScreen(authViewModel)
                    is AuthState.SignedIn -> BuzzwordNavHost(
                        chatViewModel = viewModel,
                        accountEmail = state.user.email,
                        onSignOut = authViewModel::signOut,
                    )
                }
            }
        }
    }
}