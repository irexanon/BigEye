package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.BigEyeAppShell
import com.example.ui.theme.BigEyeTheme
import com.example.ui.viewmodel.BigEyeViewModelFactory
import com.example.ui.viewmodel.ShellViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val factory = remember(application) { BigEyeViewModelFactory(application) }
            val shellViewModel: ShellViewModel = viewModel(factory = factory)
            val shellState by shellViewModel.uiState.collectAsStateWithLifecycle()

            BigEyeTheme(
                themeMode = shellState.preferences.themeMode,
                useDynamicColor = shellState.preferences.useDynamicColor,
            ) {
                BigEyeAppShell(
                    shellViewModel = shellViewModel,
                    viewModelFactory = factory,
                )
            }
        }
    }
}
