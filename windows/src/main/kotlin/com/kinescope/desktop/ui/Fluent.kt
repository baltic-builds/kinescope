@file:OptIn(ExperimentalFoundationApi::class, ExperimentalTextApi::class)

package com.kinescope.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.SystemFont
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow

/**
 * Patch 83: the Windows 11 look of the desktop app, in one place. [FluentTokens] turns the colour numbers of `FluentSpec.kt` into Compose
 * colours for the current theme; the components below (toggle, buttons, icon button with a tooltip, card, accordion, status dot, page
 * column) are drawn by hand from foundation pieces so the sprint's exact sizes, radii, hover and press behaviour and the keyboard focus
 * ring hold in every one of them.
 *
 * Not done here: a real Mica backdrop. It needs a native call on the window (DwmSetWindowAttribute) and a transparent window surface; until
 * that is run on a Windows 11 machine the window uses the solid colour Windows itself falls back to ([FluentPalette.backdrop]).
 */
@Immutable
class FluentTokens(val palette: FluentPalette) {
    private fun c(v: Long) = Color(v)

    val dark get() = palette.dark
    val backdrop = c(palette.backdrop)
    val cardFill = c(palette.cardFill)
    val cardStroke = c(palette.cardStroke)
    val text = c(palette.text)
    val textSecondary = c(palette.textSecondary)
    val accent = c(palette.accent)
    val accentHover = c(lighten(palette.accent, palette.accentHoverDelta))
    val onAccent = c(palette.onAccent)
    val toggleOffTrack = c(palette.toggleOffTrack)
    val toggleOffKnob = c(palette.toggleOffKnob)
    val toggleOnKnob = c(palette.toggleOnKnob)
    val navPill = c(palette.navPill)
    val controlFill = c(palette.controlFill)
    val controlHover = c(palette.controlHover)
    val controlStroke = c(palette.controlStroke)
    val dotOff = c(palette.dotOff)
    val dotOk = c(palette.dotOk)
    val dotWarn = c(palette.dotWarn)
    val dotBad = c(palette.dotBad)

    /** The card as one opaque colour, for the Material pieces (menus, dialogs) that draw their own surface. */
    val cardSolid = c(compositeOver(palette.backdrop, palette.cardFill))
}

val FluentDarkTokens = FluentTokens(FluentPalettes.DARK)
val FluentLightTokens = FluentTokens(FluentPalettes.LIGHT)

val LocalFluentTokens = staticCompositionLocalOf { FluentDarkTokens }

object Fluent {
    val tokens: FluentTokens
        @Composable get() = LocalFluentTokens.current
}

/** The phone's Material scheme with the surfaces, the accent and the outlines of the Fluent palette, so the Material leftovers (menus, dialogs, text fields) do not show a different gray. */
fun fluentColorScheme(base: ColorScheme, t: FluentTokens): ColorScheme {
    val menu = Color(lighten(compositeOver(t.palette.backdrop, t.palette.cardFill), 0.03))
    return base.copy(
        primary = t.accent,
        onPrimary = t.onAccent,
        primaryContainer = Color(compositeOver(t.palette.backdrop, t.palette.navPill)),
        onPrimaryContainer = t.text,
        background = t.backdrop,
        onBackground = t.text,
        surface = t.backdrop,
        onSurface = t.text,
        surfaceVariant = Color(compositeOver(t.palette.backdrop, t.palette.controlHover)),
        onSurfaceVariant = t.textSecondary,
        outline = t.dotOff,
        outlineVariant = Color(compositeOver(t.palette.backdrop, t.palette.cardStroke)),
        surfaceContainerLowest = t.backdrop,
        surfaceContainerLow = t.cardSolid,
        surfaceContainer = t.cardSolid,
        surfaceContainerHigh = menu,
        surfaceContainerHighest = Color(lighten(menu.toArgbLong(), 0.03))
    )
}

private fun Color.toArgbLong(): Long =
    (Math.round(alpha * 255).toLong() shl 24) or (Math.round(red * 255).toLong() shl 16) or (Math.round(green * 255).toLong() shl 8) or Math.round(blue * 255).toLong()

/** Segoe UI Variable (the text cut) on Windows 11, Segoe UI elsewhere; falls back to the platform default if neither resolves. */
fun fluentFontFamily(name: String = uiFontName(windowsFontsDir())): FontFamily = FontFamily(
    SystemFont(name, FontWeight.Normal),
    SystemFont(name, FontWeight.Medium),
    SystemFont(name, FontWeight.SemiBold),
    SystemFont(name, FontWeight.Bold)
)

