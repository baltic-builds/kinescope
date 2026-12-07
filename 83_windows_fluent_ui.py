#!/usr/bin/env python3
"""Patch 83 -- Windows app: the Fluent / Windows 11 interface sprint (Home first, then every tab).

WHAT
  * Home: one H1 ("YouTube Bypass") with ONE status row under it (dot + one line: gray off, green pulsing active, yellow searching/starting,
    red all-strategies-failed). The main card offers one action for the state, decided by the pure `homeModel` (tested): Enable Route when
    off, "Find a way and enable" on a fresh install, Watch YouTube (icon + label, content width, at most 60% of the card) only while the
    route is up, nothing but Stop while a check or a start runs, and a friendly "can't get through" panel (try again / copy report / logs)
    when nothing worked. The strategy card is one line ("Veresk - stable - 120 ms - Change") that opens into the rated list; Refresh is an
    icon button with a tooltip beside it. "How it works" is an accordion, closed on every start.
  * One toggle (44x24, 12px radius, 16px knob inset 4px, 180 ms cubic-bezier(0.4,0,0.2,1)), solid buttons (8px radius, 40/44 px, hover +4%
    lightness in 100 ms, press scale 0.98, no gradients), a 2px accent focus ring offset 2px on every interactive piece, outline icons of
    one weight, a flat navigation rail (40px icon slot, 12sp label, orange icon on a pill, no brown circle, "+" the same size as the rest),
    cards with 8px radius and a white veil with a hairline, a 4px grid, content 32px from the top-left and at most 760px wide, Segoe UI
    Variable, H1 28 / body 14 / secondary 12.
  * The same cards, buttons, toggle, page column and H1 on Queue, Library, Logs and Settings.
  * Core: `BypassManager.setUpAndEnable()` (check, then enable), `strategyRows()` (name, rating, handshake ms), `SearchState.failed`.

WHY these choices (so a later reader does not undo them):
  * The Windows palette is separate from the phone's Material schemes; `ThemeParityTest` keeps pinning the phone's schemes. Material leftovers
    (menus, dialogs, text fields) get the Fluent grays through `fluentColorScheme`.
  * White on the sprint's orange #FF6B35 is 2.8:1; the dark theme's button label is near-black (6.1:1). In the light theme the accent is the
    phone's #C74B12 and its hover goes 4% DARKER (a lighter orange drops white text under 4.5:1). `FluentSpecTest` checks every pair.
  * No Route toggle on Home any more: "Enable Route" / "Turn off route" are the same action and two controls for it contradicted each other.
  * Watch YouTube is shown only while the route is up and always opens the window; the setting "open a browser window" now means "when the
    route is enabled".
  * Not done: a real Mica backdrop (needs DwmSetWindowAttribute on the native window and a transparent surface, not provable without a
    Windows 11 machine): the window uses the solid colour Windows itself falls back to. Recorded in ROADMAP.md.

HOW it stays safe to re-run: new files are written only when absent (a different existing file stops the patch); files shipped by earlier
patches are replaced only when their hash equals the expected old version (or already equals the new one); every other edit is an exact-match
guarded replacement with a marker that only the replacement contains. Run it twice or three times: the second run changes nothing.
"""
import hashlib
import os
import re
import sys

ROOT = os.getcwd()


def norm(text):
    return text.replace("\r\n", "\n").rstrip() + "\n"


def sha(text):
    return hashlib.sha256(norm(text).encode("utf-8")).hexdigest()[:16]


def path(rel):
    return os.path.join(ROOT, rel)


def read(rel):
    with open(path(rel), encoding="utf-8", newline="") as f:
        return f.read()


def write(rel, text):
    os.makedirs(os.path.dirname(path(rel)), exist_ok=True)
    with open(path(rel), "w", encoding="utf-8", newline="\n") as f:
        f.write(text)


def die(msg):
    sys.exit("PATCH 83 STOPPED: " + msg)


def new_file(rel, text):
    if os.path.exists(path(rel)):
        if sha(read(rel)) == sha(text):
            print("  = " + rel + " (already there)")
            return
        die(rel + " exists and differs from what this patch ships; not overwriting it")
    write(rel, norm(text))
    print("  + " + rel)


def rewrite(rel, old_hash, text):
    """Replace a file shipped by an earlier patch: only when it is exactly the expected old version (or already the new one)."""
    if not os.path.exists(path(rel)):
        die(rel + " is missing")
    have = sha(read(rel))
    if have == sha(text):
        print("  = " + rel + " (already new)")
    elif have == old_hash:
        write(rel, norm(text))
        print("  ~ " + rel)
    else:
        die(rel + " is neither the expected old version (" + old_hash + ") nor the new one; it was edited by hand. Send it and I will merge.")


def edit(rel, old, new, marker):
    """One exact-match replacement. [marker] occurs in [new] and nowhere in the old file, so 'already applied' is never a false positive."""
    text = read(rel)
    if marker in text:
        print("  = " + rel + " [" + marker[:40] + "] (already applied)")
        return
    if text.count(old) != 1:
        die(rel + ": anchor found " + str(text.count(old)) + " times (need exactly 1): " + old[:70].replace("\n", "\\n"))
    write(rel, text.replace(old, new))
    print("  ~ " + rel + " [" + marker[:40] + "]")

UI = "windows/src/main/kotlin/com/kinescope/desktop/ui/"
CORE = "windows/src/main/kotlin/com/kinescope/desktop/core/"
TESTS = "windows/src/test/kotlin/com/kinescope/desktop/"

