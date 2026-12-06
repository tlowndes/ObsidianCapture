package uk.tomlowndes.capture

import android.Manifest
import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon as AndroidIcon
import android.net.Uri
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime

@Composable
private fun RunTitle(title: String, color: Color, onBack: () -> Unit, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = Muted) }
        Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = color, modifier = Modifier.weight(1f))
        if (action != null) Text(action, color = Primary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(CircleShape).clickable(onClick = onAction).padding(horizontal = 12.dp, vertical = 8.dp))
    }
}

/**
 * Errand Run (hangar-phase3): every place with an errand waiting, as one run, nearest first. Ticking an item ticks its
 * task in the vault. Start run hands the stops to the maps app.
 */
@Composable
fun ErrandRunScreen(vault: Uri?, snack: SnackbarHostState, onPlaces: () -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var stops by remember { mutableStateOf<List<RunStop>?>(null) }
    var here by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var ticked by remember { mutableStateOf(setOf<String>()) }
    var reload by remember { mutableIntStateOf(0) }
    val hasFine = { ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED }
    var located by remember { mutableStateOf(false) }
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) reload++ else scope.launch { snack.showSnackbar("Without location the run keeps your Errands order") }
    }

    LaunchedEffect(vault, reload) {
        val uri = vault ?: return@LaunchedEffect
        if (hasFine()) { here = ErrandNudges.fix(ctx); located = here != null }
        withContext(Dispatchers.IO) {
            runCatching {
                val v = appVault(ctx, uri)
                val places = Errands.places(v)
                val shopping = Recipes.shopping(v)?.let { Recipes.shoppingOpen(it) }.orEmpty()
                val errands = Errands.errands(VaultWriter(ctx, uri).listTasks(), shopping, places, ErrandNudges.shopTag(ctx))
                ErrandRun.stops(errands, here, LocalDate.now())
            }
        }.onSuccess { stops = it }.onFailure { snack.showSnackbar("Couldn't load errands: ${it.message}") }
    }
    BackHandler(onBack = onBack)

    fun tick(key: String, item: RunItem) {
        if (key in ticked) return
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        ticked = ticked + key
        val uri = vault ?: return
        val t = item.task
        scope.launch {
            when {
                t != null -> {
                    val prefs = AppPrefs(ctx)
                    val res = withContext(Dispatchers.IO) { runCatching { VaultWriter(ctx, uri).completeTask(t, prefs.recurring) } }
                    res.onFailure { ticked = ticked - key; snack.showSnackbar("Couldn't tick it: ${it.message}") }
                    res.onSuccess { c ->
                        if (snack.showSnackbar("Ticked ${item.text}", "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
                            withContext(Dispatchers.IO) { runCatching { VaultWriter(ctx, uri).restoreTask(t, c) } }
                            ticked = ticked - key
                        }
                    }
                }
            }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        RunTitle("Errand Run", Orange, onBack, "Places", onPlaces)
        val all = stops
        when {
            vault == null -> Text("Pick your vault in Settings first.", color = Muted, modifier = Modifier.padding(top = 12.dp))
            all == null -> Text("Loading…", color = Muted, modifier = Modifier.padding(top = 12.dp))
            all.isEmpty() -> Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("No errands waiting.", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("Add @tesco or @b&q to any task and it becomes a stop here.",
                    color = Muted, fontSize = 13.sp)
            }
            else -> {
                val (count, _) = ErrandRun.summary(all)
                Text("$count · " + if (located) "nearest first from here" else "in your Errands order", color = Muted, fontSize = 13.sp)
                if (!located && !hasFine()) Text("Use my location", color = Primary, fontSize = 13.sp,
                    modifier = Modifier.clickable { askLocation.launch(Manifest.permission.ACCESS_FINE_LOCATION) }.padding(vertical = 6.dp))
                Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    all.forEachIndexed { i, s ->
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface1).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box(Modifier.size(26.dp).clip(CircleShape).background(if (s.place != null) Orange else Surface2), contentAlignment = Alignment.Center) {
                                    Text("${i + 1}", color = if (s.place != null) OnPrimary else Muted, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }
                                Text(s.title, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1)
                                Text(s.metres?.let(ErrandRun::distance) ?: if (s.place == null) "no place set" else "", color = Muted, fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace)
                            }
                            s.items.forEachIndexed { j, item ->
                                val key = "${s.tag}|$j|${item.text}"
                                val done = key in ticked
                                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = !done) { tick(key, item) }.padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Box(Modifier.size(20.dp).clip(RoundedCornerShape(5.dp)).background(if (done) Orange else Surface2)
                                        .border(1.dp, if (done) Orange else Outline, RoundedCornerShape(5.dp)), contentAlignment = Alignment.Center) {
                                        if (done) Text("✓", color = OnPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                    Text(item.text, fontSize = 14.sp, color = if (done) Muted else TextMain,
                                        textDecoration = if (done) TextDecoration.LineThrough else null, modifier = Modifier.weight(1f))
                                }
                            }
                            if (s.place == null) Text("Add ${s.tag} in Places to put it on the map", color = Muted, fontSize = 12.sp,
                                modifier = Modifier.clickable(onClick = onPlaces))
                        }
                    }
                }
                ErrandRun.mapsUrl(all)?.let { url ->
                    Column(Modifier.padding(top = 14.dp)) {
                        Big("Start run · map", Orange) {
                            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                                .onFailure { scope.launch { snack.showSnackbar("No maps app to open the route") } }
                        }
                    }
                }
                Text("Stops come from your Places note. Ticking an item ticks its task. Shopping items tick here only.",
                    color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 14.dp, bottom = 20.dp))
            }
        }
    }
}
