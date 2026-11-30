package uk.tomlowndes.capture

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * Labels for tagged items (inventory-adder-2026-11-30, stage 3). The QR holds `CAP-INV:0014`, so a scan
 * (in app or with any phone camera) reads the tag number back. The number is always printed too, as backup.
 */
object InventoryLabel {
    const val PREFIX = "CAP-INV:"

    /** What the QR encodes for tag [no]. */
    fun payload(no: Int): String = PREFIX + Inventory.tag(no)

    /** The tag number from a scanned or typed value: `CAP-INV:0014`, `0014`, `14` or `#14`. Null if it isn't one. */
    fun parse(text: String): Int? {
        val t = text.trim().removePrefix(PREFIX).removePrefix("#").trim()
        if (!t.all(Char::isDigit) || t.isEmpty() || t.length > 9) return null
        return t.toInt().takeIf { it > 0 }
    }

    /** The QR as a grid of dark cells, no quiet zone (the printer adds the margin). */
    fun qr(no: Int): Array<BooleanArray> {
        val m = QRCodeWriter().encode(
            payload(no), BarcodeFormat.QR_CODE, 0, 0,
            mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M),
        )
        return Array(m.height) { y -> BooleanArray(m.width) { x -> m.get(x, y) } }
    }

    /** Plain lines for a label: big tag, the item name, and where it lives. Used for the preview and the print. */
    fun lines(item: InvItem): List<String> = buildList {
        add(Inventory.tag(item.no))
        add(item.name)
        if (item.where.isNotBlank()) add(item.where)
    }
}