NEW_FLUENTSPEC_KT = r'''package com.kinescope.desktop.ui

import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * Patch 83: the numbers of the Windows 11 look, as plain data with no Compose in it, so the rules (the 4px grid, the colours and their
 * contrast, the Home screen's states) are unit-tested in `FluentSpecTest` and `Fluent.kt` only draws what is decided here.
 *
 * Colours are 0xAARRGGBB longs. The Windows palette is deliberately separate from the phone's Material schemes (`ThemeParityTest` keeps
 * pinning those): the phone keeps its look, the PC wears Fluent grays with the brand orange.
 */
object FluentSpacing {
    /** The grid is 4: every step below is a multiple of it. */
    const val BASE = 4
    val STEPS = listOf(8, 12, 16, 24, 32, 48)
    const val CARD_PADDING = 24
    const val CARD_GAP = 16
    const val PAGE_OFFSET = 32
    const val CONTENT_MAX_WIDTH = 760
    const val CARD_RADIUS = 8
    const val BUTTON_RADIUS = 8
    const val BUTTON_HEIGHT = 40
    const val BUTTON_HEIGHT_LARGE = 44

    /** The Watch YouTube / Enable Route button never takes more than this share of its card. */
    const val CTA_MAX_WIDTH_SHARE = 0.6f
    const val CTA_PADDING = 24
}

object FluentToggleSpec {
    const val WIDTH = 44
    const val HEIGHT = 24
    const val RADIUS = 12
    const val KNOB = 16
    const val INSET = 4
    const val DURATION_MS = 180
    val EASING = floatArrayOf(0.4f, 0f, 0.2f, 1f)

    /** The knob's left edge when the toggle is on. */
    const val KNOB_ON_X = WIDTH - KNOB - INSET
}

object FluentMotion {
    const val HOVER_MS = 100
    const val PRESS_SCALE = 0.98f

    /** A hovered accent control is this much lighter (HSL lightness). */
    const val HOVER_LIGHTEN = 0.04
}

object FluentType {
    const val H1_SP = 28
    const val BODY_SP = 14
    const val SECONDARY_SP = 12
    const val BODY_LINE_HEIGHT = 1.5f
    const val MIN_SECONDARY_CONTRAST = 4.5
}

/** One theme's colours. `cardFill` and `cardStroke` carry their own alpha (a white veil over the backdrop in the dark theme). */
data class FluentPalette(
    val dark: Boolean,
    /** What Mica falls back to (Windows 11's own solid base layer) until a real backdrop is wired in. */
    val backdrop: Long,
    val cardFill: Long,
    val cardStroke: Long,
    val text: Long,
    val textSecondary: Long,
    val accent: Long,
    val onAccent: Long,
    /** HSL lightness added to the accent on hover: +0.04 on the dark theme (the sprint's rule); the light theme goes darker, because a lighter orange drops white text below 4.5:1. */
    val accentHoverDelta: Double,
    val toggleOffTrack: Long,
    val toggleOffKnob: Long,
    val toggleOnKnob: Long,
    val navPill: Long,
    val controlFill: Long,
    val controlHover: Long,
    val controlStroke: Long,
    val dotOff: Long,
    val dotOk: Long,
    val dotWarn: Long,
    val dotBad: Long
)

object FluentPalettes {
    val DARK = FluentPalette(
        dark = true,
        backdrop = 0xFF202020,
        cardFill = 0x0DFFFFFF, // white 5%
        cardStroke = 0x14FFFFFF, // white 8%
        text = 0xFFFFFFFF,
        textSecondary = 0xFFA0A0A0,
        accent = 0xFFFF6B35,
        // White on #FF6B35 is 2.8:1 (fails 4.5:1); the near-black label is 6.1:1.
        onAccent = 0xFF1A1A1A,
        accentHoverDelta = FluentMotion.HOVER_LIGHTEN,
        toggleOffTrack = 0xFF3B3B3B,
        toggleOffKnob = 0xFF9A9A9A,
        toggleOnKnob = 0xFFFFFFFF,
        navPill = 0x29FF6B35, // accent 16%
        controlFill = 0x0FFFFFFF, // white 6%
        controlHover = 0x17FFFFFF, // white 9%
        controlStroke = 0x14FFFFFF,
        dotOff = 0xFF8A8A8A,
        dotOk = 0xFF6CCB5F,
        dotWarn = 0xFFFCE100,
        dotBad = 0xFFFF99A4
    )

    val LIGHT = FluentPalette(
        dark = false,
        backdrop = 0xFFF3F3F3,
        cardFill = 0xB3FFFFFF, // white 70%
        cardStroke = 0x14000000, // black 8%
        text = 0xFF1A1A1A,
        textSecondary = 0xFF5E5E5E,
        // The phone's light primary: white on it is 4.7:1.
        accent = 0xFFC74B12,
        onAccent = 0xFFFFFFFF,
        accentHoverDelta = -FluentMotion.HOVER_LIGHTEN,
        toggleOffTrack = 0xFFC8C8C8,
        toggleOffKnob = 0xFF5E5E5E,
        toggleOnKnob = 0xFFFFFFFF,
        navPill = 0x29C74B12,
        controlFill = 0x0A000000,
        controlHover = 0x14000000,
        controlStroke = 0x14000000,
        dotOff = 0xFF8A8A8A,
        dotOk = 0xFF0F7B0F,
        dotWarn = 0xFF9D5D00,
        dotBad = 0xFFC42B1C
    )
}

// ---- colour maths ------------------------------------------------------------------------------------------------------------

private fun channel(argb: Long, shift: Int): Int = ((argb shr shift) and 0xFF).toInt()

fun alphaOf(argb: Long): Int = channel(argb, 24)

/** [fg] (with its own alpha) laid over the opaque [bg]; the result is opaque. */
fun compositeOver(bg: Long, fg: Long): Long {
    val a = alphaOf(fg) / 255.0
    fun mix(shift: Int) = Math.round(channel(bg, shift) * (1 - a) + channel(fg, shift) * a).toInt()
    return 0xFF000000L or (mix(16).toLong() shl 16) or (mix(8).toLong() shl 8) or mix(0).toLong()
}

private fun linear(c: Int): Double {
    val s = c / 255.0
    return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
}

fun relativeLuminance(argb: Long): Double =
    0.2126 * linear(channel(argb, 16)) + 0.7152 * linear(channel(argb, 8)) + 0.0722 * linear(channel(argb, 0))

/** WCAG contrast ratio of two opaque colours, 1.0 to 21.0. */
fun contrastRatio(a: Long, b: Long): Double {
    val la = relativeLuminance(a)
    val lb = relativeLuminance(b)
    return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
}

/** [argb] with its HSL lightness raised by [delta] (0.04 = 4 points), alpha kept. */
fun lighten(argb: Long, delta: Double): Long {
    val r = channel(argb, 16) / 255.0
    val g = channel(argb, 8) / 255.0
    val b = channel(argb, 0) / 255.0
    val hi = max(r, max(g, b))
    val lo = min(r, min(g, b))
    val l = (hi + lo) / 2
    val d = hi - lo
    val s = if (d == 0.0) 0.0 else d / (1 - Math.abs(2 * l - 1))
    val h = when {
        d == 0.0 -> 0.0
        hi == r -> ((g - b) / d).mod(6.0)
        hi == g -> (b - r) / d + 2
        else -> (r - g) / d + 4
    }
    val nl = (l + delta).coerceIn(0.0, 1.0)
    val c = (1 - Math.abs(2 * nl - 1)) * s
    val x = c * (1 - Math.abs(h.mod(2.0) - 1))
    val m = nl - c / 2
    val (r1, g1, b1) = when {
        h < 1 -> Triple(c, x, 0.0)
        h < 2 -> Triple(x, c, 0.0)
        h < 3 -> Triple(0.0, c, x)
        h < 4 -> Triple(0.0, x, c)
        h < 5 -> Triple(x, 0.0, c)
        else -> Triple(c, 0.0, x)
    }
    fun out(v: Double) = Math.round((v + m) * 255).toInt().coerceIn(0, 255).toLong()
    return (channel(argb, 24).toLong() shl 24) or (out(r1) shl 16) or (out(g1) shl 8) or out(b1)
}

// ---- fonts -------------------------------------------------------------------------------------------------------------------

/** The body family: Segoe UI Variable's text cut when Windows 11 has it (its file is `SegUIVar.ttf`), else Segoe UI. */
fun uiFontName(fontsDir: File): String = if (File(fontsDir, "SegUIVar.ttf").isFile) "Segoe UI Variable Text" else "Segoe UI"

/** The large-size family, for the H1: the display cut (optical size) of the same font, else Segoe UI. */
fun displayFontName(fontsDir: File): String = if (File(fontsDir, "SegUIVar.ttf").isFile) "Segoe UI Variable Display" else "Segoe UI"

fun windowsFontsDir(): File = File(System.getenv("WINDIR") ?: "C:\\Windows", "Fonts")

// ---- strategy wording --------------------------------------------------------------------------------------------------------

enum class StrategyQuality { STABLE, GOOD, WEAK, UNKNOWN }

/** What a 0-100 rating is called on screen: 85 is the refresh check's own bar for a confirmed strategy, 65 is "works", the rest is shaky. */
fun strategyQuality(rating: Int?): StrategyQuality = when {
    rating == null -> StrategyQuality.UNKNOWN
    rating >= 85 -> StrategyQuality.STABLE
    rating >= 65 -> StrategyQuality.GOOD
    else -> StrategyQuality.WEAK
}

// ---- the Home screen's states ------------------------------------------------------------------------------------------------

enum class HomeStatus { OFF, SETUP, SEARCHING, STARTING, ACTIVE, FAILED }

/** The one main action of the Home card; [NONE] means no button at all (a button that cannot act is not drawn). */
enum class HomePrimary { NONE, ENABLE, SETUP_AND_ENABLE, WATCH, RETRY }

data class HomeInputs(
    val routeActive: Boolean,
    val routeStarting: Boolean,
    /** The route stopped on an error (no strategy came up). */
    val routeError: Boolean,
    val searching: Boolean,
    /** The last check ended with nothing usable (no route to the hosts, no strategy, a crash). */
    val searchFailed: Boolean,
    /** The size of the router's chain for this connection. */
    val waysReady: Int
)

data class HomeModel(
    val status: HomeStatus,
    val primary: HomePrimary,
    /** "Turn off route" while active, "Cancel" while starting, "Stop the check" while a check runs. */
    val showStop: Boolean,
    val showProgress: Boolean,
    val showFailedPanel: Boolean,
    val showStrategyCard: Boolean,
    /** Picking another strategy, the automatic toggle. */
    val strategyEditable: Boolean,
    val refreshEnabled: Boolean
)

/**
 * The rules of the Home screen. No action is offered before its prerequisite: "Watch YouTube" exists only while the route is up,
 * "Enable Route" only when there is a way to enable it with, and a running check or start leaves nothing but its own Stop.
 */
fun homeModel(i: HomeInputs): HomeModel {
    val status = when {
        i.routeActive -> HomeStatus.ACTIVE
        i.routeStarting -> HomeStatus.STARTING
        i.searching -> HomeStatus.SEARCHING
        i.routeError || i.searchFailed -> HomeStatus.FAILED
        i.waysReady == 0 -> HomeStatus.SETUP
        else -> HomeStatus.OFF
    }
    val busy = i.searching || i.routeStarting
    return HomeModel(
        status = status,
        primary = when (status) {
            HomeStatus.ACTIVE -> HomePrimary.WATCH
            HomeStatus.OFF -> HomePrimary.ENABLE
            HomeStatus.SETUP -> HomePrimary.SETUP_AND_ENABLE
            HomeStatus.FAILED -> HomePrimary.RETRY
            HomeStatus.SEARCHING, HomeStatus.STARTING -> HomePrimary.NONE
        },
        showStop = i.routeActive || busy,
        showProgress = i.searching,
        showFailedPanel = status == HomeStatus.FAILED,
        showStrategyCard = i.waysReady > 0,
        strategyEditable = !busy,
        refreshEnabled = !busy
    )
}
'''

