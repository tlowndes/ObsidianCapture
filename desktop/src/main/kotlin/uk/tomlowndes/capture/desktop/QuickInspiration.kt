package uk.tomlowndes.capture.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uk.tomlowndes.capture.Inspiration
import java.awt.image.BufferedImage
import java.time.LocalDateTime

private val InspPink = Color(0xFFF08BB4)
private val InspPinkTint = Color(0xFF2B2030)
private val InspTeal = Color(0xFF5FD0C0)
private val InspTealTint = Color(0xFF1D2A2A)

/**
 * The ✦ Inspiration pill in quick capture (inspiration-save-v1): link box, a card with the picture, title and rule
 * tags, and a few words. Ctrl+V with an image (handled by the window) fills the picture.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuickInspiration(
    value: TextFieldValue, onValue: (TextFieldValue) -> Unit, focus: FocusRequester,
    img: BufferedImage?, onDropImg: () -> Unit,
    meta: Inspiration.Meta?, rules: Inspiration.Rules,
    words: String, onWords: (String) -> Unit,
    dup: Pair<String, String>?, onOpen: (String) -> Unit,
    busy: Boolean, onSave: () -> Unit, onTab: () -> Unit,
) {
    val text = value.text.trim()
    val url = if (isBareUrl(text)) text else ""
    val at = remember { LocalDateTime.now() }
    val fieldShape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().clip(fieldShape).background(Surface1).border(1.5.dp, Primary, fieldShape).padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("✦", color = InspPink, fontSize = 16.sp)
        BasicTextField(
            value, onValue, singleLine = true, cursorBrush = SolidColor(Primary),
            textStyle = TextStyle(color = LinkBlue, fontSize = 17.sp),
            modifier = Modifier.weight(1f).focusRequester(focus).onKeys(enter = onSave, tab = onTab),
            decorationBox = { inner -> Box { if (value.text.isEmpty()) Text("Paste a link or an image…", color = Muted, fontSize = 17.sp); inner() } }
        )
    }
    if (dup != null) {
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF2A1A18))
                .border(1.dp, Color(0xFF5A3029), RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Already saved: ${dup.first}", color = Color(0xFFFFC2B8), fontSize = 13.5.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Open", color = Primary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onOpen(dup.second) }.padding(horizontal = 6.dp, vertical = 2.dp))
        }
        Keys(busy, save = false)
        return
    }
    if (url.isNotEmpty() || img != null) {
        val pageTitle = meta?.title
        val tags = Inspiration.pickTags(rules, url, words, pageTitle, meta?.description)
        val real = !Inspiration.isGeneric(Inspiration.cleanTitle(pageTitle), Inspiration.host(url))
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(14.dp)).background(Surface1).padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.width(150.dp).height(96.dp).clip(RoundedCornerShape(10.dp)).background(Surface2), contentAlignment = Alignment.Center) {
                when {
                    img != null -> {
                        val bmp = remember(img) { Images.shrink(img, 400).toComposeImageBitmap() }
                        Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                    meta?.image != null -> AsyncImage(meta.image, Modifier.fillMaxSize(), maxSide = 400)
                    else -> Text("🖼", fontSize = 22.sp, color = Muted)
                }
                if (img != null) {
                    Text("Pasted", fontSize = 10.5.sp, fontFamily = FontFamily.Monospace, color = Color.White,
                        modifier = Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(5.dp)).background(Color(0x99000000)).padding(horizontal = 5.dp, vertical = 1.dp))
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).clip(CircleShape).background(Color(0x99000000)).clickable(onClick = onDropImg),
                        contentAlignment = Alignment.Center
                    ) { Text("✕", fontSize = 11.sp, color = Color.White) }
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    if (url.isNotEmpty() && meta == null) "…" else Inspiration.titleFor(url, pageTitle, words, at),
                    fontWeight = FontWeight.Bold, fontSize = 14.sp, color = if (real) TextMain else Muted, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Text(Inspiration.host(url).ifEmpty { "screenshot" }, fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, color = Muted)
                FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    tags.forEach { t ->
                        val (bg, fg) = when {
                            t.startsWith("site/") -> InspPinkTint to InspPink
                            t == Inspiration.BASE_TAG -> PrimaryTint to Primary
                            else -> InspTealTint to InspTeal
                        }
                        Text(t, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = fg,
                            modifier = Modifier.clip(RoundedCornerShape(99.dp)).background(bg).padding(horizontal = 10.dp, vertical = 3.dp))
                    }
                }
            }
        }
    }
    val wordsShape = RoundedCornerShape(12.dp)
    BasicTextField(
        words, onWords, singleLine = true, cursorBrush = SolidColor(Primary),
        textStyle = TextStyle(color = TextMain, fontSize = 14.sp),
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp).clip(wordsShape).background(Surface1).border(1.dp, Outline, wordsShape)
            .padding(horizontal = 13.dp, vertical = 9.dp).onKeys(enter = onSave),
        decorationBox = { inner -> Box { if (words.isEmpty()) Text("A few words", color = Muted, fontSize = 14.sp); inner() } }
    )
    Keys(busy, save = true)
}

@Composable
private fun Keys(busy: Boolean, save: Boolean) {
    Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
        if (save) { Kbd("↵"); Text(if (busy) "saving…" else "save", fontSize = 12.sp, color = Muted); Box(Modifier.size(6.dp)) }
        Kbd("Esc"); Text("close", fontSize = 12.sp, color = Muted)
    }
}
