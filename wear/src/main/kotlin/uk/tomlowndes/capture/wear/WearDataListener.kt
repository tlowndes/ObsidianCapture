package uk.tomlowndes.capture.wear

import android.content.ComponentName
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.WearableListenerService

/** Receives the snapshot the phone pushes, saves it, and asks the tiles and the complication to redraw. */
class WearDataListener : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        for (event in events) {
            if (event.type != DataEvent.TYPE_CHANGED) continue
            if (!event.dataItem.uri.path.orEmpty().startsWith("/flight-deck/snapshot")) continue
            val json = DataMapItem.fromDataItem(event.dataItem).dataMap.getString("snapshot") ?: continue
            WatchStore.save(this, json)
        }
        TileService.getUpdater(this).requestUpdate(UpNextTileService::class.java)
        TileService.getUpdater(this).requestUpdate(TicketRailTileService::class.java)
        TileService.getUpdater(this).requestUpdate(NightPadTileService::class.java)
        ComplicationDataSourceUpdateRequester
            .create(this, ComponentName(this, NextEventComplicationService::class.java))
            .requestUpdateAll()
    }
}