NEW_FLUENT_KT = r'''@file:OptIn(ExperimentalFoundationApi::class, ExperimentalTextApi::class)

package com.kinescope.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
    val spec = tween<Color>(FluentToggleSpec.DURATION_MS, easing = FluentEasing)
    val track by animateColorAsState(if (checked) (if (hovered && enabled) t.accentHover else t.accent) else t.toggleOffTrack, spec, label = "track")
    val knob by animateColorAsState(if (checked) t.toggleOnKnob else t.toggleOffKnob, spec, label = "knob")
    val x by animateDpAsState(
        if (checked) FluentToggleSpec.KNOB_ON_X.dp else FluentToggleSpec.INSET.dp,
        tween(FluentToggleSpec.DURATION_MS, easing = FluentEasing),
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
    val bg by animateColorAsState(if (enabled && (hovered || pressed)) raised else resting, tween(FluentMotion.HOVER_MS), label = "bg")
    val scale by animateFloatAsState(if (enabled && pressed) FluentMotion.PRESS_SCALE else 1f, tween(FluentMotion.HOVER_MS), label = "scale")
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
    val bg by animateColorAsState(if (enabled && (hovered || pressed)) t.controlHover else Color.Transparent, tween(FluentMotion.HOVER_MS), label = "iconBg")
    val scale by animateFloatAsState(if (enabled && pressed) FluentMotion.PRESS_SCALE else 1f, tween(FluentMotion.HOVER_MS), label = "iconScale")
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

/** A dot: a pulsing ring around it while [pulsing]. */
@Composable
fun StatusDot(color: Color, pulsing: Boolean, dotSize: Dp = 10.dp) {
    val pulse = if (pulsing) {
        rememberInfiniteTransition(label = "dot").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1500, easing = LinearOutSlowInEasing), RepeatMode.Restart),
            label = "pulse"
        ).value
    } else 0f
    Canvas(Modifier.size(dotSize * 2)) {
        val c = center
        val core = dotSize.toPx() / 2f
        if (pulsing) drawCircle(color.copy(alpha = (1f - pulse) * 0.45f), radius = core + pulse * core * 1.1f, center = c)
        drawCircle(color, radius = core, center = c)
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
        AnimatedVisibility(visible = open) {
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
'''

NEW_FLUENTICONS_KT = r'''package com.kinescope.desktop.ui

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
'''

NEW_FLUENTSPECTEST_KT = r'''package com.kinescope.desktop

import com.kinescope.desktop.ui.FluentPalettes
import com.kinescope.desktop.ui.FluentSpacing
import com.kinescope.desktop.ui.FluentToggleSpec
import com.kinescope.desktop.ui.FluentType
import com.kinescope.desktop.ui.HomeInputs
import com.kinescope.desktop.ui.HomePrimary
import com.kinescope.desktop.ui.HomeStatus
import com.kinescope.desktop.ui.StrategyQuality
import com.kinescope.desktop.ui.alphaOf
import com.kinescope.desktop.ui.compositeOver
import com.kinescope.desktop.ui.contrastRatio
import com.kinescope.desktop.ui.displayFontName
import com.kinescope.desktop.ui.homeModel
import com.kinescope.desktop.ui.lighten
import com.kinescope.desktop.ui.strategyQuality
import com.kinescope.desktop.ui.uiFontName
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Patch 83: the Windows 11 look as numbers (grid, toggle geometry, contrast) and the Home screen's states. */
class FluentSpecTest {
    private val palettes = listOf(FluentPalettes.DARK, FluentPalettes.LIGHT)

    @Test
    fun spacingIsOnTheFourPixelGrid() {
        val all = FluentSpacing.STEPS + listOf(
            FluentSpacing.CARD_PADDING, FluentSpacing.CARD_GAP, FluentSpacing.PAGE_OFFSET, FluentSpacing.CONTENT_MAX_WIDTH,
            FluentSpacing.CARD_RADIUS, FluentSpacing.BUTTON_RADIUS, FluentSpacing.BUTTON_HEIGHT, FluentSpacing.BUTTON_HEIGHT_LARGE,
            FluentSpacing.CTA_PADDING
        )
        assertTrue(all.filter { it % FluentSpacing.BASE != 0 }.toString(), all.all { it % FluentSpacing.BASE == 0 })
        assertEquals(listOf(8, 12, 16, 24, 32, 48), FluentSpacing.STEPS)
    }

    @Test
    fun toggleGeometryIsTheSpec() {
        assertEquals(44, FluentToggleSpec.WIDTH)
        assertEquals(24, FluentToggleSpec.HEIGHT)
        // The knob sits 4 from each end: 4 when off, 24 when on, and the same 4 below and above it.
        assertEquals(24, FluentToggleSpec.KNOB_ON_X)
        assertEquals(FluentToggleSpec.INSET, (FluentToggleSpec.HEIGHT - FluentToggleSpec.KNOB) / 2)
        assertEquals(FluentToggleSpec.WIDTH, FluentToggleSpec.KNOB_ON_X + FluentToggleSpec.KNOB + FluentToggleSpec.INSET)
        assertEquals(0.4f, FluentToggleSpec.EASING[0])
        assertEquals(1f, FluentToggleSpec.EASING[3])
        assertTrue(FluentToggleSpec.DURATION_MS in 150..200)
    }

    @Test
    fun toggleColoursAreTheSpecsInTheDarkTheme() {
        val d = FluentPalettes.DARK
        assertEquals(0xFFFF6B35, d.accent)
        assertEquals(0xFF3B3B3B, d.toggleOffTrack)
        assertEquals(0xFF9A9A9A, d.toggleOffKnob)
        assertEquals(0xFFFFFFFF, d.toggleOnKnob)
        assertEquals(0xFFA0A0A0, d.textSecondary)
    }

    @Test
    fun cardIsAFewPercentOfWhiteWithAHairline() {
        val d = FluentPalettes.DARK
        assertEquals(0xFFFFFF, d.cardFill and 0xFFFFFF)
        assertTrue(alphaOf(d.cardFill) in 10..16) // 4-6% of 255 is 10..15
        assertEquals(0xFFFFFF, d.cardStroke and 0xFFFFFF)
        assertTrue(alphaOf(d.cardStroke) in 19..22) // 8%
    }

    @Test
    fun secondaryTextReaches4Point5OnTheCardAndOnTheBackdrop() {
        for (p in palettes) {
            val card = compositeOver(p.backdrop, p.cardFill)
            assertTrue("secondary on card dark=${p.dark}", contrastRatio(p.textSecondary, card) >= FluentType.MIN_SECONDARY_CONTRAST)
            assertTrue("secondary on backdrop dark=${p.dark}", contrastRatio(p.textSecondary, p.backdrop) >= FluentType.MIN_SECONDARY_CONTRAST)
            assertTrue("primary text", contrastRatio(p.text, card) >= 7.0)
        }
    }

    @Test
    fun accentButtonLabelReaches4Point5() {
        for (p in palettes) {
            assertTrue("label on accent dark=${p.dark}", contrastRatio(p.onAccent, p.accent) >= 4.5)
            val hover = lighten(p.accent, p.accentHoverDelta)
            assertTrue("label on hovered accent dark=${p.dark}", contrastRatio(p.onAccent, hover) >= 4.5)
        }
        assertEquals(0.04, FluentPalettes.DARK.accentHoverDelta, 1e-9) // the sprint's +4% lightness
        assertTrue(FluentPalettes.LIGHT.accentHoverDelta < 0) // see FluentPalette.accentHoverDelta
        // The reason the dark theme's label is not white: white on the spec's orange fails the text bar.
        assertTrue(contrastRatio(0xFFFFFFFF, 0xFFFF6B35) < 3.0)
    }

    @Test
    fun accentAndKnobsAreVisibleAgainstTheirSurfaces() {
        for (p in palettes) {
            val card = compositeOver(p.backdrop, p.cardFill)
            assertTrue("accent on card dark=${p.dark}", contrastRatio(p.accent, card) >= 4.5)
            assertTrue("off knob on off track dark=${p.dark}", contrastRatio(p.toggleOffKnob, p.toggleOffTrack) >= 3.0)
            assertTrue("on knob on accent dark=${p.dark}", contrastRatio(p.toggleOnKnob, p.accent) >= 2.5)
            for (dot in listOf(p.dotOff, p.dotOk, p.dotWarn, p.dotBad)) assertTrue("status dot dark=${p.dark}", contrastRatio(dot, card) >= 3.0)
        }
    }

    @Test
    fun compositeOverMixesByAlpha() {
        assertEquals(0xFF2B2B2B, compositeOver(0xFF202020, 0x0DFFFFFF))
        assertEquals(0xFF202020, compositeOver(0xFF202020, 0x00FFFFFF))
        assertEquals(0xFFFFFFFF, compositeOver(0xFF202020, 0xFFFFFFFF))
    }

    @Test
    fun lightenRaisesLightnessAndKeepsAlpha() {
        val base = 0xFFFF6B35
        val up = lighten(base, 0.04)
        assertTrue(up != base)
        assertEquals(0xFF, alphaOf(up))
        assertTrue(contrastRatio(up, 0xFF000000) > contrastRatio(base, 0xFF000000))
        assertEquals(0x80, alphaOf(lighten(0x80FF6B35, 0.04)))
        assertEquals(0xFFFFFFFF, lighten(0xFFFFFFFF, 0.04))
        assertEquals(0xFF0A0A0A, lighten(0xFF000000, 0.04))
        // Gray stays gray (no hue appears from nowhere).
        val gray = lighten(0xFF202020, 0.04)
        assertEquals((gray shr 16) and 0xFF, gray and 0xFF)
    }

    @Test
    fun fontFollowsWhatTheMachineHas() {
        val dir = java.nio.file.Files.createTempDirectory("fonts").toFile()
        try {
            assertEquals("Segoe UI", uiFontName(dir))
            assertEquals("Segoe UI", displayFontName(dir))
            File(dir, "SegUIVar.ttf").writeText("x")
            assertEquals("Segoe UI Variable Text", uiFontName(dir))
            assertEquals("Segoe UI Variable Display", displayFontName(dir))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun strategyQualityWords() {
        assertEquals(StrategyQuality.STABLE, strategyQuality(92))
        assertEquals(StrategyQuality.STABLE, strategyQuality(85))
        assertEquals(StrategyQuality.GOOD, strategyQuality(84))
        assertEquals(StrategyQuality.GOOD, strategyQuality(65))
        assertEquals(StrategyQuality.WEAK, strategyQuality(64))
        assertEquals(StrategyQuality.UNKNOWN, strategyQuality(null))
    }

    private fun inputs(
        active: Boolean = false, starting: Boolean = false, error: Boolean = false,
        searching: Boolean = false, searchFailed: Boolean = false, ways: Int = 5
    ) = HomeInputs(active, starting, error, searching, searchFailed, ways)

    @Test
    fun offWithWaysOffersEnableAndNeverWatch() {
        val m = homeModel(inputs())
        assertEquals(HomeStatus.OFF, m.status)
        assertEquals(HomePrimary.ENABLE, m.primary)
        assertFalse(m.showStop)
        assertTrue(m.showStrategyCard)
    }

    @Test
    fun freshInstallHasNoWaysAndOffersSetupWithNoStrategyCard() {
        val m = homeModel(inputs(ways = 0))
        assertEquals(HomeStatus.SETUP, m.status)
        assertEquals(HomePrimary.SETUP_AND_ENABLE, m.primary)
        assertFalse(m.showStrategyCard)
    }

    @Test
    fun activeOffersWatchAndTurnOff() {
        val m = homeModel(inputs(active = true))
        assertEquals(HomeStatus.ACTIVE, m.status)
        assertEquals(HomePrimary.WATCH, m.primary)
        assertTrue(m.showStop)
        assertFalse(m.showFailedPanel)
    }

    @Test
    fun aCheckLeavesOnlyItsOwnStop() {
        val m = homeModel(inputs(searching = true))
        assertEquals(HomeStatus.SEARCHING, m.status)
        assertEquals(HomePrimary.NONE, m.primary)
        assertTrue(m.showProgress)
        assertTrue(m.showStop)
        assertFalse(m.strategyEditable)
        assertFalse(m.refreshEnabled)
    }

    @Test
    fun startingLeavesOnlyCancel() {
        val m = homeModel(inputs(starting = true))
        assertEquals(HomeStatus.STARTING, m.status)
        assertEquals(HomePrimary.NONE, m.primary)
        assertTrue(m.showStop)
        assertFalse(m.showProgress)
    }

    @Test
    fun aRouteErrorOrAFailedCheckShowsTheFriendlyScreen() {
        for (m in listOf(homeModel(inputs(error = true)), homeModel(inputs(searchFailed = true, ways = 0)))) {
            assertEquals(HomeStatus.FAILED, m.status)
            assertEquals(HomePrimary.RETRY, m.primary)
            assertTrue(m.showFailedPanel)
        }
    }

    @Test
    fun aWorkingRouteBeatsAStaleFailure() {
        val m = homeModel(inputs(active = true, error = true, searchFailed = true))
        assertEquals(HomeStatus.ACTIVE, m.status)
        assertEquals(HomePrimary.WATCH, m.primary)
    }

    @Test
    fun aRefreshWhileTheRouteIsUpKeepsWatchButLocksTheStrategies() {
        val m = homeModel(inputs(active = true, searching = true))
        assertEquals(HomeStatus.ACTIVE, m.status)
        assertEquals(HomePrimary.WATCH, m.primary)
        assertTrue(m.showProgress)
        assertFalse(m.strategyEditable)
    }

    @Test
    fun watchIsOfferedOnlyWhileTheRouteIsUp() {
        val states = listOf(true, false).flatMap { a -> listOf(true, false).flatMap { s -> listOf(true, false).flatMap { c -> listOf(true, false).flatMap { e -> listOf(true, false).map { f -> inputs(a, s, e, c, f, 3) } } } } }
        for (i in states) assertEquals(i.toString(), i.routeActive, homeModel(i).primary == HomePrimary.WATCH)
    }
}
'''

