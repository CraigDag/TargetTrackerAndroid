@file:OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)

package app.rangetarget.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import app.rangetarget.RangeApp
import app.rangetarget.data.Edit
import app.rangetarget.data.HOLDS
import app.rangetarget.data.LOOP_COLOURS
import app.rangetarget.data.PACES
import app.rangetarget.data.Marking
import app.rangetarget.data.StoredRound
import app.rangetarget.data.StoredSession
import app.rangetarget.data.real
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rangetarget.core.flags.FlagCode
import rangetarget.core.geometry.CardGeometry
import rangetarget.core.geometry.PointMm
import rangetarget.core.session.DrawnGroups
import rangetarget.core.session.DrawnLoop
import rangetarget.core.session.Goal
import rangetarget.core.session.GoalResult
import rangetarget.core.session.GroupReading
import rangetarget.core.session.missingShots
import rangetarget.core.session.Metrics
import rangetarget.core.session.Observations
import rangetarget.core.session.Patterns
import rangetarget.core.session.ShotReading
import rangetarget.core.session.ShotSource
import java.io.File

private enum class Tool(val label: String) { CIRCLE("Circle a group"), AIM("Add aim point"), REMOVE("Not a hole"), ADD("Add missed hole") }

// ---------------------------------------------------------------- circle groups

