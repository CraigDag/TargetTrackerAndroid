@file:OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)

package app.rangetarget.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import app.rangetarget.RangeApp
import app.rangetarget.data.StoredSession
import app.rangetarget.data.real
import rangetarget.core.session.missingShots
import rangetarget.core.geometry.CardGeometry
import rangetarget.core.geometry.PointMm
import rangetarget.core.session.PatternGroup
import rangetarget.core.session.Patterns
import kotlin.math.abs
import kotlin.math.max

/** One measured group with the kit it was shot with, for patterns and comparisons. */
data class KitGroup(val group: PatternGroup, val gunId: String?, val ammoId: String?, val sessionId: String, val pace: String? = null, val hold: String? = null, val takenAt: Long = 0,
    /** False when shots are missing: the group may really be bigger. */
    val complete: Boolean = true)

/** Every circled group in [s] with 2+ shots, with its shots, aim point and distance. */
fun kitGroups(s: StoredSession): List<KitGroup> = s.rounds.flatMap { r ->
    val out = s.groups(r)
    val byId = out.shots.associateBy { it.id }
    val aimAt = s.aims.associate { it.number to it.centreMm }
    out.groups.mapIndexedNotNull { i, g ->
        val shots = g.shotIds.mapNotNull { byId[it]?.centreMm }
        if (shots.size < 2) null
        else KitGroup(PatternGroup(shots, g.aimPointNumber?.let { aimAt[it] }, r.distanceM), r.gunId, r.ammoId, s.id,
            r.marking.loops.getOrNull(i)?.pace, r.hold, r.takenAt, g.missingShots == 0)
    }
}

/**
 * Patterns across groups (docs/SPEC.md, Patterns): where shots land around each
 * group's middle, where group middles land around their aim points, and plain
 * notes with a question each. [sid] starts on that session; null starts on all.
 */
