package uk.tomlowndes.capture

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime

/**
 * "Save to Inspiration" in the share sheet (inspiration-save-v1): a link, a screenshot or both go to
 * 01 - Inbox/Inspiration with the rule tags, then a toast and the sheet closes.
 */
class InspirationShareActivity : ComponentActivity() {
    private var busy by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        val tree = AppPrefs(this).vault
        if (tree == null) { done("Open Flight Deck once and pick your vault first"); return }
        val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        val url = ShareIntent.linkOf(text)
        val shared = sharedImage(intent)
        if (url.isBlank() && shared == null) { done("Nothing to save"); return }
        setContent { CaptureTheme { Sheet(tree, url, intent.getStringExtra(Intent.EXTRA_SUBJECT), shared) } }
    }

    private fun sharedImage(i: Intent): Uri? {
        if (i.type?.startsWith("image/") != true) return null
        @Suppress("DEPRECATION")
        return if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
    }

    private fun done(msg: String) {
        Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun save(tree: Uri, d: Inspiration.Draft, picture: Uri?) {
        if (busy) return
        busy = true
        lifecycleScope.launch {
            val msg = withContext(Dispatchers.IO) {
                var draft = d.copy(picture = picture?.let { runCatching { jpegOf(applicationContext, it) }.getOrNull() })
                // Tapped Save before the page answered: one more go at its title and picture.
                if (draft.url.isNotBlank() && draft.title == null && draft.remoteImage == null) Inspiration.fetchMeta(draft.url)?.let { m ->
                    draft = draft.copy(title = m.title, description = m.description, remoteImage = m.image)
                }
                runCatching { Inspiration.save(appVault(applicationContext, tree), draft, ::jpegOf) }.fold(
                    onSuccess = { r ->
                        when (r) {
                            is Inspiration.Result.Saved -> "Saved to Inspiration"
                            is Inspiration.Result.Duplicate -> "Already saved: ${r.name}"
                        }
                    },
                    // Offline or the vault can't be reached: it goes through from the outbox later.
                    onFailure = { PhoneOutbox.keepInspiration(applicationContext, draft); "Saved to Inspiration" }
                )
            }
            done(msg)
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Sheet(tree: Uri, url: String, subject: String?, shared: Uri?) {
        var picture by remember { mutableStateOf(shared) }
        var words by remember { mutableStateOf("") }
        var meta by remember { mutableStateOf<Inspiration.Meta?>(null) }
        var rules by remember { mutableStateOf(Inspiration.Rules.NONE) }
        val at = remember { LocalDateTime.now() }
        val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) picture = uri }
        LaunchedEffect(Unit) {
            rules = withContext(Dispatchers.IO) { runCatching { Inspiration.loadRules(appVault(applicationContext, tree)) }.getOrDefault(Inspiration.Rules.NONE) }
        }
        LaunchedEffect(url) {
            if (url.isNotBlank()) meta = withContext(Dispatchers.IO) { Inspiration.fetchMeta(url) }
        }
        val pageTitle = meta?.title ?: subject?.takeIf { it.isNotBlank() && it != url }
        val tags = Inspiration.pickTags(rules, url, words, pageTitle, meta?.description)
        val clean = Inspiration.cleanTitle(pageTitle)
        val real = !Inspiration.isGeneric(clean, Inspiration.host(url))
        val name = Inspiration.titleFor(url, pageTitle, words, at)
        val host = Inspiration.host(url).ifEmpty { "screenshot" }
        val image: Any? = picture ?: meta?.image

        Box(
            Modifier.fillMaxSize().background(Color(0x99000000))
                .clickable(remember { MutableInteractionSource() }, null) { if (!busy) finish() }
                .imePadding(),
            contentAlignment = Alignment.BottomCenter
        ) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(Bg)
                    .clickable(remember { MutableInteractionSource() }, null) {}
                    .navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("✦ Inspiration", fontSize = TextTitle, fontWeight = FontWeight.Bold, color = TextMain, modifier = Modifier.weight(1f))
                    Text("✕", fontSize = TextTitle, color = Muted, modifier = Modifier.clip(CircleShape).clickable { if (!busy) finish() }.padding(8.dp))
                }
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface1).border(1.dp, Outline, RoundedCornerShape(14.dp))) {
                    Box(Modifier.fillMaxWidth().height(180.dp).background(Surface2), contentAlignment = Alignment.Center) {
                        if (image != null) AsyncImage(image, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        else Text("🖼", fontSize = TitleSize, color = Muted)
                        if (picture != null) {
                            Text("Screenshot", fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Color.White,
                                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).clip(RoundedCornerShape(6.dp)).background(Color(0x8C000000)).padding(horizontal = 6.dp, vertical = 2.dp))
                            Box(
                                Modifier.align(Alignment.BottomEnd).padding(8.dp).size(28.dp).clip(CircleShape).background(Color(0x99000000)).clickable { picture = null },
                                contentAlignment = Alignment.Center
                            ) { Text("✕", fontSize = TextSmall, color = Color.White) }
                        }
                    }
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Text(name, fontSize = TextBody, fontWeight = FontWeight.Bold, color = if (real) TextMain else Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(host, fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Muted)
                    }
                }
                if (picture == null && url.isNotBlank()) Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.5.dp, Color(0xFF46507A), RoundedCornerShape(12.dp))
                        .clickable { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }.padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center
                ) { Text("＋ Screenshot", color = Primary, fontWeight = FontWeight.SemiBold, fontSize = TextBody) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    tags.forEach { t ->
                        val (bg, fg) = when {
                            t.startsWith("site/") -> PinkTint to Pink
                            t == Inspiration.BASE_TAG -> PrimaryTint to Primary
                            else -> Color(0xFF1D2A2A) to Teal
                        }
                        Text(t, fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = fg,
                            modifier = Modifier.clip(RoundedCornerShape(99.dp)).background(bg).padding(horizontal = 10.dp, vertical = 4.dp))
                    }
                }
                OutlinedTextField(
                    words, { words = it }, Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("A few words") }, shape = RoundedCornerShape(12.dp), colors = fieldColors()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(99.dp)).border(1.dp, Outline, RoundedCornerShape(99.dp))
                            .clickable { if (!busy) finish() }.padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) { Text("Cancel", fontWeight = FontWeight.SemiBold, color = TextMain) }
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(99.dp)).background(if (busy) Outline else Primary)
                            .clickable {
                                save(tree, Inspiration.Draft(url, pageTitle, meta?.description, meta?.image, words.trim(), null, at), picture)
                            }.padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) { Text(if (busy) "Saving…" else "Save", fontWeight = FontWeight.SemiBold, color = OnPrimary) }
                }
            }
        }
    }
}
