package rangetarget.core.card

import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Rect
import org.opencv.imgproc.Imgproc
import rangetarget.core.geometry.CardGeometry
import rangetarget.core.geometry.PointMm
import rangetarget.core.session.DigitReader
import kotlin.math.roundToInt

/**
 * Which way up the card is in a photo (docs/SPEC.md, Image processing). The
 * rings look the same at any quarter turn, so a photo taken with the phone on
 * its side still "finds" the card, just turned. The printed ring numbers on the
 * four axes are upright on the card, so the turn that makes them read as the
 * right numbers is the one that makes the photo upright.
 */
object CardOrientation {
    /** Rings whose numbers are printed dark on the beige (7 and 8 are white on the black). */
    private val RINGS = 1..6
    /** Square patch around each number, mm: wide enough for the number, clear of the ring lines 12.5 mm either side. */
    private const val PATCH_MM = 18.0
    /** The winning turn must beat the next best by this much (summed similarity) to be trusted. */
    const val MARGIN = 1.5

    data class Result(val turns: Int, val scores: List<Double>)

    /**
     * Quarter turns clockwise (0–3) that would make the photo behind [view] upright,
     * with each turn's score. 0 when the numbers can't be read well enough to say.
     */
    fun measure(view: TopDown): Result {
        val gray = Mat(); Imgproc.cvtColor(view.image, gray, Imgproc.COLOR_BGR2GRAY)
        val half = PATCH_MM / 2 * view.pxPerMm
        val patches = ArrayList<Pair<Mat, Int>>()
        for (n in RINGS) {
            val r = (CardGeometry.ringRadiusMm(n) + CardGeometry.ringRadiusMm(n + 1)) / 2
            for (p in listOf(PointMm(r, 0.0), PointMm(-r, 0.0), PointMm(0.0, r), PointMm(0.0, -r))) {
                val c = view.toPx(p)
                val x0 = (c.x - half).roundToInt(); val y0 = (c.y - half).roundToInt(); val s = (2 * half).roundToInt()
                if (x0 < 0 || y0 < 0 || x0 + s > gray.cols() || y0 + s > gray.rows()) continue
                val ink = darkMarks(gray.submat(Rect(x0, y0, s, s))) ?: continue
                patches += ink to n
            }
        }
        gray.release()
        val scores = (0..3).map { k ->
            patches.sumOf { (ink, n) ->
                val turned = turn(ink, k)
                DigitReader.score(turned, n).also { if (turned !== ink) turned.release() }
            }
        }
        patches.forEach { it.first.release() }
        if (patches.size < 6) return Result(0, scores)
        val order = scores.indices.sortedByDescending { scores[it] }
        val best = order[0]
        return Result(if (scores[best] - scores[order[1]] >= MARGIN) best else 0, scores)
    }

    /** The printed marks in a patch as a 0/255 mask, or null if the patch holds no clear marks. */
    private fun darkMarks(patch: Mat): Mat? {
        val mask = Mat()
        val t = Imgproc.threshold(patch, mask, 0.0, 255.0, Imgproc.THRESH_BINARY_INV or Imgproc.THRESH_OTSU)
        val mean = Core.mean(patch).`val`[0]
        val dark = Core.countNonZero(mask).toDouble() / (patch.rows() * patch.cols())
        // A number is a small share of the patch and clearly darker than the paper.
        if (dark < 0.02 || dark > 0.35 || mean - t < 25) { mask.release(); return null }
        return mask
    }

    private fun turn(m: Mat, k: Int): Mat = when (k) {
        1 -> Mat().also { Core.rotate(m, it, Core.ROTATE_90_CLOCKWISE) }
        2 -> Mat().also { Core.rotate(m, it, Core.ROTATE_180) }
        3 -> Mat().also { Core.rotate(m, it, Core.ROTATE_90_COUNTERCLOCKWISE) }
        else -> m
    }

    /** [photo] turned [k] quarter turns clockwise (a new Mat), or [photo] itself for 0. */
    fun turned(photo: Mat, k: Int): Mat = turn(photo, ((k % 4) + 4) % 4)
}
