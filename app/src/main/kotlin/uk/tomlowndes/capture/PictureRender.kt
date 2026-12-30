package uk.tomlowndes.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A shared picture as a black and white slip, [SlipRender.WIDTH] dots across (print-picture-v1). */
object PictureRender {
    /** Decoded no wider and no bigger than this, so a huge picture doesn't run the phone out of memory. */
    private const val DECODE_WIDTH = SlipRender.WIDTH * 3
    private const val DECODE_PIXELS = 6_000_000.0

    /** Throws with a plain message when the picture can't be opened, is blank or is too long. */
    fun slip(ctx: Context, uri: Uri): Bitmap {
        val source = ImageDecoder.createSource(ctx.contentResolver, uri)
        val decoded = runCatching {
            ImageDecoder.decodeBitmap(source) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val w = info.size.width
                val h = info.size.height
                val scale = minOf(1.0, DECODE_WIDTH.toDouble() / w, sqrt(DECODE_PIXELS / (w.toDouble() * h)))
                if (scale < 1.0) d.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
            }
        }.getOrElse { error("Couldn't open that picture.") }
        // See-through parts print as paper, not as black.
        val flat = white(decoded.width, decoded.height)
        Canvas(flat).drawBitmap(decoded, 0f, 0f, null)
        decoded.recycle()
        val area = PictureSlip.trim(SlipRender.grey(flat), flat.width, flat.height) ?: error("That picture is blank.")

        val inner = SlipRender.WIDTH - 2 * PictureSlip.PAD
        val tall = (area.height * inner.toDouble() / area.width).roundToInt().coerceAtLeast(1)
        val height = tall + 2 * PictureSlip.PAD
        if (height > SlipLayout.MAX_HEIGHT) error("That picture is too long to print in one go.")
        val page = white(SlipRender.WIDTH, height)
        Canvas(page).drawBitmap(
            flat, Rect(area.left, area.top, area.right, area.bottom),
            Rect(PictureSlip.PAD, PictureSlip.PAD, PictureSlip.PAD + inner, PictureSlip.PAD + tall), Paint(Paint.FILTER_BITMAP_FLAG)
        )
        flat.recycle()

        val bw = PictureSlip.blackAndWhite(SlipRender.grey(page), page.width, page.height)
        for (i in bw.indices) bw[i] = if (bw[i] == 0) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        page.setPixels(bw, 0, page.width, 0, 0, page.width, page.height)
        return page
    }

    private fun white(w: Int, h: Int) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.eraseColor(0xFFFFFFFF.toInt()) }
}
