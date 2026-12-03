package uk.tomlowndes.capture

import org.json.JSONObject

/**
 * Photo identify for Inventory (inventory-v2): Claude vision names the item and suggests a category.
 * The on-phone model comes first in the plan; this is the Claude fallover, which the app uses now.
 */
object InventoryIdentify {
    /** What the model sees and must answer with: one JSON object. */
    fun system(categories: List<String>): String = """
You name one physical item in a photo for a personal inventory. Reply with only a JSON object, no prose:
{"name": "short name, e.g. USB-C cable 1m, white", "category": "one of: ${categories.joinToString(", ")}, or a new short category name", "confidence": 0.0 to 1.0}
If you can't tell, use the name "Unknown item" and confidence 0.
""".trim()

    const val PROMPT = "What is the main item in this photo? Reply with the JSON object only."

    data class Guess(val name: String, val category: String?, val confidence: Double)

    /** Reads the JSON object from a reply, even if the model wrapped it in text. Null when there's no usable name. */
    fun parse(reply: String): Guess? {
        val start = reply.indexOf('{')
        val end = reply.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val o = runCatching { JSONObject(reply.substring(start, end + 1)) }.getOrNull() ?: return null
        val name = o.optString("name").trim()
        if (name.isEmpty() || name.equals("Unknown item", true)) return null
        val cat = o.optString("category").trim().takeIf { it.isNotEmpty() && it != "null" }
        val conf = o.optDouble("confidence", 0.0).coerceIn(0.0, 1.0)
        return Guess(name, cat, conf)
    }

    /** One label from the on-phone labeller (ML Kit), with its confidence 0..1. */
    data class Label(val text: String, val confidence: Float)

    /**
     * On-phone first: the top label becomes the guess when it's confident enough, else null (ask Claude).
     * Category is the first existing category that shares a word with the label.
     */
    fun fromLabels(labels: List<Label>, categories: List<String>, minConfidence: Float = 0.7f): Guess? {
        val top = labels.maxByOrNull { it.confidence } ?: return null
        if (top.confidence < minConfidence || top.text.isBlank()) return null
        val word = top.text.lowercase()
        val cat = categories.firstOrNull { c -> c.lowercase().split(" ", "&", "/").any { it.isNotBlank() && word.contains(it) } }
        return Guess(top.text.trim().replaceFirstChar { it.uppercase() }, cat, top.confidence.toDouble())
    }

    /** Matches a suggested category to an existing one (any case), else keeps the suggestion as a new name. */
    fun categoryFor(guess: Guess, existing: List<String>): String? {
        val c = guess.category ?: return null
        return existing.firstOrNull { it.equals(c, true) } ?: c
    }
}
