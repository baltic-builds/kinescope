package com.kinescope.desktop.platform

import java.io.File

/**
 * Where the bypass engine executable is. `-Dkinescope.ciadpi=<path>` overrides it (the tests point it at a Linux build of the same
 * sources); otherwise it is `ciadpi.exe` in the tools directory, which the app seeds from the installation on first start.
 */
object EngineBinary {
    fun file(): File {
        System.getProperty("kinescope.ciadpi")?.takeIf { it.isNotBlank() }?.let { return File(it) }
        // Patch 87: the tools are copied in the background after the window is up; the engine is not looked for before that is done.
        com.kinescope.desktop.core.Tools.awaitReady()
        return File(AppDirs.tools, "ciadpi.exe")
    }
}
