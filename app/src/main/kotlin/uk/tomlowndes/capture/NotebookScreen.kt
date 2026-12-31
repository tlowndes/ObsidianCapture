package uk.tomlowndes.capture

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val PageCream = Color(0xFFF3EAD3)
private val PageInk = Color(0xFF6A5D3C)
private val PageLine = Color(0xFF8B7D5A)

/**
 * Hangar › Notebook (paper-planner-v1): how to draw the paper day page so a scan can read it, and the key of marks.
 * The month page comes in a later stage, so its tab shows greyed.
 */
@Composable
fun NotebookScreen(onScan: () -> Unit, onBack: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    BackHandler { onBack() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = Muted) }
            Text("Notebook", fontSize = TextTitle, fontWeight = FontWeight.Bold)
        }
        Text(NotebookGuide.PAPER, color = Muted, fontSize = TextSmall, modifier = Modifier.padding(start = 4.dp, bottom = 10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 14.dp)) {
            AppChip(tab == 0, { tab = 0 }, { Text("Day page") }, CircleShape)
            AppChip(tab == 1, { tab = 1 }, { Text("Key") }, CircleShape)
            Text("Month · later", color = Muted.copy(alpha = 0.5f), fontSize = TextSmall,
                modifier = Modifier.align(Alignment.CenterVertically).border(1.dp, Outline, CircleShape).padding(horizontal = 12.dp, vertical = 6.dp))
        }
        if (tab == 0) DayGuide() else KeyGuide()
        Text("📓 Scan a page", color = OnPrimary, fontSize = TextBody, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 16.dp, bottom = 20.dp).fillMaxWidth().clip(CircleShape).background(Primary).clickable { onScan() }.padding(vertical = 14.dp))
    }
}

/** The day page drawn small, with numbered areas, then the numbered steps. */
@Composable
private fun DayGuide() {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(Modifier.size(200.dp, 382.dp).clip(RoundedCornerShape(6.dp)).background(PageCream)) {
            Area(118.dp, 8.dp, 74.dp, 30.dp, "DATE", "DD/MM")
            Area(8.dp, 8.dp, 102.dp, 30.dp, "DAY", "Mon, Tue…")
            Area(8.dp, 46.dp, 38.dp, 220.dp, "TIME", (7..21 step 2).joinToString("\n\n"))
            Area(52.dp, 46.dp, 140.dp, 220.dp, "TASKS + EVENTS", "• task\n○ 14:00 event\n★ idea")
            Area(8.dp, 274.dp, 184.dp, 98.dp, "NOTES", "– note lines")
            Num(1, 110.dp, 2.dp); Num(2, 2.dp, 40.dp); Num(3, 184.dp, 40.dp); Num(4, 2.dp, 268.dp)
        }
    }
    Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        NotebookGuide.DAY_STEPS.forEach { s ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NumDot(s.n)
                Text(s.text, fontSize = TextBody, color = TextMain, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun KeyGuide() {
    ListCard {
        NotebookGuide.KEY.forEachIndexed { i, m ->
            if (i > 0) HorizontalDivider(color = Outline)
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(m.mark, fontSize = TextTitle, color = Amber, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.width(32.dp))
                Text(m.means, fontSize = TextBody)
            }
        }
    }
    Text("Copy the key onto the first page of your notebook so it's always to hand.", fontSize = TextSmall, color = Muted,
        modifier = Modifier.padding(top = 10.dp))
}

/** One dashed area of the drawn page. */
@Composable
private fun BoxScope.Area(x: Dp, y: Dp, w: Dp, h: Dp, label: String, hint: String) {
    Column(
        Modifier.offset(x, y).size(w, h).drawBehind {
            drawRoundRect(PageLine, style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f))),
                cornerRadius = CornerRadius(4.dp.toPx()))
        }.padding(horizontal = 5.dp, vertical = 3.dp)
    ) {
        Text(label, fontSize = TextCaption, fontWeight = FontWeight.Bold, color = Color(0xFF3F3520), letterSpacing = 0.4.sp)
        Text(hint, fontSize = TextCaption, color = PageInk, lineHeight = 9.sp)
    }
}

@Composable
private fun BoxScope.Num(n: Int, x: Dp, y: Dp) {
    Box(Modifier.offset(x, y).size(16.dp).clip(CircleShape).background(Amber), contentAlignment = Alignment.Center) {
        Text("$n", fontSize = TextCaption, fontWeight = FontWeight.Bold, color = Color(0xFF1D1608))
    }
}

@Composable
private fun NumDot(n: Int) {
    Box(Modifier.size(20.dp).clip(CircleShape).background(Amber), contentAlignment = Alignment.Center) {
        Text("$n", fontSize = TextCaption, fontWeight = FontWeight.Bold, color = Color(0xFF1D1608))
    }
}
