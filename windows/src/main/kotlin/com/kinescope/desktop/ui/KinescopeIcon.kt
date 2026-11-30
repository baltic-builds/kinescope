package com.kinescope.desktop.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter

/**
 * Patch 81: the app icon of the Windows window and tray: the same retro television as the phone's launcher icon
 * (`ic_launcher_foreground.xml`, shapes copied point by point), on the same warm pale background, drawn in code. The `.ico` of the
 * program file and of the shortcuts (`windows/icons/kinescope.ico`) is rendered from the same shapes.
 */
object KinescopeIcon : Painter() {
    override val intrinsicSize: Size = Size(64f, 64f)

    // The 108-unit viewport of the Android vector, cropped to the television (x 26..82, y 28..84).
    private const val X0 = 26f
    private const val Y0 = 28f
    private const val SPAN = 56f

    override fun DrawScope.onDraw() {
        val k = size.width / SPAN
        fun p(x: Float, y: Float) = Offset((x - X0) * k, (y - Y0) * k)
        fun Path.quad(control: Offset, end: Offset) = quadraticTo(control.x, control.y, end.x, end.y)
        fun Path.moveTo(o: Offset) = moveTo(o.x, o.y)
        fun Path.lineTo(o: Offset) = lineTo(o.x, o.y)
        drawRoundRect(Color(0xFFFAF9F5), size = size, cornerRadius = CornerRadius(size.width * 0.22f))
        drawPath(Path().apply {
            moveTo(p(43f, 32f))
            lineTo(p(46f, 30f))
            lineTo(p(54f, 39f))
            lineTo(p(51f, 42f))
            close()
        }, Color(0xFF141413))
        drawPath(Path().apply {
            moveTo(p(65f, 30f))
            lineTo(p(68f, 32f))
            lineTo(p(57f, 42f))
            lineTo(p(54f, 39f))
            close()
        }, Color(0xFF141413))
        drawPath(Path().apply {
            moveTo(p(30f, 39f))
            quad(p(30f, 33f), p(36f, 33f))
            lineTo(p(72f, 33f))
            quad(p(78f, 33f), p(78f, 39f))
            lineTo(p(78f, 70f))
            quad(p(78f, 76f), p(72f, 76f))
            lineTo(p(36f, 76f))
            quad(p(30f, 76f), p(30f, 70f))
            close()
        }, Color(0xFFD97757))
        drawPath(Path().apply {
            moveTo(p(36f, 41f))
            quad(p(36f, 38f), p(39f, 38f))
            lineTo(p(64f, 38f))
            quad(p(67f, 38f), p(67f, 41f))
            lineTo(p(67f, 65f))
            quad(p(67f, 68f), p(64f, 68f))
            lineTo(p(39f, 68f))
            quad(p(36f, 68f), p(36f, 65f))
            close()
        }, Color(0xFFF3DDD2))
        drawPath(Path().apply {
            moveTo(p(39f, 41f))
            quad(p(39f, 40f), p(41f, 40f))
            lineTo(p(60f, 40f))
            lineTo(p(43f, 57f))
            lineTo(p(39f, 57f))
            close()
        }, Color(0x99FFFFFF))
        drawPath(Path().apply {
            moveTo(p(48f, 47f))
            lineTo(p(48f, 60f))
            lineTo(p(59f, 53.5f))
            close()
        }, Color(0xFF6B3520))
        drawCircle(Color(0xFF141413), radius = 2.5f * k, center = p(73.5f, 44f))
        drawCircle(Color(0xFF141413), radius = 2.5f * k, center = p(73.5f, 54f))
        drawPath(Path().apply {
            moveTo(p(38f, 76f))
            lineTo(p(45f, 76f))
            lineTo(p(43f, 82f))
            lineTo(p(36f, 82f))
            close()
        }, Color(0xFF141413))
        drawPath(Path().apply {
            moveTo(p(63f, 76f))
            lineTo(p(70f, 76f))
            lineTo(p(72f, 82f))
            lineTo(p(65f, 82f))
            close()
        }, Color(0xFF141413))
    }
}
