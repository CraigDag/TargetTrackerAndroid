package app.rangetarget

import android.util.Log
import app.rangetarget.data.Demo
import app.rangetarget.data.Gun
import app.rangetarget.data.TargetItem
import app.rangetarget.data.PACES
import app.rangetarget.data.Store
import app.rangetarget.ui.Export
import java.io.File

/**
 * Builds the sample session end to end without taps (painted loops filled in
 * as the groups), for the automatic check on an emulator. Logs how long each
 * step took on the device.
 */
object AutoDemo {
    const val ID = "sample-check"
    private const val SAMPLE_GUN = "sample-gun"
    private const val SAMPLE_CARD = "sample-card"

    fun run(app: RangeApp) {
        app.engine.start("auto-demo") {
            val t0 = System.currentTimeMillis()
            app.store.deleteSession(ID)
            Demo.create(app.store, ID)
            val dir = app.store.sessionDir(ID)
            // A sample gun, and the card as a target with a photo, so the kit and per-gun screens have something to show.
            val k = app.store.kit.value
            val gun = k.guns.firstOrNull { it.id == SAMPLE_GUN } ?: Gun(SAMPLE_GUN, "Sample club pistol", "9 mm", "Red Dot")
            val card = k.targets.firstOrNull { it.id == SAMPLE_CARD } ?: run {
                val tmp = Demo.copyAsset(app, Demo.assetFor(0), File(app.cacheDir, "sample-card.jpg"))
                TargetItem(SAMPLE_CARD, "ISSF 25 m precision card", "ISSF 25 m precision / 50 m pistol", app.store.saveKitPhoto(SAMPLE_CARD, tmp)).also { tmp.delete() }
            }
            app.store.saveKit(k.copy(guns = k.guns.filter { it.id != SAMPLE_GUN } + gun, targets = k.targets.filter { it.id != SAMPLE_CARD } + card))
            app.store.update(ID) { it.copy(gunId = SAMPLE_GUN) }
            Demo.copyAsset(app, Demo.assetFor(0), File(dir, "baseline.jpg"))
            app.store.update(ID) { it.copy(baselinePhoto = "baseline.jpg") }
            app.engine.baseline(ID)
            for (n in 1..Demo.ROUNDS) {
                // From round 2 on, carry on from saved state, as after the app was closed.
                if (n > 1) app.engine.forget()
                val name = "r%02d.jpg".format(n)
                Demo.copyAsset(app, Demo.assetFor(n), File(dir, name))
                app.engine.round(ID, n, name, if (n == 2) 25.0 else 12.0, SAMPLE_GUN, null)
                app.store.update(ID) { s -> s.copy(rounds = s.rounds.map { r -> if (r.number != n) r else r.copy(marking = r.marking.copy(loops = r.paintLoops), original = r.marking.copy(loops = r.paintLoops)) }) }
            }
            app.store.update(ID) { it.copy(goalMm = 35.0, nextFocus = "Example: keep the front sight sharp all the way through the trigger press.", rounds = it.rounds.map { r -> if (r.number == 1) r.copy(note = "Example note: felt the trigger pull wander on group 2.", hold = "Two hands", marking = r.marking.copy(loops = r.marking.loops.mapIndexed { i, l -> l.copy(pace = PACES[i % 4]) })) else r }) }
            app.store.update(ID) { it.copy(finished = true, demo = false) } // so the Stats screens have something to show
            val s = app.store.session(ID)!!
            Log.i("RangeTarget", "demo ready in ${System.currentTimeMillis() - t0} ms: " +
                s.rounds.joinToString { r -> "round ${r.number}: ${r.shots.size} holes, ${s.groups(r).groups.size} groups, ${r.analysisMillis} ms" })
            // Backup round trip: export everything, restore into an empty folder, and check the sample session comes back whole.
            runCatching {
                val zip = Export.everything(app, app.store)
                val check = File(app.cacheDir, "restore-check").apply { deleteRecursively() }
                val other = Store(check)
                val r = zip.inputStream().use { other.restore(it) }
                val back = other.session(ID)
                val photoBack = other.kit.value.targets.firstOrNull { it.id == SAMPLE_CARD }?.photo?.let { other.file(it).isFile } == true
                val ok = back != null && back.rounds.size == s.rounds.size && back.rounds.all { File(other.sessionDir(ID), it.view).exists() } && photoBack
                Log.i("RangeTarget", "backup restore check ${if (ok) "ok" else "FAILED"}: ${r.sessionsAdded} sessions added")
                check.deleteRecursively(); zip.delete()
            }.onFailure { Log.i("RangeTarget", "backup restore check FAILED: $it") }
        }
    }
}
