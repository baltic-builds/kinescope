package com.kinescope.desktop

import com.kinescope.desktop.core.DesktopSettings
import org.junit.Assert.assertEquals
import org.junit.Test

/** Patch 81: the zoom choices are 70..130 in steps of 10; any stored value is rounded into that range. */
class ZoomTest {
    @Test
    fun zoomIsRoundedIntoTheRange() {
        assertEquals(100, DesktopSettings.clampZoom(100))
        assertEquals(70, DesktopSettings.clampZoom(10))
        assertEquals(130, DesktopSettings.clampZoom(500))
        assertEquals(90, DesktopSettings.clampZoom(87))
        assertEquals(110, DesktopSettings.clampZoom(105))
    }
}
