package uk.tomlowndes.capture

import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Save to Inspiration (inspiration-save-v1): a link, a screenshot or both become a note in 01 - Inbox/Inspiration,
 * written the same way as the vault's Alt+I QuickAdd capture (99 - Meta/Scripts/Inspiration script.md).
 * Rule tags come from `_Tag rules.md`, read on every save. The night tagger on the box adds the clever tags later,
 * so the note always says `ai_tagged: false` and never has a `description`.
 */
object Inspiration {
    const val DIR = "01 - Inbox/Inspiration"
    const val RULES = "$DIR/_Tag rules.md"
    const val ASSETS = "99 - Meta/Assets"
    const val BASE_TAG = "inspiration"

    /** Auto Note Mover moves anything tagged this, so it is never written. */
    private const val BANNED_TAG = "creative"
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"
    private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HHmmss")
    private val DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    data class Rule(val values: List<String>, val tag: String)
    data class Rules(val sites: List<Rule>, val words: List<Rule>) {
        companion object { val NONE = Rules(emptyList(), emptyList()) }
    }

    /** What the page says about itself. Any part may be missing. */
    data class Meta(val title: String?, val description: String?, val image: String?)

    /** Everything a save needs. [picture] is a JPEG the user picked or pasted; it beats [remoteImage]. */
    data class Draft(
        val url: String,
        val title: String?,
        val description: String?,
        val remoteImage: String?,
        val words: String,
        val picture: ByteArray?,
        val at: LocalDateTime,
    )

    sealed class Result {
        data class Saved(val name: String, val path: String) : Result()
        data class Duplicate(val name: String) : Result()
    }

    // ---- Tag rules ----

