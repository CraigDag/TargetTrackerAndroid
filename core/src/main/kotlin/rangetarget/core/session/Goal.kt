package rangetarget.core.session

/** Shots that were fired in this group but not found: its real size can be bigger than measured, never smaller. */
val GroupReading.missingShots: Int get() = maxOf(0, (firedShots ?: expectedShots ?: 0) - detectedShots)

/** Whether a group made a size goal. */
enum class GoalResult { MADE, MISSED, /** Small enough so far, but shots are missing. */ UNKNOWN }

object Goal {
    /** [group] against "inside [goalMm]"; null when there is nothing to measure (fewer than 2 shots). */
    fun check(group: GroupReading, goalMm: Double): GoalResult? {
        val m = group.metrics?.takeIf { it.shots >= 2 } ?: return null
        return when {
            m.extremeSpreadMm > goalMm -> GoalResult.MISSED
            group.missingShots > 0 -> GoalResult.UNKNOWN
            else -> GoalResult.MADE
        }
    }
}
