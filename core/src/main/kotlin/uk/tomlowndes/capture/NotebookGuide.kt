package uk.tomlowndes.capture

/**
 * The paper planner (paper-planner-v1): how to draw the day page in a Traveler's Notebook (Regular, 110 × 210 mm) so a
 * scan can read it, and the marks the scanner understands. Shared by the phone's Notebook page and Windows.
 */
object NotebookGuide {
    /** One numbered step of the day page guide, and the area of the page it draws. */
    data class Step(val n: Int, val area: String, val text: String)

    /** One mark in the key: what you write, and what the scan makes of it. */
    data class Mark(val mark: String, val means: String)

    const val PAPER = "Traveler's Notebook Regular · 110 × 210 mm"

    val DAY_STEPS = listOf(
        Step(1, "Date", "Date box top right (DD/MM). The scanner files everything on this day."),
        Step(2, "Time", "Times 7 to 21 down the left edge, one every two lines."),
        Step(3, "Tasks + events", "Tasks and events beside the times. Put an event next to its time."),
        Step(4, "Notes", "Notes along the bottom, a – at the start of each."),
    )

    val KEY = listOf(
        Mark("•", "Task"),
        Mark("○", "Event (write the time after it)"),
        Mark("–", "Note"),
        Mark("★", "Idea"),
        Mark("×", "Through a mark: done"),
    )

    /** The guide as markdown, for Windows and for anyone who wants it as a note. */
    fun markdown(): String = buildString {
        appendLine("# Notebook day page")
        appendLine()
        appendLine(PAPER)
        appendLine()
        DAY_STEPS.forEach { appendLine("${it.n}. **${it.area}:** ${it.text}") }
        appendLine()
        appendLine("## Key")
        appendLine()
        KEY.forEach { appendLine("- ${it.mark} ${it.means}") }
    }.trimEnd() + "\n"
}