    /**
     * Reads `## Sites` and `## Words` lines like `` - `poster`, `flyer` → `insp/print` ``. The arrow can be → or ->,
     * values sit in backticks and a leading # on the tag is dropped. Every other line is ignored.
     */
    fun parseRules(text: String?): Rules {
        if (text.isNullOrBlank()) return Rules.NONE
        val sites = mutableListOf<Rule>()
        val words = mutableListOf<Rule>()
        var section: MutableList<Rule>? = null
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.startsWith("#")) {
                val head = line.trimStart('#').trim().lowercase()
                section = when {
                    line.startsWith("##") && head.startsWith("sites") -> sites
                    line.startsWith("##") && head.startsWith("words") -> words
                    else -> null
                }
                continue
            }
            val into = section ?: continue
            if (!line.startsWith("-") && !line.startsWith("*")) continue
            val parts = line.split("→", "->", limit = 2)
            if (parts.size != 2) continue
            val values = ticks(parts[0]).map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            val tag = ticks(parts[1]).firstOrNull()?.trim()?.removePrefix("#")?.trim().orEmpty()
            if (values.isEmpty() || tag.isEmpty()) continue
            into += Rule(values, tag)
        }
        return Rules(sites, words)
    }

    private fun ticks(s: String) = Regex("`([^`]*)`").findAll(s).map { it.groupValues[1] }.toList()

    /** The rules file, or no rules if it is missing. */
    fun loadRules(vault: Vault): Rules = parseRules(runCatching { vault.read(RULES) }.getOrNull())

    /** The host without `www.`, lower case; "" when [url] isn't a link. */
    fun host(url: String): String =
        runCatching { URI(url.trim()).host.orEmpty() }.getOrDefault("").lowercase().removePrefix("www.")

    /** The first site rule whose value is the host or a parent of it. */
    fun siteTag(rules: Rules, host: String): String? {
        if (host.isEmpty()) return null
        return rules.sites.firstOrNull { r -> r.values.any { v -> val d = v.removePrefix("www."); host == d || host.endsWith(".$d") } }?.tag
    }

    /** True when [word] (or a phrase) appears as whole words in [text], with an optional s/es ending. */
    fun wordMatch(word: String, text: String): Boolean {
        val w = word.trim()
        if (w.isEmpty() || text.isEmpty()) return false
        val body = w.split(Regex("\\s+")).joinToString("\\s+") { Regex.escape(it) }
        return Regex("(?<![\\p{L}\\p{N}])$body(?:e?s)?(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE).containsMatchIn(text)
    }

    /** `inspiration`, the site tag, then every word tag that matches the typed words, title or description. No repeats. */
    fun pickTags(rules: Rules, url: String, words: String, title: String?, description: String?): List<String> {
        val hay = listOfNotNull(words, title, description).joinToString("\n")
        val out = mutableListOf(BASE_TAG)
        siteTag(rules, host(url))?.let { out += it }
        for (r in rules.words) if (r.values.any { wordMatch(it, hay) }) out += r.tag
        return out.map { it.removePrefix("#").trim() }.filter { it.isNotEmpty() && !it.equals(BANNED_TAG, true) }.distinct()
    }

    // ---- Page metadata ----

    /** og:title, og:description and og:image (or the twitter: ones, then <title> and meta description). */
    fun readMeta(html: String, url: String): Meta = metaOf(Jsoup.parse(html, url))

    private fun metaOf(doc: Document): Meta {
        fun tag(k: String): Element? = doc.selectFirst("meta[property=$k]") ?: doc.selectFirst("meta[name=$k]")
        fun meta(vararg keys: String): String? = keys.firstNotNullOfOrNull { k ->
            val v: String = tag(k)?.attr("content")?.trim() ?: ""
            v.takeIf { it.isNotEmpty() }
        }
        fun metaUrl(vararg keys: String): String? = keys.firstNotNullOfOrNull { k ->
            val el = tag(k) ?: return@firstNotNullOfOrNull null
            val abs: String = el.absUrl("content")
            val v: String = abs.ifBlank { el.attr("content").trim() }
            v.takeIf { it.startsWith("http") }
        }
        return Meta(
            title = meta("og:title", "twitter:title") ?: (doc.title() as String).trim().takeIf { it.isNotEmpty() },
            description = meta("og:description", "description", "twitter:description"),
            image = metaUrl("og:image", "og:image:url", "og:image:secure_url", "twitter:image", "twitter:image:src"),
        )
    }

    /** The page's metadata, or null when it can't be fetched. Blocking. */
    fun fetchMeta(url: String): Meta? = runCatching {
        metaOf(Jsoup.connect(url).userAgent(UA).timeout(12_000).followRedirects(true).maxBodySize(2_000_000).get())
    }.getOrNull()

    /** Downloads [url] as raw bytes (for og:image), or null. Blocking. */
    fun download(url: String): ByteArray? = runCatching {
        Jsoup.connect(url).userAgent(UA).timeout(15_000).followRedirects(true).ignoreContentType(true)
            .maxBodySize(15_000_000).execute().bodyAsBytes().takeIf { it.isNotEmpty() }
    }.getOrNull()

    // ---- Names ----

    private val SUFFIX = Regex("\\s*[|\\-–—•·:]\\s*(Dribbble|Behance|Pinterest|Awwwards|Mobbin|Instagram)\\s*$", RegexOption.IGNORE_CASE)
    private val SITE_NAMES = setOf("dribbble", "behance", "pinterest", "awwwards", "mobbin", "instagram", "x", "twitter", "threads", "tiktok")
    private val GENERIC_STARTS = listOf("log in", "login", "sign in", "sign up", "just a moment", "access denied", "attention required", "403", "404", "page not found", "error")

    /** The title without a trailing "| Dribbble"-style suffix. */
    fun cleanTitle(title: String?): String {
        var t = title?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
        while (true) { val n = t.replace(SUFFIX, "").trim(); if (n == t) break; t = n }
        return t
    }

    /** Empty, a login or bot wall, or just the site's own name. */
    fun isGeneric(title: String, host: String): Boolean {
        val t = title.trim().trimEnd('…', '.').trim().lowercase()
        if (t.isEmpty()) return true
        if (GENERIC_STARTS.any { t.startsWith(it) }) return true
        if (t in SITE_NAMES) return true
        if (host.isNotEmpty() && (t == host || t == host.substringBeforeLast('.') || t == "www.$host")) return true
        return false
    }

    /** Swaps characters a file name can't hold for spaces; at most 80 characters, no dots at either end. */
    fun safeName(s: String): String {
        var t = s.replace(Regex("[\\\\/:*?\"<>|#^\\[\\]]"), " ").replace(Regex("\\s+"), " ").trim()
        t = t.trimStart('.', ' ')
        if (t.length > 80) t = t.take(80)
        return t.trimEnd('.', ' ')
    }

    /** The note's name: the cleaned page title, else the typed words, else "<host or Screenshot> yyyy-MM-dd HHmmss". */
    fun titleFor(url: String, pageTitle: String?, words: String, at: LocalDateTime): String {
        val h = host(url)
        val clean = cleanTitle(pageTitle)
        if (!isGeneric(clean, h)) safeName(clean).takeIf { it.isNotEmpty() }?.let { return it }
        safeName(words).takeIf { it.isNotEmpty() }?.let { return it }
        return safeName("${h.ifEmpty { "Screenshot" }} ${at.format(STAMP)}")
    }

    /** [base] in [dir], or "[base] 2", "[base] 3"… if that's taken. Never overwrites. */
    fun freeName(vault: Vault, dir: String, base: String, ext: String): String {
        var n = 1
        while (true) {
            val name = if (n == 1) base else "$base $n"
            if (vault.entry(join(dir, "$name.$ext")) == null) return name
            n++
        }
    }

    // ---- The note ----

    /** A JSON string, as the vault script writes frontmatter values. */
    fun quote(s: String): String {
        val sb = StringBuilder("\"")
        for (c in s) when {
            c == '"' -> sb.append("\\\"")
            c == '\\' -> sb.append("\\\\")
            c == '\n' -> sb.append("\\n")
            c == '\r' -> sb.append("\\r")
            c == '\t' -> sb.append("\\t")
            c < ' ' -> sb.append("\\u%04x".format(c.code))
            else -> sb.append(c)
        }
        return sb.append('"').toString()
    }

    /**
     * The whole note. [imagePath] is the saved picture's vault path; when it's null, [remoteImage] (if any) is linked
     * instead, and with neither the note saves without a picture.
     */
    fun buildNote(url: String, imagePath: String?, remoteImage: String?, words: String, tags: List<String>, captured: LocalDateTime): String {
        val h = host(url)
        val image = when {
            imagePath != null -> "[[$imagePath]]"
            !remoteImage.isNullOrBlank() -> remoteImage
            else -> ""
        }
        val sb = StringBuilder("---\n")
        sb.append("type: inspiration\n")
        sb.append("source: ").append(quote(h.ifEmpty { "screenshot" })).append('\n')
        sb.append("url: ").append(quote(url.trim())).append('\n')
        sb.append("image: ").append(quote(image)).append('\n')
        sb.append("captured: ").append(captured.format(DAY)).append('\n')
        sb.append("tags:\n")
        tags.forEach { sb.append("  - ").append(it).append('\n') }
        sb.append("ai_tagged: false\n")
        sb.append("---\n")
        val parts = mutableListOf<String>()
        when {
            imagePath != null -> parts += "![[$imagePath]]"
            !remoteImage.isNullOrBlank() -> parts += "![]($remoteImage)"
        }
        words.trim().takeIf { it.isNotEmpty() }?.let { parts += it }
        if (url.isNotBlank() && h.isNotEmpty()) parts += "[Open on $h](${url.trim()})"
        if (parts.isNotEmpty()) sb.append('\n').append(parts.joinToString("\n\n")).append('\n')
        return sb.toString()
    }

    // ---- Duplicates ----

    /** The `url:` value in a note's frontmatter, unquoted; null if there isn't one. */
    fun urlOf(note: String): String? {
        if (!note.startsWith("---")) return null
        val end = note.indexOf("\n---", 3).takeIf { it > 0 } ?: return null
        val line = note.substring(3, end).lines().firstOrNull { it.startsWith("url:") } ?: return null
        val v = line.removePrefix("url:").trim()
        return unquote(v)
    }

    private fun unquote(v: String): String {
        if (v.length >= 2 && v.startsWith('"') && v.endsWith('"')) {
            val sb = StringBuilder()
            var i = 1
            while (i < v.length - 1) {
                val c = v[i]
                if (c == '\\' && i + 1 < v.length - 1) {
                    val n = v[i + 1]
                    when (n) {
                        'n' -> sb.append('\n')
                        't' -> sb.append('\t')
                        'r' -> sb.append('\r')
                        'u' -> { v.substring(i + 2, minOf(i + 6, v.length - 1)).toIntOrNull(16)?.let { sb.append(it.toChar()) }; i += 4 }
                        else -> sb.append(n)
                    }
                    i += 2
                } else { sb.append(c); i++ }
            }
            return sb.toString()
        }
        if (v.length >= 2 && v.startsWith('\'') && v.endsWith('\'')) return v.substring(1, v.length - 1).replace("''", "'")
        return v
    }

    /** The name of a note in the Inspiration folder with exactly this url, or null. Screenshot-only saves never match. */
    fun findDuplicate(vault: Vault, url: String): String? {
        val u = url.trim()
        if (u.isEmpty()) return null
        return vault.list(DIR).firstOrNull { e ->
            !e.isDir && e.name.endsWith(".md") && !e.name.startsWith("_") &&
                urlOf(vault.read(join(DIR, e.name), 6_000).orEmpty()) == u
        }?.name?.removeSuffix(".md")
    }

    // ---- Saving ----

    /**
     * Writes the picture (if any) and the note. [jpeg] turns downloaded og:image bytes into a ≤1600px JPEG on this
     * platform; if it fails, the note links the remote image instead. Blocking (network + file IO).
     */
    fun save(vault: Vault, d: Draft, jpeg: (ByteArray) -> ByteArray?): Result {
        findDuplicate(vault, d.url)?.let { return Result.Duplicate(it) }
        val rules = loadRules(vault)
        val tags = pickTags(rules, d.url, d.words, d.title, d.description)
        val bytes = d.picture ?: d.remoteImage?.let { r -> download(r)?.let { runCatching { jpeg(it) }.getOrNull() } }
        val imagePath = bytes?.let { b ->
            val base = freeName(vault, ASSETS, "Inspiration ${d.at.format(STAMP)}", "jpg")
            val path = vault.create(ASSETS, base, "jpg")
            vault.writeBytes(path, b)
            path
        }
        val name = freeName(vault, DIR, titleFor(d.url, d.title, d.words, d.at), "md")
        val path = vault.create(DIR, name, "md")
        VaultIo.write(vault, path, buildNote(d.url, imagePath, d.remoteImage.takeIf { imagePath == null }, d.words, tags, d.at))
        return Result.Saved(nameOf(path).removeSuffix(".md"), path)
    }

    // ---- Outbox ----

    /** The draft without its picture, for the outbox; the picture's bytes sit in [file] beside the queue. */
    fun payload(d: Draft, file: String?): String = JSONObject()
        .put("url", d.url).put("title", d.title ?: "").put("description", d.description ?: "")
        .put("image", d.remoteImage ?: "").put("words", d.words).put("at", d.at.toString()).put("file", file ?: "")
        .toString()

    fun fromPayload(payload: String, picture: ByteArray?): Draft {
        val o = JSONObject(payload)
        fun opt(k: String) = o.optString(k).trim().takeIf { it.isNotEmpty() }
        return Draft(
            url = o.optString("url").trim(), title = opt("title"), description = opt("description"), remoteImage = opt("image"),
            words = o.optString("words").trim(), picture = picture,
            at = opt("at")?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: LocalDateTime.now(),
        )
    }

    fun fileOf(payload: String): String? = runCatching { JSONObject(payload).optString("file") }.getOrNull()?.takeIf { it.isNotBlank() }

    /** A queued save tried again: fetches the page's details if they were missing when it was queued. */
    fun retry(vault: Vault, payload: String, picture: ByteArray?, jpeg: (ByteArray) -> ByteArray?): Result {
        var d = fromPayload(payload, picture)
        if (d.url.isNotEmpty() && d.title == null && d.remoteImage == null) fetchMeta(d.url)?.let { m ->
            d = d.copy(title = m.title, description = m.description, remoteImage = m.image)
        }
        return save(vault, d, jpeg)
    }
}
