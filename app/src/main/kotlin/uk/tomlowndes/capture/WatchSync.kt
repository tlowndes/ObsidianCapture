package uk.tomlowndes.capture

import android.content.Context
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Sends the watch the glance snapshot (watch-tiles-v2): up next, today's tasks and the Ticket Rail. The watch keeps
 * the last copy, so the tiles still show when the phone is out of reach. Fire and forget; a failed push is skipped.
 */
object WatchSync {
    const val PATH = "/flight-deck/snapshot"

    fun push(ctx: Context) {
        val app = ctx.applicationContext
        val vault = AppPrefs(app).vault ?: return
        runCatching {
            val now = LocalDateTime.now()
            val today = LocalDate.now()
            val events = CalendarSync.range(app, vault, today, today.plusDays(8))
            val open = TaskSnapshot.load(app)?.open.orEmpty()
            // Tonight's Night Pad: the same items the phone shows, with the phone's ticks.
            val v = appVault(app, vault)
            val pad = NightLoader.quick(app, v).let { trip -> WatchSnapshot.padFrom(NightPad.items(Kits.loadAll(v), trip), AppPrefs(app).nightTicks) }
            val snap = WatchSnapshot.build(now, today, events, open, pad = pad)
            val request = PutDataMapRequest.create(PATH).apply {
                dataMap.putString("snapshot", snap.toJson())
                // A new timestamp each time, so the watch sees a change even when the content is the same.
                dataMap.putLong("ts", System.currentTimeMillis())
            }.asPutDataRequest().setUrgent()
            Wearable.getDataClient(app).putDataItem(request)
        }
    }
}