NEWV_HOMESCREEN_KT = r'''package com.kinescope.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.kinescope.app.BypassVpnController
import com.kinescope.desktop.core.AppServices
import com.kinescope.desktop.core.DesktopSettings
import com.kinescope.desktop.core.StrategyReports
import com.kinescope.desktop.core.StrategyRow
import com.kinescope.desktop.platform.Str
import kotlinx.coroutines.delay

/**
 * The Home screen (patch 83). One H1 and, under it, one status row (a dot and one line). The card below offers ONE main action for the
 * state the route is in (`homeModel` decides which; nothing is shown before its prerequisite), the strategy card is a one-line summary that
 * opens into the list, and "How it works" is a closed accordion.
 */
@Composable
fun HomeScreen(onOpenLogs: () -> Unit) {
    val bypass = AppServices.bypass
    val search by bypass.search.collectAsState()
    val route by BypassVpnController.state.collectAsState()
    var automatic by remember { mutableStateOf(bypass.isAutomatic()) }
    var message by remember { mutableStateOf<String?>(null) }
    var strategiesOpen by remember { mutableStateOf(false) }
    val rows = remember(search.finished, search.running, automatic, route.active) { bypass.strategyRows() }
    val t = Fluent.tokens

    val model = homeModel(
        HomeInputs(
            routeActive = route.active,
            routeStarting = route.starting,
            routeError = route.errorKey != null,
            searching = search.running,
            searchFailed = search.failed,
            waysReady = rows.size
        )
    )
    val statusText = when (model.status) {
        HomeStatus.OFF -> Str("home_status_off")
        HomeStatus.SETUP -> Str("home_status_setup")
        HomeStatus.SEARCHING -> search.text.ifEmpty { Str("bypass_search_starting") }
        HomeStatus.STARTING -> Str("home_status_starting")
        HomeStatus.ACTIVE -> Str("home_status_active")
        HomeStatus.FAILED -> Str("home_status_failed")
    }
    val dot = when (model.status) {
        HomeStatus.OFF, HomeStatus.SETUP -> t.dotOff
        HomeStatus.SEARCHING, HomeStatus.STARTING -> t.dotWarn
        HomeStatus.ACTIVE -> t.dotOk
        HomeStatus.FAILED -> t.dotBad
    }

    PageColumn {
        PageHeader(Str("home_bypass_title")) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                StatusDot(dot, pulsing = model.status == HomeStatus.ACTIVE)
                Text(statusText, style = secondaryStyle(14), maxLines = 1)
            }
        }

        FluentCard {
            when (model.primary) {
                HomePrimary.ENABLE -> {
                    Text(Str("home_enable_hint"), style = secondaryStyle(14))
                    PrimaryButton(onClick = { message = null; Thread { message = bypass.watchYouTube()?.let { Str(it) } }.start() }, large = true) {
                        Text(Str("home_enable_route"))
                    }
                }
                HomePrimary.SETUP_AND_ENABLE -> {
                    Text(Str("home_setup_hint"), style = secondaryStyle(14))
                    PrimaryButton(onClick = { message = null; bypass.setUpAndEnable() }, large = true) { Text(Str("home_setup_enable")) }
                }
                HomePrimary.WATCH -> {
                    // Never full width: as wide as its content, at most 60% of the card.
                    Box(Modifier.fillMaxWidth(FluentSpacing.CTA_MAX_WIDTH_SHARE)) {
                        PrimaryButton(onClick = { message = null; Thread { message = bypass.watchYouTube(forceOpen = true)?.let { Str(it) } }.start() }, large = true) {
                            FluentGlyph(FluentIcon.PLAY, tint = t.onAccent, size = 20.dp)
                            Text(Str("home_watch_youtube"))
                        }
                    }
                }
                HomePrimary.RETRY, HomePrimary.NONE -> Unit
            }

            if (model.showProgress) {
                if (search.fraction != null) LinearProgressIndicator(progress = { search.fraction ?: 0f }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (model.status == HomeStatus.STARTING) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

            if (model.showFailedPanel) FailedPanel(
                detail = route.errorKey?.let { Str(it) } ?: search.text,
                onTryAgain = { message = null; bypass.setUpAndEnable() },
                onOpenLogs = onOpenLogs
            )

            if (model.status != HomeStatus.FAILED) message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }

            // With no window opened by the app, say where the proxy is so the person's own browser can use it.
            if (route.active && !DesktopSettings.watchOpenBrowser(AppServices.context) && bypass.routePort > 0) {
                Text(Str("home_proxy_info", bypass.routePort), style = secondaryStyle())
                SecondaryButton(onClick = {
                    runCatching {
                        java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection("127.0.0.1:${bypass.routePort}"), null)
                    }
                }) { Text(Str("home_proxy_copy")) }
            }

            if (model.showStop) {
                SubtleButton(onClick = { if (search.running && !route.active) bypass.stopSearch() else Thread { bypass.stopAll() }.start() }) {
                    Text(
                        Str(
                            when {
                                route.active -> "home_turn_off"
                                search.running -> "home_stop_check"
                                else -> "home_cancel"
                            }
                        )
                    )
                }
            }
        }

        if (model.showStrategyCard) {
            val inUseLine = bypass.activeLine()
            val current = rows.firstOrNull { it.line == inUseLine } ?: rows.first()
            FluentCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatusDot(qualityColor(strategyQuality(current.rating)), pulsing = false, dotSize = 5.dp)
                    Text(strategySummary(current), style = MaterialTheme.typography.bodyMedium, color = t.text, maxLines = 1, modifier = Modifier.weight(1f))
                    SubtleButton(onClick = { strategiesOpen = !strategiesOpen }, enabled = true) {
                        Text(Str("home_change"))
                        FluentGlyph(if (strategiesOpen) FluentIcon.CHEVRON_UP else FluentIcon.CHEVRON_DOWN, tint = t.textSecondary, size = 16.dp)
                    }
                    FluentIconButton(FluentIcon.REFRESH, tooltip = Str("home_refresh_tooltip"), onClick = { bypass.startRefresh() }, enabled = model.refreshEnabled)
                }
                AnimatedVisibility(visible = strategiesOpen) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                            KinescopeSwitch(checked = automatic, enabled = model.strategyEditable, onCheckedChange = {
                                bypass.setAutomatic(it)
                                automatic = bypass.isAutomatic()
                            })
                            Text(Str("home_auto_strategy"), style = MaterialTheme.typography.bodyMedium, color = t.text, modifier = Modifier.weight(1f))
                        }
                        rows.take(MAX_ROWS).forEach { row ->
                            StrategyRowView(row, selected = row.line == current.line, enabled = model.strategyEditable) {
                                bypass.pinStrategy(row.line)
                                automatic = bypass.isAutomatic()
                            }
                        }
                    }
                }
            }
        }

        FluentAccordion(Str("home_hints_title")) {
            FluentBulletRow(FluentIcon.INFO, Str("home_hint_router"))
            FluentBulletRow(FluentIcon.PLAY, Str("home_hint_watch"))
            FluentBulletRow(FluentIcon.DOWNLOAD, Str("home_hint_downloads"))
        }
    }
}

private const val MAX_ROWS = 12

@Composable
private fun qualityColor(q: StrategyQuality): Color {
    val t = Fluent.tokens
    return when (q) {
        StrategyQuality.STABLE -> t.dotOk
        StrategyQuality.GOOD -> t.dotWarn
        StrategyQuality.WEAK -> t.dotBad
        StrategyQuality.UNKNOWN -> t.dotOff
    }
}

private fun qualityWord(q: StrategyQuality): String? = when (q) {
    StrategyQuality.STABLE -> Str("home_quality_stable")
    StrategyQuality.GOOD -> Str("home_quality_good")
    StrategyQuality.WEAK -> Str("home_quality_weak")
    StrategyQuality.UNKNOWN -> null
}

/** "Veresk — stable · 120 ms": the name, how it rates, and the handshake time of its last test when there is one. */
private fun strategySummary(row: StrategyRow): String = buildString {
    append(row.name.ifEmpty { Str("home_strategy_unnamed") })
    qualityWord(strategyQuality(row.rating))?.let { append(" — ").append(it) }
    row.handshakeMs?.let { append(" · ").append(it).append(" ms") }
}

@Composable
private fun StrategyRowView(row: StrategyRow, selected: Boolean, enabled: Boolean, onPick: () -> Unit) {
    val t = Fluent.tokens
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val shape = RoundedCornerShape(6.dp)
    Row(
        Modifier.fillMaxWidth()
            .fluentFocusRing(source, 6.dp)
            .clip(shape)
            .background(if (selected) t.navPill else if (hovered && enabled) t.controlFill else Color.Transparent)
            .hoverable(source, enabled)
            .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.RadioButton, onClick = onPick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (selected) FluentGlyph(FluentIcon.CHECK, tint = t.accent, size = 20.dp) else Spacer(Modifier.size(20.dp))
        Text(row.name.ifEmpty { Str("home_strategy_unnamed") }, style = MaterialTheme.typography.bodyMedium, color = t.text, maxLines = 1, modifier = Modifier.weight(1f))
        val bits = listOfNotNull(row.rating?.let { Str("strategy_rating", it) }, row.handshakeMs?.let { "$it ms" })
        if (bits.isNotEmpty()) Text(bits.joinToString(" · "), style = secondaryStyle())
    }
}

/** The friendly screen for "no strategy worked": what happened in plain words, then the ways forward. */
@Composable
private fun FailedPanel(detail: String, onTryAgain: () -> Unit, onOpenLogs: () -> Unit) {
    val t = Fluent.tokens
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(2_000)
            copied = false
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        FluentGlyph(FluentIcon.WARNING, tint = t.dotBad, size = 24.dp)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(Str("home_failed_title"), style = MaterialTheme.typography.titleMedium, color = t.text)
            Text(Str("home_failed_body"), style = secondaryStyle(14))
            if (detail.isNotBlank()) Text(detail, style = secondaryStyle())
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        PrimaryButton(onClick = onTryAgain, large = true) { Text(Str("home_try_again")) }
        SecondaryButton(onClick = {
            val version = System.getProperty("kinescope.version") ?: "0.0.0"
            runCatching {
                java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(
                    java.awt.datatransfer.StringSelection(StrategyReports.full(AppServices.context, version)),
                    null
                )
                copied = true
            }
        }) { Text(Str(if (copied) "home_report_copied" else "home_copy_report")) }
        SubtleButton(onClick = onOpenLogs) { Text(Str("settings_logs")) }
    }
}
'''
NEWV_HOMESCREEN_KT_OLD = "8cc8fcab8abba429"