@Composable
fun CircleScreen(app: RangeApp, nav: NavHostController, sid: String, n: Int, from: String) {
    val sessions by app.store.sessions.collectAsState()
    val s = sessions.firstOrNull { it.id == sid } ?: return
    val r = s.round(n) ?: return
    var marking by remember(sid, n) { mutableStateOf(r.marking) }
    var tool by remember { mutableStateOf(Tool.CIRCLE) }
    var note by remember { mutableStateOf<String?>(null) }
    val out = DrawnGroups.measure(n, r.effectiveShots(marking), marking.loops, s.aims, r.distanceM, s.shotsPerGroup)
    val colourOf = out.groups.associate { g -> g.id to hexColour(g.colourRgb) }
    // Groups short of holes: where the missing shot may be hidden (an older hole, or a big hole that may be two).
    val hintsFor = out.groups.mapIndexedNotNull { i, g ->
        if (g.missingShots == 0) return@mapIndexedNotNull null
        val inside = r.hints.filter { h -> DrawnGroups.inside(h.centreMm, marking.loops[i].outlineMm) &&
            marking.addedShots.none { (it.centreMm - h.centreMm).radius < 4 } }
        Triple(i, g, inside)
    }
    val shownHints = hintsFor.flatMap { it.third }

    fun nextColour(): Pair<String, String> {
        val used = marking.loops.map { it.colourName }.toSet()
        return LOOP_COLOURS.firstOrNull { it.first !in used } ?: LOOP_COLOURS[marking.loops.size % LOOP_COLOURS.size]
    }

    Screen(if (from == "session") "Circle your groups" else "Markup · round $n", onBack = { nav.popBackStack() }, bottom = {
        SecondButton("Undo", enabled = marking.loops.isNotEmpty()) { marking = marking.copy(loops = marking.loops.dropLast(1)) }
        MainButton("Save groups") {
            app.store.update(sid) { ss ->
                ss.copy(rounds = ss.rounds.map { x -> if (x.number != n) x else saved(x, marking) })
            }
            nav.navigate("results/$sid/$n?from=$from") { popUpTo("circle/{sid}/{n}?from={from}") { inclusive = true } }
        }
    }) {
        if (from == "session" && r.original == null) PhotoAdvice(r.flags) {
            if (!nav.popBackStack()) nav.navigate("round/$sid/$n")
        }
        CardCanvas(
            File(app.store.sessionDir(sid), r.view), s.aims,
            out.shots.map { ShotMark(it.centreMm, it.groupId?.let(colourOf::get), it.flags.any { f -> f != FlagCode.HOLE_OUTSIDE_LOOPS }) },
            marking.loops.mapIndexed { i, l -> LoopMark(l.outlineMm, hexColour(l.colourRgb), "${i + 1}") },
            onLoop = if (tool == Tool.CIRCLE) { pts ->
                if (DrawnGroups.perimeterMm(pts) < 25) note = "That loop was too small to hold a group. Draw round the whole group."
                else {
                    val (name, rgb) = nextColour()
                    val aim = DrawnGroups.proposeAim(pts, r.effectiveShots(marking), s.aims)
                    // In the pace drill, groups are shot slow, medium, fast, rapid in turn.
                    val pace = if (s.drill == "Pace") PACES[marking.loops.size % PACES.size] else null
                    marking = marking.copy(loops = marking.loops + DrawnLoop(pts, aim, name, rgb, pace)); note = null
                }
            } else null,
            hints = shownHints.map { it.centreMm },
            onTap = { p ->
                when (tool) {
                    Tool.CIRCLE -> note = "Draw a loop round each group with one finger. Use two fingers to zoom."
                    Tool.AIM -> {
                        val hit = DrawnGroups.aimAt(s.aims, p)
                        if (hit != null && hit.number in s.aimsInUse(except = n)) note = "Aim point ${hit.number} has groups in another round, so it stays."
                        else {
                            app.store.update(sid) { it.copy(aims = DrawnGroups.toggleAim(it.aims, p, it.aimsInUse() + marking.loops.mapNotNull { l -> l.aimPointNumber })) }
                            if (hit != null) marking = marking.copy(loops = marking.loops.map { l -> if (l.aimPointNumber == hit.number) l.copy(aimPointNumber = null) else l })
                        }
                    }
                    Tool.REMOVE -> {
                        val hit = r.effectiveShots(marking).minByOrNull { (it.centreMm - p).radius }?.takeIf { (it.centreMm - p).radius < 8 }
                        if (hit == null) note = "No hole there. Tap right on a red or coloured ring."
                        else marking = if (hit in marking.addedShots) marking.copy(addedShots = marking.addedShots - hit)
                            else marking.copy(removedShotIds = marking.removedShotIds + hit.id)
                    }
                    Tool.ADD -> {
                        // A tap on a dashed ring puts the shot at that hole's middle.
                        val at = shownHints.map { it.centreMm }.minByOrNull { (it - p).radius }?.takeIf { (it - p).radius < 6 } ?: p
                        val d = r.shots.firstOrNull()?.diameterMm ?: 9.0
                        val id = DrawnGroups.addedShotId(n, marking.addedShots)
                        marking = marking.copy(addedShots = marking.addedShots + ShotReading(id, n, null, at, null, d,
                            CardGeometry.scoreByEdge(at, d), ShotSource.CLEAN, 1.0, emptyList()))
                    }
                }
            },
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Tool.entries.forEach { t -> FilterChip(tool == t, { tool = t; note = null }, { Text(t.label) }) }
        }
        note?.let { Muted(it) }
        val found = out.shots.size
        Text(when {
            found == 0 -> "No new holes found. If there should be some, use \"Add missed hole\"."
            marking.loops.isEmpty() -> "$found new hole${if (found == 1) "" else "s"} found (red). Draw a loop round each group."
            else -> "$found new holes · ${out.unassigned.size} not in a group"
        }, fontWeight = FontWeight.SemiBold)
        if (out.unassigned.isNotEmpty() && marking.loops.isNotEmpty()) Muted("Holes outside every loop (red) aren't counted. Circle them, or leave them out if they're flyers you don't want measured.")

        out.groups.forEachIndexed { i, g -> GroupEditRow(g, s.aims.map { it.number }, marking.loops[i].pace, onPace = { p ->
            marking = marking.copy(loops = marking.loops.mapIndexed { j, l -> if (j == i) l.copy(pace = p) else l })
        }, onAim = { a ->
            marking = marking.copy(loops = marking.loops.mapIndexed { j, l -> if (j == i) l.copy(aimPointNumber = a) else l })
        }, onDelete = { marking = marking.copy(loops = marking.loops.filterIndexed { j, _ -> j != i }) }) }
        marking.loops.forEachIndexed { i, l ->
            l.firedShots?.let { k ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Muted("Group ${i + 1}: you said you fired $k.") }
                    TextButton({ marking = marking.copy(loops = marking.loops.mapIndexed { j, x -> if (j == i) x.copy(firedShots = null) else x }) }) { Text("Undo") }
                }
            }
        }
        hintsFor.forEach { (i, g, inside) ->
            val older = inside.count { it.kind == "older" }; val big = inside.count { it.kind == "big" }
            Muted("Group ${i + 1} has ${g.detectedShots} of ${g.firedShots} shots. " + when {
                inside.isEmpty() -> "The missing shot may have missed the card, or landed outside the loop."
                else -> "A shot can go through an older hole and leave no new mark. The dashed yellow rings inside the loop are " +
                    listOfNotNull(older.takeIf { it > 0 }?.let { "older holes" }, big.takeIf { it > 0 }?.let { "holes big enough to be two shots" }).joinToString(" and ") +
                    ". If you remember where it went, pick \"Add missed hole\" and tap the ring."
            } + " Until then its size shows as \"at least\", and it doesn't count for goals or personal bests.")
            if (g.detectedShots > 0) TextButton({
                marking = marking.copy(loops = marking.loops.mapIndexed { j, l -> if (j == i) l.copy(firedShots = g.detectedShots) else l })
            }) { Text("I only fired ${g.detectedShots} in group ${i + 1}") }
        }
        FlagList(r.flags)
        if (from != "session" && r.original != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ marking = r.original }) { Text("Put back to original") }
            if (r.edits.isNotEmpty()) OutlinedButton({ marking = r.edits.dropLast(1).lastOrNull()?.after ?: r.original }) { Text("Undo last edit") }
        }
        if (r.edits.isNotEmpty()) Muted("Edits: " + r.edits.takeLast(5).joinToString(" · ") { "${it.what} (${timeText(it.atMillis)})" })
    }
}

