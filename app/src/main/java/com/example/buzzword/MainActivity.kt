package com.example.buzzword

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.buzzword.ui.navigation.BuzzwordNavHost
import com.example.buzzword.ui.theme.BuzzwordTheme

class MainActivity : ComponentActivity() {

    // From the class diagram. Used by the screens later (week 3-4, sending).
    private val viewModel: ChatViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The phone listens to the table through the sensor, so don't let the screen go to sleep while the app is open
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge()
        setContent {
            BuzzwordTheme {
                BuzzwordNavHost(viewModel)
            }
        }
    }
}