package com.kinescope.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The five destinations of the navigation, in order (the phone's list: Home, Queue, Add, Library, Settings). */
enum class NavIcon { HOME, QUEUE, ADD, LIBRARY, SETTINGS }

/**
 * Patch 83: the navigation icons are the app's one outline family (`FluentIcons.kt`: one weight, round caps, drawn in a square of [size]),
 * replacing patch 81's mix of filled shapes and strokes.
 */
@Composable
fun NavGlyph(icon: NavIcon, tint: Color, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    FluentGlyph(
        when (icon) {
            NavIcon.HOME -> FluentIcon.HOME
            NavIcon.QUEUE -> FluentIcon.QUEUE
            NavIcon.ADD -> FluentIcon.ADD
            NavIcon.LIBRARY -> FluentIcon.LIBRARY
            NavIcon.SETTINGS -> FluentIcon.SETTINGS
        },
        tint,
        size,
        modifier
    )
}