NEWV_COMMON_KT = r'''package com.kinescope.desktop.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.io.File
import javax.swing.JFileChooser

/**
 * A titled card; every screen is a column of these. Patch 83: the Fluent card (`FluentCard`: 8dp radius, a few percent of white over the
 * backdrop, a hairline, 24dp inside), the title a 16sp SemiBold line.
 */
@Composable
fun Section(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    FluentCard(modifier) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = Fluent.tokens.text)
        content()
    }
}

/** The app's one toggle (patch 83: `FluentToggle`, 44x24, orange when on, gray when off). The name is kept so the screens read as before. */
@Composable
fun KinescopeSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, enabled: Boolean = true) {
    FluentToggle(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
}

/** A button that opens a menu of [options] (label to value); [selected] is shown on the button with a chevron. */
@Composable
fun <T> ChoiceButton(selected: String, options: List<Pair<String, T>>, onPick: (T) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    Column(modifier) {
        SecondaryButton(onClick = { open = true }, enabled = enabled) {
            Text(selected)
            FluentGlyph(FluentIcon.CHEVRON_DOWN, tint = Fluent.tokens.textSecondary, size = 16.dp)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (label, value) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { open = false; onPick(value) })
            }
        }
    }
}

/** The text on the system clipboard, or empty. */
fun clipboardText(): String = try {
    Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor) as? String ?: ""
} catch (_: Exception) {
    ""
}

/** A folder picker (Swing); null when cancelled. Call from a click handler. */
fun pickFolder(start: File?): File? {
    val chooser = JFileChooser(start).apply { fileSelectionMode = JFileChooser.DIRECTORIES_ONLY }
    return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
}

/** A file picker (Swing); null when cancelled. */
fun pickFile(start: File?): File? {
    val chooser = JFileChooser(start).apply { fileSelectionMode = JFileChooser.FILES_ONLY }
    return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
}

fun humanSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format("%.1f GB", bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> String.format("%.1f MB", bytes / (1L shl 20).toDouble())
    else -> String.format("%d KB", maxOf(1L, bytes / 1024))
}
'''
NEWV_COMMON_KT_OLD = "ae2e4bac7ad19632"

