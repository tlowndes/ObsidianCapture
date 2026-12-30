package uk.tomlowndes.capture

/**
 * A shared picture for the printer (print-picture-v1): where its white border ends and how it turns into black
 * and white. Grey levels are 0 black..255 white, row by row, the same as [EscPos.bits] takes.
 */
object PictureSlip {
    /** The part of a picture with something on it: [left] and [top] inclusive, [right] and [bottom] exclusive. */
    data class Area(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width get() = right - left
        val height get() = bottom - top
    }

    /** The narrowest white edge left around a trimmed picture, in printer dots. */
    const val PAD = 16

    /** The picture without its white border, so a page with wide margins still prints large. Null if it's all white. */
    fun trim(grey: IntArray, width: Int, height: Int, white: Int = 250): Area? {
        var left = width
        var top = height
        var right = 0
        var bottom = 0
        for (y in 0 until height) for (x in 0 until width) if (grey[y * width + x] < white) {
            if (x < left) left = x
            if (x >= right) right = x + 1
            if (y < top) top = y
            bottom = y + 1
        }
        return if (right == 0) null else Area(left, top, right, bottom)
    }

    /** A photo has lots of middle greys; text and line art only have them at their edges. */
    fun isPhoto(grey: IntArray): Boolean = grey.count { it in 40..215 } > grey.size * 0.12

    /** Pure black (0) and white (255): dithered for a photo, a plain threshold otherwise so letters stay crisp. */
    fun blackAndWhite(grey: IntArray, width: Int, height: Int): IntArray {
        val bits = EscPos.bits(grey, width, height, dither = isPhoto(grey))
        val bpr = (width + 7) / 8
        return IntArray(width * height) { i ->
            val x = i % width
            if (bits[i / width * bpr + (x shr 3)].toInt() and (0x80 ushr (x and 7)) != 0) 0 else 255
        }
    }
}
