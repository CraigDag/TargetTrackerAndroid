package rangetarget.core.session

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.core.CvType
import org.opencv.imgcodecs.Imgcodecs
import org.opencv.imgproc.Imgproc
import rangetarget.core.OpenCvTestSupport
import rangetarget.core.card.CardFinder
import rangetarget.core.debug.DebugSink
import java.io.File

/** Phone cameras clip deep shadow to pure black; that must not be mistaken for "off the photo". */
class BlackHoleTest {
    @Test
    fun `only black reaching the edge of the view counts as off the photo`() {
        OpenCvTestSupport.load()
        val view = Mat(400, 400, CvType.CV_8UC3, Scalar(150.0, 170.0, 190.0))
        Imgproc.rectangle(view, Rect(0, 0, 60, 400), Scalar(0.0, 0.0, 0.0), -1)
        Imgproc.circle(view, Point(250.0, 200.0), 12, Scalar(0.0, 0.0, 0.0), -1)
        val shown = ChangeDetector.shownMask(view, 4.0)
        assertEquals(0.0, shown.get(200, 30)[0], "off the photo")
        assertEquals(0.0, shown.get(200, 70)[0], "a few mm next to it")
        assertEquals(255.0, shown.get(200, 250)[0], "a black hole is still looked at")
    }

    @Test
    fun `holes with pure black middles are found`() {
        OpenCvTestSupport.load()
        val folder = File(OpenCvTestSupport.repoRoot, "test_data/synthetic/realistic_sticker_s0202")
        fun img(name: String) = Imgcodecs.imread(File(folder, name).path)
        fun run(photo: Mat): RoundResult {
            val a = SessionAnalyzer(null, DebugSink.NONE)
            a.baseline(img("baseline.jpg"), "baseline.jpg")
            return a.round(photo, "round_01.jpg", 1).also { a.release() }
        }
        val normal = run(img("round_01.jpg"))
        val photo = img("round_01.jpg")
        val map = CardFinder.find(photo)!!.fit.cardToPhoto
        // Only holes showing something dark behind: white foam doesn't go black in the middle.
        val clean = normal.shots.filter { s ->
            val c = map.toPx(s.centreMm)
            s.source == ShotSource.CLEAN && photo.get(c.y.toInt(), c.x.toInt()).average() < 120
        }
        for (s in clean) Imgproc.circle(photo, map.toPx(s.centreMm), 5, Scalar(0.0, 0.0, 0.0), -1)
        val black = run(photo)
        assertTrue(clean.size >= 3, "${clean.size} dark holes")
        for (s in clean) assertTrue(black.shots.any { (it.centreMm - s.centreMm).radius < 2.0 }, "lost the hole at ${s.centreMm}")
    }
}
