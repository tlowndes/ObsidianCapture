package uk.tomlowndes.capture

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

// The Deck's day (daily-flow-v2): pick what matters, then Now, then the next one. Which task comes when is DayQueue's.

/** The open tasks and today's picks, for screens that need to know what's next. */
internal data class DaySnap(val tasks: List<TaskItem>, val picks: List<String>) {
    companion object {
        /** Call off the main thread. */
        fun load(ctx: Context, vault: Uri, today: LocalDate = LocalDate.now()) = DaySnap(
            VaultWriter(ctx, vault).listTasks(),
            runCatching { DeckConfig.loadDayDone(appVault(ctx, vault)).picks(today) }.getOrDefault(emptyList()),
        )
    }
}

/** A tag as a plain word: "#jobs" is "Jobs". */
internal fun tagWord(tag: String): String = tag.removePrefix("#").replaceFirstChar { it.uppercase() }

/** "Jobs · about 30 min". */
internal fun taskMeta(t: TaskItem, about: Boolean = true): String = listOfNotNull(
    TaskViews.tags(t).firstOrNull()?.let { tagWord(it) },
    Deck.minutes(t)?.let { (if (about) "about " else "") + "$it min" },
).joinToString(" · ")

@Composable
internal fun HeroTitle(text: String) =
    Text(text, fontSize = TextHero, fontWeight = FontWeight.Bold, lineHeight = 29.sp, modifier = Modifier.padding(top = 6.dp, bottom = 2.dp))

@Composable
internal fun HeroButton(text: String, modifier: Modifier = Modifier, primary: Boolean = false, onClick: () -> Unit) {
    Text(
        text, fontSize = TextBody, maxLines = 1, textAlign = TextAlign.Center,
        fontWeight = if (primary) FontWeight.Bold else FontWeight.SemiBold, color = if (primary) OnPrimary else TextMain,
        modifier = modifier.clip(CircleShape)
            .then(if (primary) Modifier.background(Primary) else Modifier.border(1.dp, Outline, CircleShape))
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp)
    )
}

@Composable
private fun QuietLink(text: String, onClick: () -> Unit) =
    Text(text, fontSize = TextSmall, color = Muted, modifier = Modifier.clip(SmallShape).clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 6.dp))

/**
 * "What matters today?": three to pick from, eight under More. [ticked] are ticked to begin with. Up to
 * [DayPlan.PICK_MAX] are kept, in the order they were ticked, and that is the order they come up in.
 */