/** Store a new marking, keeping the first save as the original and later ones as edits. */
private fun saved(r: StoredRound, m: Marking): StoredRound {
    if (r.original == null) return r.copy(marking = m, original = m)
    if (m == r.marking) return r
    val what = buildList {
        val dl = m.loops.size - r.marking.loops.size
        if (dl > 0) add("$dl loop${if (dl == 1) "" else "s"} added") else if (dl < 0) add("${-dl} loop${if (dl == -1) "" else "s"} removed")
        else if (m.loops != r.marking.loops) add("loops redrawn")
        if (m.removedShotIds != r.marking.removedShotIds || m.addedShots != r.marking.addedShots) add("holes fixed")
        if (m == r.original) { clear(); add("put back to original") }
    }.joinToString(", ").ifEmpty { "changed" }
    return r.copy(marking = m, edits = r.edits + Edit(System.currentTimeMillis(), what, m))
}

@Composable
private fun GroupEditRow(g: GroupReading, aimNumbers: List<Int>, pace: String?, onPace: (String?) -> Unit, onAim: (Int?) -> Unit, onDelete: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    var paceOpen by remember { mutableStateOf(false) }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ColourDot(hexColour(g.colourRgb))
            Column(Modifier.weight(1f)) {
                Text("Group ${g.loopId} · ${g.detectedShots} hole${if (g.detectedShots == 1) "" else "s"}", fontWeight = FontWeight.SemiBold)
                g.flags.firstOrNull { it.code != FlagCode.LOOP_WITHOUT_AIM_POINT }?.let { Muted(it.reason) }
            }
            Box {
                TextButton({ open = true }) { Text(aimName(g.aimPointNumber) + " ▾") }
                DropdownMenu(open, { open = false }) {
                    aimNumbers.sorted().forEach { a -> DropdownMenuItem({ Text(aimName(a)) }, { onAim(a); open = false }) }
                    DropdownMenuItem({ Text("No aim point") }, { onAim(null); open = false })
                }
            }
            IconButton(onDelete) { Icon(Icons.Filled.Delete, "Remove loop") }
        }
        Box {
            TextButton({ paceOpen = true }) { Text((pace?.let { "Pace: $it" } ?: "Pace: not said") + " ▾") }
            DropdownMenu(paceOpen, { paceOpen = false }) {
                PACES.forEach { p -> DropdownMenuItem({ Text(p) }, { onPace(p); paceOpen = false }) }
                DropdownMenuItem({ Text("Not said") }, { onPace(null); paceOpen = false })
            }
        }
    }
}

