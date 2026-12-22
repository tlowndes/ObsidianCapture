package uk.tomlowndes.capture.wear

import android.app.Activity
import android.os.Bundle
import com.google.android.gms.wearable.Wearable
import uk.tomlowndes.capture.WatchSnapshot

/** Opened by a tap on an open Night Pad item: sends that tick to the phone, then closes straight away. */
class TickActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val item = intent.getStringExtra(EXTRA_ITEM)
        if (item.isNullOrBlank()) return finish()
        val bytes = item.toByteArray(Charsets.UTF_8)
        Wearable.getNodeClient(this).connectedNodes
            .addOnSuccessListener { nodes ->
                nodes.forEach { Wearable.getMessageClient(this).sendMessage(it.id, WatchSnapshot.TICK_PATH, bytes) }
            }
            .addOnCompleteListener { finish() }
    }

    companion object {
        const val EXTRA_ITEM = "item"
    }
}
