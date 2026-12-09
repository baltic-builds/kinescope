package com.kinescope.desktop.ui

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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

/**
 * Patch 90: the big round button at the top of Home (the power symbol on a circle). What a tap does is decided by `powerTap`, how the
 * circle looks by `powerLook`: the accent while it can be turned on, green with a slow glow while on, a turning ring while busy, red
 * when it failed. One control, one meaning: the same circle turns YouTube access on, off, stops a check, or tries again.
 */
@Composable
fun PowerButton(look: PowerLook, description: String, enabled: Boolean, onClick: () -> Unit) {
    val t = Fluent.tokens
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val fill: Color = when (look) {
        PowerLook.IDLE -> t.accent
        PowerLook.BUSY -> t.controlFill
        PowerLook.ON -> t.dotOk
        PowerLook.FAILED -> t.dotBad
    }
    val glyph: Color = when (look) {
        PowerLook.BUSY -> t.accent
        PowerLook.FAILED -> Color.White
        else -> t.onAccent
    }
    val glow = if (look == PowerLook.ON) {
        rememberInfiniteTransition(label = "power").animateFloat(
            initialValue = 0.12f,
            targetValue = 0.30f,
            animationSpec = infiniteRepeatable(tween(1800, easing = LinearOutSlowInEasing), RepeatMode.Reverse),
            label = "glow"
        ).value
    } else 0.14f
    val auraColor = if (look == PowerLook.BUSY) t.accent else fill
    val auraAlpha = if (hovered && enabled && look != PowerLook.ON) glow + 0.10f else glow

    Box(Modifier.size(AURA_SIZE), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(auraColor.copy(alpha = auraAlpha), radius = size.minDimension / 2f)
        }
        if (look == PowerLook.BUSY) {
            CircularProgressIndicator(Modifier.size(CIRCLE_SIZE + 12.dp), color = t.accent, strokeWidth = 4.dp)
        }
        Box(
            Modifier.size(CIRCLE_SIZE)
                .fluentFocusRing(source, CIRCLE_SIZE / 2)
                .clip(CircleShape)
                .background(fill)
                .hoverable(source, enabled)
                .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = description },
            contentAlignment = Alignment.Center
        ) {
            PowerGlyph(glyph)
        }
    }
}

/** The power symbol: an open ring with a short bar through its gap. */
@Composable
private fun PowerGlyph(color: Color) {
    Canvas(Modifier.size(GLYPH_SIZE)) {
        val side = size.minDimension
        val stroke = side * 0.11f
        val inset = stroke / 2f + side * 0.08f
        val diameter = side - 2f * inset
        drawArc(
            color = color,
            startAngle = -60f,
            sweepAngle = 300f,
            useCenter = false,
            topLeft = Offset(inset, inset + side * 0.04f),
            size = Size(diameter, diameter),
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
        drawLine(
            color = color,
            start = Offset(side / 2f, stroke / 2f),
            end = Offset(side / 2f, side * 0.50f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}

private val CIRCLE_SIZE = 132.dp
private val AURA_SIZE = 176.dp
private val GLYPH_SIZE = 60.dp
