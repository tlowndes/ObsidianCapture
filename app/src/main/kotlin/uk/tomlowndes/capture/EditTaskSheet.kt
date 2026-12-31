package uk.tomlowndes.capture

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

/** Edit the wording, due date, estimate, recurrence and tags of a task already in the vault. Tags live in the wording. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun EditTaskSheet(
    t: TaskItem,
    tags: TagData,
    vault: android.net.Uri?,
    onSave: (text: String, due: LocalDate?, recurrence: String?, minutes: Int?, priority: Priority) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
    onBreakDown: (() -> Unit)? = null,
    /** Ticket Rail: prints this task as a ticket for the rail (only when Ticket Rail is in Hangar). */
    onPrintTicket: (() -> Unit)? = null,
    /** Ticket Rail (rail-skip-printed-v1): onto the rail without printing. */
    onMarkPrinted: (() -> Unit)? = null,
    /** Ticket Rail (rail-skip-printed-v1): out of today's morning run and Print bar. */
    onSkip: (() -> Unit)? = null,
    /** Sub-tasks list (four-fixes-v1): edits write straight to the note. */
    steps: StepOps? = null,
    onSnack: (String) -> Unit = {},
) {
    var text by remember(t.raw) { mutableStateOf(t.text) }
    var due by remember(t.raw) { mutableStateOf(t.due) }
    var minutes by remember(t.raw) { mutableStateOf(Deck.minutes(t)) }
    var repeat by remember(t.raw) { mutableStateOf(t.recurrence) }
    var priority by remember(t.raw) { mutableStateOf(Priority.of(t)) }
    var picking by remember { mutableStateOf(false) }
    var linkId by remember(t.raw) { mutableStateOf(WorklogLink.idOf(t.raw)) }
    val today = LocalDate.now()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = Surface1) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp)
        ) {
            Text("Edit task", fontSize = TextTitle, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = text, onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp), shape = RoundedCornerShape(20.dp),
                placeholder = { Text("What needs doing?") }, minLines = 2,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                colors = fieldColors()
            )
            val custom = due != null && due != today && due != today.plusDays(1)
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppChip(due == today, { due = if (due == today) null else today }, { Text("Today") })
                AppChip(due == today.plusDays(1), { due = if (due == today.plusDays(1)) null else today.plusDays(1) }, { Text("Tomorrow") })
                AppChip(custom, { picking = true }, { Text(if (custom) dueLabel(due!!) else "Pick date") })
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ESTIMATES.forEach { m ->
                    AppChip(minutes == m, { minutes = if (minutes == m) null else m }, { Text(TaskRules.minutesLabel(m)) })
                }
            }
            // Priority (priority-flags-v1): writes the Tasks plugin mark (🔺 ⏫ 🔼 🔽 ⏬); None takes it out.
            Text("PRIORITY", fontSize = TextCaption, fontFamily = FontFamily.Monospace, letterSpacing = 1.sp, color = Muted, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Priority.CHOICES.forEach { p ->
                    AppChip(priority == p, { priority = p }, {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PriorityFlag(p)
                            Text(if (p == Priority.NONE) "None" else p.title)
                        }
                    })
                }
            }
            RepeatPicker(repeat, due, inlineCustom = true) { repeat = it }
            TagRow(tags, Tags.inText(text)) { tag -> text = Tags.toggle(text, tag) }
            PlaceRow(vault, text, { text = it })
            WorklogRow(linkId) { linkId = it }
            if (steps != null) SubtaskEditor(steps, onSnack)
            if (onBreakDown != null) Text(
                "🌶 Break it down", color = Primary, fontSize = TextBody, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 16.dp).fillMaxWidth().clip(CircleShape).background(PrimaryTint)
                    .clickable(onClick = onBreakDown).padding(vertical = 10.dp)
            )
            // printed-marks-v1: a printed task says so, with when.
            printedTag(t)?.let { tag ->
                Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    PrintedChip(tag)
                    TicketMarks.line(t)?.let { Text(it, color = Paper, fontSize = TextCaption, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(start = 8.dp)) }
                }
            }
            val onRail = TicketRail.railId(t.raw) != null
            if (onPrintTicket != null && onRail) Text(
                "▤ Reprint ticket ${TicketRail.code(TicketRail.railId(t.raw)!!)}",
                color = PaperInk, fontSize = TextBody, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 10.dp).fillMaxWidth().clip(CircleShape).background(Paper)
                    .clickable(onClick = onPrintTicket).padding(vertical = 10.dp)
            )
            // Not on the rail yet: Print ticket, Mark printed or Skip today (rail-skip-printed-v1).
            if (onPrintTicket != null && !onRail) Row(Modifier.padding(top = 10.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("▤ Print ticket", color = PaperInk, fontSize = TextSmall, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1,
                    modifier = Modifier.weight(1f).clip(CircleShape).background(Paper).clickable(onClick = onPrintTicket).padding(vertical = 10.dp))
                if (onMarkPrinted != null) Text("✓ Mark printed", color = Paper, fontSize = TextSmall, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1,
                    modifier = Modifier.weight(1f).clip(CircleShape).border(1.dp, Color(0xFF5C5238), CircleShape).clickable(onClick = onMarkPrinted).padding(vertical = 10.dp))
                if (onSkip != null) Text("Skip today", color = Muted, fontSize = TextSmall, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1,
                    modifier = Modifier.weight(0.8f).clip(CircleShape).border(1.dp, Outline, CircleShape).clickable(onClick = onSkip).padding(vertical = 10.dp))
            }
            Text(
                "Remove task", color = Warn, fontSize = TextBody, textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 16.dp).fillMaxWidth().clip(CircleShape).clickable(onClick = onRemove).padding(vertical = 8.dp)
            )
            Text(
                "Save", color = OnPrimary, fontSize = TextBody, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp).fillMaxWidth().clip(CircleShape)
                    .background(if (text.isBlank()) Primary.copy(alpha = 0.4f) else Primary)
                    .clickable(enabled = text.isNotBlank()) { onSave(WorklogLink.with(text.trim(), linkId), due, repeat, minutes, priority) }
                    .padding(vertical = 14.dp)
            )
        }
    }
    if (picking) PickDateDialog(due, onPick = { due = it; picking = false }, onDismiss = { picking = false })
}
