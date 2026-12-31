package uk.tomlowndes.capture

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

// ---- design tokens (Flight Deck navy, mirror mockups/flight-deck-v6-home.html) ----
internal val Bg = Color(0xFF0F131C)
internal val Surface1 = Color(0xFF161B27)
internal val Surface2 = Color(0xFF1E2534)
internal val Outline = Color(0xFF2A3245)
internal val Primary = Color(0xFF7AA2FF)
internal val OnPrimary = Color(0xFF0D1630)
internal val TextMain = Color(0xFFE8ECF5)
internal val Muted = Color(0xFFA3ABBF)
internal val Faint = Color(0xFF7A8299)
/** Five named text sizes (type scale). Screens use these; the raw numbers live only here. */
internal val TextCaption = 12.sp
internal val TextSmall = 13.sp
internal val TextBody = 15.sp
internal val TextTitle = 20.sp
/** Numerals and hero text, such as the weather and big counts. */
internal val TextNumber = 34.sp
/** One page-title size for every main screen. */
internal val TitleSize = 28.sp
internal val Green = Color(0xFF5FD39A)
internal val Amber = Color(0xFFF5C06A)
internal val Warn = Color(0xFFFF8A80)
internal val Purple = Color(0xFFB39DFF)
internal val Teal = Color(0xFF5FC8D3)
internal val WorkEdge = Amber
internal val PersonalEdge = Primary
internal val NavBg = Color(0xFF121724)
internal val PrimaryTint = Color(0xFF1F2A48)
internal val TaskTint = Color(0xFF16352C)
internal val LinkTint = Color(0xFF142C40)
internal val TagTint = Color(0xFF2A2250)
internal val OverdueTint = Color(0xFF3A1D22)
internal val AmberTint = Color(0xFF3A2F17)
/** Night Pad (hangar-phase2): violet, so night and morning passes look different at a glance. */
internal val Violet = Color(0xFFB9A2FF)
internal val VioletTint = Color(0xFF1A1838)
/** Colours that Hangar tools and Deck cards share. */
internal val Coral = Color(0xFFFF9E7A)
internal val Pink = Color(0xFFFF8AC0)
internal val PinkTint = Color(0xFF2A1622)
/** Day to day (hangar-phase3): Cool-off ice, Refill lime and Errand Run orange. */
internal val Ice = Color(0xFF7AD3FF)
internal val Lime = Color(0xFFC6E06A)
internal val Sand = Color(0xFFE0C49A)
internal val Orange = Color(0xFFFFB36B)
internal val NextBg = Color(0xFF1A2238)
internal val NextBorder = Color(0xFF2D3D66)
internal val OverdueLine = Color(0xFF5A2D33)
internal val WeatherBg = Color(0xFF141D2E)
internal val WeatherBorder = Color(0xFF2A3D5C)
internal val WeatherLabel = Color(0xFF7FB8FF)
internal val WeatherSlot = Color(0xFF101827)
internal val WeatherSlotBorder = Color(0xFF22314B)
internal val WeatherSlotWet = Color(0xFF2F4F7A)

@Composable
fun CaptureTheme(content: @Composable () -> Unit) {
    // Display text size (bigger-taps-text-v1): Settings › Display scales every sp by 1.0, 1.15 or 1.3.
    val ctx = androidx.compose.ui.platform.LocalContext.current
    remember(ctx) { DisplayText.load(ctx) }
    val d = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, d.fontScale * DisplayText.scale)
    ) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Primary, onPrimary = OnPrimary,
            background = Bg, onBackground = TextMain,
            surface = Bg, onSurface = TextMain,
            surfaceVariant = Surface1, onSurfaceVariant = Muted,
            secondaryContainer = Surface2, onSecondaryContainer = Primary,
            outline = Outline, outlineVariant = Outline,
            inverseSurface = Color(0xFFE3E9F7), inverseOnSurface = Color(0xFF141A2B),
        ),
        content = content
    )
    }
}

/** The text size choice, kept on the phone and read once when the theme starts. */
internal object DisplayText {
    val CHOICES = listOf("Normal" to 1f, "Large" to 1.15f, "Larger" to 1.3f)
    var scale by androidx.compose.runtime.mutableFloatStateOf(1f)
        private set
    private fun p(ctx: android.content.Context) = ctx.applicationContext.getSharedPreferences("display", android.content.Context.MODE_PRIVATE)
    fun load(ctx: android.content.Context) { scale = p(ctx).getFloat("text_scale", 1f) }
    fun save(ctx: android.content.Context, v: Float) { p(ctx).edit().putFloat("text_scale", v).apply(); scale = v }
}

