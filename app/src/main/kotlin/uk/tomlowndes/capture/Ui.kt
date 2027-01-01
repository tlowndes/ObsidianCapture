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
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

// ---- design tokens (Flight Deck navy, mirror mockups/flight-deck-v6-home.html) ----
internal val Bg = Color(0xFF0F131C)
internal val Surface1 = Color(0xFF161B27)
internal val Surface2 = Color(0xFF1E2534)
internal val Outline = Color(0xFF2A3245)
internal val Primary = Color(0xFF7AA2FF)
internal val OnPrimary = Color(0xFF0D1630)
internal val TextMain = Color(0xFFEEF1F8)
internal val Muted = Color(0xFFB4BCD0)
internal val Faint = Color(0xFF7A8299)
/** Named text sizes (type scale). Screens use these; the raw numbers live only here. */
internal val TextCaption = 12.sp
internal val TextSmall = 13.sp
internal val TextBody = 16.sp
internal val TextTitle = 20.sp
/** Numerals and hero text, such as the weather and big counts. */
internal val TextNumber = 34.sp
/** One page-title size for every main screen. */
internal val TitleSize = 30.sp
/** The task in the Now card. */
internal val TextHero = 24.sp
/** Links beside a heading, and small buttons. */
internal val TextLink = 14.sp
/** Clocks and single big symbols: the Stuck? screen, and the Focus timer. */
internal val TextBig = 40.sp
internal val TextDisplay = 64.sp
/** Only where space is fixed: calendar columns, and drawings of paper. */
internal val TextTiny = 10.sp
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
        typography = AppType,
        content = content
    )
    }
}

/** The system font with no extra letter spacing, and line height that follows the text size. */
private val AppType = androidx.compose.material3.Typography().let { t ->
    fun plain(s: androidx.compose.ui.text.TextStyle) = s.copy(letterSpacing = 0.sp, lineHeight = 1.3.em)
    t.copy(
        bodyLarge = plain(t.bodyLarge), bodyMedium = plain(t.bodyMedium), bodySmall = plain(t.bodySmall),
        labelLarge = plain(t.labelLarge), labelMedium = plain(t.labelMedium), labelSmall = plain(t.labelSmall),
        titleMedium = plain(t.titleMedium), titleSmall = plain(t.titleSmall),
    )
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

/** The one segmented control (look A): two to four choices, the picked one lifted. */
@Composable
internal fun PillSwitch(options: List<String>, selected: Int, onSelect: (Int) -> Unit) = Segments(options, selected, Modifier, onSelect)

@Composable
internal fun Segments(options: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(modifier.fillMaxWidth().clip(shape).background(Surface1).border(1.dp, Outline, shape).padding(4.dp)) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (on) Surface2 else Color.Transparent)
                    .clickable { onSelect(i) }.padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) { Text(label, fontWeight = FontWeight.SemiBold, fontSize = TextLink, color = if (on) TextMain else Muted, maxLines = 1) }
        }
    }
}

/** The one chip (look A): a pill, filled blue when picked. */
@Composable
internal fun AppChip(
    selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit,
    shape: androidx.compose.ui.graphics.Shape = PillShape
) {
    androidx.compose.material3.FilterChip(
        selected, onClick, label, shape = shape,
        colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
            containerColor = Color.Transparent, labelColor = Muted,
            selectedContainerColor = Primary, selectedLabelColor = OnPrimary
        ),
        border = androidx.compose.material3.FilterChipDefaults.filterChipBorder(
            enabled = true, selected = selected, borderColor = Outline, selectedBorderColor = Primary
        )
    )
}

@Composable
internal fun GroupLabel(text: String, color: Color = Muted) {
    Text(text.uppercase(Locale.UK), fontSize = TextSmall, letterSpacing = 0.6.sp, color = color, fontWeight = FontWeight.Bold)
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

/** The one card (look A): Surface1, a thin Outline edge, 16dp corners. Screens use this, not their own box. */
@Composable
internal fun SurfaceCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(CardShape).background(Surface1).border(1.dp, Outline, CardShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 16.dp, vertical = 14.dp),
        content = content
    )
}

