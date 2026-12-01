package rangetarget.core.session

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc
import rangetarget.core.OpenCvTestSupport

class EdgeStripTest {
    @Test
    fun `strips along the paper edge go, holes stay even when the edge clips them`() {
        OpenCvTestSupport.load()
        val ppm = 4.0
        val paper = Mat.zeros(400, 400, CvType.CV_8UC1)
        Imgproc.rectangle(paper, Rect(20, 20, 360, 360), Scalar(255.0), -1)
        val usable = Mat(400, 400, CvType.CV_8UC1, Scalar(255.0))
        val holes = Mat.zeros(400, 400, CvType.CV_8UC1)
        // A thin strip where the edge moved (2 mm deep, 60 mm long), on the right edge.
        Imgproc.rectangle(holes, Rect(372, 60, 8, 240), Scalar(255.0), -1)
        // A 9 mm hole whose rim just touches the left edge.
        Imgproc.circle(holes, Point(20.0 + 17.0, 200.0), 18, Scalar(255.0), -1)
        // A hole well inside.
        Imgproc.circle(holes, Point(200.0, 200.0), 18, Scalar(255.0), -1)
        Core.bitwise_and(holes, paper, holes)
        ChangeDetector.dropTouchingEdge(holes, paper, usable, ppm)
        assertEquals(0, Core.countNonZero(holes.submat(Rect(360, 40, 40, 300))), "strip removed")
        assertEquals(255.0, holes.get(200, 37)[0], "clipped hole kept")
        assertEquals(255.0, holes.get(200, 200)[0], "inner hole kept")
    }
}
