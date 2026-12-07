package com.kinescope.app

/** Patch 78: where a strategy stands in the share list. */
internal enum class ShareClass { GOOD, MIXED, BAD }

/**
 * Patch 78: the short list of good and bad strategies that a person copies and sends (Logs -> Strategies -> "Copy good/bad list", on the
 * phone and on Windows). The long report ([StrategyLedger.report]) has every number; this one has the two that matter when many devices are
 * compared: how many times a strategy worked and how many times it failed, per connection class, one line each, the strategy itself at the
 * end of the line so lists from different devices can be merged by that text. No URLs, no account or network names.
 *
 * `ok` = tests that worked + real uses that worked; `fail` = failed tests + failures in real use; `stall` = weak failures (the app waited
 * seven seconds, patch 61), counted apart because they are weaker evidence. GOOD: it worked at least once and at least [GOOD_RATE] percent of
 * everything it did; BAD: it never worked; MIXED: in between. A strategy with no attempts (only time in use) is left out.
 * Pure, unit-tested in `StrategyShareTest`.
 */
internal object StrategyShare {
    const val GOOD_RATE = 70

    fun ok(entry: LedgerEntry): Int = entry.successes
    fun fail(entry: LedgerEntry): Int = (entry.tests - entry.testOk) + entry.realBad
    fun stall(entry: LedgerEntry): Int = entry.softBad
    fun total(entry: LedgerEntry): Int = ok(entry) + fail(entry) + stall(entry)

    /** Successes over everything the strategy did, 0-100 (0 when it did nothing). */
    fun rate(entry: LedgerEntry): Int = if (total(entry) == 0) 0 else ok(entry) * 100 / total(entry)

    fun classify(entry: LedgerEntry): ShareClass? = when {
        total(entry) == 0 -> null
        ok(entry) == 0 -> ShareClass.BAD
        rate(entry) >= GOOD_RATE -> ShareClass.GOOD
        else -> ShareClass.MIXED
    }

    /** `net=wifi ok=12 fail=1 stall=0 rate=92% s=<the whole strategy>` */
    fun line(entry: LedgerEntry): String =
        "net=${entry.net} ok=${ok(entry)} fail=${fail(entry)} stall=${stall(entry)} rate=${rate(entry)}%" +
            (StrategyVerdict.listTag(entry.line)?.let { " tag=$it" } ?: "") + " s=${entry.line}"

    /** Wi-Fi first (the connection people mostly test on), then every other class by name. */
    private fun netRank(net: String): Int = if (net == "wifi") 0 else 1

    private fun ordered(entries: List<LedgerEntry>, cls: ShareClass): List<LedgerEntry> {
        val of = entries.filter { classify(it) == cls }
        val byNet = compareBy<LedgerEntry> { netRank(it.net) }.thenBy { it.net }
        return when (cls) {
            ShareClass.GOOD, ShareClass.MIXED ->
                of.sortedWith(byNet.thenByDescending { rate(it) }.thenByDescending { ok(it) }.thenBy { it.line })
            ShareClass.BAD -> of.sortedWith(byNet.thenByDescending { fail(it) + stall(it) }.thenBy { it.line })
        }
    }

    const val LEGEND: String =
        "#legend net=connection class (wifi|mobile) ok=times it worked (tests and real use) fail=times it failed " +
            "stall=weak failures (waited 7 s) rate=ok over everything it did tag=preset|excluded when the app's own lists hold the line s=the whole strategy; " +
            "good=worked and rate>=70% mixed=worked but less often bad=never worked"

    /** [header] (one line: build, system, language, time), the legend, a summary and the three groups. */
    fun build(header: String, ledger: Map<String, LedgerEntry>): String {
        val entries = ledger.values.toList()
        val good = ordered(entries, ShareClass.GOOD)
        val mixed = ordered(entries, ShareClass.MIXED)
        val bad = ordered(entries, ShareClass.BAD)
        return buildString {
            append(header.trimEnd()).append('\n')
            append(LEGEND).append('\n')
            append("#summary good=${good.size} mixed=${mixed.size} bad=${bad.size} ok=${entries.sumOf { ok(it) }} fail=${entries.sumOf { fail(it) }} stall=${entries.sumOf { stall(it) }}\n")
            if (good.isEmpty() && mixed.isEmpty() && bad.isEmpty()) {
                append("#empty no strategy has been tested or used on this device yet\n")
                return@buildString
            }
            for ((name, group) in listOf("good" to good, "mixed" to mixed, "bad" to bad)) {
                append("#$name n=${group.size}\n")
                group.forEach { append(line(it)).append('\n') }
            }
        }
    }
}
