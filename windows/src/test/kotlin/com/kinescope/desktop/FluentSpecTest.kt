package com.kinescope.desktop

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
