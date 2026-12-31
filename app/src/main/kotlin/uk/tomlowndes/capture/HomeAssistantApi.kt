package uk.tomlowndes.capture

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL

/**
 * Talks to Home Assistant for Home Did I? (hangar-phase4). Blocking: call off the main thread. On the home network HA
 * usually speaks plain HTTP, so that is written on a socket rather than opening the whole app to cleartext; https goes
 * the normal way.
 */
internal object HaApi {
    private const val TIMEOUT_MS = 5000

    class Setup(val address: String, val token: String)

    fun setup(ctx: Context): Setup? {
        val a = AppPrefs(ctx).haAddress.ifBlank { return null }
        val t = SecretStore(ctx).haToken?.ifBlank { null } ?: return null
        return Setup(a, t)
    }

    /** Every entity's state, for Home Did I? (hangar-phase4). */
    fun states(s: Setup): Map<String, HaState> {
        val (code, body) = call(s, "GET", HomeDidI.STATES_PATH, null)
        if (code !in 200..299) error(why(code))
        return HomeDidI.states(body)
    }

    /** For setup: "Connected" or why not. */
    fun test(s: Setup): String = runCatching {
        val (code, _) = call(s, "GET", HomeAssistant.PING_PATH, null)
        if (code !in 200..299) error(why(code))
        "Connected"
    }.getOrElse { it.message ?: "Can't reach Home Assistant" }

    private fun why(code: Int) = when (code) {
        401, 403 -> "Home Assistant turned the token down. Make a new long-lived token in your HA profile."
        else -> "Home Assistant answered $code"
    }

    /** Returns the status code and body. */
    private fun call(s: Setup, method: String, path: String, json: String?): Pair<Int, String> {
        val ha = HomeAssistant.ha(s.address) ?: error("Check the Home Assistant address")
        return runCatching { if (ha.https) https(ha, s.token, method, path, json) else plain(ha, s.token, method, path, json) }
            .getOrElse { e -> if (e is IllegalStateException) throw e else error("Can't reach Home Assistant. On home Wi-Fi?") }
    }

    private fun https(ha: HomeAssistant.Ha, token: String, method: String, path: String, json: String?): Pair<Int, String> {
        val c = URL("https://${ha.host}:${ha.port}$path").openConnection() as HttpURLConnection
        try {
            c.requestMethod = method; c.connectTimeout = TIMEOUT_MS; c.readTimeout = TIMEOUT_MS
            c.setRequestProperty("Authorization", "Bearer $token")
            c.setRequestProperty("Content-Type", "application/json")
            if (json != null) { c.doOutput = true; c.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) } }
            val code = c.responseCode
            val body = (if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            return code to body
        } finally { c.disconnect() }
    }

    /** HTTP/1.0 on a socket, so the answer comes whole and ends when the connection closes. */
    private fun plain(ha: HomeAssistant.Ha, token: String, method: String, path: String, json: String?): Pair<Int, String> {
        val bytes = json?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
        Socket().use { sock ->
            sock.connect(InetSocketAddress(ha.host, ha.port), TIMEOUT_MS)
            sock.soTimeout = TIMEOUT_MS
            val out = sock.getOutputStream()
            out.write(("$method $path HTTP/1.0\r\nHost: ${ha.host}:${ha.port}\r\nAuthorization: Bearer $token\r\n" +
                "Content-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII))
            out.write(bytes)
            out.flush()
            val all = ByteArrayOutputStream().also { sock.getInputStream().copyTo(it) }.toByteArray()
            val text = String(all, Charsets.UTF_8)
            val head = text.substringBefore("\r\n\r\n")
            val code = head.lineSequence().first().split(" ").getOrNull(1)?.toIntOrNull() ?: error("No answer")
            var body = text.substringAfter("\r\n\r\n", "")
            if (head.lines().any { it.lowercase().startsWith("transfer-encoding:") && "chunked" in it.lowercase() }) body = dechunk(body)
            return code to body
        }
    }

    private fun dechunk(s: String): String = buildString {
        var rest = s
        while (true) {
            val size = rest.substringBefore("\r\n").substringBefore(";").trim().toIntOrNull(16) ?: break
            if (size == 0) break
            rest = rest.substringAfter("\r\n")
            append(rest.take(size)); rest = rest.drop(size).removePrefix("\r\n")
        }
    }
}


/** Address and token, checked against HA before they're saved. */
@Composable
internal fun HaSetup(prefs: AppPrefs, current: HaApi.Setup?, onSaved: (HaApi.Setup) -> Unit, onCancel: (() -> Unit)?) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf(current?.address ?: prefs.haAddress.ifBlank { "homeassistant.local:8123" }) }
    var token by remember { mutableStateOf(current?.token.orEmpty()) }
    var result by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    Column(Modifier.padding(top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Connect Home Assistant", fontSize = TextTitle, fontWeight = FontWeight.SemiBold)
        Text("Home Did I? asks Home Assistant about your doors, plugs and lights. " +
            "Make a long-lived access token in your HA profile, at the bottom of the Security tab.", color = Muted, fontSize = TextBody, lineHeight = 19.sp)
        OutlinedTextField(address, { address = it.trim() }, singleLine = true, colors = fieldColors(), label = { Text("Address") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(token, { token = it.trim() }, singleLine = true, colors = fieldColors(), label = { Text("Long-lived access token") },
            visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        result?.let { Text(it, color = if (it.startsWith("Connected")) Green else Warn, fontSize = TextSmall) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).background(if (testing) Surface2 else Primary)
                .clickable(enabled = !testing && address.isNotBlank() && token.isNotBlank()) {
                    testing = true
                    scope.launch {
                        val s = HaApi.Setup(address, token)
                        val r = withContext(Dispatchers.IO) { HaApi.test(s) }
                        result = r; testing = false
                        if (r.startsWith("Connected")) {
                            prefs.haAddress = address; SecretStore(ctx).haToken = token; onSaved(s)
                        }
                    }
                }, contentAlignment = Alignment.Center) {
                Text(if (testing) "Checking…" else "Test and save", color = OnPrimary, fontWeight = FontWeight.Bold)
            }
            if (onCancel != null) Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, Outline, RoundedCornerShape(12.dp))
                .clickable(onClick = onCancel).padding(horizontal = 18.dp), contentAlignment = Alignment.Center) { Text("Cancel") }
        }
    }
}
