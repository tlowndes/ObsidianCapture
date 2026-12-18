package uk.tomlowndes.capture.wear

import android.app.Activity
import android.os.Bundle
import android.widget.TextView

/** Opened from the launcher once; the glances live in the tile carousel and on the watch face. */
class WearMainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val snap = WatchStore.load(this)
        setContentView(TextView(this).apply {
            textSize = 14f
            setPadding(32, 48, 32, 32)
            text = if (snap == null) "Flight Deck\n\nOpen the app on your phone to send it here." else "Flight Deck\n\nSwipe the tile carousel for Up next and Ticket Rail."
        })
    }
}
