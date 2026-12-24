package uk.tomlowndes.capture

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.net.URL

/** One Worklog task as the app needs it: its id, and the client and sub-client names for the picker. */
data class WorklogTask(val id: Long, val title: String, val client: String, val status: String = "todo")

/** A Worklog client or sub-client for the picker, named "Parent › Child". */
data class WorklogClientOption(val id: Long, val name: String)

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
                    WorklogTask(t.getLong("id"), t.getString("title"), client, t.getString("status"))
                }
        }
    }

    /** Clients and sub-clients, for the Add task picker. */
    fun clients(): List<WorklogClientOption> {
        val arr = get("/api/state").getJSONArray("clients")
        val all = (0 until arr.length()).map { arr.getJSONObject(it) }
        val byId = all.associateBy { it.getLong("id") }
        return all.map { c ->
            val parent = c.optLong("parent_id", 0).takeIf { it > 0 }?.let { byId[it]?.getString("name") }
            WorklogClientOption(c.getLong("id"), listOfNotNull(parent, c.getString("name")).joinToString(" › "))
        }
    }

    /** Adds a task (to do) under [clientId], or with no client. Returns its id. */
    fun createTask(title: String, clientId: Long?): Long {
        val body = JSONObject().put("title", title).put("status", "todo")
        if (clientId != null) body.put("client_id", clientId)
        return JSONObject(call("POST", "/api/tasks", body.toString())).getLong("id")
    }

    /** Sets a task to todo, doing or done. Marking it done stops its timer; its hours are kept. */
    fun setStatus(taskId: Long, status: String) { call("POST", "/api/tasks/$taskId/status", JSONObject().put("status", status).toString()) }

    /** Milliseconds of time logged between [from] and [to] (epoch ms), across all tasks, including a running timer. */
    fun loggedMs(from: Long, to: Long): Long {
        val arr = org.json.JSONArray(call("GET", "/api/entries?from=$from&to=$to", null))
        var total = 0L
        for (i in 0 until arr.length()) {
            val e = arr.getJSONObject(i)
            val start = e.getLong("start_ts")
            val end = if (e.isNull("end_ts")) to else e.getLong("end_ts")
            total += (minOf(end, to) - maxOf(start, from)).coerceAtLeast(0)
        }
        return total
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

    /** One answer from the server: its status, body, content type and any redirect target. */
    private class Reply(val code: Int, val body: String, val type: String, val location: String?)

    private fun get(path: String): JSONObject = JSONObject(call("GET", path, null))

    private fun call(method: String, path: String, json: String?): String {
        val t = target ?: throw WorklogError("Check the Worklog address")
        val r = try {
            if (t.https) https(t, method, path, json) else plain(t, method, path, json)
        } catch (e: WorklogError) {
            throw e
        } catch (e: Exception) {
            throw WorklogError("Worklog unreachable. On home Wi-Fi or Tailscale?")
        }
        return when {
            r.code in 300..399 -> throw WorklogError("That address redirects. Use the final address Worklog is at, with https:// if it's a public one.")
            r.code == 401 || r.code == 403 -> throw WorklogError("Worklog turned the key down. Check the API key is right and not revoked.")
            r.code !in 200..299 -> throw WorklogError("Worklog answered ${r.code}")
            // A login or web page in front of Worklog (for example a Cloudflare Access sign-in) isn't Worklog.
            !r.type.contains("json") -> throw WorklogError("That address gave a web page, not Worklog. Check the address, and whether a sign-in page is in front of it.")
            else -> r.body
        }
    }

    private fun https(t: Target, method: String, path: String, json: String?): Reply {
        val c = URL("https://${t.host}:${t.port}$path").openConnection() as HttpURLConnection
        try {
            // Never follow a redirect: the token must not go on to another host.
            c.instanceFollowRedirects = false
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
            return Reply(code, body, c.contentType.orEmpty(), c.getHeaderField("Location"))
        } finally {
            c.disconnect()
        }
    }

    /** HTTP/1.0 on a socket, so the answer comes whole and ends when the connection closes. */
    private fun plain(t: Target, method: String, path: String, json: String?): Reply {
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
            val headers = head.lines().drop(1).associate { l -> l.substringBefore(":").lowercase() to l.substringAfter(":", "").trim() }
            return Reply(code, text.substringAfter("\r\n\r\n", ""), headers["content-type"].orEmpty(), headers["location"])
        }
    }

    companion object {
        private const val TIMEOUT_MS = 5_000

        /**
         * Reads "nas:3000", "worklog.example.com", "https://worklog.example.com" and the like. Null if it isn't usable.
         * With no scheme, a public name gets https (port 443) and a local one gets http (Worklog's port 3000). An explicit
         * http:// to a public name is refused, so the token never goes over plain HTTP to the internet.
         */
        fun parse(address: String): Target? {
            val a = address.trim().trimEnd('/')
            if (a.isEmpty()) return null
            val explicit = "://" in a
            val uri = runCatching { URI(if (explicit) a else "http://$a") }.getOrNull() ?: return null
            val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
            val local = isLocal(host)
            // No scheme typed: public names get https, local names http. An explicit scheme is kept, except
            // that http to a public name is refused.
            val useHttps = if (!explicit) !local else when (uri.scheme) {
                "https" -> true
                "http" -> if (!local) return null else false
                else -> return null
            }
            val port = if (uri.port != -1) uri.port else if (useHttps) 443 else 3000
            return Target(useHttps, host, port)
        }

        /** Home-network and Tailscale names: single words (nas), .local, .lan, .home.arpa, and private or Tailscale IPs. */
        fun isLocal(host: String): Boolean {
            val h = host.lowercase()
            if (h == "localhost" || h.endsWith(".local") || h.endsWith(".lan") || h.endsWith(".home.arpa") || '.' !in h) return true
            val octets = h.split('.').mapNotNull { it.toIntOrNull() }
            if (octets.size != 4) return false
            val (a, b) = octets[0] to octets[1]
            return a == 10 || (a == 172 && b in 16..31) || (a == 192 && b == 168) || (a == 127) ||
                (a == 100 && b in 64..127) || (a == 169 && b == 254)
        }
    }
}