@Composable
internal fun PickDayCard(choices: List<TaskItem>, ticked: List<TaskItem>, label: String = "Start the day", onStart: (List<TaskItem>) -> Unit) {
    var all by remember { mutableStateOf(false) }
    // Kept as keys so a refresh from the vault underneath doesn't lose the ticks. Null until something is tapped.
    var mine by remember { mutableStateOf<List<String>?>(null) }
    val on = mine ?: ticked.take(DayPlan.PICK_MAX).map { DayQueue.key(it) }
    val chosen = on.mapNotNull { k -> choices.firstOrNull { DayQueue.key(it) == k } }
    fun toggle(t: TaskItem) {
        val k = DayQueue.key(t)
        if (k in on) mine = on - k else if (on.size < DayPlan.PICK_MAX) mine = on + k
    }
    HeroCard(label) {
        HeroTitle("What matters today?")
        val shape = CardShape
        Column(Modifier.padding(top = 8.dp).fillMaxWidth().clip(shape).background(Surface1).border(1.dp, Outline, shape)) {
            choices.take(if (all) choices.size else 3).forEachIndexed { i, t ->
                if (i > 0) HorizontalDivider(color = Outline)
                Row(
                    Modifier.fillMaxWidth().clickable { toggle(t) }.padding(horizontal = 13.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)
                ) {
                    TickBox(done = DayQueue.key(t) in on, onClick = { toggle(t) }, outline = Primary)
                    Text(TaskViews.plainText(t), fontSize = TextBody, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Deck.minutes(t)?.let { Text(TaskRules.minutesLabel(it), fontSize = TextCaption, color = Muted) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 13.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HeroButton(
                when (chosen.size) { 0 -> "Start without picking"; 1 -> "Start with this one"; else -> "Start with these ${chosen.size}" },
                Modifier.weight(1f), primary = true
            ) { onStart(chosen) }
            if (choices.size > 3) HeroButton(if (all) "Fewer" else "More") { all = !all }
        }
        if (on.size >= DayPlan.PICK_MAX) Text("${DayPlan.PICK_MAX} is plenty. Untick one to swap it.", fontSize = TextCaption, color = Muted, modifier = Modifier.padding(top = 8.dp))
    }
}

/**
 * Now: the first thing you picked that's still open, then [then], what follows it, and how many are late, all in one
 * card (deck-flow-v4). With nothing left it says so and offers another.
 */
@Composable
internal fun NowHero(
    q: DayQueue, onStart: (TaskItem, Int) -> Unit, onDone: (TaskItem) -> Unit, onNotNow: (TaskItem) -> Unit,
    onSplit: (TaskItem) -> Unit, onStuck: () -> Unit, onBringBack: () -> Unit, onPick: (() -> Unit)?,
    then: List<TaskItem>, onTick: (TaskItem) -> Unit, onAll: () -> Unit, late: Int, onLate: () -> Unit,
) {
    val t = q.now
    HeroCard(listOfNotNull("Now", q.placeLabel).joinToString(" · "), link = "All ›", onLink = onAll) {
        if (t == null) {
            HeroTitle(
                when {
                    q.aside > 0 -> if (q.aside == 1) "1 left, set aside for now" else "${q.aside} left, set aside for now"
                    q.picks > 0 -> "✓ That's today done"
                    else -> "Nothing on for today"
                }
            )
            Row(Modifier.fillMaxWidth().padding(top = 9.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                if (q.aside > 0) HeroButton(if (q.aside == 1) "Bring it back" else "Bring them back", primary = true, onClick = onBringBack)
                if (onPick != null) HeroButton("Pick another", primary = q.aside == 0, onClick = onPick)
                HeroButton("Stuck?", onClick = onStuck)
            }
        } else {
            HeroTitle(TaskViews.plainText(t))
            val meta = taskMeta(t)
            if (meta.isNotEmpty()) Text(meta, fontSize = TextLink, color = Muted)
            val mins = Deck.minutes(t) ?: TaskViews.SHORT_MIN
            Row(Modifier.fillMaxWidth().padding(top = 13.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                HeroButton("Start focus", Modifier.weight(1.3f), primary = true) { onStart(t, mins) }
                HeroButton("Done", Modifier.weight(1f)) { onDone(t) }
                HeroButton("Later", Modifier.weight(1f)) { onNotNow(t) }
            }
        }
        if (then.isNotEmpty()) {
            HorizontalDivider(color = NextBorder, modifier = Modifier.padding(top = 16.dp, bottom = 12.dp))
            GroupLabel("Then")
            then.forEachIndexed { i, n ->
                if (i > 0) HorizontalDivider(color = NextBorder)
                ThenRow(n, inset = 0.dp) { onTick(n) }
            }
        }
        if (late > 0) {
            HorizontalDivider(color = NextBorder, modifier = Modifier.padding(top = if (then.isEmpty()) 16.dp else 0.dp))
            Row(Modifier.fillMaxWidth().clickable(onClick = onLate).padding(top = 14.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) { LateWords(late) }
        }
    }
}

/** What follows Now: a tick, the task, and its tag and length underneath. */
@Composable
internal fun ThenRow(t: TaskItem, inset: Dp = 16.dp, onTick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        TickBox(done = false, onClick = onTick, outline = Primary)
        Column(Modifier.weight(1f)) {
            Text(TaskViews.plainText(t), fontSize = TextBody, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val meta = taskMeta(t, about = false)
            if (meta.isNotEmpty()) Text(meta, fontSize = TextSmall, color = Muted, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/** Late tasks as one quiet clay pill, on the Deck and at the top of Tasks. */
@Composable
internal fun SlippedRow(n: Int, modifier: Modifier = Modifier, onSort: () -> Unit) {
    if (n == 0) return
    Row(
        modifier.fillMaxWidth().clip(CardShape).background(OverdueTint).border(1.dp, OverdueLine, CardShape)
            .clickable(onClick = onSort).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) { LateWords(n) }
}

@Composable
private fun RowScope.LateWords(n: Int) {
    Box(Modifier.size(7.dp).clip(CircleShape).background(Warn))
    Text("Late · $n item${if (n == 1) "" else "s"}", fontSize = TextBody, color = Warn, modifier = Modifier.weight(1f).padding(start = 10.dp))
    Text("Show ›", fontSize = TextLink, color = Warn, fontWeight = FontWeight.SemiBold)
}