@Composable
fun PatternsScreen(app: RangeApp, nav: NavHostController, sid: String?) {
    val everything by app.store.sessions.collectAsState()
    // The sample session only shows when looked at on its own.
    val sessions = remember(everything, sid) { everything.filter { !it.demo || it.id == sid } }
    val settings by app.store.settings.collectAsState()
    val kit by app.store.kit.collectAsState()
    var scope by remember { mutableStateOf(if (sid != null) "this" else "all") }
    var gunId by remember { mutableStateOf<String?>(null) }
    val all = remember(sessions) { sessions.flatMap { kitGroups(it) } }
    val chosen = when (scope) {
        "this" -> all.filter { it.sessionId == sid }
        "last5" -> sessions.real().take(5).map { it.id }.toSet().let { ids -> all.filter { it.sessionId in ids } }
        else -> sessions.real().map { it.id }.toSet().let { ids -> all.filter { it.sessionId in ids } }
    }.filter { gunId == null || it.gunId == gunId }
    val ref = settings.defaultDistanceM
    val p = remember(chosen, ref) { Patterns(chosen.map { it.group }, ref) }

    Screen("Patterns", onBack = { nav.popBackStack() }) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (sid != null) FilterChip(scope == "this", { scope = "this" }, { Text("This session") })
            FilterChip(scope == "last5", { scope = "last5" }, { Text("Last 5 sessions") })
            FilterChip(scope == "all", { scope = "all" }, { Text("All sessions") })
        }
        val gunsUsed = kit.guns.filter { g -> all.any { it.gunId == g.id } }
        if (gunsUsed.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(gunId == null, { gunId = null }, { Text("Any gun") })
            gunsUsed.forEach { g -> FilterChip(gunId == g.id, { gunId = g.id }, { Text(g.name) }) }
        }
        Muted("${p.shotCount} shots in ${p.groups.size} groups. Sizes are shown as they would be at ${metres(ref)}, so groups shot at other distances compare fairly.")

        Panel {
            Label("Shots around each group's middle")
            ShotPlot(p.aroundMiddle, null, Modifier.fillMaxWidth().aspectRatio(1f))
            Muted("Every group laid on top of the others, middle to middle. The shape shows how your shots spread. The circle is the 10 ring for scale.")
        }
        if (p.middlesFromAim.isNotEmpty()) Panel {
            Label("Group middles around the aim point")
            ShotPlot(p.middlesFromAim, p.averageOffset, Modifier.fillMaxWidth().aspectRatio(1f))
            Muted("Each dot is one group's middle; the cross is the aim point and the ring is their average. The circle is the 10 ring for scale.")
        }
        p.notes().forEach { n ->
            Panel {
                Text(n.title, fontWeight = FontWeight.SemiBold)
                Text(n.text)
                Text(n.question, fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** Dots in mm about a cross at the middle, with the 10 ring drawn for scale and an optional average ring. */
@Composable
fun ShotPlot(points: List<PointMm>, average: PointMm?, modifier: Modifier) {
    val dot = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outline
    val mark = MaterialTheme.colorScheme.tertiary
    val ten = CardGeometry.ringDiameterMm(10) / 2
    Canvas(modifier) {
        val reach = max(ten * 1.4, (points.maxOfOrNull { max(abs(it.x), abs(it.y)) } ?: 0.0) * 1.15)
        val k = (size.minDimension / 2 / reach).toFloat()
        val c = Offset(size.width / 2, size.height / 2)
        fun at(p: PointMm) = Offset(c.x + p.x.toFloat() * k, c.y - p.y.toFloat() * k)
        drawCircle(grid, (ten * k).toFloat(), c, style = Stroke(1.dp.toPx()))
        drawLine(grid, Offset(0f, c.y), Offset(size.width, c.y), 1.dp.toPx())
        drawLine(grid, Offset(c.x, 0f), Offset(c.x, size.height), 1.dp.toPx())
        points.forEach { drawCircle(dot.copy(alpha = 0.55f), 4.dp.toPx(), at(it)) }
        average?.let { drawCircle(mark, 8.dp.toPx(), at(it), style = Stroke(2.5.dp.toPx())) }
        val s = 6.dp.toPx()
        drawLine(Color.Red, Offset(c.x - s, c.y), Offset(c.x + s, c.y), 2.dp.toPx())
        drawLine(Color.Red, Offset(c.x, c.y - s), Offset(c.x, c.y + s), 2.dp.toPx())
    }
}

/** Average group size per gun (or ammo), mm at the reference distance, for the stats screen. */
@Composable
fun KitComparison(title: String, rows: List<Pair<String, List<PatternGroup>>>, refM: Double, sorted: Boolean = true) {
    val shown = rows.filter { it.second.isNotEmpty() }
    if (shown.size < 2) return
    Panel {
        Label(title)
        val sizes = shown.map { (name, gs) -> Triple(name, gs.size, gs.map { g -> spreadMm(g) * refM / g.distanceM }.average()) }
        val best = sizes.maxOf { it.third }
        (if (sorted) sizes.sortedBy { it.third } else sizes).forEach { (name, n, size) ->
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(name, fontWeight = FontWeight.SemiBold)
                    Muted("$n group${if (n == 1) "" else "s"}${if (n < 5) " · too few to tell yet" else ""}")
                }
                Text(mm(size), fontWeight = FontWeight.SemiBold)
            }
            LinearProgressIndicator(progress = { (size / best).toFloat() }, Modifier.fillMaxWidth().height(6.dp))
        }
        Muted("Average group size (widest two shots) as at ${metres(refM)}. Smaller is tighter. Many things change between sessions, so treat a gap as a question, not an answer.")
    }
}

private fun spreadMm(g: PatternGroup): Double {
    var es = 0.0
    for (i in g.shotsMm.indices) for (j in i + 1 until g.shotsMm.size) es = max(es, (g.shotsMm[i] - g.shotsMm[j]).radius)
    return es
}

/** Smallest group per distance and shot count (the counts shot most), for the stats screen. */
@Composable
fun PersonalBests(groups: List<KitGroup>) {
    // Group by distance (rounded to the metre) and shot count; keep the common counts only.
    val buckets = groups.filter { it.complete && it.group.shotsMm.size >= 3 }
        .groupBy { Math.round(it.group.distanceM).toInt() to it.group.shotsMm.size }
        .filter { it.value.size >= 2 }
    if (buckets.isEmpty()) return
    Panel {
        Label("Personal bests")
        buckets.entries.sortedWith(compareBy({ it.key.first }, { -it.key.second })).take(4).forEach { (key, gs) ->
            val best = gs.minBy { spreadMm(it.group) }
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${key.second}-shot group at ${key.first} m", fontWeight = FontWeight.SemiBold)
                    Muted("${dateText(best.takenAt)} · best of ${gs.size}")
                }
                Text(mm(spreadMm(best.group)), fontWeight = FontWeight.SemiBold)
            }
        }
        Muted("Smallest group (widest two shots) for each distance and number of shots you've shot at least twice. Groups with missing shots don't count.")
    }
}

