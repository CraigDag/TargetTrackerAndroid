package rangetarget.core.session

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
     * Across a session: whether groups grew or shrank from the first rounds to the
     * last ([sizesMrad] is each round's average group size as an angle, in order,
     * so rounds at different distances compare). Null when there are fewer than 3
     * rounds or no clear change.
     */
    fun session(sizesMrad: List<Double>): String? {
        if (sizesMrad.size < 3) return null
        val half = sizesMrad.size / 2
        val early = sizesMrad.take(half).average()
        val late = sizesMrad.takeLast(half).average()
        val pct = { a: Double, b: Double -> Math.round((a / b - 1) * 100).toInt() }
        return when {
            late > 1.25 * early -> "Groups grew as the session went on: the last rounds were about ${pct(late, early)}% bigger than the first. What changed as you went: focus, grip, getting tired?"
            early > 1.25 * late -> "Groups got smaller as the session went on: the last rounds were about ${pct(early, late)}% tighter than the first. What helped once you'd settled in?"
            else -> null
        }
    }
}
