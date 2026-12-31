package uk.tomlowndes.capture

/**
 * One search for things you remember a word of: tools and settings, as plain functions so they can be tested.
 * [sub] is the page to open; null means Settings.
 */
data class FindTool(val label: String, val words: String, val sub: Sub?) {
    /** Settings has its own group and chip in search. */
    val isSetting get() = sub == null || sub == Sub.PLACES || sub == Sub.ARRANGE
}

object Finder {
    val TOOLS = listOf(
        FindTool("Launch Pad", "packing kit pocket backpack car go bag", Sub.LAUNCH_PAD),
        FindTool("Night Pad", "tonight charge wear bedtime", Sub.NIGHT_PAD),
        FindTool("Did I?", "did i check habit done", Sub.DID_I),
        FindTool("Ticket Rail", "rail print ticket printed skip", Sub.TICKET_RAIL),
        FindTool("Receipt Quest", "side quest print receipt daily", Sub.RECEIPT_QUEST),
        FindTool("Errands", "errand shop places map", Sub.ERRANDS),
        FindTool("Day Receipt", "receipt today weekly week print total", Sub.DAY_RECEIPT),
        FindTool("Drinks", "water coffee monster tea caffeine drink", Sub.DRINKS),
        FindTool("Chores", "chore room home", Sub.CHORES),
        FindTool("Daily Brief", "brief morning news weather", Sub.BRIEF),
        FindTool("Weekly review", "weekly review sunday", Sub.WEEKLY),
        FindTool("Print", "printer receipt slip daily weekly list kit note", Sub.PRINTS),
        FindTool("Sort notes", "sort trash inbox notes", Sub.SORT_NOTES),
        FindTool("Projects", "project active next step paused ideas five", Sub.PROJECTS),
        FindTool("Lent Out", "lent borrowed loan loans who's got whos back", Sub.LENT_OUT),
        FindTool("Triage", "triage overdue", Sub.TRIAGE),
        FindTool("Worklog", "worklog timer time track hours clock api key", null),
        FindTool("Settings", "settings reminders text size tasks display backups", null),
        FindTool("What's on screen", "what's whats on screen deck hangar tiles customise", Sub.PLACES),
        FindTool("Arrange the Deck", "arrange order move drag sort sections deck", Sub.ARRANGE),
    )

    /** Words of [query], lower case; empty when the query is blank. */
    fun words(query: String): List<String> = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }

    /** Tools and settings whose label or words contain every word of [query]. */
    fun tools(query: String): List<FindTool> {
        val w = words(query)
        if (w.isEmpty()) return emptyList()
        return TOOLS.filter { t -> val hay = (t.label + " " + t.words).lowercase(); w.all { hay.contains(it) } }
    }

    /** Open tasks whose text contains every word of [query]; "who's got", "lent" and the like list every loan (Lent Out). */
    fun tasks(tasks: List<TaskItem>, query: String, limit: Int = 20): List<TaskItem> {
        val w = words(query)
        if (w.isEmpty()) return emptyList()
        if (Loan.isAsk(query)) return Loan.matching(tasks, query).take(limit)
        return tasks.filter { t -> val hay = t.text.lowercase(); w.all { hay.contains(it) } }.take(limit)
    }

    /** Saved pages whose title contains every word of [query]. */
    fun saved(articles: List<SavedArticle>, query: String, limit: Int = 10): List<SavedArticle> {
        val w = words(query)
        if (w.isEmpty()) return emptyList()
        return articles.filter { a -> val hay = a.title.lowercase(); w.all { hay.contains(it) } }.take(limit)
    }
}
