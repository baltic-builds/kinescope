package com.kinescope.desktop.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/** UI-wide state that is not a service: bumped to redraw every text after the language changes. */
object UiState {
    var languageVersion by mutableStateOf(0)
}

private val Teal = Color(0xFF0F766E)
private val TealLight = Color(0xFF5EEAD4)
private val Ink = Color(0xFF0B1B1A)

private val light = lightColorScheme(
    primary = Teal,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCCFBF1),
    onPrimaryContainer = Color(0xFF042F2E),
    secondary = Color(0xFF475569),
    surface = Color(0xFFF8FAFA),
    background = Color(0xFFF8FAFA),
    error = Color(0xFFB42318)
)

private val dark = darkColorScheme(
    primary = TealLight,
    onPrimary = Color(0xFF00201D),
    primaryContainer = Color(0xFF134E4A),
    onPrimaryContainer = Color(0xFFCCFBF1),
    secondary = Color(0xFFB6C2CF),
    surface = Ink,
    background = Ink,
    error = Color(0xFFFFB4AB)
)

@Composable
fun KinescopeTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) dark else light, content = content)
}