/** The type scale of the sprint: H1 28 SemiBold (headlineLarge), body 14 (bodyLarge and bodyMedium), secondary 12 (bodySmall, labels). */
fun fluentTypography(base: Typography): Typography {
    val body = fluentFontFamily()
    val display = fluentFontFamily(displayFontName(windowsFontsDir()))
    return base.copy(
        displayLarge = base.displayLarge.copy(fontFamily = display),
        displayMedium = base.displayMedium.copy(fontFamily = display),
        displaySmall = base.displaySmall.copy(fontFamily = display),
        headlineLarge = base.headlineLarge.copy(fontFamily = display, fontSize = FluentType.H1_SP.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold),
        headlineMedium = base.headlineMedium.copy(fontFamily = display),
        headlineSmall = base.headlineSmall.copy(fontFamily = display),
        titleLarge = base.titleLarge.copy(fontFamily = body),
        titleMedium = base.titleMedium.copy(fontFamily = body, fontSize = 16.sp, lineHeight = 22.sp),
        titleSmall = base.titleSmall.copy(fontFamily = body),
        bodyLarge = base.bodyLarge.copy(fontFamily = body, fontSize = FluentType.BODY_SP.sp, lineHeight = (FluentType.BODY_SP * FluentType.BODY_LINE_HEIGHT).sp),
        bodyMedium = base.bodyMedium.copy(fontFamily = body, fontSize = FluentType.BODY_SP.sp, lineHeight = (FluentType.BODY_SP * FluentType.BODY_LINE_HEIGHT).sp),
        bodySmall = base.bodySmall.copy(fontFamily = body, fontSize = FluentType.SECONDARY_SP.sp, lineHeight = 18.sp),
        labelLarge = base.labelLarge.copy(fontFamily = body, fontSize = FluentType.BODY_SP.sp),
        labelMedium = base.labelMedium.copy(fontFamily = body, fontSize = FluentType.SECONDARY_SP.sp),
        labelSmall = base.labelSmall.copy(fontFamily = body)
    )
}

val FluentEasing = CubicBezierEasing(FluentToggleSpec.EASING[0], FluentToggleSpec.EASING[1], FluentToggleSpec.EASING[2], FluentToggleSpec.EASING[3])

// ---- keyboard focus --------------------------------------------------------------------------------------------------------

/**
 * A 2dp accent outline 2dp outside the element, drawn while [source] holds keyboard focus. Put it BEFORE `clip` in a modifier chain so the
 * outline, which lies outside the bounds, is not clipped away. Every interactive piece below uses it.
 */
@Composable
fun Modifier.fluentFocusRing(source: InteractionSource, cornerRadius: Dp): Modifier {
    val focused by source.collectIsFocusedAsState()
    val color = Fluent.tokens.accent
    return this.drawWithContent {
        drawContent()
        if (focused) {
            val stroke = 2.dp.toPx()
            val gap = 2.dp.toPx()
            val grow = gap + stroke / 2f
            drawRoundRect(
                color = color,
                topLeft = Offset(-grow, -grow),
                size = Size(size.width + 2 * grow, size.height + 2 * grow),
                cornerRadius = CornerRadius(cornerRadius.toPx() + grow),
                style = Stroke(width = stroke)
            )
        }
    }
}

// ---- toggle ----------------------------------------------------------------------------------------------------------------

/** The one toggle of the app: 44x24, 12dp radius, 16dp knob inset 4dp, orange with a white knob when on, gray when off, 180ms. */
@Composable
fun FluentToggle(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, enabled: Boolean = true) {
    val t = Fluent.tokens
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val spec = fluentTween<Color>(FluentToggleSpec.DURATION_MS, FluentEasing)
    val track by animateColorAsState(if (checked) (if (hovered && enabled) t.accentHover else t.accent) else t.toggleOffTrack, spec, label = "track")
    val knob by animateColorAsState(if (checked) t.toggleOnKnob else t.toggleOffKnob, spec, label = "knob")
    val x by animateDpAsState(
        if (checked) FluentToggleSpec.KNOB_ON_X.dp else FluentToggleSpec.INSET.dp,
        fluentTween(FluentToggleSpec.DURATION_MS, FluentEasing),
        label = "knobX"
    )
    val shape = RoundedCornerShape(FluentToggleSpec.RADIUS.dp)
    Box(
        Modifier
            .alpha(if (enabled) 1f else 0.5f)
            .fluentFocusRing(source, FluentToggleSpec.RADIUS.dp)
            .size(FluentToggleSpec.WIDTH.dp, FluentToggleSpec.HEIGHT.dp)
            .clip(shape)
            .background(track)
            .hoverable(source, enabled)
            .then(
                if (onCheckedChange != null) {
                    Modifier.toggleable(
                        value = checked,
                        interactionSource = source,
                        indication = null,
                        enabled = enabled,
                        role = Role.Switch,
                        onValueChange = onCheckedChange
                    )
                } else Modifier
            )
    ) {
        Box(Modifier.offset(x = x, y = FluentToggleSpec.INSET.dp).size(FluentToggleSpec.KNOB.dp).clip(CircleShape).background(knob))
    }
}