// ---------------------------------------------------------------- results

@Composable
fun GroupResult(g: GroupReading, pace: String? = null, decimalOf: List<ShotReading>? = null, goalMm: Double? = null, usual: Pair<PointMm, Int>? = null) {
    val m = g.metrics
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ColourDot(hexColour(g.colourRgb))
            Text("Group ${g.loopId} · ${aimName(g.aimPointNumber)}" + (pace?.let { " · $it" } ?: ""), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Muted("${g.detectedShots} shot${if (g.detectedShots == 1) "" else "s"}")
        }
        if (m == null || m.shots < 2) { Muted(if (m == null) "No holes in this loop." else "One hole: nothing to measure yet."); return@Panel }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Big((if (g.missingShots > 0) "At least " else "") + mm(m.extremeSpreadMm))
            Muted("group size · ${mrad(m.extremeSpreadMrad)} at ${metres(m.distanceM)}")
        }
        if (g.missingShots > 0) Text("Incomplete: ${g.detectedShots} of ${g.firedShots} shots found. The real group can be bigger. Add the missed hole with the pencil at the top if you know where it went.",
            fontSize = 14.sp, color = MaterialTheme.colorScheme.tertiary)
        goalMm?.let { gl ->
            when (Goal.check(g, gl)) {
                GoalResult.MADE -> Text("Inside your ${mm(gl)} goal", color = Good, fontWeight = FontWeight.SemiBold)
                GoalResult.UNKNOWN -> Muted("Inside your ${mm(gl)} goal so far, but not counted with shots missing.")
                else -> Text("${mm(m.extremeSpreadMm - gl)} over your ${mm(gl)} goal", color = MaterialTheme.colorScheme.tertiary)
            }
        }
        Muted("Average distance from the group's middle: ${mm(m.meanRadiusMm)}. Wide ${mm(m.horizontalSpreadMm)}, tall ${mm(m.verticalSpreadMm)}.")
        m.offsetWords?.let { Text("Group middle: $it of the aim point", color = if (it == "on the aim point") Good else MaterialTheme.colorScheme.onSurface) }
        // Club guns: where this gun usually puts groups (other sessions), and this group measured from that spot.
        val off = m.offsetFromAimMm
        if (usual != null && off != null && Metrics.words(usual.first) != "on the aim point") {
            val from = Metrics.words(off - usual.first).let { if (it == "on the aim point") "right on it" else it }
            Muted("This gun's groups usually land ${Metrics.words(usual.first)} of the aim point at ${metres(m.distanceM)} (${usual.second} groups in other sessions). From that usual spot, this group is $from.")
        }
        if (g.aimPointNumber == 0) {
            val dec = decimalOf?.sumOf { CardGeometry.decimalScore(it.centreMm, it.diameterMm) }
            Text("Score ${m.totalScore} (whole rings, card score at ${metres(m.distanceM)})" + (dec?.let { " · decimal %.1f".format(it) } ?: ""))
        }
        g.flags.filter { it.code != FlagCode.LOOP_WITHOUT_AIM_POINT && it.code != FlagCode.FEWER_HOLES_THAN_FIRED }.forEach { Text("• " + it.reason, fontSize = 13.sp, color = MaterialTheme.colorScheme.tertiary) }
    }
}