/** The one row card (look A): an icon, a title with a muted line under it, and a link or [trailing] on the right. */
@Composable
internal fun RowSurface(
    title: String, sub: String? = null, icon: String? = null, link: String? = null, modifier: Modifier = Modifier,
    linkColour: Color = Primary, titleColour: Color = TextMain, subColour: Color = Muted, iconColour: Color = Primary, onClick: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null
) {
    SurfaceCard(modifier, onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (icon != null) Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) { Text(icon, fontSize = TextTitle, color = iconColour, maxLines = 1, softWrap = false, modifier = Modifier.clearAndSetSemantics { }) }
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = TextBody, color = titleColour, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (sub != null) Text(sub, fontSize = TextSmall, color = subColour, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
            if (link != null) Text(link, fontSize = TextLink, color = linkColour, fontWeight = FontWeight.SemiBold, maxLines = 1)
            trailing?.invoke()
        }
    }
}

/** The one hero card (look A): what to do now, on a navy tint. One to a screen. */
@Composable
internal fun HeroCard(label: String, modifier: Modifier = Modifier, labelColour: Color = Primary, tint: Color = NextBg, line: Color = NextBorder, onClick: (() -> Unit)? = null, link: String? = null, onLink: () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(HeroShape).background(tint).border(1.dp, line, HeroShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 18.dp, vertical = 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label.uppercase(Locale.UK), fontSize = TextCaption, fontWeight = FontWeight.Bold, letterSpacing = 0.9.sp, color = labelColour, modifier = Modifier.weight(1f))
            if (link != null) Text(link, fontSize = TextLink, color = Primary, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = onLink))
        }
        content()
    }
}

/** The wide button at the foot of a sheet or page: [primary] is filled, the others outlined. */
@Composable
internal fun WideButton(text: String, modifier: Modifier = Modifier, primary: Boolean = true, enabled: Boolean = true, colour: Color = Primary, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier.fillMaxWidth().clip(shape).then(if (primary) Modifier.background(if (enabled) colour else colour.copy(alpha = 0.4f)) else Modifier.border(1.dp, Outline, shape))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, fontSize = TextBody, fontWeight = FontWeight.Bold, color = if (primary) OnPrimary else colour, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

/** Named corner radii (look A): one card, one hero, one small chip, and a pill. */
internal val CardShape = RoundedCornerShape(16.dp)
internal val HeroShape = RoundedCornerShape(20.dp)
internal val SmallShape = RoundedCornerShape(8.dp)
internal val PillShape = RoundedCornerShape(99.dp)
internal val NightTint = Color(0xFF1C2236)
internal val SelectTint = Color(0xFF1A2440)
internal val DoneFill = Color(0xFF2C5A47)
internal val DoneMark = Color(0xFFBFEEDD)
internal val NextGradient = Brush.linearGradient(listOf(Color(0xFF1C2A4D), Color(0xFF1A2033)))
internal val GapTint = Color(0x0D7AA2FF)
internal val DropTint = Color(0xFF16203A)
internal val GreenTint = Color(0xFF0D2A1D)
internal val Paper = Color(0xFFE9D9B4)
internal val PaperTint = Color(0xFF2A2414)
internal val PaperInk = Color(0xFF1D1608)
internal val MarkTint = Color(0xFF3A3220)
internal val NightLine = Color(0xFF3A3570)
/** The calendar's own events (not a Proton calendar). */
internal val AppEventColour = Color(0xFF5FD3C8)

// Named here so no screen carries its own colour. Paper and printer drawing keep theirs.
internal val Scrim = Color(0x99000000)
internal val PictureScrim = Color(0xAA000000)
internal val OnPicture = Color.White
internal val TickInk = Color(0xFF0B1F17)
internal val AmberLine = Color(0xFF5A4A26)
internal val AmberText = Color(0xFFF2D49A)
internal val AmberInk = Color(0xFF1B1305)
internal val AmberInkSoft = Color(0xFF4A3912)
internal val HighlightTint = Color(0x33F5C451)
internal val PriorityMark = Color(0xFFFFA36B)
internal val RecRingInner = Color(0xFF3A1D1D)
internal val RecRingOuter = Color(0xFF241414)
internal val RecInk = Color(0xFF2A0F0E)
internal val DoneTint = Color(0xFF14271F)
internal val DoneLine = Color(0xFF24493A)
internal val ErrorTint = Color(0xFF2A1716)
internal val ErrorLine = Color(0xFF4A2523)
internal val VioletInk = Color(0xFF1A1433)
internal val IceTint = Color(0xFF13283A)
internal val IceLine = Color(0xFF2F6E9A)
internal val DashedLine = Color(0xFF46507A)
internal val TealTint = Color(0xFF1D2A2A)
internal val ChipOff = Color(0xFF3A4152)
