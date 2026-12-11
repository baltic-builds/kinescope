package com.kinescope.desktop.ui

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

    /**
     * Patch 94: a "busy" sign that moves in steps, not continuously. A continuous animation redraws the whole window about 60 times a
     * second for as long as it is on screen (a check can run for minutes), which is what an old computer feels most. A step every
     * [RING_STEP_MS] is about eight redraws a second and still reads as "working".
     */
    const val RING_STEP_MS = 125L

    /** Patch 94: lists that show a fast-changing flow (download progress) refresh at most this often; the last value is never lost. */
    const val DATA_REFRESH_MS = 400L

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

/** Patch 90: what a tap on the big round button does in each state of Home (nothing is offered before its prerequisite). */
enum class PowerTap { ENABLE, SETUP_AND_ENABLE, TURN_OFF, STOP_CHECK, CANCEL_START, RETRY }

/** Patch 90: how the big round button looks: ready to be pressed, busy (a ring turns round it), on, or failed. */
enum class PowerLook { IDLE, BUSY, ON, FAILED }

fun powerTap(status: HomeStatus): PowerTap = when (status) {
    HomeStatus.OFF -> PowerTap.ENABLE
    HomeStatus.SETUP -> PowerTap.SETUP_AND_ENABLE
    HomeStatus.ACTIVE -> PowerTap.TURN_OFF
    HomeStatus.SEARCHING -> PowerTap.STOP_CHECK
    HomeStatus.STARTING -> PowerTap.CANCEL_START
    HomeStatus.FAILED -> PowerTap.RETRY
}

fun powerLook(status: HomeStatus): PowerLook = when (status) {
    HomeStatus.OFF, HomeStatus.SETUP -> PowerLook.IDLE
    HomeStatus.SEARCHING, HomeStatus.STARTING -> PowerLook.BUSY
    HomeStatus.ACTIVE -> PowerLook.ON
    HomeStatus.FAILED -> PowerLook.FAILED
}

/** Patch 94: the turning ring of the round button while it is busy, as twelve arcs of which the one at the head is the brightest. */
object FluentRing {
    const val SEGMENTS = 12
    const val MIN_ALPHA = 0.15f

    /** The opacity of arc [index] when the head is at [step]: 1 at the head, fading along the tail to [MIN_ALPHA]. */
    fun alpha(index: Int, step: Int, segments: Int = SEGMENTS): Float {
        val behind = ((step - index) % segments + segments) % segments
        return MIN_ALPHA + (1f - MIN_ALPHA) * (1f - behind.toFloat() / segments)
    }
}

/** Patch 94: the progress bar of a job that has no percentage: a short block that moves along the track in steps. */
object FluentBar {
    const val STEPS = 16
    const val BLOCK = 0.3f

    /** Where the block is at [step], as fractions of the track (start, end), always inside 0..1; it slides in from the left and out to the right. */
    fun block(step: Int): Pair<Float, Float> {
        val at = ((step % STEPS) + STEPS) % STEPS
        val start = -BLOCK + at.toFloat() / (STEPS - 1) * (1f + BLOCK)
        return start.coerceIn(0f, 1f) to (start + BLOCK).coerceIn(0f, 1f)
    }
}