// ---- buttons ---------------------------------------------------------------------------------------------------------------

private enum class ButtonKind { PRIMARY, SECONDARY, SUBTLE }

@Composable
private fun FluentButtonBase(
    kind: ButtonKind,
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    large: Boolean,
    content: @Composable RowScope.() -> Unit
) {
    val t = Fluent.tokens
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val shape = RoundedCornerShape(FluentSpacing.BUTTON_RADIUS.dp)
    val resting = when (kind) {
        ButtonKind.PRIMARY -> t.accent
        ButtonKind.SECONDARY -> t.controlFill
        ButtonKind.SUBTLE -> Color.Transparent
    }
    val raised = when (kind) {
        ButtonKind.PRIMARY -> t.accentHover
        ButtonKind.SECONDARY -> t.controlHover
        ButtonKind.SUBTLE -> t.controlFill
    }
    val bg by animateColorAsState(if (enabled && (hovered || pressed)) raised else resting, fluentTween(FluentMotion.HOVER_MS), label = "bg")
    val scale by animateFloatAsState(if (enabled && pressed) FluentMotion.PRESS_SCALE else 1f, fluentTween(FluentMotion.HOVER_MS), label = "scale")
    val content0 = if (kind == ButtonKind.PRIMARY) t.onAccent else t.text
    Row(
        modifier
            .alpha(if (enabled) 1f else 0.45f)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .fluentFocusRing(source, FluentSpacing.BUTTON_RADIUS.dp)
            .height((if (large) FluentSpacing.BUTTON_HEIGHT_LARGE else FluentSpacing.BUTTON_HEIGHT).dp)
            .clip(shape)
            .background(bg)
            .then(if (kind == ButtonKind.SECONDARY) Modifier.border(1.dp, t.controlStroke, shape) else Modifier)
            .hoverable(source, enabled)
            .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = (if (large) FluentSpacing.CTA_PADDING else 16).dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        CompositionLocalProvider(LocalContentColor provides content0) {
            ProvideTextStyle(MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium)) { content() }
        }
    }
}

/** A solid accent button: no gradient, 8dp radius, 40dp high (44dp when [large]); the label is as wide as it is, never full width. */
@Composable
fun PrimaryButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, large: Boolean = false, content: @Composable RowScope.() -> Unit) =
    FluentButtonBase(ButtonKind.PRIMARY, onClick, modifier, enabled, large, content)

@Composable
fun SecondaryButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    FluentButtonBase(ButtonKind.SECONDARY, onClick, modifier, enabled, false, content)

@Composable
fun SubtleButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    FluentButtonBase(ButtonKind.SUBTLE, onClick, modifier, enabled, false, content)

