package com.kinescope.app

/**
 * Patch 78, simplified in patch 88: THE record of the strategies (Logs -> Strategies -> Copy, on the phone and on Windows): every strategy
 * this install has tested or used, per connection class, with how many times it worked and how many times it did not. Nothing else: no
 * groups, no rates, no scores, no tags. The strategy itself is at the end of its line, so records from different devices can be merged
 * by that text. No URLs, no account or network names. The record starts again after every new version of the app
 * ([DpiLedgerStore.resetIfNewVersion]).
 *
 * `ok` = tests that worked + real uses that worked. `fail` = failed tests + failures in real use + weak failures (the app waited seven
 * seconds): anything that did not work. A strategy with no attempts (only time in use) is left out. Pure, unit-tested in `StrategyShareTest`.
 */
internal object StrategyShare {
    fun ok(entry: LedgerEntry): Int = entry.successes
    fun fail(entry: LedgerEntry): Int = (entry.tests - entry.testOk) + entry.realBad + entry.softBad
    fun total(entry: LedgerEntry): Int = ok(entry) + fail(entry)

    /** `net=wifi ok=12 fail=1 s=<the whole strategy>` */
    fun line(entry: LedgerEntry): String = "net=${entry.net} ok=${ok(entry)} fail=${fail(entry)} s=${entry.line}"

    /** Wi-Fi first (the connection people mostly test on), then every other class by name. */
    private fun netRank(net: String): Int = if (net == "wifi") 0 else 1

    const val LEGEND: String =
        "#legend net=connection class (wifi|mobile) ok=times it worked (tests and real use) fail=times it did not work s=the whole strategy"

    /** [header] (one line: build, system, language, time), the legend, a summary and one line per strategy: most successes first within a class. */
    fun build(header: String, ledger: Map<String, LedgerEntry>): String {
        val entries = ledger.values.filter { total(it) > 0 }
            .sortedWith(
                compareBy<LedgerEntry> { netRank(it.net) }.thenBy { it.net }
                    .thenByDescending { ok(it) }.thenBy { fail(it) }.thenBy { it.line }
            )
        return buildString {
            append(header.trimEnd()).append('\n')
            append(LEGEND).append('\n')
            append("#summary strategies=${entries.size} ok=${entries.sumOf { ok(it) }} fail=${entries.sumOf { fail(it) }}\n")
            if (entries.isEmpty()) {
                append("#empty no strategy has been tested or used since this version was installed\n")
            } else {
                entries.forEach { append(line(it)).append('\n') }
            }
        }
    }
}
