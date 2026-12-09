package com.kinescope.app

/**
 * Patch 46: one thing that happened to a strategy in real use. Patch 53: only real use is recorded here; what a search
 * found is kept apart, per connection class, in `DpiResultsStore`, and [StrategyRating] blends the two. (The two probe
 * outcomes of patch 46 counted a search's findings twice, once there and once here, and are gone.)
 */
internal enum class StrategyOutcome(val weight: Double, val good: Boolean) {
    /** A download finished through it, or the YouTube tunnel carried real data through it. */
    REAL_OK(1.0, true),

    /** It failed in real use although another route then finished the same job. */
    REAL_BAD(1.0, false),

    /**
     * Patch 61: weak evidence against it: the YouTube app waited seven seconds with nothing back (`TunnelStall`), or it failed the
     * one-host live check of a tunnel start before a later strategy passed. Either can be a bad moment of the network, so it
     * weighs less than half of a real failure (and a failure counts double in the score, see [StrategyMemory]).
     */
    SOFT_BAD(0.4, false)
}

/**
 * What the app has learned about one strategy. The weights are sums of outcome weights that fade with time, so
 * [updatedAt] says when they were last brought up to date; [lastRealOkAt] is the last time it carried real traffic.
 */
internal data class LearnedStrategy(
    val okWeight: Double,
    val badWeight: Double,
    val updatedAt: Long,
    val lastRealOkAt: Long,
    /** Patch 91: failures in a row since the last success (any kind); drives the quarantine length and the surprise reset. */
    val badStreak: Int = 0,
    /** Patch 91: when the last failure was recorded. */
    val lastBadAt: Long = 0L,
    /** Patch 91: when a success was last COUNTED (a long video produces many healthy windows; one success per 30 minutes counts). */
    val lastCountedOkAt: Long = 0L
)

/**
 * Patch 46: the app's memory of which strategies really carried traffic, and how well. Pure: the preferences file
 * only stores the text this builds (`DpiPrefs.recordOutcomes`). Unit-tested in `StrategyMemoryTest`. Patch 53: one
 * memory per connection class (Wi-Fi, mobile data), and the real half of [StrategyRating].
 *
 * The score of a strategy is the share of good evidence with a little doubt added, so a strategy with no history
 * sits exactly in the middle ([NEUTRAL]), one that worked a few times is above it and one that kept failing below:
 * `(ok + 1) / (ok + BAD_FACTOR * bad + 2)`. Failures count double (one failure that another route survived is
 * stronger evidence than one more success), and all evidence halves every [HALF_LIFE_MS], so a strategy that worked
 * a month ago on another network does not outrank one that works today.
 */
internal object StrategyMemory {
    /** The score of a strategy nothing is known about. */
    const val NEUTRAL = 0.5

    /** Patch 91: one half-life for everything, see [StrategyPosterior]. */
    const val HALF_LIFE_MS = StrategyPosterior.HALF_LIFE_MS

    /** Patch 91: at most one success per strategy is counted in this time (a long video must not outvote a break). */
    const val OK_WINDOW_MS = 30L * 60_000L

    /** Patch 91: two failures in a row of a strategy that was doing well cut its positive evidence to this share (a rule push, not bad luck). */
    const val SURPRISE_KEEP = 0.25
    private const val SURPRISE_MEAN = 0.8

    /** How many strategies are remembered; the weakest are forgotten first. */
    const val MAX_ENTRIES = 40

    /** Patch 91: a failure counts once in the evidence; its extra cost is in the ranking (the lower quantile), see [StrategyPosterior]. */
    private const val BAD_FACTOR = 1.0

    /** Entries whose evidence has faded below this are dropped. */
    private const val NEGLIGIBLE = 0.05

    private fun fadeFactor(from: Long, now: Long): Double {
        val age = (now - from).coerceAtLeast(0L)
        return Math.pow(0.5, age.toDouble() / HALF_LIFE_MS.toDouble())
    }

    /** The entry with its weights faded up to [now]. */
    fun faded(entry: LearnedStrategy, now: Long): LearnedStrategy {
        val factor = fadeFactor(entry.updatedAt, now)
        return entry.copy(okWeight = entry.okWeight * factor, badWeight = entry.badWeight * factor, updatedAt = now.coerceAtLeast(entry.updatedAt))
    }

    /** The score of a strategy: [NEUTRAL] when nothing is known, above it with good evidence, below it with bad. */
    fun score(entry: LearnedStrategy?, now: Long): Double {
        if (entry == null) return NEUTRAL
        val f = faded(entry, now)
        return (f.okWeight + 1.0) / (f.okWeight + BAD_FACTOR * f.badWeight + 2.0)
    }

