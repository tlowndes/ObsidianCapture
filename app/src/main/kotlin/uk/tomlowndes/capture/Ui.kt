package uk.tomlowndes.capture

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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

// ---- design tokens (Flight Deck v2: warm charcoal, amber focus) ----
internal val Bg = Color(0xFF111316)
internal val Surface1 = Color(0xFF181B20)
internal val Surface2 = Color(0xFF20242B)
internal val Outline = Color(0x14FFFFFF)
internal val Primary = Color(0xFFE2A857)
internal val OnPrimary = Color(0xFF1A1408)
internal val TextMain = Color(0xFFF2F0EB)
internal val Muted = Color(0xFF989FA9)
internal val Faint = Color(0xFF646C77)
internal val Green = Color(0xFF6FC495)
internal val Amber = Color(0xFFE2A857)
internal val Warn = Color(0xFFD98A7C)
internal val Purple = Color(0xFFB39DFF)
internal val Teal = Color(0xFF5FC8D3)
internal val WorkEdge = Amber
internal val PersonalEdge = Primary
internal val NavBg = Color(0xFF111316)
internal val PrimaryTint = Color(0xFF2A2418)
internal val TaskTint = Color(0xFF1A2A22)
internal val LinkTint = Color(0xFF1C2428)
internal val TagTint = Color(0xFF24202A)
internal val OverdueTint = Color(0xFF2A1E1C)
internal val AmberTint = Color(0xFF2A2418)
/** Night Pad (hangar-phase2): violet, so night and morning passes look different at a glance. */
internal val Violet = Color(0xFFB9A2FF)
internal val VioletTint = Color(0xFF1C1A24)
/** Colours that Hangar tools and Deck cards share. */
internal val Coral = Color(0xFFFF9E7A)
internal val Pink = Color(0xFFFF8AC0)
internal val PinkTint = Color(0xFF2A1C22)
/** Day to day (hangar-phase3): Cool-off ice, Refill lime and Errand Run orange. */
internal val Ice = Color(0xFF7AD3FF)
internal val Lime = Color(0xFFC6E06A)
internal val Sand = Color(0xFFE0C49A)
internal val Orange = Color(0xFFFFB36B)
internal val NextBg = Color(0xFF1C1A16)
internal val NextBorder = Color(0xFF3A3224)
internal val OverdueLine = Color(0xFF4A322E)
internal val WeatherBg = Color(0xFF181B20)
internal val WeatherBorder = Color(0x14FFFFFF)
internal val WeatherLabel = Color(0xFFE2A857)
internal val WeatherSlot = Color(0xFF20242B)
internal val WeatherSlotBorder = Color(0x14FFFFFF)
internal val WeatherSlotWet = Color(0xFF2A3A32)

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
            inverseSurface = Color(0xFFF2F0EB), inverseOnSurface = Color(0xFF111316),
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
            .background(Brush.linearGradient(listOf(Color(0xFFE2A857), Color(0xFFB8863A)))),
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
        Text(title, fontSize = 30.sp, fontWeight = FontWeight.Bold)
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