/** A 40dp square icon button with a hover tooltip (and the same text as its accessible name). */
@Composable
fun FluentIconButton(icon: FluentIcon, tooltip: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val t = Fluent.tokens
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val shape = RoundedCornerShape(FluentSpacing.BUTTON_RADIUS.dp)
    val bg by animateColorAsState(if (enabled && (hovered || pressed)) t.controlHover else Color.Transparent, fluentTween(FluentMotion.HOVER_MS), label = "iconBg")
    val scale by animateFloatAsState(if (enabled && pressed) FluentMotion.PRESS_SCALE else 1f, fluentTween(FluentMotion.HOVER_MS), label = "iconScale")
    TooltipArea(
        tooltip = {
            Box(
                Modifier.clip(RoundedCornerShape(4.dp)).background(t.cardSolid).border(1.dp, t.cardStroke, RoundedCornerShape(4.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) { Text(tooltip, style = MaterialTheme.typography.bodySmall, color = t.text) }
        },
        delayMillis = 400,
        modifier = modifier
    ) {
        Box(
            Modifier
                .alpha(if (enabled) 1f else 0.45f)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .fluentFocusRing(source, FluentSpacing.BUTTON_RADIUS.dp)
                .size(FluentSpacing.BUTTON_HEIGHT.dp)
                .clip(shape)
                .background(bg)
                .hoverable(source, enabled)
                .semantics { contentDescription = tooltip }
                .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center
        ) { FluentGlyph(icon, tint = t.text, size = 20.dp) }
    }
}

// ---- surfaces and layout ---------------------------------------------------------------------------------------------------

/** A card: 8dp radius, a few percent of white over the backdrop, a 1px hairline, 24dp inside, 16dp between its children. */
@Composable
fun FluentCard(modifier: Modifier = Modifier, padding: Dp = FluentSpacing.CARD_PADDING.dp, content: @Composable ColumnScope.() -> Unit) {
    val t = Fluent.tokens
    val shape = RoundedCornerShape(FluentSpacing.CARD_RADIUS.dp)
    Column(
        modifier.fillMaxWidth().clip(shape).background(t.cardFill).border(1.dp, t.cardStroke, shape).padding(padding),
        verticalArrangement = Arrangement.spacedBy(FluentSpacing.CARD_GAP.dp),
        content = content
    )
}

/**
 * Every screen's page: content starts 32dp from the top and left, is at most 760dp wide, and its cards are 16dp apart. [scroll] false is
 * for a screen with a list that scrolls by itself (it gets the remaining height).
 */
@Composable
fun PageColumn(scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val p = FluentSpacing.PAGE_OFFSET.dp
    Box(Modifier.fillMaxSize()) {
        val base = Modifier.align(Alignment.TopStart).widthIn(max = FluentSpacing.CONTENT_MAX_WIDTH.dp).fillMaxWidth()
        Column(
            (if (scroll) base.verticalScroll(rememberScrollState()) else base.fillMaxHeight()).padding(start = p, top = p, end = p, bottom = p),
            verticalArrangement = Arrangement.spacedBy(FluentSpacing.CARD_GAP.dp),
            content = content
        )
    }
}

/** The one H1 of a screen (28sp SemiBold) with an optional line under it. */
@Composable
fun PageHeader(title: String, modifier: Modifier = Modifier, below: (@Composable () -> Unit)? = null) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.headlineLarge, color = Fluent.tokens.text)
        below?.invoke()
    }
}

/** The secondary-text style: 12sp or 14sp in the secondary colour. */
@Composable
fun secondaryStyle(size: Int = FluentType.SECONDARY_SP): TextStyle =
    MaterialTheme.typography.bodySmall.copy(fontSize = size.sp, lineHeight = (size * FluentType.BODY_LINE_HEIGHT).sp, color = Fluent.tokens.textSecondary)

/** A dot: a still, soft ring around it while [pulsing] (patch 94: nothing animates any more, an endless animation costs an old computer constantly). */
@Composable
fun StatusDot(color: Color, pulsing: Boolean, dotSize: Dp = 10.dp) {
    Canvas(Modifier.size(dotSize * 2)) {
        val c = center
        val core = dotSize.toPx() / 2f
        if (pulsing) drawCircle(color.copy(alpha = 0.25f), radius = core * 1.8f, center = c)
        drawCircle(color, radius = core, center = c)
    }
}

/**
 * Patch 94: how a change is animated. With "Simple graphics" on (Settings -> Application) a change is instant; otherwise it is the usual
 * short fade. Read while composing, so the switch needs no restart for this part.
 */
fun <T> fluentTween(durationMs: Int, easing: Easing = FastOutSlowInEasing): FiniteAnimationSpec<T> =
    if (UiState.simpleGraphics) snap() else tween(durationMs, easing = easing)

/** Patch 94: a body that opens and closes: it slides and fades, or, with "Simple graphics", simply appears. */
@Composable
fun FluentReveal(visible: Boolean, content: @Composable () -> Unit) {
    if (UiState.simpleGraphics) {
        if (visible) content()
    } else {
        AnimatedVisibility(visible = visible) { content() }
    }
}

/** Counts 0 until [steps] once every [stepMs]; read it only while drawing, so a step redraws the sign and recomposes nothing. */
@Composable
private fun rememberSteps(stepMs: Long, steps: Int): State<Int> {
    val step = remember { mutableStateOf(0) }
    LaunchedEffect(stepMs, steps) {
        while (true) {
            awaitVisibleFrame001(stepMs)
            step.value = (step.value + 1) % steps
        }
    }
    return step
}