@Composable
fun ResultsScreen(app: RangeApp, nav: NavHostController, sid: String, n: Int, from: String) {
    val sessions by app.store.sessions.collectAsState()
    val s = sessions.firstOrNull { it.id == sid } ?: return
    val r = s.round(n) ?: return
    val out = s.groups(r)
    Screen("Round $n results", onBack = { nav.popBackStack() }, actions = {
        IconButton({ nav.navigate("circle/$sid/$n?from=${if (from == "session") "fix" else from}") }) { Icon(Icons.Filled.Edit, "Fix groups") }
    }, bottom = {
        when (from) {
            "session" -> {
                SecondButton("Finish") { app.store.update(sid) { it.copy(finished = true) }; nav.navigate("summary/$sid") { popUpTo("home") } }
                MainButton("Next round") { nav.navigate("round/$sid/${n + 1}") }
            }
            "markup" -> MainButton("Done") { nav.navigate("markup") { popUpTo("markup") { inclusive = true } } }
            else -> MainButton("Back") { nav.popBackStack() }
        }
    }) {
        val colourOf = out.groups.associate { it.id to hexColour(it.colourRgb) }
        CardCanvas(File(app.store.sessionDir(sid), r.view), s.aims,
            out.shots.map { ShotMark(it.centreMm, it.groupId?.let(colourOf::get)) },
            r.marking.loops.mapIndexed { i, l -> LoopMark(l.outlineMm, hexColour(l.colourRgb), "${i + 1}") })
        Panel { Label("Something to think about"); Text(Observations.round(out.groups), fontSize = 17.sp) }
        // Pace drill: the round's group sizes side by side, in pace order.
        val byPace = out.groups.mapIndexedNotNull { i, g -> r.marking.loops.getOrNull(i)?.pace?.let { p -> g.metrics?.takeIf { it.shots >= 2 }?.let { p to it.extremeSpreadMm } } }
        if (byPace.map { it.first }.distinct().size >= 2) Panel {
            Label("Group size by pace")
            PACES.filter { p -> byPace.any { it.first == p } }.forEach { p ->
                val v = byPace.filter { it.first == p }.map { it.second }.average()
                Row { Text(p.replaceFirstChar { it.uppercase() }, Modifier.weight(1f)); Text(mm(v), fontWeight = FontWeight.SemiBold) }
            }
            Muted("You set the pace; the app never times shots. What changes in your shooting as the pace goes up?")
        }
        val decimals = app.store.settings.collectAsState().value.decimalScores
        val gun = r.gunId
        val usual = remember(sessions, gun, r.distanceM) {
            gun?.let { id ->
                val p = Patterns(sessions.real().filter { it.id != sid }.flatMap { kitGroups(it) }.filter { it.gunId == id }.map { it.group }, r.distanceM)
                p.averageOffset?.takeIf { p.middlesFromAim.size >= 3 }?.let { it to p.middlesFromAim.size }
            }
        }
        out.groups.forEachIndexed { i, g ->
            GroupResult(g, r.marking.loops.getOrNull(i)?.pace, if (decimals) out.shots.filter { it.groupId == g.id } else null, s.goalMm, usual)
        }
        RoundDetails(app, s, r)
        RoundNote(app, sid, r)
        if (out.unassigned.isNotEmpty()) Muted("${out.unassigned.size} hole${if (out.unassigned.size == 1) "" else "s"} not in any group (not counted).")
        Muted("Photo read in %.1f s on this phone.".format(r.analysisMillis / 1000.0))
    }
}

// ---------------------------------------------------------------- session summary

