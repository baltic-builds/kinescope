package com.kinescope.desktop.core

/** "Start with Windows": one value under the user's Run key (no administrator rights needed). */
object Autostart {
    private const val KEY = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run"
    private const val NAME = "Kinescope"

    /** The launcher of the running app, or null when run from sources (then there is nothing sensible to register). */
    private fun launcher(): String? =
        ProcessHandle.current().info().command().orElse(null)?.takeIf { it.endsWith("Kinescope.exe", ignoreCase = true) }

    fun isSupported(): Boolean = System.getProperty("os.name").orEmpty().startsWith("Windows") && launcher() != null

    fun isEnabled(): Boolean = runCatching {
        val p = ProcessBuilder("reg", "query", KEY, "/v", NAME).redirectErrorStream(true).start()
        p.inputStream.readBytes()
        p.waitFor() == 0
    }.getOrDefault(false)

    fun set(on: Boolean): Boolean = runCatching {
        val command = if (on) {
            val exe = launcher() ?: return false
            listOf("reg", "add", KEY, "/v", NAME, "/t", "REG_SZ", "/d", "\"$exe\" --minimized", "/f")
        } else listOf("reg", "delete", KEY, "/v", NAME, "/f")
        val p = ProcessBuilder(command).redirectErrorStream(true).start()
        p.inputStream.readBytes()
        p.waitFor() == 0
    }.getOrDefault(false)
}
