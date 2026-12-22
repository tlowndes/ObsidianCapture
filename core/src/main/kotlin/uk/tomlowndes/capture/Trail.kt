package uk.tomlowndes.capture

/**
 * Where you are and how you got there (daily-flow-v2, one rule for back): opening a screen remembers the one you
 * were on, and back returns to it, however it was opened.
 */
data class Trail<T>(val here: T, val behind: List<T> = emptyList()) {
    val canGoBack get() = behind.isNotEmpty()

    /** The screen back goes to, or null on the first one. */
    val before: T? get() = behind.lastOrNull()

    /** Opens [next]. A screen you already passed through is returned to, so two that link to each other can't loop. */
    fun to(next: T): Trail<T> {
        if (next == here) return this
        val at = behind.indexOf(next)
        return Trail(next, if (at >= 0) behind.take(at) else (behind + here).takeLast(MAX))
    }

    /** Swaps this screen for [next] without remembering this one. */
    fun swap(next: T): Trail<T> = if (before == next) back() else copy(here = next)

    fun back(): Trail<T> = if (behind.isEmpty()) this else Trail(behind.last(), behind.dropLast(1))

    companion object {
        /** Plenty for real use, and it stops the list growing all day. */
        const val MAX = 20
    }
}
