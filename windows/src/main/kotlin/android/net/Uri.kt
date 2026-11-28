package android.net

import java.net.URI

/** Desktop shim: only what the shared core calls (parse, toString, scheme). */
class Uri private constructor(private val text: String) {
    val scheme: String? get() = runCatching { URI(text).scheme }.getOrNull()
    override fun toString(): String = text
    override fun equals(other: Any?): Boolean = other is Uri && other.text == text
    override fun hashCode(): Int = text.hashCode()

    companion object {
        @JvmStatic fun parse(value: String): Uri = Uri(value)
    }
}
