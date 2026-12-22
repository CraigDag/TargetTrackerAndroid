package rangetarget.core.session

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class CalibreTest {
    @Test
    fun `calibres as people type them`() {
        for (t in listOf("9 mm", "9mm", "9x19", "9 x 19 mm", "9 mm Luger", "9mm Para", "9")) assertEquals(9.0, Calibre.holeDiameterMm(t), t)
        for (t in listOf(".22", ".22 LR", "22lr", "22 LR")) assertEquals(5.6, Calibre.holeDiameterMm(t), t)
        assertEquals(11.4, Calibre.holeDiameterMm(".45 ACP"))
        assertEquals(10.2, Calibre.holeDiameterMm(".40 S&W"))
        assertEquals(9.1, Calibre.holeDiameterMm(".38 Special"))
        assertEquals(9.1, Calibre.holeDiameterMm(".357 Magnum"))
        assertEquals(7.9, Calibre.holeDiameterMm("7.65 Browning"))
        for (t in listOf(null, "", "unknown", "4.5 mm", "1911")) assertNull(Calibre.holeDiameterMm(t), "$t")
    }
}
