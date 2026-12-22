package uk.tomlowndes.capture

import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService

/**
 * A Night Pad tick from the watch: stores it the same way a tick on the phone is stored, then sends the watch a
 * fresh snapshot so the tile redraws.
 */
class WatchTickListener : WearableListenerService() {
    override fun onMessageReceived(event: MessageEvent) {
        if (event.path != WatchSnapshot.TICK_PATH) return
        val name = String(event.data, Charsets.UTF_8).takeIf { it.isNotBlank() } ?: return
        val prefs = AppPrefs(this)
        prefs.nightTicks = prefs.nightTicks + name
        WatchSync.push(this)
    }
}
