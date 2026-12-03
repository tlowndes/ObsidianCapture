package uk.tomlowndes.capture.desktop

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * Narrow mode (windows-narrow-v1): under 1100dp the sidebar is an icon rail, Deck is one column, Hangar shows
 * fewer tiles across, and list-and-detail pages show one at a time with a back link. Full screen is unchanged.
 */

/** The window's width, set once by MainWindow. */
val LocalWinWidth = compositionLocalOf { 1280.dp }

const val NARROW_BELOW_DP = 1100
const val TWO_TILES_BELOW_DP = 760

val NARROW_RAIL_WIDTH = 56.dp

@Composable
fun isNarrow(): Boolean = LocalWinWidth.current < NARROW_BELOW_DP.dp

/** A list column: [width] wide beside its detail, or the full width when the detail is on its own page. */
@Composable
fun Modifier.listPane(width: Dp): Modifier = if (isNarrow()) fillMaxSize() else width(width).fillMaxHeight()

/** "‹ Projects" at the top of a detail page in narrow mode. Nothing in the wide layout. */
@Composable
fun NarrowBack(label: String, onBack: () -> Unit) {
    if (!isNarrow()) return
    // Esc goes back too: the window's key handler calls whatever back link is showing.
    val latest = rememberUpdatedState(onBack)
    DisposableEffect(Unit) {
        val go: () -> Unit = { latest.value() }
        NarrowNav.back = go
        onDispose { if (NarrowNav.back === go) NarrowNav.back = null }
    }
    TextAction("‹ $label", Muted, Modifier.padding(start = 12.dp, top = 12.dp), onBack)
}

/** The back link showing right now, if any (narrow mode). */
object NarrowNav {
    @Volatile var back: (() -> Unit)? = null
}
