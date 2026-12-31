package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Test

/** Oracle-box notes (Daily Brief, Email.md, Shared list.md, Inbox/) read from either place; new ones go in the old place. */
class BoxNotesPathsTest {
    private val email = "99 - Meta/Email.md"
    private val emailNew = "99 - Meta/Flight Deck/Email.md"
    private val inbox = "99 - Meta/Inbox"
    private val inboxNew = "99 - Meta/Flight Deck/Inbox"

    private fun only(vararg p: String): (String) -> Boolean = { it in p }

    @Test fun `only the old copy exists, read and write it`() {
        val e = only(email)
        assertEquals(email, MetaPaths.forRead(email, e))
        assertEquals(email, MetaPaths.forWrite(email, e))
    }

    @Test fun `only the new copy exists, read and write it`() {
        val e = only(emailNew)
        assertEquals(emailNew, MetaPaths.forRead(email, e))
        assertEquals(emailNew, MetaPaths.forWrite(email, e))
    }

    @Test fun `both copies exist, the new one wins and the old is left alone`() {
        val e = only(email, emailNew)
        assertEquals(emailNew, MetaPaths.forRead(email, e))
        assertEquals(emailNew, MetaPaths.forWrite(email, e))
    }

    @Test fun `neither copy exists, reads and writes use the old place the box uses`() {
        assertEquals(email, MetaPaths.forRead(email, only()))
        assertEquals(email, MetaPaths.forWrite(email, only()))
    }

    @Test fun `daily brief follows the same rule`() {
        val brief = "99 - Meta/Daily Brief.md"
        val briefNew = "99 - Meta/Flight Deck/Daily Brief.md"
        assertEquals(briefNew, MetaPaths.forRead(brief, only(briefNew)))
        assertEquals(brief, MetaPaths.forWrite(brief, only()))
    }

    @Test fun `inbox folder that only exists in the old place keeps its children there`() {
        val e = only("$inbox/inbox.json")
        assertEquals("$inbox/inbox.json", MetaPaths.forRead("$inbox/inbox.json", e))
        assertEquals("$inbox/check-now", MetaPaths.forWrite("$inbox/check-now", e))
    }

    @Test fun `inbox folder that exists in the new place keeps new files there`() {
        val e = only(inboxNew)
        assertEquals("$inboxNew/inbox.json", MetaPaths.forRead("$inbox/inbox.json", e))
        assertEquals("$inboxNew/check-now", MetaPaths.forWrite("$inbox/check-now", e))
    }

    @Test fun `neither inbox folder exists, the box place is used`() {
        assertEquals("$inbox/check-now", MetaPaths.forWrite("$inbox/check-now", only()))
        assertEquals(inbox, MetaPaths.forWrite(inbox, only()))
    }

    @Test fun `other vault furniture is not remapped`() {
        val assets = "99 - Meta/Assets/pic.jpg"
        assertEquals(assets, MetaPaths.forRead(assets, only(inboxNew)))
        assertEquals(assets, MetaPaths.forWrite(assets, only(inboxNew)))
    }
}
