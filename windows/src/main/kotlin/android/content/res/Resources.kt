package android.content.res

/**
 * Desktop shim for the two resource calls the shared core makes: a string array by id. The ids are the constants of the desktop
 * `R.array` object; [arrayLoader] is installed once at start-up by the desktop string table.
 */
class Resources(private val arrayLoader: (Int) -> Array<String>) {
    fun getStringArray(id: Int): Array<String> = arrayLoader(id)
}
