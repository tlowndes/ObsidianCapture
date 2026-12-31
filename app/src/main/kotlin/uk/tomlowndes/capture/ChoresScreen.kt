package uk.tomlowndes.capture

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** The bar colour for a chore: green when fresh, blue filling, amber near due, red past due (home-life-v1). */
internal fun choreColour(fill: Double): Color = Tones.chore(fill).colour

/** A chore's fill bar. */
@Composable
internal fun ChoreBar(fill: Double, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(8.dp)).background(Outline)) {
        Box(Modifier.fillMaxWidth(fill.coerceIn(0.03, 1.0).toFloat()).height(8.dp).clip(RoundedCornerShape(8.dp)).background(choreColour(fill)))
    }
}

/** Home (home-life-v1): what needs doing first, then every room. The rooms are the same ones as Tasks › Chores. */
@Composable
fun ChoresScreen(vault: Uri?, snack: SnackbarHostState, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        PageHead("Home", onBack) { SharedPill(vault) }
        if (vault == null) NoVault() else ChoreRoomsView(vault, snack, hero = true)
    }
}
