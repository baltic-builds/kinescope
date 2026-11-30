package com.kinescope.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The five destinations of the navigation, in order (the phone's list: Home, Queue, Add, Library, Settings). */
enum class NavIcon { HOME, QUEUE, ADD, LIBRARY, SETTINGS }

/**
 * Patch 81: the navigation icons, drawn in code on a 24-unit grid and ALWAYS laid out in a square of [size] (24dp by default). The earlier
 * text glyphs (a house, a list, a gear) came from whatever font Windows picked for each character, so they differed in size from one
 * to the next; a drawing has one size by construction. Shapes follow the phone's: Material's house and play arrow, the queue's dots and lines.
 */
@Composable
fun NavGlyph(icon: NavIcon, tint: Color, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size)) {
        Canvas(Modifier.size(size)) { drawIcon(icon, tint) }
    }
}

private fun DrawScope.drawIcon(icon: NavIcon, tint: Color) {
    val u = this.size.width / 24f
    fun rect(x: Float, y: Float, w: Float, h: Float) = drawRect(tint, topLeft = Offset(x * u, y * u), size = Size(w * u, h * u))
    when (icon) {
        NavIcon.HOME -> {
            val pts = listOf(10f to 20f, 10f to 14f, 14f to 14f, 14f to 20f, 19f to 20f, 19f to 12f, 22f to 12f, 12f to 3f, 2f to 12f, 5f to 12f, 5f to 20f)
            drawPath(Path().apply {
                moveTo(pts[0].first * u, pts[0].second * u)
                for (p in pts.drop(1)) lineTo(p.first * u, p.second * u)
                close()
            }, tint)
        }
        NavIcon.QUEUE -> {
            for (y in listOf(6f, 11f, 16f)) {
                rect(4f, y, 2f, 2f)
                rect(8f, y, 12f, 2f)
            }
        }
        NavIcon.ADD -> {
            rect(5f, 11f, 14f, 2f)
            rect(11f, 5f, 2f, 14f)
        }
        NavIcon.LIBRARY -> {
            drawPath(Path().apply {
                moveTo(8f * u, 5f * u)
                lineTo(8f * u, 19f * u)
                lineTo(19f * u, 12f * u)
                close()
            }, tint)
        }
        NavIcon.SETTINGS -> {
            val c = Offset(12f * u, 12f * u)
            drawCircle(tint, radius = 5f * u, center = c, style = Stroke(width = 3.2f * u))
            for (i in 0 until 8) {
                rotate(degrees = i * 45f, pivot = c) {
                    drawRect(tint, topLeft = Offset(c.x - 1.5f * u, c.y - 9.5f * u), size = Size(3f * u, 3.6f * u))
                }
            }
        }
    }
}
