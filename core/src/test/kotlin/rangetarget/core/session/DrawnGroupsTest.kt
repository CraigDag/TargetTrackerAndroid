package rangetarget.core.session

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rangetarget.core.geometry.PointMm

/** Fixes made on the circle screen must never move a shot or a saved group. */
class DrawnGroupsTest {
    private fun shot(id: String, x: Double, y: Double) = ShotReading(id, 1, null, PointMm(x, y), null, 9.0, 5, ShotSource.CLEAN, 1.0, emptyList())
    private fun loop(x: Double, y: Double, aim: Int? = null, fired: Int? = null) =
        DrawnLoop(listOf(PointMm(x - 20, y - 20), PointMm(x + 20, y - 20), PointMm(x + 20, y + 20), PointMm(x - 20, y + 20)), aim, firedShots = fired)

    @Test
    fun `a hole added after another was taken away gets an id of its own`() {
        val a1 = shot(DrawnGroups.addedShotId(1, emptyList()), 0.0, 0.0)
        val a2 = shot(DrawnGroups.addedShotId(1, listOf(a1)), 0.0, 0.0)
        val a3 = shot(DrawnGroups.addedShotId(1, listOf(a2)), 0.0, 0.0)
        assertEquals(listOf("r1a01", "r1a02", "r1a03"), listOf(a1, a2, a3).map { it.id })
    }

    @Test
    fun `shots stay in the loop drawn round them even if ids repeat (sessions saved by older builds)`() {
        val out = DrawnGroups.measure(1, listOf(shot("r1a02", 0.0, 0.0), shot("r1a02", 100.0, 0.0), shot("r1s01", 5.0, 0.0)),
            listOf(loop(0.0, 0.0), loop(100.0, 0.0)), emptyList(), 12.0)
        assertEquals(listOf(2, 1), out.groups.map { it.detectedShots })
    }

    @Test
    fun `removing an aim point leaves the other aim points and saved groups alone`() {
        val aims = listOf(AimPoint(0, PointMm(0.0, 0.0), "centre"), AimPoint(1, PointMm(-150.0, 150.0), "found"), AimPoint(2, PointMm(150.0, 150.0), "found"), AimPoint(3, PointMm(-150.0, -150.0), "found"))
        val shots = listOf(shot("a", 152.0, 160.0), shot("b", 148.0, 160.0))
        val before = DrawnGroups.measure(1, shots, listOf(loop(150.0, 150.0, 2)), aims, 12.0).groups[0].metrics!!.offsetWords
        val without1 = DrawnGroups.toggleAim(aims, PointMm(-148.0, 151.0))
        assertEquals(listOf(0, 2, 3), without1.map { it.number })
        assertEquals(before, DrawnGroups.measure(1, shots, listOf(loop(150.0, 150.0, 2)), without1, 12.0).groups[0].metrics!!.offsetWords)
        // A new aim point never takes a number a saved group already uses.
        val without3 = DrawnGroups.toggleAim(without1, PointMm(-150.0, -150.0))
        assertEquals(4, DrawnGroups.toggleAim(without3, PointMm(0.0, 200.0), inUse = setOf(2, 3)).last().number)
        assertEquals(3, DrawnGroups.toggleAim(without3, PointMm(0.0, 200.0)).last().number)
    }

    @Test
    fun `a group with shots missing can miss a goal but not make it`() {
        val shots = listOf(shot("a", 0.0, 0.0), shot("b", 10.0, 0.0), shot("c", 0.0, 8.0), shot("d", 6.0, 6.0))
        fun group(fired: Int?) = DrawnGroups.measure(1, shots, listOf(loop(0.0, 0.0, fired = fired)), emptyList(), 12.0, expectedShots = 5).groups[0]
        assertEquals(1, group(null).missingShots)
        assertEquals(GoalResult.UNKNOWN, Goal.check(group(null), 30.0))
        assertEquals(GoalResult.MISSED, Goal.check(group(null), 9.0))
        // The shooter says only 4 were fired: nothing is missing.
        assertEquals(0, group(4).missingShots)
        assertEquals(GoalResult.MADE, Goal.check(group(4), 30.0))
    }
}
