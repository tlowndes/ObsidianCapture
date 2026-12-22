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
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth

/** Stage 4: Proton inbox digest, spend from receipts, recruiter replies. The fixture is written by box/mailbox/mailbox.py. */
class StageFourTest {
    @get:Rule val tmp = TemporaryFolder()
    private val today = LocalDate.of(2026, 11, 15)
    private val now = LocalDateTime.of(2026, 11, 15, 19, 0)
    private val fixture = javaClass.getResource("/email-digest.md")!!.readText()


    @Test fun `needs you, deliveries and paused`() {
        val d = MailDigest.parse(fixture)
        val open = MailDigest.needsYou(d, emptyMap(), today)
        assertEquals(listOf("Sarah", "Hannah Lee", "Octopus Energy"), open.map { it.from })
        assertEquals(1, MailDigest.deliveries(d, emptyMap(), today).size)
        assertEquals(0, MailDigest.deliveries(d, emptyMap(), today.plusDays(1)).size)
        assertEquals("3 need you · 18:40", MailDigest.heading(d, open.size, now))
        assertTrue(MailDigest.paused(d, now.plusHours(2)))
        assertEquals("Inbox paused · last 18:40", MailDigest.heading(d, 3, now.plusHours(2)))
        val state = mapOf("e5@x" to "dismissed", "b2@x" to "snooze:2026-11-17")
        assertEquals(listOf("Hannah Lee"), MailDigest.needsYou(d, state, today).map { it.from })
        assertEquals(2, MailDigest.needsYou(d, state, today.plusDays(2)).size)
    }

    @Test fun `state is kept in its own note`() {
        val v = FileVault(tmp.root)
        MailDigest.setState(v, "a1@x", "done")
        MailDigest.setState(v, "b2@x", "snooze:2026-11-17")
        MailDigest.setState(v, "a1@x", null)
        assertEquals(mapOf("b2@x" to "snooze:2026-11-17"), MailDigest.state(v))
        MailDigest.saveSettings(v, MailDigest.BoxSettings(deliveries = false, every = 60, checkNow = now))
        val s = MailDigest.settings(v)
        assertFalse(s.deliveries); assertEquals(60, s.every); assertEquals(now, s.checkNow)
    }



    @Test fun `snap reads a receipt`() {
        val r = Snap.parse("""{"title":"Looks like a receipt","what":"Tesco receipt","items":[{"kind":"note","text":"Tesco £23.40","keep":true}],"receipt":{"shop":"Tesco","amount":"23.40","date":"2026-11-14"}}""")
        assertNotNull(r!!.receipt)
        assertEquals(SpendCategory.FOOD, r.receipt!!.category)
        assertNull(Snap.parse("""{"title":"x","what":"y","items":[],"receipt":null}""")!!.receipt)
        val v = FileVault(tmp.root)
        assertTrue(Snap.saveReceipt(v, r))
        assertTrue(File(tmp.root, "99 - Meta/Spend/2026-11.md").readText().contains("Tesco · £23.40 · Food · snap"))
    }
}