    /** Adds one outcome for [line]. A line that cannot be stored in the text form is ignored. */
    fun record(
        memory: Map<String, LearnedStrategy>,
        line: String,
        outcome: StrategyOutcome,
        now: Long
    ): Map<String, LearnedStrategy> {
        if (line.isBlank() || line.any { it == '\t' || it == '\n' || it == '\r' }) return memory
        val old = memory[line]
        val base = if (old != null) faded(old, now) else LearnedStrategy(0.0, 0.0, now, 0L)
        val next = if (outcome.good) {
            // Patch 91: a success inside the window of the last counted one adds nothing (but is still "the last time it carried traffic").
            val counted = now - base.lastCountedOkAt >= OK_WINDOW_MS
            base.copy(
                okWeight = base.okWeight + if (counted) outcome.weight else 0.0,
                updatedAt = now,
                lastRealOkAt = now,
                badStreak = 0,
                lastCountedOkAt = if (counted) now else base.lastCountedOkAt
            )
        } else {
            val before = (base.okWeight + 1.0) / (base.okWeight + base.badWeight + 2.0)
            val surprise = outcome == StrategyOutcome.REAL_BAD && base.badStreak >= 1 && before > SURPRISE_MEAN
            base.copy(
                okWeight = if (surprise) base.okWeight * SURPRISE_KEEP else base.okWeight,
                badWeight = base.badWeight + outcome.weight,
                updatedAt = now,
                badStreak = base.badStreak + 1,
                lastBadAt = now
            )
        }
        val out = LinkedHashMap(memory)
        out.remove(line)
        out[line] = next
        return trim(out, keep = line, now = now)
    }

    /** Drops what has faded away and, past [MAX_ENTRIES], the weakest entries (never [keep], the one just recorded). */
    private fun trim(memory: LinkedHashMap<String, LearnedStrategy>, keep: String?, now: Long): Map<String, LearnedStrategy> {
        memory.entries.removeAll { (line, entry) ->
            val f = faded(entry, now)
            line != keep && f.okWeight + f.badWeight < NEGLIGIBLE
        }
        while (memory.size > MAX_ENTRIES) {
            val weakest = memory.entries.filter { it.key != keep }
                .minWithOrNull(compareBy<Map.Entry<String, LearnedStrategy>> { score(it.value, now) }.thenBy { it.value.updatedAt })
                ?: break
            memory.remove(weakest.key)
        }
        return memory
    }

    /** One entry per line: `strategy TAB ok TAB bad TAB updatedAt TAB lastRealOkAt TAB badStreak TAB lastBadAt TAB lastCountedOkAt` (patch 91 added the last three). */
    fun serialize(memory: Map<String, LearnedStrategy>): String =
        memory.entries.joinToString("\n") { (line, e) ->
            listOf(
                line, e.okWeight.toString(), e.badWeight.toString(), e.updatedAt.toString(), e.lastRealOkAt.toString(),
                e.badStreak.toString(), e.lastBadAt.toString(), e.lastCountedOkAt.toString()
            ).joinToString("\t")
        }

    /** Malformed rows, negative or non-finite numbers and duplicate lines are dropped; the last duplicate wins. */
    fun parse(text: String?): Map<String, LearnedStrategy> {
        val out = LinkedHashMap<String, LearnedStrategy>()
        for (row in text.orEmpty().lineSequence()) {
            val parts = row.split('\t')
            if ((parts.size != 5 && parts.size != 8) || parts[0].isBlank()) continue
            val ok = parts[1].toDoubleOrNull()
            val bad = parts[2].toDoubleOrNull()
            val updated = parts[3].toLongOrNull()
            val lastOk = parts[4].toLongOrNull()
            if (ok == null || bad == null || updated == null || lastOk == null) continue
            if (!ok.isFinite() || !bad.isFinite() || ok < 0.0 || bad < 0.0 || updated < 0L || lastOk < 0L) continue
            // Rows written before patch 91 have five columns: no streak, and their last success counts as the last counted one.
            val streak = parts.getOrNull(5)?.toIntOrNull() ?: 0
            val lastBad = parts.getOrNull(6)?.toLongOrNull() ?: 0L
            val lastCounted = parts.getOrNull(7)?.toLongOrNull() ?: lastOk
            if (streak < 0 || lastBad < 0L || lastCounted < 0L) continue
            out.remove(parts[0])
            out[parts[0]] = LearnedStrategy(ok, bad, updated, lastOk, streak, lastBad, lastCounted)
        }
        return out
    }
}
