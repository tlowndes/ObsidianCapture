package uk.tomlowndes.capture

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.net.URL

/** One Worklog task as the app needs it: its id, and the client and sub-client names for the picker. */
data class WorklogTask(val id: Long, val title: String, val client: String)

/** What Worklog says is running now, if anything. */
data class WorklogRunning(val taskId: Long, val startTs: Long)

/**
 * Talks to a self-hosted Worklog with a personal API token (Bearer). Every call throws [WorklogError] when the
 * server can't be reached or refuses, so the UI can show a clear message and start nothing.
 *
 * Plain HTTP (the usual case on a home network, e.g. the NAS) is written on a socket, as Home Assistant is, so the app
 * doesn't need cleartext allowed for the whole app. https goes the normal way.
 */
class WorklogClient(address: String, private val token: String) {

    class WorklogError(message: String) : Exception(message)

    /** Where Worklog is. https or http; with no port given, https uses 443 and http uses Worklog's own 3000. */
    class Target(val https: Boolean, val host: String, val port: Int)

    private val target: Target? = parse(address)

    /** Tasks for the picker, with their client names. */
    fun tasks(): List<WorklogTask> {
        val state = get("/api/state")
        val clients = state.getJSONArray("clients").let { arr -> (0 until arr.length()).map { arr.getJSONObject(it) } }
        val names = clients.associate { it.getLong("id") to it.getString("name") }
        val parents = clients.associate { it.getLong("id") to it.optLong("parent_id", 0).takeIf { p -> p > 0 } }
        return state.getJSONArray("tasks").let { arr ->
            (0 until arr.length()).map { arr.getJSONObject(it) }
                .filter { it.getString("status") != "done" }
                .map { t ->
                    val cid = t.optLong("client_id", 0).takeIf { it > 0 }
                    val parentName = cid?.let { parents[it] }?.let { names[it] }
                    val client = listOfNotNull(parentName, cid?.let { names[it] }).joinToString(" › ")
                    WorklogTask(t.getLong("id"), t.getString("title"), client)
                }
        }
    }

    /** The timer running now, if any. */
    fun running(): WorklogRunning? {
        val run = get("/api/state").optJSONObject("running") ?: return null
        return WorklogRunning(run.getLong("task_id"), run.getLong("start_ts"))
    }

    /** Starts the timer on [taskId]. Worklog stops any other timer itself. */
    fun start(taskId: Long) { call("POST", "/api/tasks/$taskId/start", "{}") }

    /** Stops the running timer. */
    fun stop() { call("POST", "/api/timer/stop", "{}") }

    /**
     * For setup: "Connected", or why not. It asks for the state with the token, so a wrong key and an unreachable
     * server give different messages.
     */
    fun test(): String = try {
        get("/api/state")
        "Connected"
    } catch (e: WorklogError) {
        e.message ?: "Worklog unreachable"
    }

    private fun get(path: String): JSONObject = JSONObject(call("GET", path, null))

    private fun call(method: String, path: String, json: String?): String {
        val t = target ?: throw WorklogError("Check the Worklog address")
        val (code, body) = try {
            if (t.https) https(t, method, path, json) else plain(t, method, path, json)
        } catch (e: WorklogError) {
            throw e
        } catch (e: Exception) {
            throw WorklogError("Worklog unreachable. On home Wi-Fi or Tailscale?")
        }
        return when (code) {
            in 200..299 -> body
            401, 403 -> throw WorklogError("Worklog turned the key down. Check the API key is right and not revoked.")
            else -> throw WorklogError("Worklog answered $code")
        }
    }

    private fun https(t: Target, method: String, path: String, json: String?): Pair<Int, String> {
        val c = URL("https://${t.host}:${t.port}$path").openConnection() as HttpURLConnection
        try {
            c.requestMethod = method; c.connectTimeout = TIMEOUT_MS; c.readTimeout = TIMEOUT_MS
            c.setRequestProperty("Authorization", "Bearer $token")
            c.setRequestProperty("Accept", "application/json")
            if (json != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            val body = (if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            return code to body
        } finally {
            c.disconnect()
        }
    }

    /** HTTP/1.0 on a socket, so the answer comes whole and ends when the connection closes. */
    private fun plain(t: Target, method: String, path: String, json: String?): Pair<Int, String> {
        val bytes = json?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
        Socket().use { sock ->
            sock.connect(InetSocketAddress(t.host, t.port), TIMEOUT_MS)
            sock.soTimeout = TIMEOUT_MS
            val out = sock.getOutputStream()
            out.write(("$method $path HTTP/1.0\r\nHost: ${t.host}:${t.port}\r\nAuthorization: Bearer $token\r\n" +
                "Accept: application/json\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n")
                .toByteArray(Charsets.US_ASCII))
            out.write(bytes)
            out.flush()
            val all = ByteArrayOutputStream().also { sock.getInputStream().copyTo(it) }.toByteArray()
            val text = String(all, Charsets.UTF_8)
            val head = text.substringBefore("\r\n\r\n")
            val code = head.lineSequence().firstOrNull()?.split(" ")?.getOrNull(1)?.toIntOrNull()
                ?: throw WorklogError("Worklog unreachable. On home Wi-Fi or Tailscale?")
            return code to text.substringAfter("\r\n\r\n", "")
        }
    }

    companion object {
        private const val TIMEOUT_MS = 5_000

        /** Reads "nas:3000", "http://nas", "https://worklog.example.com" and the like. Null if it isn't usable. */
        fun parse(address: String): Target? {
            val a = address.trim().trimEnd('/')
            if (a.isEmpty()) return null
            val uri = runCatching { URI(if ("://" in a) a else "http://$a") }.getOrNull() ?: return null
            val https = when (uri.scheme) { "https" -> true; "http" -> false; else -> return null }
            val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
            val port = if (uri.port != -1) uri.port else if (https) 443 else 3000
            return Target(https, host, port)
        }
    }
}
