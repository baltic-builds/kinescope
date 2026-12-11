package com.kinescope.desktop.core

/**
 * Patch 94: "Simple graphics" (Settings -> Application), for older computers: fewer effects (no sliding or fading, no hover fades) and the
 * simplest way of drawing, which is the library's fast software renderer instead of the graphics card (Direct3D). A card or driver that
 * is old or weak can be slower than the processor drawing the plain window; which one is faster here is not known without trying, hence
 * a switch. It takes effect at the next start, because the renderer is chosen once, before the first window.
 *
 * Checked against the library's own source (skiko `SkikoProperties.kt`, master; the pinned release was not fetched): the renderer is read
 * from the environment variable `SKIKO_RENDER_API` first, then from the system property `skiko.renderApi`; `SOFTWARE_FAST` is a valid value
 * and the library itself falls back to `SOFTWARE_COMPAT` if it cannot start. A value set by the person (the variable or the property) is
 * never overridden.
 */
object GraphicsMode {
    const val RENDER_PROPERTY = "skiko.renderApi"
    const val SIMPLE_RENDER_API = "SOFTWARE_FAST"

    /** The value to put in [RENDER_PROPERTY] before the first window, or null to leave the choice to the library. */
    fun renderApiFor(simple: Boolean, environmentValue: String?, propertyValue: String?): String? = when {
        !simple -> null
        !environmentValue.isNullOrBlank() || !propertyValue.isNullOrBlank() -> null
        else -> SIMPLE_RENDER_API
    }

    /** Call once at start, before the window is created. */
    fun apply(simple: Boolean) {
        renderApiFor(simple, System.getenv("SKIKO_RENDER_API"), System.getProperty(RENDER_PROPERTY))?.let { System.setProperty(RENDER_PROPERTY, it) }
    }
}
