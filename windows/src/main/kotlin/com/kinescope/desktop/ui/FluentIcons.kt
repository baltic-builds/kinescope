package com.kinescope.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Patch 83: one family of icons in the style of Windows 11's Fluent icons: outlines of one weight (1.6 on a 24-unit grid), round caps and
 * joins. They are drawn in code (not the Segoe Fluent Icons font: a font glyph comes from whatever font Windows picks and the app already
 * had that trouble in patch 81), always in a square of the requested size, so every icon has the same size and weight by construction.
 */
enum class FluentIcon { HOME, QUEUE, ADD, LIBRARY, SETTINGS, PLAY, REFRESH, CHEVRON_DOWN, CHEVRON_UP, WARNING, INFO, CHECK, DOWNLOAD }

@Composable
fun FluentGlyph(icon: FluentIcon, tint: Color, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size)) {
        Canvas(Modifier.size(size)) { drawFluent(icon, tint) }
    }
}

private const val WEIGHT = 1.6f

private fun DrawScope.drawFluent(icon: FluentIcon, tint: Color) {
    val u = this.size.width / 24f
    val stroke = Stroke(width = WEIGHT * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
        drawLine(tint, Offset(x1 * u, y1 * u), Offset(x2 * u, y2 * u), strokeWidth = WEIGHT * u, cap = StrokeCap.Round)
    fun poly(vararg p: Pair<Float, Float>, closed: Boolean = false) {
        val path = Path().apply {
            moveTo(p[0].first * u, p[0].second * u)
            for (i in 1 until p.size) lineTo(p[i].first * u, p[i].second * u)
            if (closed) close()
        }
        drawPath(path, tint, style = stroke)
    }
    fun dot(x: Float, y: Float, r: Float) = drawCircle(tint, radius = r * u, center = Offset(x * u, y * u))
    fun ring(x: Float, y: Float, r: Float) = drawCircle(tint, radius = r * u, center = Offset(x * u, y * u), style = stroke)

    when (icon) {
        FluentIcon.HOME -> poly(
            4f to 11f, 12f to 4f, 20f to 11f, 20f to 20f, 14.5f to 20f, 14.5f to 14f, 9.5f to 14f, 9.5f to 20f, 4f to 20f,
            closed = true
        )
        FluentIcon.QUEUE -> for (y in listOf(7f, 12f, 17f)) {
            dot(5f, y, 1.1f)
            line(9f, y, 20f, y)
        }
        FluentIcon.ADD -> {
            line(12f, 5f, 12f, 19f)
            line(5f, 12f, 19f, 12f)
        }
        FluentIcon.LIBRARY -> {
            drawRoundRect(tint, topLeft = Offset(3.5f * u, 5.5f * u), size = Size(17f * u, 13f * u), cornerRadius = CornerRadius(3f * u), style = stroke)
            poly(10.2f to 9.4f, 15f to 12f, 10.2f to 14.6f, closed = true)
        }
        FluentIcon.SETTINGS -> {
            // Three sliders: a line broken around its knob.
            for ((y, cx) in listOf(7f to 15f, 12f to 9f, 17f to 16f)) {
                line(4f, y, cx - 2.6f, y)
                line(cx + 2.6f, y, 20f, y)
                ring(cx, y, 2.1f)
            }
        }
        FluentIcon.PLAY -> poly(8f to 5.5f, 18.5f to 12f, 8f to 18.5f, closed = true)
        FluentIcon.REFRESH -> {
            val start = 35f
            val sweep = 290f
            drawArc(tint, startAngle = start, sweepAngle = sweep, useCenter = false, topLeft = Offset(5f * u, 5f * u), size = Size(14f * u, 14f * u), style = stroke)
            // The arrowhead at the arc's end, pointing along its direction of travel (clockwise on the screen).
            val end = Math.toRadians((start + sweep).toDouble())
            val px = 12f + 7f * Math.cos(end).toFloat()
            val py = 12f + 7f * Math.sin(end).toFloat()
            val heading = end + Math.PI / 2
            for (side in listOf(-1.0, 1.0)) {
                val a = heading + Math.PI + side * Math.toRadians(38.0)
                line(px, py, px + 4.2f * Math.cos(a).toFloat(), py + 4.2f * Math.sin(a).toFloat())
            }
        }
        FluentIcon.CHEVRON_DOWN -> poly(6f to 9.5f, 12f to 15.5f, 18f to 9.5f)
        FluentIcon.CHEVRON_UP -> poly(6f to 14.5f, 12f to 8.5f, 18f to 14.5f)
        FluentIcon.WARNING -> {
            poly(12f to 4f, 21f to 19.5f, 3f to 19.5f, closed = true)
            line(12f, 10f, 12f, 14f)
            dot(12f, 16.7f, 1f)
        }
        FluentIcon.INFO -> {
            ring(12f, 12f, 8.5f)
            line(12f, 11f, 12f, 16.5f)
            dot(12f, 8f, 1f)
        }
        FluentIcon.CHECK -> poly(5f to 12.5f, 10f to 17.5f, 19f to 7.5f)
        FluentIcon.DOWNLOAD -> {
            line(12f, 4f, 12f, 15f)
            poly(7.5f to 10.5f, 12f to 15f, 16.5f to 10.5f)
            line(5f, 19.5f, 19f, 19.5f)
        }
    }
}