/** A core [ColourRole] as this theme's colour (the rules for which thing gets which tone live in core). */
internal val ColourRole.colour: Color get() = when (this) {
    ColourRole.WARN -> Warn
    ColourRole.AMBER -> Amber
    ColourRole.PRIMARY -> Primary
    ColourRole.GREEN -> Green
    ColourRole.PURPLE -> Purple
}

@Composable
internal fun Logo() {
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(13.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF9DBBFF), Color(0xFF3F62D6)))),
        contentAlignment = Alignment.Center
    ) {
        Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.requiredSize(70.dp))
    }
}

/** Pill-shaped segmented switch used for Task|Read later and Morning|Evening|All. */
@Composable
internal fun PillSwitch(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(CircleShape).background(Surface1).padding(4.dp)) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.weight(1f).clip(CircleShape)
                    .background(if (on) Primary else Color.Transparent)
                    .clickable { onSelect(i) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = if (on) OnPrimary else Muted)
            }
        }
    }
}

/** Filter chip with the app's look: blue outline and text when selected. */
@Composable
internal fun AppChip(
    selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(12.dp)
) {
    androidx.compose.material3.FilterChip(
        selected, onClick, label, shape = shape,
        colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
            containerColor = Color.Transparent, labelColor = TextMain,
            selectedContainerColor = Surface2, selectedLabelColor = Primary
        ),
        border = androidx.compose.material3.FilterChipDefaults.filterChipBorder(
            enabled = true, selected = selected, borderColor = Outline, selectedBorderColor = Primary
        )
    )
}

@Composable
internal fun GroupLabel(text: String, color: Color = Muted) {
    Text(text.uppercase(Locale.UK), fontSize = 12.sp, letterSpacing = 1.2.sp, color = color, fontWeight = FontWeight.SemiBold)
}

@Composable
internal fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = Surface1, unfocusedContainerColor = Surface1,
    focusedBorderColor = Primary, unfocusedBorderColor = Outline,
    focusedLabelColor = Primary, unfocusedLabelColor = Muted, cursorColor = Primary
)

@Composable
internal fun ScreenTitle(title: String, sub: String? = null, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(title, fontSize = TitleSize, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp)
        trailing()
    }
    if (sub != null) Text(sub, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 3.dp, bottom = 12.dp))
}

/** Calendar dialog. [onPick] gets the chosen date, or null for "No date". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PickDateDialog(initial: LocalDate?, onPick: (LocalDate?) -> Unit, onDismiss: () -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli()
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val picked = state.selectedDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                onPick(picked)
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = { onPick(null) }) { Text("No date") } }
    ) { DatePicker(state) }
}

/** The one card (look A): Surface1, a thin Outline edge, 14dp corners. Screens use this, not their own box. */
@Composable
internal fun SurfaceCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(modifier.fillMaxWidth().clip(shape).background(Surface1).border(1.dp, Outline, shape).padding(14.dp), content = content)
}

/** The one hero card (look A): the next thing, on a navy tint with a blue edge. */
@Composable
internal fun HeroCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(modifier.fillMaxWidth().clip(shape).background(NextBg).border(1.dp, NextBorder, shape).padding(16.dp), content = content)
}

/** The one main button (look A): filled Primary, dark text. */
@Composable
internal fun MainButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(CircleShape).background(Primary).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, fontSize = TextBody, fontWeight = FontWeight.SemiBold, color = OnPrimary) }
}

/** The one quiet button (look A): outlined, Primary text. */
@Composable
internal fun QuietButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(CircleShape).border(1.dp, Outline, CircleShape).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, fontSize = TextSmall, fontWeight = FontWeight.SemiBold, color = Primary) }
}

/** Named corner radii (look A): one card, one hero, one small chip, and a pill. */
internal val CardShape = RoundedCornerShape(14.dp)
internal val HeroShape = RoundedCornerShape(18.dp)
internal val SmallShape = RoundedCornerShape(8.dp)
internal val PillShape = RoundedCornerShape(99.dp)
/** Named tints for the Deck's gradient cards and the Launch Pad edge. */
internal val DayTint = Color(0xFF221E16)
internal val LaunchTint = Color(0xFF2C2414)
internal val LaunchEdgeColour = Color(0xFF5E4A26)
internal val NightTint = Color(0xFF1C2236)
internal val PinnedEdge = Color(0xFF2F3D63)
