package uk.tomlowndes.capture

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureSlipTest {
    private fun picture(width: Int, height: Int, at: (Int, Int) -> Int) = IntArray(width * height) { at(it % width, it / width) }

    @Test fun trimsTheWhiteBorder() {
        val grey = picture(10, 8) { x, y -> if (x in 2..4 && y in 1..5) 0 else 255 }
        assertEquals(PictureSlip.Area(2, 1, 5, 6), PictureSlip.trim(grey, 10, 8))
    }

    @Test fun anAllWhitePictureHasNothingToPrint() {
        assertNull(PictureSlip.trim(picture(4, 4) { _, _ -> 255 }, 4, 4))
    }

    @Test fun textIsNotAPhotoButASoftGradientIs() {
        assertFalse(PictureSlip.isPhoto(picture(100, 10) { x, _ -> if (x % 10 == 0) 128 else if (x % 2 == 0) 0 else 255 }))
        assertTrue(PictureSlip.isPhoto(picture(256, 4) { x, _ -> x }))
    }

    @Test fun comesOutAsPureBlackAndWhiteThatPrintsTheSame() {
        val bw = PictureSlip.blackAndWhite(picture(16, 16) { x, _ -> x * 16 }, 16, 16)
        assertTrue(bw.all { it == 0 || it == 255 })
        assertTrue(bw.any { it == 0 } && bw.any { it == 255 })
        // The printer job thresholds this again: the dots must not change.
        assertArrayEquals(bw, PictureSlip.blackAndWhite(bw, 16, 16))
    }
}
