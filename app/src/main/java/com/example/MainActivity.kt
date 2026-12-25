package com.example

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.prefs.ThemeMode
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
            val themeMode = shellState.preferences.themeMode
            val isDark = when (themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            LaunchedEffect(isDark) {
                val statusStyle = SystemBarStyle.auto(
                    lightScrim = AndroidColor.TRANSPARENT,
                    darkScrim = AndroidColor.TRANSPARENT,
                ) { isDark }
                val navStyle = SystemBarStyle.auto(
                    lightScrim = AndroidColor.argb(0xe6, 0xFF, 0xFF, 0xFF),
                    darkScrim = AndroidColor.argb(0x80, 0x1b, 0x1b, 0x1b),
                ) { isDark }
                enableEdgeToEdge(statusBarStyle = statusStyle, navigationBarStyle = navStyle)
            }

            BigEyeTheme(
                themeMode = themeMode,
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
