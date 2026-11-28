package android.util

/**
 * Desktop shim for android.util.Log. Lines go to a pluggable sink (the desktop app points it at stderr, and AppLog keeps its own
 * rotating file); nothing here ever throws.
 */
object Log {
    @Volatile
    var sink: (level: String, tag: String, message: String) -> Unit = { level, tag, message ->
        System.err.println("$level/$tag: $message")
    }

    private fun emit(level: String, tag: String?, msg: String?): Int {
        runCatching { sink(level, tag.orEmpty(), msg.orEmpty()) }
        return 0
    }

    @JvmStatic fun d(tag: String?, msg: String?): Int = emit("D", tag, msg)
    @JvmStatic fun i(tag: String?, msg: String?): Int = emit("I", tag, msg)
    @JvmStatic fun w(tag: String?, msg: String?): Int = emit("W", tag, msg)
    @JvmStatic fun e(tag: String?, msg: String?): Int = emit("E", tag, msg)
}
