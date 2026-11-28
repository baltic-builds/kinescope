package com.kinescope.desktop.platform

import java.io.InputStream
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/**
 * The app's texts, read from Android-style `strings.xml` files so the desktop app uses the SAME English and Russian wording as
 * the phone app (the Gradle build copies the `values` and `values-ru` strings.xml of the phone app into the classpath; desktop-only texts live in
 * the same layout under `desktop-res` and win on a name clash). English is the base; Russian overrides it; a name missing from both
 * comes back as the name itself so a typo is visible on screen instead of crashing.
 *
 * Parsing follows Android's rules for the escapes the files actually use: `\'`, `\"`, `\n`, `\\`, `\@`, `\?`, `\uXXXX`, and a
 * whole value wrapped in double quotes.
 */
object StringTable {
    private const val SOURCES = "/android-res/values/strings.xml,/desktop-res/values/strings.xml"
    private const val SOURCES_RU = "/android-res/values-ru/strings.xml,/desktop-res/values-ru/strings.xml"

    class Bundle(val strings: Map<String, String>, val arrays: Map<String, List<String>>)

    private val english: Bundle by lazy { load(SOURCES) }
    private val russian: Bundle by lazy { load(SOURCES_RU) }

    /** "en" or "ru". The device language decides at first; Settings can override it. */
    @Volatile
    var language: String = if (Locale.getDefault().language == "ru") "ru" else "en"

    fun string(name: String, lang: String = language): String =
        (if (lang == "ru") russian.strings[name] else null) ?: english.strings[name] ?: name

    fun format(name: String, vararg args: Any?): String {
        val pattern = string(name)
        return try {
            String.format(if (language == "ru") Locale("ru") else Locale.US, pattern, *args)
        } catch (_: Exception) {
            pattern
        }
    }

    fun array(name: String, lang: String = language): List<String> =
        (if (lang == "ru") russian.arrays[name] else null) ?: english.arrays[name].orEmpty()

    fun hasString(name: String): Boolean = english.strings.containsKey(name)

    /** Every string name the English files define; the tests use it to check that screens only ask for names that exist. */
    fun allNames(): Set<String> = english.strings.keys

    internal fun load(sources: String): Bundle {
        val strings = LinkedHashMap<String, String>()
        val arrays = LinkedHashMap<String, List<String>>()
        for (path in sources.split(',')) {
            val stream = StringTable::class.java.getResourceAsStream(path) ?: continue
            stream.use { parse(it, strings, arrays) }
        }
        return Bundle(strings, arrays)
    }

    internal fun parse(input: InputStream, strings: MutableMap<String, String>, arrays: MutableMap<String, List<String>>) {
        val factory = DocumentBuilderFactory.newInstance()
        // The files are ours, but a parser that never fetches external entities costs nothing.
        runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        val root = factory.newDocumentBuilder().parse(input).documentElement
        val children = root.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i) as? Element ?: continue
            val name = node.getAttribute("name").takeIf { it.isNotEmpty() } ?: continue
            when (node.tagName) {
                "string" -> strings[name] = unescape(node.textContent)
                "string-array" -> {
                    val items = node.getElementsByTagName("item")
                    arrays[name] = (0 until items.length).map { unescape(items.item(it).textContent) }
                }
            }
        }
    }

    /** Android's string escaping, applied to the text between the tags. */
    internal fun unescape(raw: String): String {
        var text = raw.trim()
        if (text.length >= 2 && text.startsWith('"') && text.endsWith('"')) text = text.substring(1, text.length - 1)
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\\' && i + 1 < text.length) {
                val next = text[i + 1]
                when (next) {
                    'n' -> { out.append('\n'); i += 2 }
                    't' -> { out.append('\t'); i += 2 }
                    'u' -> {
                        val hex = text.substring(i + 2, minOf(i + 6, text.length))
                        val code = hex.toIntOrNull(16)
                        if (hex.length == 4 && code != null) {
                            out.append(code.toChar())
                            i += 6
                        } else {
                            out.append(next)
                            i += 2
                        }
                    }
                    else -> { out.append(next); i += 2 }
                }
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }
}

/** Short call for screens: `Str("bypass_title")` or `Str("progress_percent_only", 42f)`. */
fun Str(name: String, vararg args: Any?): String =
    if (args.isEmpty()) StringTable.string(name) else StringTable.format(name, *args)
