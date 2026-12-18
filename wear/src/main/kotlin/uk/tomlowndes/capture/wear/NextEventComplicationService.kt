package uk.tomlowndes.capture.wear

import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceService
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.ComplicationRequestListener
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * Watch-face complication: minutes until the next event, shown only when it starts within two hours.
 * Tap opens the phone's Up next tile.
 */
class NextEventComplicationService : ComplicationDataSourceService() {
    override fun onComplicationRequest(request: ComplicationRequest, listener: ComplicationRequestListener) {
        if (request.complicationType != ComplicationType.SHORT_TEXT) {
            listener.onComplicationData(NoDataComplicationData())
            return
        }
        val snap = WatchStore.load(this)
        val next = snap?.events?.firstOrNull { !it.allDay }
        val mins = next?.let { Duration.between(Instant.now(), Instant.ofEpochMilli(it.startMillis)).toMinutes() }
        val data = if (next != null && mins != null && mins in 0..120) {
            short(if (mins < 1) "now" else "${mins}m", "${next.title} in ${mins} minutes")
        } else {
            NoDataComplicationData()
        }
        listener.onComplicationData(data)
    }

    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        if (type == ComplicationType.SHORT_TEXT) short("50m", "Next event in 50 minutes") else null

    private fun short(text: String, description: String): ComplicationData =
        ShortTextComplicationData.Builder(
            text = PlainComplicationText.Builder(text).build(),
            contentDescription = PlainComplicationText.Builder(description).build(),
        ).build()
}