/** Patch 94: the "busy" ring: twelve arcs, the bright head moves one arc every `FluentMotion.RING_STEP_MS` (about eight redraws a second). */
@Composable
fun FluentBusyRing(color: Color, ringSize: Dp, strokeWidth: Dp = 4.dp) {
    val step = rememberSteps(FluentMotion.RING_STEP_MS, FluentRing.SEGMENTS)
    Canvas(Modifier.size(ringSize)) {
        val stroke = strokeWidth.toPx()
        val diameter = size.minDimension - stroke
        val sweep = 360f / FluentRing.SEGMENTS
        val head = step.value
        for (i in 0 until FluentRing.SEGMENTS) {
            drawArc(
                color = color.copy(alpha = FluentRing.alpha(i, head)),
                startAngle = -90f + i * sweep + 2f,
                sweepAngle = sweep - 4f,
                useCenter = false,
                topLeft = Offset(stroke / 2f, stroke / 2f),
                size = Size(diameter, diameter),
                style = Stroke(width = stroke)
            )
        }
    }
}

/** Patch 94: a progress bar: [fraction] 0..1, or a short block that moves in steps when the progress is unknown (`null`). */
@Composable
fun FluentProgress(fraction: Float?, modifier: Modifier = Modifier.fillMaxWidth()) {
    val t = Fluent.tokens
    val step = if (fraction == null) rememberSteps(FluentMotion.RING_STEP_MS, FluentBar.STEPS) else null
    Canvas(modifier.height(4.dp).clip(RoundedCornerShape(2.dp))) {
        drawRect(t.toggleOffTrack)
        val (from, to) = if (fraction != null) 0f to fraction.coerceIn(0f, 1f) else FluentBar.block(step?.value ?: 0)
        drawRect(t.accent, topLeft = Offset(size.width * from, 0f), size = Size(size.width * (to - from), size.height))
    }
}

/** Patch 94: collects a flow that changes many times a second (download progress) at most every [periodMs]; the latest value always arrives. */
@Composable
fun <T> StateFlow<T>.collectThrottled(periodMs: Long = FluentMotion.DATA_REFRESH_MS): State<T> {
    val flow = this
    return produceState(flow.value, flow) {
        flow.collect { next ->
            this.value = next
            delay(periodMs)
        }
    }
}

/** A card whose body opens and closes; closed whenever the screen is created. */
@Composable
fun FluentAccordion(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val t = Fluent.tokens
    var open by remember { mutableStateOf(false) }
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    FluentCard(modifier) {
        val shape = RoundedCornerShape(6.dp)
        Row(
            Modifier.fillMaxWidth()
                .fluentFocusRing(source, 6.dp)
                .clip(shape)
                .background(if (hovered) t.controlFill else Color.Transparent)
                .hoverable(source)
                .clickable(interactionSource = source, indication = null, role = Role.Button) { open = !open }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = t.text, modifier = Modifier.weight(1f))
            FluentGlyph(if (open) FluentIcon.CHEVRON_UP else FluentIcon.CHEVRON_DOWN, tint = t.textSecondary, size = 20.dp)
        }
        FluentReveal(open) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        }
    }
}

/** An accordion row: a 24dp icon and a 14sp text at 1.5 line height. */
@Composable
fun FluentBulletRow(icon: FluentIcon, text: String) {
    val t = Fluent.tokens
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        FluentGlyph(icon, tint = t.textSecondary, size = 24.dp)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = t.text)
    }
}

/**
 * Kinescope 001: stop advancing decorative busy clocks in the tray or
 * while all native frames are minimised. Network work remains independent.
 *
 * Visibility is sampled only by an already running busy indicator. There is
 * no permanent polling job when the interface is idle.
 */
private suspend fun awaitVisibleFrame001(stepMs: Long) {
    kotlinx.coroutines.delay(stepMs.coerceAtLeast(16L))

    while (!desktopHasVisibleFrame001()) {
        kotlinx.coroutines.delay(750L)
    }
}

private fun desktopHasVisibleFrame001(): Boolean {
    return try {
        val frames = java.awt.Frame.getFrames()

        // Do not block startup or a non-AWT test environment.
        if (frames.isEmpty()) {
            true
        } else {
            frames.any { frame ->
                frame.isShowing &&
                    (frame.extendedState and java.awt.Frame.ICONIFIED) == 0
            }
        }
    } catch (_: java.awt.HeadlessException) {
        true
    } catch (_: SecurityException) {
        true
    }
}