NEWV_NAVICONS_KT = r'''package com.kinescope.desktop.ui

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
'''
NEWV_NAVICONS_KT_OLD = "e0ce87be27262ea3"

MAIN_TAIL = r'''/** One destination of the navigation. [target] null = the Add button, which downloads the clipboard link instead of opening a screen. */
private data class NavItem(val target: Screen?, val icon: NavIcon, val label: String)

@Composable
private fun AppRoot() {
    var screen by remember { mutableStateOf(Screen.HOME) }
    val items = listOf(
        NavItem(Screen.HOME, NavIcon.HOME, Str("nav_home")),
        NavItem(Screen.QUEUE, NavIcon.QUEUE, Str("nav_queue")),
        NavItem(null, NavIcon.ADD, Str("nav_add")),
        NavItem(Screen.LIBRARY, NavIcon.LIBRARY, Str("nav_library")),
        NavItem(Screen.SETTINGS, NavIcon.SETTINGS, Str("nav_settings"))
    )
    val selected = if (screen == Screen.LOGS) Screen.SETTINGS else screen
    // The phone's "+": a link on the clipboard is queued at once with the default format; anything else opens the Queue screen to paste one.
    val add: () -> Unit = {
        val text = clipboardText()
        val queued = text.isNotBlank() && AppServices.downloads.enqueue(text) is com.kinescope.desktop.core.EnqueueResult.Added
        if (!queued) screen = Screen.QUEUE
    }
    // Patch 83: the window sits on the Fluent backdrop (the solid colour Windows 11 falls back to; a real Mica layer is open work).
    Surface(Modifier.fillMaxSize(), color = Fluent.tokens.backdrop) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 720.dp
            val body: @Composable () -> Unit = {
                when (screen) {
                    Screen.HOME -> HomeScreen(onOpenLogs = { screen = Screen.LOGS })
                    Screen.QUEUE -> QueueScreen()
                    Screen.LIBRARY -> LibraryScreen()
                    Screen.SETTINGS -> SettingsScreen(onOpenLogs = { screen = Screen.LOGS })
                    Screen.LOGS -> LogsScreen(onBack = { screen = Screen.SETTINGS })
                }
            }
            if (wide) {
                Row(Modifier.fillMaxSize()) {
                    NavRail {
                        items.forEach { item -> NavItemView(item, selected == item.target) { item.target?.let { screen = it } ?: add() } }
                    }
                    Box(Modifier.weight(1f).fillMaxSize()) { body() }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxWidth()) { body() }
                    NavBar {
                        items.forEach { item -> NavItemView(item, selected == item.target) { item.target?.let { screen = it } ?: add() } }
                    }
                }
            }
        }
    }
}

/** The flat rail of a wide window: items stacked from the top, 4dp apart. */
@Composable
private fun NavRail(content: @Composable () -> Unit) {
    Column(
        Modifier.width(88.dp).fillMaxHeight().padding(top = 16.dp, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) { content() }
}

/** The strip of a narrow window, below the content. */
@Composable
private fun NavBar(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) { content() }
}

/**
 * One navigation item, the same size for all five (the Add button included): a 40dp-high slot with a 24dp icon, the 12sp label under it.
 * Selected: the icon turns orange on a pill. Keyboard focus draws the 2dp ring around the whole item.
 */
@Composable
private fun NavItemView(item: NavItem, selected: Boolean, onClick: () -> Unit) {
    val t = Fluent.tokens
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val shape = RoundedCornerShape(8.dp)
    Column(
        Modifier.width(72.dp)
            .fluentFocusRing(source, 8.dp)
            .clip(shape)
            .hoverable(source)
            .clickable(interactionSource = source, indication = null, role = Role.Tab, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Box(
            Modifier.size(width = 56.dp, height = 40.dp).clip(RoundedCornerShape(20.dp))
                .background(if (selected) t.navPill else if (hovered) t.controlFill else Color.Transparent),
            contentAlignment = Alignment.Center
        ) {
            NavGlyph(item.icon, tint = if (selected) t.accent else t.text, size = 24.dp)
        }
        Text(
            item.label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) t.text else t.textSecondary,
            maxLines = 1
        )
    }
}
'''
MAIN_OLD_TAIL_HASH = "8001b88252213074"

