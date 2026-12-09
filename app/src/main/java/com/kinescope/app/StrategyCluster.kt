package com.kinescope.app

/**
 * Patch 91: which family a strategy belongs to. Sixty-odd command lines differ mostly in numbers (split offsets, fake TTLs); what a
 * censor reacts to is the METHOD. The key is the method the line OPENS with, plus three flags, with every number stripped:
 *
 * - the leading method: `s` split, `d` disorder, `o` out-of-band byte, `q` disorder with an out-of-band byte, `f` fake packet, `r` TLS
 *   record split (`?` when the line has none of them);
 * - flags: `sni` (an offset relative to the server name, `+s` / `+sm`, anywhere in the line), `auto` (an auto group, `-A...`), `quic`
 *   (`-Q...`, UDP).
 *
 * The full set of methods plus a step-count bucket was tried first, as the review suggested: the 59 bundled lines are mostly long chains of
 * several methods and fell into 54 families, which tells a line nothing about its relatives. The leading method gives 24. Used for two
 * things only: (1) a line nobody has tested starts from what its siblings did on this network ([StrategyPosterior.priors]) and (2) a
 * search may try one representative per family first. The letters follow ByeDPI's own option names; check them against the `ciadpi` build
 * in use (`ciadpi --help`) before relying on a new letter. Whether a family really predicts its members still has to be checked on tester
 * logs (within-family agreement must beat between-family agreement), see ROADMAP. Pure, unit-tested in `StrategyClusterTest`.
 */
internal object StrategyCluster {
    private val methodLetters = setOf('s', 'd', 'o', 'q', 'f', 'r')

    fun key(line: String): String {
        var first: Char? = null
        var sni = false
        var auto = false
        var quic = false
        for (token in line.trim().split(Regex("\\s+"))) {
            if (token.length < 2 || token[0] != '-' || token[1] == '-') continue
            val letter = token[1]
            when {
                letter == 'A' -> auto = true
                letter == 'Q' -> quic = true
                letter in methodLetters -> {
                    if (first == null) first = letter
                    if (token.contains("+s")) sni = true
                }
            }
        }
        return (first?.toString() ?: "?") + (if (sni) "+sni" else "") + (if (auto) "+auto" else "") + (if (quic) "+quic" else "")
    }

    /** One representative per family, in the order given: the first line of each key. */
    fun representatives(lines: List<String>): List<String> {
        val seen = HashSet<String>()
        return lines.filter { seen.add(key(it)) }
    }
}
