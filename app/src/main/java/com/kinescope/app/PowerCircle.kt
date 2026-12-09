package com.kinescope.app

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** The green of a running service (the same green as the heartbeat line of the card). */
private val OnGreen = Color(0xFF2E9E5B)

/**
 * Patch 90: the big round button at the top of the Home card, the power symbol on a circle (the Windows app has the same one). What a
 * tap does is decided by `dashPower`: the card's orange while access can be turned on, green with a slow glow while it is on, a turning
 * ring while busy, red when it failed.
 */
@Composable
internal fun PowerCircle(state: DashPowerState, description: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val fill: Color = when (state.look) {
        DashPower.IDLE -> scheme.primary
        DashPower.BUSY -> scheme.surfaceVariant
        DashPower.ON -> OnGreen
        DashPower.FAILED -> scheme.error
    }
    val glyph: Color = when (state.look) {
        DashPower.IDLE -> scheme.onPrimary
        DashPower.BUSY -> scheme.primary
        DashPower.ON -> Color.White
        DashPower.FAILED -> scheme.onError
    }
    val glow = if (state.look == DashPower.ON) {
        rememberInfiniteTransition(label = "power").animateFloat(
            initialValue = 0.12f,
            targetValue = 0.30f,
            animationSpec = infiniteRepeatable(tween(1800, easing = LinearOutSlowInEasing), RepeatMode.Reverse),
            label = "glow"
        ).value
    } else 0.14f
    val aura = if (state.look == DashPower.BUSY) scheme.primary else fill

    Box(Modifier.size(PowerAura), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) { drawCircle(aura.copy(alpha = glow), radius = size.minDimension / 2f) }
        if (state.look == DashPower.BUSY) {
            CircularProgressIndicator(Modifier.size(PowerCircleSize + 12.dp), color = scheme.primary, strokeWidth = 4.dp)
        }
        Box(
            Modifier.size(PowerCircleSize)
                .clip(CircleShape)
                .background(if (state.enabled) fill else fill.copy(alpha = 0.45f))
                .clickable(enabled = state.enabled, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = description },
            contentAlignment = Alignment.Center
        ) {
            Canvas(Modifier.size(PowerGlyphSize)) {
                val side = size.minDimension
                val stroke = side * 0.11f
                val inset = stroke / 2f + side * 0.08f
                val diameter = side - 2f * inset
                drawArc(
                    color = glyph,
                    startAngle = -60f,
                    sweepAngle = 300f,
                    useCenter = false,
                    topLeft = Offset(inset, inset + side * 0.04f),
                    size = Size(diameter, diameter),
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
                drawLine(
                    color = glyph,
                    start = Offset(side / 2f, stroke / 2f),
                    end = Offset(side / 2f, side * 0.50f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

private val PowerCircleSize = 128.dp
private val PowerAura = 164.dp
private val PowerGlyphSize = 56.dp
