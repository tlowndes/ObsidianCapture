package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Flight Deck data notes move to 99 - Meta/Flight Deck/, with a fallback to the old 99 - Meta/ place. */
class FlightDeckPathsTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun put(rel: String, text: String) = File(tmp.root, rel).apply { parentFile.mkdirs(); writeText(text) }

    @Test fun `read prefers the new path and falls back to the old one`() {
        put("99 - Meta/Habits.md", "old habits")
        val v = FileVault(tmp.root)
        assertEquals("old habits", v.read(Habits.PATH))
        put(Habits.PATH, "new habits")
        assertEquals("new habits", v.read(Habits.PATH))
        assertEquals("new habits", v.read("99 - Meta/Habits.md"))
    }

    @Test fun `write stays on the old path until the tidy moves the file`() {
        put("99 - Meta/capture-config.json", """{"plannedOn":"2026-11-21"}""")
        val v = FileVault(tmp.root)
        DeckConfig.markPlanned(v, java.time.LocalDate.of(2026, 12, 31))
        assertTrue(File(tmp.root, "99 - Meta/capture-config.json").readText().contains("2026-12-31"))
        assertFalse(File(tmp.root, DeckConfig.PATH).exists())
        assertEquals("2026-12-31", DeckConfig.loadDayDone(v).plannedOn)
    }

    @Test fun `a missing note is created in Flight Deck`() {
        val v = FileVault(tmp.root)
        Habits.ensure(v)
        assertTrue(File(tmp.root, Habits.PATH).isFile)
        assertFalse(File(tmp.root, "99 - Meta/Habits.md").exists())
        assertEquals(Habits.PATH, "99 - Meta/Flight Deck/Habits.md")
    }

    @Test fun `capture-config at the new path loads after the move`() {
        put(DeckConfig.PATH, """{"plannedOn":"2026-12-01","cards":["NEXT_STEP"]}""")
        val v = FileVault(tmp.root)
        assertEquals("2026-12-01", DeckConfig.loadDayDone(v).plannedOn)
        DeckConfig.markShutDown(v, java.time.LocalDate.of(2026, 12, 31))
        assertTrue(File(tmp.root, DeckConfig.PATH).readText().contains("2026-12-31"))
        assertNull(File(tmp.root, "99 - Meta/capture-config.json").takeIf { it.isFile })
    }

    @Test fun `kits stay in the old folder until that folder is moved`() {
        put("99 - Meta/Kits/Pocket.md", Kits.POCKET_STARTER)
        put("99 - Meta/Kits/Backpack.md", Kits.BACKPACK_STARTER)
        val v = FileVault(tmp.root)
        val kits = Kits.loadAll(v)
        assertEquals(listOf("Pocket", "Backpack"), kits.map { it.name })
        PackLists.ensure(v)
        assertTrue(File(tmp.root, "99 - Meta/Kits/Packing.md").isFile)
        assertFalse(File(tmp.root, "99 - Meta/Flight Deck/Kits").exists())
    }

    @Test fun `daily brief stays where the box writes it`() {
        put("99 - Meta/Daily Brief.md", "---\ndate: 2026-12-31\n---\n\n## Short\nHello\n")
        val v = FileVault(tmp.root)
        assertNotNull(v.read(DailyBrief.PATH))
        assertEquals("99 - Meta/Daily Brief.md", DailyBrief.PATH)
        assertFalse(File(tmp.root, "99 - Meta/Flight Deck/Daily Brief.md").exists())
    }
}
