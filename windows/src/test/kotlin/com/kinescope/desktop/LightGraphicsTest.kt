package com.kinescope.desktop

import com.kinescope.desktop.core.GraphicsMode
import com.kinescope.desktop.ui.FluentBar
import com.kinescope.desktop.ui.FluentRing
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Patch 94: the interface must be cheap to draw on an old computer: no endless animations, the simple-graphics switch, stepped signs. */
class LightGraphicsTest {
    private fun uiSources(): List<File> {
        val dir = File(System.getProperty("kinescope.windows.dir") ?: ".", "src/main/kotlin/com/kinescope/desktop/ui")
        return dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    }

    @Test
    fun noScreenUsesAnEndlessAnimationOrAnIndeterminateIndicator() {
        val files = uiSources()
        assertTrue(files.size > 5)
        // Each of these redraws the whole window about 60 times a second for as long as it is visible.
        val banned = listOf(
            Regex("""rememberInfiniteTransition\("""),
            Regex("""infiniteRepeatable\("""),
            Regex("""CircularProgressIndicator\("""),
            Regex("""LinearProgressIndicator\((?!\s*progress)""")
        )
        val found = files.flatMap { file ->
            val text = file.readText()
            banned.filter { it.containsMatchIn(text) }.map { "${file.name}: ${it.pattern}" }
        }
        assertTrue("endless animations: $found", found.isEmpty())
    }

    @Test
    fun theSimpleRendererIsChosenOnlyWhenAskedAndNeverOverridesThePerson() {
        assertNull(GraphicsMode.renderApiFor(simple = false, environmentValue = null, propertyValue = null))
        assertEquals("SOFTWARE_FAST", GraphicsMode.renderApiFor(simple = true, environmentValue = null, propertyValue = null))
        assertEquals("SOFTWARE_FAST", GraphicsMode.renderApiFor(simple = true, environmentValue = "", propertyValue = " "))
        assertNull(GraphicsMode.renderApiFor(simple = true, environmentValue = "OPENGL", propertyValue = null))
        assertNull(GraphicsMode.renderApiFor(simple = true, environmentValue = null, propertyValue = "DIRECT3D"))
    }

    @Test
    fun theBusyRingHasOneBrightHeadAndAFadingTail() {
        for (step in 0 until FluentRing.SEGMENTS * 2) {
            val head = step % FluentRing.SEGMENTS
            assertEquals(1f, FluentRing.alpha(head, step), 0.0001f)
            var previous = 1f
            for (back in 1 until FluentRing.SEGMENTS) {
                val alpha = FluentRing.alpha((head - back + FluentRing.SEGMENTS) % FluentRing.SEGMENTS, step)
                assertTrue(alpha < previous)
                assertTrue(alpha >= FluentRing.MIN_ALPHA)
                previous = alpha
            }
        }
    }

    @Test
    fun theUnknownProgressBlockStaysOnTheTrackAndCrossesIt() {
        val blocks = (0 until FluentBar.STEPS).map { FluentBar.block(it) }
        assertTrue(blocks.all { it.first in 0f..1f && it.second in 0f..1f && it.first <= it.second })
        assertEquals(0f, blocks.first().first, 0f)
        assertEquals(1f, blocks.last().second, 0f)
        assertEquals(blocks[0], FluentBar.block(FluentBar.STEPS))
    }
}
