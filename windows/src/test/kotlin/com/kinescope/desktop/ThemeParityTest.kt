package com.kinescope.desktop

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Patch 81: the Windows colour schemes are the phone's: every `slot = Color(0x...)` of the light and the dark scheme is the same. */
class ThemeParityTest {
    private fun scheme(text: String, name: String): Map<String, String> {
        val block = requireNotNull(Regex("private val $name = \\w+\\(([\\s\\S]*?)\\n\\)").find(text)) { "no $name block" }.groupValues[1]
        return Regex("""(\w+)\s*=\s*Color\((0x[0-9A-Fa-f]+)\)""").findAll(block).associate { it.groupValues[1] to it.groupValues[2].uppercase() }
    }

    @Test
    fun windowsUsesThePhonesColours() {
        val phone = File("src/main/java/com/kinescope/app/Theme.kt").readText() // tests run from app/
        val desktop = File(System.getProperty("kinescope.windows.dir") ?: "../windows", "src/main/kotlin/com/kinescope/desktop/ui/Theme.kt").readText()
        for (name in listOf("LightColors", "DarkColors", "LightExtendedColors", "DarkExtendedColors")) {
            val a = scheme(phone, name)
            assertTrue("$name has colours", a.size >= 5)
            assertEquals(name, a, scheme(desktop, name))
        }
    }
}