# ------------------------------------------------------------------------------------------------------------------------------
def main():
    if not os.path.isdir(path("windows/src/main/kotlin/com/kinescope/desktop/ui")):
        die("run this from the repository root (windows/ not found)")

    print("New files")
    new_file(UI + "FluentSpec.kt", NEW_FLUENTSPEC_KT)
    new_file(UI + "Fluent.kt", NEW_FLUENT_KT)
    new_file(UI + "FluentIcons.kt", NEW_FLUENTICONS_KT)
    new_file(TESTS + "FluentSpecTest.kt", NEW_FLUENTSPECTEST_KT)

    print("Files of earlier patches replaced (version-guarded)")
    rewrite(UI + "HomeScreen.kt", NEWV_HOMESCREEN_KT_OLD, NEWV_HOMESCREEN_KT)
    rewrite(UI + "Common.kt", NEWV_COMMON_KT_OLD, NEWV_COMMON_KT)
    rewrite(UI + "NavIcons.kt", NEWV_NAVICONS_KT_OLD, NEWV_NAVICONS_KT)

    print("Main.kt: navigation")
    rel = "windows/src/main/kotlin/com/kinescope/desktop/Main.kt"
    edit(
        rel,
        "import com.kinescope.desktop.ui.UiState\n",
        "import com.kinescope.desktop.ui.UiState\n"
        "import androidx.compose.foundation.hoverable\n"
        "import androidx.compose.foundation.interaction.MutableInteractionSource\n"
        "import androidx.compose.foundation.interaction.collectIsHoveredAsState\n"
        "import androidx.compose.foundation.layout.fillMaxHeight\n"
        "import androidx.compose.foundation.shape.RoundedCornerShape\n"
        "import androidx.compose.ui.semantics.Role\n"
        "import com.kinescope.desktop.ui.Fluent\n"
        "import com.kinescope.desktop.ui.fluentFocusRing\n",
        "import com.kinescope.desktop.ui.fluentFocusRing\n",
    )
    text = read(rel)
    if "private fun NavItemView(" in text:
        print("  = " + rel + " [navigation] (already applied)")
    else:
        cut = text.find("/** One destination of the navigation.")
        if cut < 0:
            die(rel + ": navigation section not found")
        if sha(text[cut:]) != MAIN_OLD_TAIL_HASH:
            die(rel + ": the navigation section is not the version patch 83 expects (edited by hand?)")
        write(rel, text[:cut] + MAIN_TAIL)
        print("  ~ " + rel + " [navigation]")

    print("Theme.kt: Fluent tokens, scheme and type")
    rel = UI + "Theme.kt"
    edit(rel, "import androidx.compose.runtime.mutableStateOf\n",
         "import androidx.compose.runtime.mutableStateOf\nimport androidx.compose.runtime.remember\n",
         "import androidx.compose.runtime.remember\n")
    edit(
        rel,
        "    val dark = isSystemInDarkTheme()\n"
        "    CompositionLocalProvider(LocalKinescopeExtendedColors provides if (dark) DarkExtendedColors else LightExtendedColors) {\n"
        "        MaterialTheme(\n"
        "            colorScheme = if (dark) DarkColors else LightColors,\n"
        "            typography = KinescopeTypography,\n",
        "    val dark = isSystemInDarkTheme()\n"
        "    // Patch 83: the Windows app wears the Fluent grays and the brand orange on top of the phone's schemes (which ThemeParityTest still pins).\n"
        "    val fluent = if (dark) FluentDarkTokens else FluentLightTokens\n"
        "    CompositionLocalProvider(\n"
        "        LocalKinescopeExtendedColors provides if (dark) DarkExtendedColors else LightExtendedColors,\n"
        "        LocalFluentTokens provides fluent\n"
        "    ) {\n"
        "        MaterialTheme(\n"
        "            colorScheme = fluentColorScheme(if (dark) DarkColors else LightColors, fluent),\n"
        "            typography = remember { fluentTypography(KinescopeTypography) },\n",
        "fluentColorScheme(if (dark)",
    )

    print("BypassManager.kt: states for the new Home")
    rel = CORE + "BypassManager.kt"
    edit(rel, "import com.kinescope.app.DpiPrefs\n", "import com.kinescope.app.DpiPrefs\nimport com.kinescope.app.DpiResultsStore\n",
         "import com.kinescope.app.DpiResultsStore\n")
    edit(
        rel,
        'data class SearchState(val running: Boolean = false, val text: String = "", val fraction: Float? = null, val finished: Boolean = false)\n',
        '/**\n'
        ' * What the strategy check shows on screen. [text] is already in the user\'s language. Patch 83: [failed] is true when the check ended\n'
        ' * with nothing usable (no route to the hosts, no strategy, a crash): Home then shows its "all strategies failed" screen.\n'
        ' */\n'
        'data class SearchState(\n'
        '    val running: Boolean = false,\n'
        '    val text: String = "",\n'
        '    val fraction: Float? = null,\n'
        '    val finished: Boolean = false,\n'
        '    val failed: Boolean = false\n'
        ')\n\n'
        '/** Patch 83: one strategy of the router\'s chain as Home lists it: its flower name, its 0-100 rating and the handshake time of its last test. */\n'
        'data class StrategyRow(val line: String, val name: String, val rating: Int?, val handshakeMs: Int?)\n',
        "data class StrategyRow(",
    )
    text = read(rel)
    # the old one-line doc comment of SearchState now duplicates the new one: drop it (it sits right above the replaced line)
    old_doc = "/** What the strategy check shows on screen. [text] is already in the user's language. */\n"
    if old_doc in text:
        write(rel, text.replace(old_doc, "", 1))
        print("  ~ " + rel + " [old SearchState comment removed]")
    edit(
        rel,
        "    private fun finish(text: String) {\n        searchMutable.value = SearchState(running = false, text = text, finished = true)\n    }\n",
        "    private fun finish(text: String) {\n"
        "        // A check that found nothing usable (no route to the hosts, no strategy, a crash) is what Home calls \"all strategies failed\".\n"
        "        val failed = text == Str(\"bypass_search_none\") || text == Str(\"bypass_search_no_route\") || text == Str(\"bypass_operation_failed\")\n"
        "        searchMutable.value = SearchState(running = false, text = text, finished = true, failed = failed)\n"
        "    }\n",
        "A check that found nothing usable",
    )
    edit(
        rel,
        "        BypassVpnController.update { it.copy(starting = true, errorKey = null) }\n",
        "        // A new attempt wipes the verdict of the last check, so a stale \"failed\" cannot come back when the route is later turned off.\n"
        "        if (searchMutable.value.failed) searchMutable.value = searchMutable.value.copy(failed = false)\n"
        "        BypassVpnController.update { it.copy(starting = true, errorKey = null) }\n",
        "A new attempt wipes the verdict",
    )
    edit(
        rel,
        'Thread({ runRandom(updateFirst) }, "strategy-refresh")',
        'Thread({ runRandom(updateFirst); startRouteIfAsked() }, "strategy-refresh")',
        "runRandom(updateFirst); startRouteIfAsked()",
    )
    edit(
        rel,
        "    // ---- strategy choice -----------------------------------------------------------------------------------------\n",
        "    private val enableAfterSearch = AtomicBoolean(false)\n\n"
        "    /**\n"
        "     * Patch 83: Home's \"Find a way and enable\" (and \"Try again\"): the refresh check, and when it leaves a strategy in the chain the\n"
        "     * route comes up by itself (the browser window opens only when the setting asks for it, as with \"Enable Route\").\n"
        "     */\n"
        "    fun setUpAndEnable() {\n"
        "        enableAfterSearch.set(true)\n"
        "        startRefresh()\n"
        "    }\n\n"
        "    private fun startRouteIfAsked() {\n"
        "        if (!enableAfterSearch.getAndSet(false)) return\n"
        "        if (stopSearch.get() || isRouteActive()) return\n"
        "        if (DpiStrategyStore.chain(context, NetClassWatcher.current(context)).isEmpty()) return // Home says why: the check found nothing\n"
        "        watchYouTube()\n"
        "    }\n\n"
        "    /** Patch 83: the chain with ratings and test latency, best first, for the strategy card. */\n"
        "    fun strategyRows(): List<StrategyRow> {\n"
        "        val cls = NetClassWatcher.current(context)\n"
        "        val book = DpiStrategyStore.names(context)\n"
        "        val ratings = DpiPrefs.ratings(context, cls)\n"
        "        val tests = DpiResultsStore.load(context, cls)\n"
        "        return DpiStrategyStore.chain(context, cls).map { line ->\n"
        "            StrategyRow(line, book.nameOf(line), ratings[line], tests[line]?.handshakeMs?.takeIf { it > 0 })\n"
        "        }\n"
        "    }\n\n"
        "    // ---- strategy choice -----------------------------------------------------------------------------------------\n",
        "fun setUpAndEnable()",
    )

    print("Screens: buttons, page column, H1, cards")
    for name, key in (("QueueScreen.kt", "nav_queue"), ("LibraryScreen.kt", "nav_library"), ("LogsScreen.kt", "settings_logs"), ("SettingsScreen.kt", "nav_settings")):
        rel = UI + name
        text = read(rel)
        orig = text
        text = re.sub(r"^import androidx\.compose\.material3\.(Button|OutlinedButton|TextButton)\n", "", text, flags=re.M)
        text = re.sub(r"(?<![A-Za-z])OutlinedButton\(", "SecondaryButton(", text)
        text = re.sub(r"(?<![A-Za-z])TextButton\(", "SubtleButton(", text)
        text = re.sub(r"(?<![A-Za-z])Button\(", "PrimaryButton(", text)
        if name == "SettingsScreen.kt":
            root = "    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {\n"
            new_root = '    PageColumn {\n        PageHeader(Str("' + key + '"))\n'
        else:
            root = "    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {\n"
            new_root = '    PageColumn(scroll = false) {\n        PageHeader(Str("' + key + '"))\n'
        if "PageHeader(" not in text:
            if text.count(root) != 1:
                die(rel + ": root column anchor found " + str(text.count(root)) + " times")
            text = text.replace(root, new_root)
        text = text.replace("Card(Modifier.fillMaxWidth()) {", "FluentCard(Modifier.fillMaxWidth(), padding = 0.dp) {") if "FluentCard(Modifier.fillMaxWidth(), padding = 0.dp)" not in text else text
        if text != orig:
            write(rel, text)
            print("  ~ " + rel)
        else:
            print("  = " + rel + " (already applied)")

    print("Strings (English and Russian)")
    for rel, changes, block in STRING_EDITS:
        for old, new in changes:
            text = read(rel)
            if new in text:
                continue
            if text.count(old) != 1:
                die(rel + ": line to change not found exactly once: " + old[:60])
            write(rel, text.replace(old, new))
            print("  ~ " + rel + " " + old[:46])
        text = read(rel)
        if '"home_enable_route"' in text:
            print("  = " + rel + " (new texts already there)")
        else:
            anchor = '    <string name="library_delete">'
            if text.count(anchor) != 1:
                die(rel + ": insertion anchor not found")
            write(rel, text.replace(anchor, block + anchor))
            print("  + " + rel + " new texts")

    docs()
    print("Patch 83 applied. Next: ./gradlew -p windows --no-daemon test")


def S(name, value):
    return '    <string name="' + name + '">' + value + '</string>\n'


