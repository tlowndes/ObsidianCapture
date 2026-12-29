package uk.tomlowndes.capture

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import java.util.Locale

/** Draws the Receipt Quest slip (receipt-quest-v1), at the same width as the Daily Slip and tickets. */
object QuestRender {
    private const val W = SlipRender.WIDTH.toFloat()
    private const val M = 12f
    private const val BAND = 150f
    private const val QR = 240f
    private val monoBold = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)

    fun draw(d: QuestDay, number: Int): Bitmap {
        val size = when { d.text.length > 70 -> 50f; d.text.length > 40 -> 58f; else -> 66f }
        val title = TicketRender.paint(size, Typeface.DEFAULT_BOLD)
        val scratch = Canvas(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888))
        val textTop = 24f + BAND + 86f
        val textEnd = TicketRender.text(scratch, d.text, title, textTop, Int.MAX_VALUE)
        val footTop = textEnd + 44f
        val b = Bitmap.createBitmap(W.toInt(), (footTop + 26f + QR + 24f).toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(0xFFFFFFFF.toInt())

        // The band: white words between two stars.
        c.drawRect(M, 24f, W - M, 24f + BAND, TicketRender.ink)
        val white = TicketRender.paint(56f, monoBold).apply { color = 0xFFFFFFFF.toInt(); textAlign = Paint.Align.CENTER }
        c.drawText("SIDE QUEST", W / 2f, 24f + BAND / 2f + 20f, white)
        star(c, M + 56f, 24f + BAND / 2f, 34f, white)
        star(c, W - M - 56f, 24f + BAND / 2f, 34f, white)

        val small = TicketRender.paint(28f)
        c.drawText("NO. $number", M, 24f + BAND + 46f, small)
        c.drawText(Slip.shortDate(d.date).uppercase(Locale.UK), W - M, 24f + BAND + 46f, TicketRender.paint(28f).apply { textAlign = Paint.Align.RIGHT })
        TicketRender.text(c, d.text, title, textTop, Int.MAX_VALUE)

        c.drawRect(M, footTop, W - M, footTop + 4f, TicketRender.ink)
        val qrTop = footTop + 26f
        TicketRender.qr(c, TicketRail.qrOf(ReceiptQuest.link(d.date)), W - M - QR, qrTop, QR)
        val bold = TicketRender.paint(38f, monoBold)
        c.drawText("DONE IT?", M, qrTop + 40f, bold)
        c.drawText("Scan me.", M, qrTop + 84f, TicketRender.paint(32f))
        star(c, M + 44f, qrTop + QR - 46f, 44f, TicketRender.stroke(5f))
        return b
    }

    /** A four-point star, [r] from middle to tip. */
    private fun star(c: Canvas, x: Float, y: Float, r: Float, p: Paint) {
        val k = r * 0.18f
        c.drawPath(Path().apply {
            moveTo(x, y - r); quadTo(x + k, y - k, x + r, y); quadTo(x + k, y + k, x, y + r)
            quadTo(x - k, y + k, x - r, y); quadTo(x - k, y - k, x, y - r); close()
        }, p)
    }
}
