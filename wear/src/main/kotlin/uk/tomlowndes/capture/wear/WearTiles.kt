package uk.tomlowndes.capture.wear

import androidx.wear.protolayout.ColorBuilders
import androidx.wear.protolayout.DimensionBuilders
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import uk.tomlowndes.capture.WatchSnapshot

private const val INK = 0xFFF3F5F8.toInt()
private const val DIM = 0xFF8A94A6.toInt()
private const val ACCENT = 0xFF7FD6A4.toInt()
private const val CARD = 0xFF171C24.toInt()

/** Shared drawing for the glance tiles: a dark card, a green header and short lines of text. */
internal object Glance {
    fun text(s: String, size: Float, color: Int, bold: Boolean = false): LayoutElementBuilders.LayoutElement =
        LayoutElementBuilders.Text.Builder()
            .setText(s)
            .setFontStyle(
                LayoutElementBuilders.FontStyle.Builder()
                    .setSize(DimensionBuilders.SpProp.Builder().setValue(size).build())
                    .setColor(ColorBuilders.ColorProp.Builder().setArgb(color).build())
                    .setWeight(if (bold) LayoutElementBuilders.FONT_WEIGHT_BOLD else LayoutElementBuilders.FONT_WEIGHT_NORMAL)
                    .build()
            )
            .build()

    fun line(left: String, right: String): LayoutElementBuilders.LayoutElement =
        LayoutElementBuilders.Row.Builder()
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .addContent(text(left, 13f, INK))
            .addContent(LayoutElementBuilders.Spacer.Builder().setWidth(DimensionBuilders.DpProp.Builder().setValue(6f).build()).build())
            .addContent(text(right, 11f, DIM))
            .build()

    fun root(rows: List<LayoutElementBuilders.LayoutElement>): LayoutElementBuilders.Layout {
        val column = LayoutElementBuilders.Column.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setBackground(
                        ModifiersBuilders.Background.Builder()
                            .setColor(ColorBuilders.ColorProp.Builder().setArgb(CARD).build())
                            .setCorner(ModifiersBuilders.Corner.Builder().setRadius(DimensionBuilders.DpProp.Builder().setValue(40f).build()).build())
                            .build()
                    )
                    .setPadding(ModifiersBuilders.Padding.Builder().setAll(DimensionBuilders.DpProp.Builder().setValue(28f).build()).build())
                    .build()
            )
        rows.forEach { column.addContent(it) }
        return LayoutElementBuilders.Layout.Builder().setRoot(column.build()).build()
    }

    fun tile(layout: LayoutElementBuilders.Layout): TileBuilders.Tile =
        TileBuilders.Tile.Builder()
            .setResourcesVersion("1")
            .setFreshnessIntervalMillis(60_000L)
            .setTileTimeline(
                TimelineBuilders.Timeline.Builder()
                    .addTimelineEntry(TimelineBuilders.TimelineEntry.Builder().setLayout(layout).build())
                    .build()
            )
            .build()

    fun resources(): ResourceBuilders.Resources = ResourceBuilders.Resources.Builder().setVersion("1").build()

    fun header(s: String): LayoutElementBuilders.LayoutElement = text(s, 11f, ACCENT, bold = true)

    fun empty(s: String): LayoutElementBuilders.LayoutElement = text(s, 12f, DIM)

    /** The last snapshot from the phone, or null before the first push. */
    fun snapshot(ctx: android.content.Context): WatchSnapshot? = WatchStore.load(ctx)

}

/** Up next (events) and today's tasks: the first tile in the carousel. */
class UpNextTileService : TileService() {
    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        val snap = Glance.snapshot(this)
        val rows = mutableListOf<LayoutElementBuilders.LayoutElement>(Glance.header("UP NEXT"))
        if (snap == null) rows += Glance.empty("Open Flight Deck on the phone")
        else {
            if (snap.events.isEmpty()) rows += Glance.empty("Nothing coming up")
            snap.events.take(3).forEach { e -> rows += Glance.line(e.title, if (e.allDay) "all day" else WatchStore.hm(e.startMillis)) }
            rows += Glance.header("TODAY")
            if (snap.tasks.isEmpty()) rows += Glance.empty("No tasks due today")
            snap.tasks.take(3).forEach { rows += Glance.text(it, 12f, INK) }
        }
        return Futures.immediateFuture(Glance.tile(Glance.root(rows)))
    }

    override fun onTileResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> =
        Futures.immediateFuture(Glance.resources())
}

/** Ticket Rail jobs on the rail: the second tile. */
class TicketRailTileService : TileService() {
    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        val snap = Glance.snapshot(this)
        val rows = mutableListOf<LayoutElementBuilders.LayoutElement>(Glance.header("TICKET RAIL"))
        if (snap == null) rows += Glance.empty("Open Flight Deck on the phone")
        else {
            if (snap.rail.isEmpty()) rows += Glance.empty("Nothing on the rail")
            snap.rail.take(4).forEach { j -> rows += Glance.line("${j.code} · ${j.text}", j.slot) }
        }
        return Futures.immediateFuture(Glance.tile(Glance.root(rows)))
    }

    override fun onTileResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> =
        Futures.immediateFuture(Glance.resources())
}
