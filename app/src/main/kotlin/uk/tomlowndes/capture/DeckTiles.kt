package uk.tomlowndes.capture

/**
 * The Hangar tools shown as tiles in the Windows Deck's More row. The phone's Deck has no More tiles any more
 * (daily-flow-v2), but it keeps the list so saving here doesn't lose what Windows shows.
 */
internal fun deckTiles(prefs: AppPrefs): List<HangarTool> =
    prefs.deckTiles?.let { Hangar.parse(it) } ?: listOf(HangarTool.TICKET_RAIL)