@Composable
fun SummaryScreen(app: RangeApp, nav: NavHostController, sid: String) {
    val sessions by app.store.sessions.collectAsState()
    val s = sessions.firstOrNull { it.id == sid } ?: return
    val ctx = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    if (confirmDelete) AlertDialog({ confirmDelete = false },
        confirmButton = { TextButton({ confirmDelete = false; nav.home(); app.store.deleteSession(sid) }) { Text("Delete") } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Keep") } },
        title = { Text("Delete this session?") }, text = { Text("Its photos and results are removed from the phone. This can't be undone.") })

    Screen("Session", onBack = { if (!nav.popBackStack()) nav.home() }, actions = {
        IconButton({
            sharing = true
            scope.launch {
                val files = withContext(Dispatchers.IO) { runCatching { listOf(Export.sessionPicture(ctx, app.store, s), Export.sessionCsv(ctx, app.store, s)) }.getOrNull() }
                sharing = false
                if (files != null) Export.share(ctx, files, "*/*")
            }
        }) { Icon(Icons.Filled.Share, "Share") }
        IconButton({ confirmDelete = true }) { Icon(Icons.Filled.Delete, "Delete session") }
    }, bottom = { MainButton("Home") { nav.home() } }) {
        Text("${s.drill}${if (s.manual) " (added by hand)" else ""}", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Muted(listOfNotNull(dateText(s.createdAt), metres(s.distanceM), app.store.gun(s.gunId)?.name, app.store.ammo(s.ammoId)?.name).joinToString(" · "))
        if (sharing) Muted("Preparing the picture and spreadsheet…")
        s.averageSize()?.let { (a, b) ->
            Panel { Label("Average group size"); Big(mm(a)); Muted("${mrad(b)} · from ${s.rounds.sumOf { r -> s.groups(r).groups.count { (it.metrics?.shots ?: 0) >= 2 } }} groups")
                s.incompleteGroups().takeIf { it > 0 }?.let { k -> Muted("$k of them ${if (k == 1) "has" else "have"} shots missing, so the real average can be bigger.") } }
        }
        s.goalMm?.let { gl ->
            val all = s.rounds.flatMap { r -> s.groups(r).groups }.filter { Goal.check(it, gl) != null }
            val (unknown, known) = all.partition { Goal.check(it, gl) == GoalResult.UNKNOWN }
            val sizes = known.mapNotNull { it.metrics?.extremeSpreadMm }
            if (all.isNotEmpty()) Panel {
                Label("Goal: every group inside ${mm(gl)}")
                Big("${sizes.count { it <= gl }} of ${sizes.size}")
                Muted("groups made it. " + if (sizes.isEmpty()) "" else if (sizes.all { it <= gl }) "Time for a tighter goal?" else "Closest miss: ${mm(sizes.filter { it > gl }.min() - gl)} over.")
                if (unknown.isNotEmpty()) Muted("${unknown.size} group${if (unknown.size == 1) "" else "s"} not counted, because shots are missing.")
            }
        }
        // Did groups grow or shrink through the session? Per round, average size as an angle.
        Observations.session(s.rounds.sortedBy { it.number }.map { r ->
            s.groups(r).groups.filter { it.missingShots == 0 }.mapNotNull { it.metrics?.takeIf { m -> m.shots >= 3 }?.extremeSpreadMrad }
        })?.let { Panel { Label("Through the session"); Text(it) } }
        if (s.rounds.isNotEmpty()) OutlinedButton({ nav.navigate("patterns?sid=$sid") }, Modifier.fillMaxWidth()) { Text("Patterns in this session") }
        if (s.rounds.isEmpty()) Muted("No rounds yet.")
        s.rounds.sortedBy { it.number }.forEach { r ->
            val g = s.groups(r).groups
            val sizes = g.mapNotNull { it.metrics }.filter { it.shots >= 2 }
            Panel(Modifier.clickable { nav.navigate("results/$sid/${r.number}?from=summary") }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Round ${r.number}", fontWeight = FontWeight.SemiBold)
                        Muted("${g.size} group${if (g.size == 1) "" else "s"} · ${metres(r.distanceM)}" + (r.hold?.let { " · ${it.lowercase()}" } ?: "") +
                            (app.store.gun(r.gunId)?.let { " · ${it.name}" } ?: "") + (if (r.edits.isNotEmpty()) " · edited" else ""))
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        if (sizes.isNotEmpty()) Text(mm(sizes.map { it.extremeSpreadMm }.average()), fontWeight = FontWeight.SemiBold)
                        // Groups at the card centre are scored (Precision series): show the round's score.
                        val scored = g.filter { it.aimPointNumber == 0 }.mapNotNull { it.metrics }
                        if (scored.isNotEmpty()) Muted("score ${scored.sumOf { it.totalScore }}")
                    }
                }
                if (r.note.isNotBlank()) Text("“${r.note.trim()}”", fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
            }
        }
        if (s.rounds.isNotEmpty()) NextFocus(app, s)
        if (!s.finished && !s.manual) OutlinedButton({ nav.navigate(resumeRoute(s)) }) { Text("Carry on with this session") }
    }
}

/** Distance, gun, ammo and hold for a round, changeable afterwards (sizes as angles and comparisons follow). */
@Composable
private fun RoundDetails(app: RangeApp, s: StoredSession, r: StoredRound) {
    val kit by app.store.kit.collectAsState()
    var open by remember { mutableStateOf(false) }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label("Round details")
                Text(listOfNotNull(metres(r.distanceM), app.store.gun(r.gunId)?.name, app.store.ammo(r.ammoId)?.name, r.hold?.lowercase()).joinToString(" · "))
            }
            TextButton({ open = true }) { Text("Change") }
        }
    }
    if (!open) return
    var distance by remember(r.number) { mutableStateOf(r.distanceM) }
    var gunId by remember(r.number) { mutableStateOf(r.gunId) }
    var ammoId by remember(r.number) { mutableStateOf(r.ammoId) }
    var hold by remember(r.number) { mutableStateOf(r.hold) }
    AlertDialog({ open = false },
        title = { Text("Round ${r.number} details") },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DistancePicker(distance) { distance = it }
                KitPicker("Gun", kit.guns.map { it.id to it.name }, gunId) { gunId = it }
                KitPicker("Ammo", kit.ammo.map { it.id to it.name }, ammoId) { ammoId = it }
                KitPicker("Hold", HOLDS.map { it to it }, hold) { hold = it }
                Muted("Group sizes in mm stay the same; angles, comparisons and personal bests use the new details.")
            }
        },
        confirmButton = { TextButton({
            app.store.update(s.id) { ss -> ss.copy(rounds = ss.rounds.map { x -> if (x.number != r.number) x else x.copy(distanceM = distance, gunId = gunId, ammoId = ammoId, hold = hold) }) }
            open = false
        }) { Text("Save") } },
        dismissButton = { TextButton({ open = false }) { Text("Cancel") } },
    )
}

