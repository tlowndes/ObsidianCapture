package uk.tomlowndes.capture.wear

import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/** Night Pad checklist: tap an open item to tick it on the phone. Ticked items show as done. */
class NightPadTileService : TileService() {
    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        val snap = Glance.snapshot(this)
        val rows = mutableListOf<LayoutElementBuilders.LayoutElement>(Glance.header("NIGHT PAD"))
        if (snap == null) rows += Glance.empty("Open Flight Deck on the phone")
        else if (snap.pad.isEmpty()) rows += Glance.empty("Nothing on tonight's list")
        else {
            val left = snap.pad.count { !it.done }
            rows += Glance.text(if (left == 0) "All done" else "$left to go", 12f, 0xFF8A94A6.toInt())
            snap.pad.take(5).forEach { item -> rows += padRow(item) }
        }
        return Futures.immediateFuture(Glance.tile(Glance.root(rows)))
    }

    override fun onTileResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> =
        Futures.immediateFuture(Glance.resources())

    private fun padRow(item: uk.tomlowndes.capture.WatchSnapshot.WatchPad): LayoutElementBuilders.LayoutElement {
        val mark = if (item.done) "✓ " else "○ "
        val label = Glance.text(mark + item.text, 13f, if (item.done) 0xFF8A94A6.toInt() else 0xFFF3F5F8.toInt())
        if (item.done) return label
        // An open item tapped on the watch goes through TickActivity, which sends the tick to the phone.
        val tick = ActionBuilders.LaunchAction.Builder()
            .setAndroidActivity(
                ActionBuilders.AndroidActivity.Builder()
                    .setPackageName(packageName)
                    .setClassName(TickActivity::class.java.name)
                    .addKeyToExtraMapping(TickActivity.EXTRA_ITEM, ActionBuilders.AndroidStringExtra.Builder().setValue(item.name).build())
                    .build()
            )
            .build()
        return LayoutElementBuilders.Row.Builder()
            .setModifiers(ModifiersBuilders.Modifiers.Builder().setClickable(ModifiersBuilders.Clickable.Builder().setOnClick(tick).build()).build())
            .addContent(label)
            .build()
    }
}
