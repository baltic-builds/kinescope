package com.kinescope.desktop

import com.kinescope.desktop.platform.StringTable
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Patch 80: every text a Windows screen asks for by name exists, in English and in Russian, so a typo never reaches the screen. */
class ScreenStringsTest {
    private fun sources(): List<File> {
        val dir = File(System.getProperty("kinescope.windows.dir") ?: ".", "src/main/kotlin/com/kinescope/desktop")
        return dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    }

    @Test
    fun everyLiteralStrNameExists() {
        val names = sources().flatMap { f -> Regex("""\bStr\("([a-z0-9_]+)"[,)]""").findAll(f.readText()).map { it.groupValues[1] to f.name }.toList() }
        assertTrue(names.size > 20)
        val missing = names.filterNot { StringTable.hasString(it.first) }
        assertTrue("unknown string names: $missing", missing.isEmpty())
    }

    @Test
    fun theDesktopTextsExistInRussianToo() {
        val en = StringTable.load("/desktop-res/values/strings.xml").strings.keys
        val ru = StringTable.load("/desktop-res/values-ru/strings.xml").strings.keys
        assertEquals("only in English: ${en - ru}; only in Russian: ${ru - en}", en, ru)
    }
}
