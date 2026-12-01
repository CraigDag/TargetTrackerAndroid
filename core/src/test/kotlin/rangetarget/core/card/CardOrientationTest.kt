package rangetarget.core.card

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.opencv.imgcodecs.Imgcodecs
import rangetarget.core.OpenCvTestSupport
import java.io.File

class CardOrientationTest {
    private fun turnsFor(path: String, k: Int): CardOrientation.Result {
        OpenCvTestSupport.load()
        val photo = Imgcodecs.imread(File(OpenCvTestSupport.repoRoot, path).path)
        val turned = CardOrientation.turned(photo, k)
        val found = CardFinder.find(turned)!!
        return CardOrientation.measure(found.edges.view).also { found.edges.view.image.release(); found.edges.paperMask.release() }
    }

    @Test
    fun `a synthetic card photographed on its side or upside down is turned back`() {
        for (k in 0..3) {
            val r = turnsFor("test_data/synthetic/realistic_sticker_s0202/baseline.jpg", k)
            // Turning the photo k quarter turns clockwise needs (4 - k) more to come back.
            println("synthetic turned $k: ${r.scores.map { "%.1f".format(it) }}")
            assertEquals((4 - k) % 4, r.turns, "photo turned $k: scores ${r.scores}")
        }
    }

    @Test
    fun `the real photo, which lies a quarter turn to the right, is turned back to the left`() {
        val r = turnsFor("test_data/real/2026-11-21_card01_final.jpg", 0)
        println("real: ${r.scores.map { "%.1f".format(it) }}")
        assertEquals(3, r.turns, "scores ${r.scores}")
    }
}
