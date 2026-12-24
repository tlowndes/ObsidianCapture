package uk.tomlowndes.capture

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** One Worklog task as the app needs it: its id, and the client and sub-client names for the picker. */
data class WorklogTask(val id: Long, val title: String, val client: String)

/** What Worklog says is running now, if anything. */
data class WorklogRunning(val taskId: Long, val startTs: Long)

/**
 * Talks to a self-hosted Worklog with a personal API token (Bearer). Every call throws [WorklogError] when the
 * server can't be reached or refuses, so the UI can show "Worklog unreachable" and start nothing.
 */
class WorklogClient(private val baseUrl: String, private val token: String) {

    class WorklogError(message: String) : Exception(message)

    /** Tasks for the picker, with their client names. */
    fun tasks(): List<WorklogTask> {
        val state = get("/api/state")
        val clients = state.getJSONArray("clients").let { arr -> (0 until arr.length()).map { arr.getJSONObject(it) } }
        val names = clients.associate { it.getLong("id") to it.getString("name") }
        val parents = clients.associate { it.getLong("id") to (it.optLong("parent_id", 0).takeIf { p -> p > 0 }) }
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
    fun start(taskId: Long) { post("/api/tasks/$taskId/start") }

    /** Stops the running timer. */
    fun stop() { post("/api/timer/stop") }

    private fun get(path: String): JSONObject = JSONObject(call("GET", path, null))
    private fun post(path: String) { call("POST", path, "{}") }

    private fun call(method: String, path: String, body: String?): String {
        return try {
            val conn = (URL(baseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 5_000
                readTimeout = 8_000
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Accept", "application/json")
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    outputStream.use { it.write(body.toByteArray()) }
                }
            }
            val code = conn.responseCode
            val text = (if (code < 400) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw WorklogError(if (code == 401) "Worklog refused the token" else "Worklog error $code")
            text
        } catch (e: WorklogError) {
            throw e
        } catch (e: Exception) {
            throw WorklogError("Worklog unreachable")
        }
    }
}
