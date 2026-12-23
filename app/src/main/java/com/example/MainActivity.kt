package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.BigEyeAppShell
import com.example.ui.theme.BigEyeTheme
import com.example.ui.viewmodel.BigEyeViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: BigEyeViewModel = viewModel()
            val prefs by viewModel.preferences.collectAsStateWithLifecycle()

            BigEyeTheme(
                themeMode = prefs.themeMode,
                useDynamicColor = prefs.useDynamicColor,
            ) {
                BigEyeAppShell(viewModel = viewModel)
            }
        }
    }
}
