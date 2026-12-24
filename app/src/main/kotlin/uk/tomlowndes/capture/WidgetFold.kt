package uk.tomlowndes.capture

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * Fold the extra doors (fold-doors-v1): duplicate widgets leave Android's widget picker. One already on a home
 * screen stays and keeps working; it only leaves the picker once it's gone from every screen. "Show every widget"
 * in Settings puts them all back.
 */
object WidgetFold {
    private val FOLDED = listOf(
        NextStepWidgetReceiver::class.java, ReadWidgetReceiver::class.java, CombinedWidgetReceiver::class.java,
        DeckCaptureWidgetReceiver::class.java, ChoresWidgetReceiver::class.java, ShoppingWidgetReceiver::class.java,
        DidWidgetReceiver::class.java, // did-off-deck-v1: out of the picker unless already on a home screen
    )

    fun apply(ctx: Context, prefs: AppPrefs) = runCatching {
        val pm = ctx.packageManager
        val awm = AppWidgetManager.getInstance(ctx)
        FOLDED.forEach { c ->
            val name = ComponentName(ctx, c)
            val want = if (prefs.allWidgets || awm.getAppWidgetIds(name).isNotEmpty()) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            if (pm.getComponentEnabledSetting(name) != want) pm.setComponentEnabledSetting(name, want, PackageManager.DONT_KILL_APP)
        }
        // did-off-deck-v1: the Did I? Quick Settings tile leaves the tile list. Android gives no way to see whether it's
        // placed, so disabling it also takes it off the tile panel; "Show every widget" puts it back.
        val tile = ComponentName(ctx, DidTileService::class.java)
        val tileWant = if (prefs.allWidgets) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        if (pm.getComponentEnabledSetting(tile) != tileWant) pm.setComponentEnabledSetting(tile, tileWant, PackageManager.DONT_KILL_APP)
    }
}