/** Where each gun's groups land from the aim point on average, with a question; guns with 3+ aimed groups. */
@Composable
fun GunLanding(rows: List<Pair<String, List<PatternGroup>>>, refM: Double) {
    val shown = rows.mapNotNull { (name, gs) ->
        val p = Patterns(gs, refM)
        p.averageOffset?.takeIf { p.middlesFromAim.size >= 3 }?.let { Triple(name, p.middlesFromAim.size, it) }
    }
    if (shown.isEmpty()) return
    Panel {
        Label("Where groups land, by gun")
        shown.forEach { (name, n, off) ->
            Text(name, fontWeight = FontWeight.SemiBold)
            Muted("On average ${rangetarget.core.session.Metrics.words(off).let { if (it == "on the aim point") "on the aim point" else "$it of the aim point" }} (as at ${metres(refM)}), from $n groups.")
        }
        Muted("A steady offset with one gun can come from its sights or from how you hold it. Do other shooters see the same with that gun?")
    }
}

/**
 * Two sessions side by side (for example before and after changing grip): group
 * size, where groups land, and the shape of the spread. Sizes are as at the
 * default distance so sessions at 12 m and 25 m compare.
 */
@Composable
fun CompareScreen(app: RangeApp, nav: NavHostController) {
    val sessions by app.store.sessions.collectAsState()
    val settings by app.store.settings.collectAsState()
    val usable = sessions.real().filter { s -> kitGroups(s).isNotEmpty() }
    var aId by remember { mutableStateOf(usable.getOrNull(1)?.id) }
    var bId by remember { mutableStateOf(usable.getOrNull(0)?.id) }
    val ref = settings.defaultDistanceM
    Screen("Compare sessions", onBack = { nav.popBackStack() }) {
        if (usable.size < 2) { Muted("Shoot two or more sessions to compare them."); return@Screen }
        Muted("Pick two sessions, for example before and after a change you're trying. Sizes are as at ${metres(ref)}.")
        val a = usable.firstOrNull { it.id == aId }; val b = usable.firstOrNull { it.id == bId }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SessionPick("First", usable, aId, Modifier.weight(1f)) { aId = it }
            SessionPick("Second", usable, bId, Modifier.weight(1f)) { bId = it }
        }
        if (a == null || b == null) return@Screen
        val pa = remember(a, ref) { Patterns(kitGroups(a).map { it.group }, ref) }
        val pb = remember(b, ref) { Patterns(kitGroups(b).map { it.group }, ref) }
        fun avgSize(p: Patterns) = p.groups.map { g -> spreadMm(g) * ref / g.distanceM }.average()
        Panel {
            Label("Average group size")
            Row {
                Column(Modifier.weight(1f)) { Big(mm(avgSize(pa))); Muted("${pa.groups.size} groups") }
                Column(Modifier.weight(1f)) { Big(mm(avgSize(pb))); Muted("${pb.groups.size} groups") }
            }
            val d = avgSize(pb) - avgSize(pa)
            Muted(when {
                kotlin.math.abs(d) < 2 -> "About the same size."
                d < 0 -> "The second session's groups were ${mm(-d)} smaller on average."
                else -> "The second session's groups were ${mm(d)} bigger on average."
            } + if (pa.groups.size < 5 || pb.groups.size < 5) " With so few groups, treat this as a hint, not a result." else "")
        }
        Panel {
            Label("Where groups land")
            Row {
                listOf(pa, pb).forEach { p ->
                    Text(p.averageOffset?.let { o -> rangetarget.core.session.Metrics.words(o).let { if (it == "on the aim point") it else "$it of the aim point" } } ?: "no aim points",
                        Modifier.weight(1f))
                }
            }
        }
        Panel {
            Label("Shots around each group's middle")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ShotPlot(pa.aroundMiddle, null, Modifier.weight(1f).aspectRatio(1f))
                ShotPlot(pb.aroundMiddle, null, Modifier.weight(1f).aspectRatio(1f))
            }
            Muted("Each dot is a shot, placed from its own group's middle. The circle is the 10 ring for scale. What's different about the shape?")
        }
    }
}

@Composable
private fun SessionPick(label: String, sessions: List<StoredSession>, selected: String?, modifier: Modifier, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val s = sessions.firstOrNull { it.id == selected }
    Box(modifier) {
        OutlinedButton({ open = true }, Modifier.fillMaxWidth()) {
            Column {
                Text(label, fontSize = 11.sp)
                Text(s?.let { dateText(it.createdAt) } ?: "Pick a session", fontWeight = FontWeight.SemiBold)
            }
        }
        DropdownMenu(open, { open = false }) {
            sessions.forEach { x -> DropdownMenuItem({ Text("${dateText(x.createdAt)} · ${x.drill}") }, { onPick(x.id); open = false }) }
        }
    }
}
