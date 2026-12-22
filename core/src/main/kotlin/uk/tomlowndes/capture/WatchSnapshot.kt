package uk.tomlowndes.capture

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * What the Wear OS glances and face complications show (watch-tiles-v2). The phone builds one of these from the
 * same rules as the Deck, pushes it through the Wearable Data Layer, and the watch keeps the last copy so it works
 * offline. Times are epoch millis in the phone's zone, which is the watch's zone too.
 */
data class WatchSnapshot(
    val builtAt: Long,
    val events: List<WatchEvent>,
    val tasks: List<String>,
    val rail: List<WatchJob>,
    /** Night Pad items for tonight, with whether each is ticked (watch-pad-ticks). */
    val pad: List<WatchPad> = emptyList(),
) {
    data class WatchEvent(val title: String, val startMillis: Long, val allDay: Boolean)
    data class WatchJob(val code: String, val text: String, val slot: String)
    /** [name] is the tick key the phone stores; [text] is what the watch shows, emoji first. */
    data class WatchPad(val name: String, val text: String, val done: Boolean)

    fun toJson(): String = JSONObject()
        .put("builtAt", builtAt)
        .put("events", JSONArray(events.map { JSONObject().put("title", it.title).put("start", it.startMillis).put("allDay", it.allDay) }))
        .put("tasks", JSONArray(tasks))
        .put("rail", JSONArray(rail.map { JSONObject().put("code", it.code).put("text", it.text).put("slot", it.slot) }))
        .put("pad", JSONArray(pad.map { JSONObject().put("name", it.name).put("text", it.text).put("done", it.done) }))
        .toString()

    companion object {
        /** Tasks shown on the watch: the first few due today. */
        const val TASKS_SHOWN = 5
        /** The watch sends a Night Pad tick to the phone on this path (the item name as UTF-8). */
        const val TICK_PATH = "/flight-deck/tick"

        fun fromJson(s: String): WatchSnapshot? = runCatching {
            val o = JSONObject(s)
            fun <T> each(a: JSONArray, f: (JSONObject) -> T): List<T> = (0 until a.length()).map { f(a.getJSONObject(it)) }
            WatchSnapshot(
                builtAt = o.getLong("builtAt"),
                events = each(o.getJSONArray("events")) { WatchEvent(it.getString("title"), it.getLong("start"), it.getBoolean("allDay")) },
                tasks = o.getJSONArray("tasks").let { a -> (0 until a.length()).map { i -> a.getString(i) } },
                rail = each(o.getJSONArray("rail")) { WatchJob(it.getString("code"), it.getString("text"), it.getString("slot")) },
                pad = o.optJSONArray("pad")?.let { a -> each(a) { WatchPad(it.getString("name"), it.getString("text"), it.getBoolean("done")) } }.orEmpty(),
            )
        }.getOrNull()

        /** Builds the snapshot from what the phone already has. Pure, so it can be unit tested. */
        fun build(
            now: LocalDateTime, today: LocalDate, events: List<CalEvent>,
            openTasks: List<TaskItem>, zone: ZoneId = ZoneId.systemDefault(),
            pad: List<WatchPad> = emptyList(),
        ): WatchSnapshot {
            val upNext = UpNext.events(events, now).map {
                WatchEvent(it.title, it.start.atZone(zone).toInstant().toEpochMilli(), it.allDay)
            }
            val dueToday = openTasks.filter { it.due == today }.distinctBy { it.raw }.take(TASKS_SHOWN).map { it.text }
            val rail = TicketRail.onRail(openTasks).map { t ->
                val id = TicketRail.railId(t.raw).orEmpty()
                WatchJob(TicketRail.code(id), TicketRail.body(t.raw), t.due?.let { TicketRail.dayTag(it, today) }.orEmpty())
            }
            return WatchSnapshot(now.atZone(zone).toInstant().toEpochMilli(), upNext, dueToday, rail, pad)
        }

        /** Night Pad items for the watch, ticked when the phone has them ticked. */
        fun padFrom(items: List<NightItem>, ticked: Set<String>): List<WatchPad> = items.map {
            WatchPad(it.item.name, if (it.item.emoji == "•") it.item.name else "${it.item.emoji} ${it.item.name}", it.item.name in ticked)
        }
    }
}