/**
 * Text that is saved into session [sid] a moment after typing stops, and at once when the
 * screen goes away, so the last words typed are never lost.
 */
@Composable
private fun rememberSavedText(app: RangeApp, sid: String, key: String, start: String, change: (StoredSession, String) -> StoredSession): MutableState<String> {
    val text = remember(key) { mutableStateOf(start) }
    val saved = remember(key) { mutableStateOf(start) }
    val latest by rememberUpdatedState(change)
    fun save() {
        val t = text.value
        if (t == saved.value || app.store.session(sid) == null) return
        app.store.update(sid) { latest(it, t) }
        saved.value = t
    }
    LaunchedEffect(key, text.value) { kotlinx.coroutines.delay(700); save() }
    DisposableEffect(key) { onDispose { save() } }
    return text
}

/** The shooter's own plan for next time, saved as they type and shown on Home and the next plan. */
@Composable
private fun NextFocus(app: RangeApp, s: StoredSession) {
    var text by rememberSavedText(app, s.id, s.id, s.nextFocus) { ss, t -> ss.copy(nextFocus = t) }
    Panel {
        Label("For next time")
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 2,
            placeholder = { Text("Looking at these groups, what one thing will you work on next session?") })
        Muted("Shown on the home screen and when you plan your next session.")
    }
}

/** The shooter's own note on a round, saved as they type. */
@Composable
private fun RoundNote(app: RangeApp, sid: String, r: StoredRound) {
    var text by rememberSavedText(app, sid, "$sid/${r.number}", r.note) { ss, t ->
        ss.copy(rounds = ss.rounds.map { x -> if (x.number != r.number) x else x.copy(note = t) })
    }
    Panel {
        Label("Your notes")
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 2,
            placeholder = { Text("What did you feel on the shots? What will you try next round?") })
        Muted("Saved with the round and shown on the session summary.")
    }
}
