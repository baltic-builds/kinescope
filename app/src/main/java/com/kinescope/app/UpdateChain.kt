package com.kinescope.app

// Patch 92: the order of what happens after an install or an update of the app, as one pure rule shared by the phone and the Windows build:
//   1. the strategy list is refreshed,
//   2. the download tool (yt-dlp) is refreshed,
//   3. only then every strategy of the refreshed list is checked.
// A step that fails (no connection, a server error) is logged and the chain goes on: a stale list is still worth checking, and a check must
// never be skipped because a download did not work. Pure, unit-tested in `UpdateChainTest`.

/** What the chain did: [order] is the steps in the order they ran, [list] and [tool] the one-word outcome of each, [check] what the check returned. */
internal class UpdateChainResult<T>(val order: List<String>, val list: String, val tool: String, val check: T)

internal object UpdateChain {
    const val STEP_LIST = "list"
    const val STEP_TOOL = "tool"
    const val STEP_CHECK = "check"

    /** Runs [list], then [tool], then [check], strictly one after the other. A failure of the first two does not stop the chain. */
    // The chain never logs by itself: the phone's JVM unit tests stub `android.util.Log` (it throws), so a pure rule must stay free of it.
    // The callers pass [log] (`AppLog.i`); it gets one line after the list and the tool, before the check starts.
    fun <T> run(list: () -> String, tool: () -> String, check: () -> T, log: (String) -> Unit = {}): UpdateChainResult<T> {
        val order = mutableListOf<String>()
        val listOutcome = step(order, STEP_LIST, list)
        val toolOutcome = step(order, STEP_TOOL, tool)
        order += STEP_CHECK
        log("chain ${order.joinToString(">")} list=${listOutcome.take(60)} tool=${toolOutcome.take(60)}")
        val checked = check()
        return UpdateChainResult(order.toList(), listOutcome, toolOutcome, checked)
    }

    private fun step(order: MutableList<String>, name: String, block: () -> String): String {
        order += name
        return try {
            block()
        } catch (e: Exception) {
            "failed ${e.javaClass.simpleName}"
        }
    }
}
