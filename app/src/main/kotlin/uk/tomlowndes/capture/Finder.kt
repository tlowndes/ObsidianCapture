package uk.tomlowndes.capture

/**
 * One search for things you remember a word of: tools and settings, as plain functions so they can be tested.
 * [sub] is the page to open; null means Settings.
 */
data class FindTool(val label: String, val words: String, val sub: Sub?)

object Finder {
    val TOOLS = listOf(
        FindTool("Launch Pad", "packing kit pocket backpack car go bag", Sub.LAUNCH_PAD),
        FindTool("Night Pad", "tonight charge wear bedtime", Sub.NIGHT_PAD),
        FindTool("Did I?", "did i check habit done", Sub.DID_I),
        FindTool("Ticket Rail", "rail print ticket printed skip", Sub.TICKET_RAIL),
        FindTool("Receipt Quest", "side quest print receipt daily", Sub.RECEIPT_QUEST),
        FindTool("Errands", "errand shop places map", Sub.ERRANDS),
        FindTool("Meals", "meal food recipe cook", Sub.MEALS),
        FindTool("Day Receipt", "receipt today weekly week print total", Sub.DAY_RECEIPT),
        FindTool("Habits", "habit streak", Sub.HABITS),
        FindTool("Drinks", "water coffee monster tea caffeine drink", Sub.DRINKS),
        FindTool("Chores", "chore room home", Sub.CHORES),
        FindTool("People", "birthday people contact", Sub.PEOPLE),
        FindTool("Inbox", "mail email proton", Sub.INBOX),
        FindTool("Daily Brief", "brief morning news weather", Sub.BRIEF),
        FindTool("Weekly review", "weekly review sunday", Sub.WEEKLY),
        FindTool("Jobs", "job applications", Sub.JOBS),
        FindTool("Printer", "print printer receipt", Sub.PRINT),
        FindTool("Sort notes", "sort trash inbox notes", Sub.SORT_NOTES),
        FindTool("Triage", "triage overdue", Sub.TRIAGE),
        FindTool("Worklog", "worklog timer time track hours clock api key", null),
        FindTool("Settings", "settings reminders text size tasks what's on screen display backups", null),
    )

    /** Words of [query], lower case; empty when the query is blank. */
    fun words(query: String): List<String> = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }

    /** Tools and settings whose label or words contain every word of [query]. */
    fun tools(query: String): List<FindTool> {
        val w = words(query)
        if (w.isEmpty()) return emptyList()
        return TOOLS.filter { t -> val hay = (t.label + " " + t.words).lowercase(); w.all { hay.contains(it) } }
    }

    /** Open tasks whose text contains every word of [query]. */
    fun tasks(tasks: List<TaskItem>, query: String, limit: Int = 20): List<TaskItem> {
        val w = words(query)
        if (w.isEmpty()) return emptyList()
        return tasks.filter { t -> val hay = t.text.lowercase(); w.all { hay.contains(it) } }.take(limit)
    }

    /** Saved pages whose title contains every word of [query]. */
    fun saved(articles: List<SavedArticle>, query: String, limit: Int = 10): List<SavedArticle> {
        val w = words(query)
        if (w.isEmpty()) return emptyList()
        return articles.filter { a -> val hay = a.title.lowercase(); w.all { hay.contains(it) } }.take(limit)
    }
}
