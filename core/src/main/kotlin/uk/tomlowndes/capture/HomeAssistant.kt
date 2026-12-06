package uk.tomlowndes.capture

/** Home Assistant's address as typed, shared by Home Did I? (the connection Sensory Dial used to own). */
object HomeAssistant {
    /** The base address as typed (`homeassistant.local:8123`, `https://x.ui.nabu.casa`): scheme, host and port. */
    data class Ha(val https: Boolean, val host: String, val port: Int)

    fun ha(address: String): Ha? {
        val a = address.trim().ifEmpty { return null }
        val https = a.startsWith("https://")
        val rest = a.removePrefix("https://").removePrefix("http://").substringBefore("/")
        if (rest.isEmpty()) return null
        val host = rest.substringBefore(":")
        val port = if (":" in rest) rest.substringAfter(":").toIntOrNull() ?: return null else if (https) 443 else 8123
        return Ha(https, host, port)
    }

    /** GET path that answers "API running." when the address and token are right. */
    const val PING_PATH = "/api/"
}