STRING_EDITS = [
    (
        "windows/src/main/resources/desktop-res/values/strings.xml",
        [
            (S("home_bypass_title", "YouTube bypass"), S("home_bypass_title", "YouTube Bypass")),
            (S("home_status_active", "Bypass is working"), S("home_status_active", "Route active")),
            (S("home_status_off", "Bypass is off"), S("home_status_off", "Route is off")),
            (S("settings_watch_open", "Open a browser window when I press Watch YouTube"),
             S("settings_watch_open", "Open a browser window as soon as the route is enabled")),
        ],
        "".join([
            S("home_cancel", "Cancel"),
            S("home_change", "Change"),
            S("home_copy_report", "Copy report"),
            S("home_enable_hint", "Turns on the local route for YouTube. Your other programs keep their normal connection."),
            S("home_enable_route", "Enable Route"),
            S("home_failed_body", "None of the strategies got through on this network. Some networks block more than usual. Try another network (a phone hotspot, for example), then check again."),
            S("home_failed_title", "Can’t get through right now"),
            S("home_quality_good", "works"),
            S("home_quality_stable", "stable"),
            S("home_quality_weak", "shaky"),
            S("home_refresh_tooltip", "Recalculate strategy ratings"),
            S("home_report_copied", "Copied"),
            S("home_setup_enable", "Find a way and enable"),
            S("home_setup_hint", "Nothing is set up for this network yet. Kinescope will test the strategies, pick a working one and turn the route on. This can take a few minutes."),
            S("home_status_failed", "No working strategy found"),
            S("home_status_setup", "Not set up yet"),
            S("home_try_again", "Try again"),
            S("home_turn_off", "Turn off route"),
        ]),
    ),
    (
        "windows/src/main/resources/desktop-res/values-ru/strings.xml",
        [
            (S("home_bypass_title", "Обход блокировки YouTube"), S("home_bypass_title", "Обход YouTube")),
            (S("home_status_active", "Обход работает"), S("home_status_active", "Маршрут активен")),
            (S("home_status_off", "Обход выключен"), S("home_status_off", "Маршрут выключен")),
            (S("settings_watch_open", "Открывать окно браузера по кнопке «Смотреть YouTube»"),
             S("settings_watch_open", "Открывать окно браузера сразу после включения маршрута")),
        ],
        "".join([
            S("home_cancel", "Отмена"),
            S("home_change", "Изменить"),
            S("home_copy_report", "Скопировать отчёт"),
            S("home_enable_hint", "Включает локальный маршрут для YouTube. Остальные программы подключаются как обычно."),
            S("home_enable_route", "Включить маршрут"),
            S("home_failed_body", "Ни одна из стратегий не прошла в этой сети. Некоторые сети блокируют больше обычного. Попробуйте другую сеть (например, раздачу с телефона) и проверьте ещё раз."),
            S("home_failed_title", "Сейчас не удаётся пробиться"),
            S("home_quality_good", "работает"),
            S("home_quality_stable", "стабильна"),
            S("home_quality_weak", "нестабильна"),
            S("home_refresh_tooltip", "Пересчитать рейтинги стратегий"),
            S("home_report_copied", "Скопировано"),
            S("home_setup_enable", "Подобрать и включить"),
            S("home_setup_hint", "Для этой сети пока ничего не настроено. Kinescope проверит стратегии, выберет рабочую и включит маршрут. Это может занять несколько минут."),
            S("home_status_failed", "Рабочая стратегия не найдена"),
            S("home_status_setup", "Ещё не настроено"),
            S("home_try_again", "Повторить"),
            S("home_turn_off", "Выключить маршрут"),
        ]),
    ),
]


def docs():
    print("Docs")
    edit(
        "CHANGELOG.md",
        "## Patch 82 -- Windows compile fixes found by the first Gradle run\n",
        CHANGELOG_ENTRY + "## Patch 82 -- Windows compile fixes found by the first Gradle run\n",
        "## Patch 83 -- Windows: the Fluent interface sprint",
    )
    edit(
        "ROADMAP.md",
        "## Technical debt\n\n",
        "## Technical debt\n\n" + ROADMAP_ENTRY,
        "**Patch 83 (Windows Fluent interface sprint) was never compiled",
    )
    edit(
        "WINDOWS.md",
        "| 82 | Compile fixes: missing import in `Main.kt`, visibility of `DesktopLaunchUpdate.reason` |\n",
        "| 82 | Compile fixes: missing import in `Main.kt`, visibility of `DesktopLaunchUpdate.reason` |\n"
        "| 83 | Fluent / Windows 11 interface: one H1 and status row, one action per state, one toggle, solid buttons, focus ring, outline icons, flat rail, cards on a 4px grid, friendly failure screen, strategy card, accordion; same components on every tab |\n",
        "| 83 | Fluent / Windows 11 interface",
    )


CHANGELOG_ENTRY = """## Patch 83 -- Windows: the Fluent interface sprint

Windows only; the phone app is untouched.

- **Home.** One H1 (\"YouTube Bypass\") and one status row under it: a dot and one line (gray off, green pulsing active, yellow while a check or a start runs, red when nothing worked). The main card shows ONE action for the state, decided by the pure, tested `homeModel`: \"Enable Route\" when off, \"Find a way and enable\" when no strategy is known yet, \"Watch YouTube\" (icon and label, as wide as its content, at most 60% of the card) only while the route is up, and only Stop while a check or a start runs. When nothing worked, a friendly panel offers Try again, Copy report (the shared strategy report) and Logs. The route toggle is gone: it and the button were the same action. The strategy card is one line (\"Veresk - stable - 120 ms - Change\") that opens into the rated list with the automatic toggle; Refresh is an icon button with the tooltip \"Recalculate strategy ratings\". \"How it works\" is an accordion, closed on every start. The big heartbeat line is gone (the pulsing dot says the same).
- **Components (`Fluent.kt`).** One toggle (44x24, radius 12, 16 knob inset 4, orange / gray, 180 ms, cubic-bezier(0.4, 0, 0.2, 1)); solid buttons (radius 8, 40 px, 44 px for the main action, hover +4% lightness in 100 ms, press scale 0.98, no gradient); a 2 px accent focus ring offset 2 px on every interactive piece; cards (radius 8, a white veil of 5% with a 8% hairline, 24 px inside, 16 px apart); a page column (32 px from the top and left, at most 760 px wide); the H1 (28 SemiBold), body 14, secondary 12; Segoe UI Variable when the machine has it (Segoe UI otherwise); one family of outline icons (`FluentIcons.kt`), also used by the navigation.
- **Navigation.** A flat rail: 40 px icon slot, 12 sp label under it, orange icon on a pill when selected, no brown circle, and \"+\" the same size as the rest.
- **Other tabs.** Queue, Library, Logs and Settings use the same cards, buttons, toggle, page column and H1.
- **Colours.** The Windows palette is separate from the phone's schemes (`ThemeParityTest` still pins those); Material leftovers get the Fluent grays. White on #FF6B35 is 2.8:1, so the dark theme's button label is near-black (6.1:1); the light theme keeps the phone's #C74B12 and its hover goes 4% darker. `FluentSpecTest` (20 tests) checks the grid, the toggle geometry, every contrast pair and the Home states.
- **Core.** `BypassManager.setUpAndEnable()`, `strategyRows()` (name, rating, handshake ms), `SearchState.failed`; a new attempt clears a stale failure. The setting \"open a browser window\" now means \"when the route is enabled\"; Watch YouTube always opens the window.
- **Not done.** A real Mica backdrop (needs a native call and a transparent window; the window uses the solid colour Windows falls back to). The Segoe Fluent Icons font and the Fluent icon files are not used: the icons are drawn in code in their style.

Sandbox: `FluentSpecTest` ran green under kotlinc and JUnit. The Compose code (`Fluent.kt`, `FluentIcons.kt`, `HomeScreen.kt`, `Common.kt`, `NavIcons.kt`, `Main.kt`, `Theme.kt`, the four other screens) was NOT compiled by Gradle and nothing was seen on a screen.

"""

ROADMAP_ENTRY = """- **Patch 83 (Windows Fluent interface sprint) was never compiled and never seen.** First `./gradlew -p windows test`, then look at it in light and dark: Home in all six states (off, not set up, searching, starting, active, failed), keyboard-only use (Tab order, the orange ring, Enter and Space on every control), the tooltip on the Refresh icon, the accordion, the strategy list. Compose APIs written from documentation, not compiled: `TooltipArea`, `SystemFont` (with `@OptIn(ExperimentalTextApi::class)`), `Modifier.toggleable` with `indication = null`, `Role.Tab` / `Role.RadioButton`. Open: (1) a real Mica backdrop (`DwmSetWindowAttribute` with `DWMWA_SYSTEMBACKDROP_TYPE`, Windows 11 build 22621+, on a transparent window surface; the Compose Fluent library NucleusFramework/compose-fluent-ui does it through a native window backend, which needs a newer Compose than 1.9.3); (2) the focus ring also shows after a mouse click (Compose has no focus-visible); (3) `OutlinedTextField`, `FilterChip`, `AlertDialog` and the dropdown menu are still Material pieces, only recoloured; (4) unused texts `home_route_switch`, `home_strategy_title`, `home_refresh`, `home_open_window`, `home_no_strategies`, `home_strategy_in_use` and `BypassManager.chainWithNames()` are left for a later cleanup; (5) the accordion bullet icons use an 8 dp gap, not the sprint's 2 px.
"""

if __name__ == "__main__":
    main()
