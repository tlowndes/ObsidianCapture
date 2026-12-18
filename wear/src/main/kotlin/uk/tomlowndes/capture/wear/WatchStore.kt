package uk.tomlowndes.capture.wear

import android.content.Context
import uk.tomlowndes.capture.WatchSnapshot
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The last snapshot the phone sent, kept on the watch so the tiles work when the phone is out of reach. */
internal object WatchStore {
    private const val PREFS = "watch_snapshot"
    private const val KEY = "snapshot"
    private val HM = DateTimeFormatter.ofPattern("HH:mm", Locale.UK)

    fun save(ctx: Context, json: String) {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, json).apply()
    }

    fun load(ctx: Context): WatchSnapshot? =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null)?.let { WatchSnapshot.fromJson(it) }

    fun hm(millis: Long): String = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(HM)
}
