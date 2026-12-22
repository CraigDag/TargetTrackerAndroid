package rangetarget.core.session

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * One-line round observations phrased as a question (docs/SPEC.md, App v1,
 * Round results). They point at what the numbers show and leave the diagnosis
 * to the shooter.
 */
object Observations {
    fun round(groups: List<GroupReading>): String {
        val measured = groups.filter { (it.metrics?.shots ?: 0) >= 2 }
        if (measured.isEmpty()) return if (groups.isEmpty()) "No groups circled yet." else "Too few holes in a group to measure it. Did every shot land on the card?"
        val directions = measured.mapNotNull { g -> g.metrics?.offsetWords?.takeIf { it != "on the aim point" }?.substringAfter(" mm ")?.split(" ")?.toSet() }
        if (measured.size >= 2 && directions.size == measured.size) {
            val shared = directions.reduce { a, b -> a intersect b }
            if (shared.isNotEmpty()) return "Every group landed ${shared.sorted().joinToString(" ")} of its aim point. What might move every shot the same way?"
        }
        if (measured.size >= 2) {
            val big = measured.maxBy { it.metrics!!.extremeSpreadMm }; val small = measured.minBy { it.metrics!!.extremeSpreadMm }
            if (big.metrics!!.extremeSpreadMm > 1.6 * small.metrics!!.extremeSpreadMm)
                return "Group ${big.loopId} was much bigger than group ${small.loopId}. What felt different while you shot it?"
            return "The groups were a similar size. What did you do the same each time?"
        }
        val m = measured.single().metrics!!
        return m.offsetWords?.let { if (it == "on the aim point") "This group is centred on its aim point. What did you focus on?" else "This group landed $it. Where did you think the shots went?" }
            ?: "How did this group feel compared with how it looks?"
    }

    /**
     * Across a session: whether groups grew or shrank from the first rounds to the last.
     * [sizesMrad] is each round's group sizes as angles, in order, so rounds at different
     * distances compare; leave out groups with missing shots, whose size isn't known.
     *
     * Group sizes jump about a lot by chance: a shooter whose shooting doesn't change at
     * all often shoots one 5-shot group half as big again as the next. So a change is only
     * mentioned if it is both big enough to matter and clearly more than that.
     */
    fun session(sizesMrad: List<List<Double>>): String? {
        val rounds = sizesMrad.map { r -> r.filter { it > 0 } }.filter { it.isNotEmpty() }
        if (rounds.size < 3) return null
        val half = rounds.size / 2
        val early = rounds.take(half).flatten(); val late = rounds.takeLast(half).flatten()
        if (early.size < MIN_TREND_GROUPS || late.size < MIN_TREND_GROUPS) return null
        // Compared as ratios (logs), so "twice as big" and "half as big" weigh the same.
        val a = early.map { ln(it) }; val b = late.map { ln(it) }
        val scatter = max(CHANCE_SPREAD, sqrt((a.sumOf { (it - a.average()).pow(2) } + b.sumOf { (it - b.average()).pow(2) }) / (a.size + b.size - 2)))
        val change = b.average() - a.average()
        if (abs(change) < CLEAR * scatter * sqrt(1.0 / a.size + 1.0 / b.size) || abs(change) < ln(1.25)) return null
        val pct = ((exp(abs(change)) - 1) * 100).roundToInt()
        return if (change > 0) "Groups grew as the session went on: the last rounds were about $pct% bigger than the first. What changed as you went: focus, grip, getting tired?"
        else "Groups got smaller as the session went on: the first rounds were about $pct% bigger than the last. What helped once you'd settled in?"
    }

    /** Fewest groups at each end of a session to say anything about a trend. */
    private const val MIN_TREND_GROUPS = 3
    /** How much sizes of 5-shot groups vary by chance alone (standard deviation of their log). */
    private const val CHANCE_SPREAD = 0.28
    /** How many times the chance variation a change must be to be mentioned (about 1 false note in 50 sessions). */
    private const val CLEAR = 2.3
}
