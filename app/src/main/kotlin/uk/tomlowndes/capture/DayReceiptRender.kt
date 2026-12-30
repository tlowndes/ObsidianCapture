package uk.tomlowndes.capture

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Typeface
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Draws a receipt's lines at the Daily Slip's width, for the printer and for sharing as a PNG. */
internal object DayReceiptRender {
    private const val W = SlipRender.WIDTH
    private const val M = 12f
    private val mono = Typeface.MONOSPACE
    private val monoBold = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)

    fun draw(lines: List<String>): Bitmap {
        val probe = TicketRender.paint(28f, mono)
        // Sized so a full line spans the paper.
        val size = 28f * (W - 2 * M) / probe.measureText("0".repeat(DayReceipt.WIDTH))
        val step = size * 1.45f
        val b = Bitmap.createBitmap(W, (step * lines.size + 48f).toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(0xFFFFFFFF.toInt())
        lines.forEachIndexed { i, l ->
            c.drawText(l, M, 24f + step * i + size, TicketRender.paint(size, if (DayReceipt.bold(l)) monoBold else mono))
        }
        return b
    }

    /** Prints the lines. Throws with a plain message. */
    suspend fun print(ctx: Context, lines: List<String>, status: (String) -> Unit) {
        val pr = SlipPrinter.saved(ctx) ?: error("Pick your printer in Daily Slip first")
        if (!SlipPrinter.bluetoothOn(ctx)) error("Bluetooth is off. Switch it on and try again")
        status("Connecting to ${pr.name}…")
        val job = withContext(Dispatchers.Default) { SlipRender.job(draw(lines)) }
        withContext(Dispatchers.IO) { SlipPrinter.print(ctx, pr, job) { pc -> status("Printing on ${pr.name} · $pc%") } }
    }

    /** Opens the share sheet with the receipt as a PNG. Nothing is saved to the vault. */
    suspend fun share(ctx: Context, lines: List<String>) {
        val uri = withContext(Dispatchers.IO) {
            val dir = File(ctx.cacheDir, "camera").apply { mkdirs() }
            val f = File(dir, "receipt.png")
            f.outputStream().use { draw(lines).compress(Bitmap.CompressFormat.PNG, 100, it) }
            FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
        }
        val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(send, "Share your receipt").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

