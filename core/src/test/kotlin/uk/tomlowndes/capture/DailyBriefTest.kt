package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate
import java.time.LocalDateTime

class DailyBriefTest {
    @get:Rule val tmp = TemporaryFolder()
    private val day = LocalDate.of(2026, 11, 25)
    private val now = day.atTime(6, 50)

    private val reply = """
        ## Opening
        One interview prep slot and a quiet afternoon.

        ## Three things
        - Job hunt | Medium | Send the B12 application | CV's done. First step: open the listing.
        - Portfolio | high | Case study problem paragraph | Carried over. First step: open the note.
        - Home | low | Bins out | Collection tomorrow.

        ## Hard stop
        16:00 | Dark by four and showers from three.

        ## Audio
        ### Weather & travel
        Nine degrees, dry till three.
        ### Opening & today
        Morning Tom.
        Interview prep at ten.
        ### Hard stop
        Stop at four.

        ## Short
        Dry till three.
        Prep at ten.
    """.trimIndent()

    private fun input(): DailyBrief.Input {
        val tasks = listOf(
            TaskItem("- [ ] Send B12 #job 📅 2026-11-24", "Send B12 #job", day.minusDays(1)),
            TaskItem("- [ ] Clean car 📅 2026-11-28", "Clean car", day.plusDays(3)),
        )
        val events = listOf(
            CalEvent("p", "Interview prep with Sam", day.atTime(10, 0), day.atTime(10, 30), false),
            CalEvent("p", "Inspection", day.plusDays(1).atTime(13, 0), day.plusDays(1).atTime(13, 30), false),
        )
        return DailyBrief.Input(now, tasks, events, WeatherSummary(9, 4, "Dry, then showers", "Showers from 15:00.", "Take a hood."))
    }

    @Test fun `base sections come from the vault`() {
        val b = DailyBrief.base(input())
        assertEquals(listOf("8h 30m", "0"), b.stats.map { it.text })
        assertEquals("10:00–10:30", b.today.single().label)
        assertEquals("9° / 4° · Dry, then showers", b.weather!!.label)
        assertEquals("Showers from 15:00. Take a hood.", b.weather!!.text)
        assertEquals("Thu 26", b.comingUp.first().label)
        assertTrue(b.comingUp.any { it.text.contains("Clean car") })
    }

    @Test fun `free day says so`() {
        val b = DailyBrief.base(input().copy(events = emptyList()))
        assertTrue(b.today.single().text.startsWith("Free all day"))
        assertEquals("9h", b.stats.first().text)
    }

    @Test fun `claude's reply merges and round-trips through the note`() {
        val d = DailyBrief.merge(DailyBrief.base(input()), reply)
        assertEquals("One interview prep slot and a quiet afternoon.", d.opening)
        assertEquals(3, d.things.size)
        assertEquals("medium", d.things.first().energy)
        assertEquals("16:00", d.hardStop!!.label)
        // Chapters come back in reading order whatever order Claude wrote them in.
        assertEquals(listOf("opening", "weather", "stop"), d.chapters.map { it.key })
        assertEquals(2, d.chapters.first().lines.size)
        assertEquals(listOf("Dry till three.", "Prep at ten."), d.shortLines)

        val back = DailyBrief.parse(DailyBrief.render(d))!!
        assertEquals(d.copy(audio = d.chapters), back)
    }

    @Test fun `box notes with news parse`() {
        val text = """
            ---
            date: 2026-11-25
            writer: box
            made: "06:15"
            ---
            ## Opening
            Quiet one.
            ## TL;DR
            - Design | Design system foundations | https://example.com/a | Start from what you use.
            - AI | Slides ships | https://example.com/b | Decks | exports.
            ## Audio
            ### The TL;DR
            Two bits of news.
        """.trimIndent()
        val d = DailyBrief.parse(text)!!
        assertEquals(DailyBrief.WRITER_BOX, d.writer)
        assertEquals(2, d.news.size)
        assertEquals("Decks | exports.", d.news[1].line)
        assertEquals("news", d.chapters.single().key)
        assertEquals(listOf("Two bits of news."), d.shortLines)
    }

    @Test fun `saved for the day, heard and opened once`() {
        val v = FileVault(tmp.root)
        assertNull(DailyBrief.load(v, day))
        DailyBrief.save(v, DailyBrief.merge(DailyBrief.base(input()), reply))
        assertNotNull(DailyBrief.load(v, day))
        assertNull(DailyBrief.load(v, day.plusDays(1)))
        assertFalse(DailyBrief.load(v, day)!!.heard)
        DailyBrief.markHeard(v, day)
        DailyBrief.markOpened(v, day)
        val d = DailyBrief.load(v, day)!!
        assertTrue(d.heard)
        assertTrue(d.opened)
        assertEquals(3, d.things.size)
    }

    @Test fun `only marking as read counts as read, and it undoes`() {
        val v = FileVault(tmp.root)
        DailyBrief.save(v, DailyBrief.merge(DailyBrief.base(input()), reply))
        DailyBrief.markHeard(v, day)
        DailyBrief.markOpened(v, day)
        assertFalse(DailyBrief.load(v, day)!!.read)
        DailyBrief.markRead(v, day.plusDays(1))
        assertFalse(DailyBrief.load(v, day)!!.read)
        DailyBrief.markRead(v, day)
        val d = DailyBrief.load(v, day)!!
        assertTrue(d.read)
        assertTrue(DailyBrief.parse(DailyBrief.render(d))!!.read)
        DailyBrief.markRead(v, day, read = false)
        assertFalse(DailyBrief.load(v, day)!!.read)
        assertTrue(DailyBrief.load(v, day)!!.opened)
    }

    @Test fun `a note with no read line is unread`() {
        val v = FileVault(tmp.root)
        DailyBrief.save(v, DailyBrief.merge(DailyBrief.base(input()), reply))
        VaultIo.write(v, DailyBrief.PATH, v.read(DailyBrief.PATH)!!.replace("read: false\n", ""))
        assertFalse(DailyBrief.load(v, day)!!.read)
        DailyBrief.markRead(v, day)
        assertTrue(DailyBrief.load(v, day)!!.read)
    }

    @Test fun `app waits for the box till quarter to seven`() {
        assertFalse(DailyBrief.appMayWrite(day.atTime(6, 30)))
        assertTrue(DailyBrief.appMayWrite(day.atTime(6, 45)))
    }

    @Test fun `lengths and chapter starts`() {
        val c = listOf(BriefChapter("opening", "Opening", listOf("word ".repeat(150))), BriefChapter("weather", "Weather", listOf("word ".repeat(75))))
        assertEquals(listOf(0, 60), DailyBrief.starts(c))
        assertEquals("1:30", DailyBrief.length(c.flatMap { it.lines }))
        assertEquals("1:00", DailyBrief.length(c.flatMap { it.lines }, 1.5f))
        assertEquals("6h 30m", DailyBrief.hours(390))
        assertEquals("weather", DailyBrief.chapterKey("Weather & travel"))
        assertEquals("news", DailyBrief.chapterKey("The TL;DR"))
        assertEquals("tldr", DailyBrief.chapterKey("TLDR"))
        assertEquals("email", DailyBrief.chapterKey("Email"))
    }

    @Test fun `listen script is one list, and tracking urls clean for display`() {
        val d = DailyBrief.parse(BOX_NOTE)!!
        assertEquals(listOf("Morning Tom.", "One bit of news."), DailyBrief.listenScript(d))
        assertEquals(3, DailyBrief.calmPicks(d).size)
        assertEquals("First step: open it.", DailyBrief.firstStep(d.things[0]))
        assertEquals("https://example.com/a", DailyBrief.cleanUrl("https://example.com/a?utm_source=mail&utm_campaign=x&fbclid=abc"))
        assertEquals("https://example.com/a?id=2", DailyBrief.cleanUrl("https://example.com/a?id=2&utm_medium=email"))
        val news = DailyBrief.calmLinks(d.copy(news = listOf(
            BriefNews("Design", "Calm type", "https://ia.net/topics/typography?utm_source=tldr", "Read later https://ia.net/topics/typography?utm_source=tldr"),
        )))
        assertEquals("https://ia.net/topics/typography", news.single().url)
        assertEquals("Read later https://ia.net/topics/typography", news.single().line)
    }

    /** Exactly what box/brief/brief.py writes (a dry run on a small vault), so the two never drift apart. */
    @Test fun `the box script's note parses`() {
        val d = DailyBrief.parse(BOX_NOTE)!!
        assertEquals(DailyBrief.WRITER_BOX, d.writer)
        assertEquals("06:15", d.made)
        assertEquals(2, d.stats.size)
        assertEquals("Interview prep with Sam · Zoom", d.today.single().text)
        assertEquals("9° / 4° · Dry, then showers", d.weather!!.label)
        assertEquals(3, d.things.size)
        assertEquals("16:00", d.hardStop!!.label)
        assertEquals(listOf("opening", "news"), d.chapters.map { it.key })
        assertEquals(listOf("Dry till three."), d.shortLines)
        assertNull(d.email)
    }

    @Test fun `email section and spoken chapter parse from the daily note`() {
        val d = DailyBrief.parse(EMAIL_NOTE)!!
        val email = d.email!!
        assertEquals("39 new, 30 unread · 15 still in the inbox · 24 filed by the sorter", email.stats)
        assertEquals(3, email.items.size)
        assertEquals("PayPal", email.items[0].sender)
        assertEquals("Receipt for your payment to Ticketmaster UK Limi...", email.items[0].subject)
        assertEquals("Tom Lowndes, you've successfully sent a payment", email.items[0].summary)
        assertTrue(email.items[1].summary.contains("Mobile ending code"))
        assertFalse(email.items[1].summary.contains("[["))
        assertEquals("8 more in the inbox", email.more)
        assertTrue(email.filed.startsWith("24: Tom Lowndes"))
        assertEquals(listOf("8 more in the inbox", "Filed by the sorter · 24: Tom Lowndes (9), Amazon.co.uk (5), GitHub (3), cloudflare-workers-and-pages[bot] (2), LinkedIn Job Alerts (2)"), DailyBrief.emailFooter(email))
        assertEquals(listOf("coming", "email", "stop"), d.chapters.map { it.key })
        assertEquals("Email", d.chapters[1].title)
        assertEquals(
            listOf("On Sat 2: 10:30 Bearhugs · 18:30 Food with Nats Dad.", "In the last day, 39 emails came in, and 30 are unread.", "15 are still in your inbox.", "Stop at four."),
            DailyBrief.listenScript(d),
        )
        val back = DailyBrief.parse(DailyBrief.render(d))!!
        assertEquals(email, back.email)
        assertEquals(listOf("coming", "email", "stop"), back.chapters.map { it.key })
    }

    @Test fun `email rows tolerate two fields and a missing section stays hidden`() {
        val two = DailyBrief.parseEmail(listOf("PayPal | Receipt for your payment", "Last 24 hours | 2 new"))
        assertEquals("PayPal", two!!.items.single().sender)
        assertEquals("Receipt for your payment", two.items.single().subject)
        assertEquals("", two.items.single().summary)
        assertEquals("2 new", two.stats)
        assertNull(DailyBrief.parse("---\ndate: 2026-11-25\n---\n## Opening\nQuiet.\n")!!.email)
        assertEquals("Note", DailyBrief.plainBrief("[[Note]]"))
        assertEquals("label", DailyBrief.plainBrief("[[Note|label]]"))
    }

    @Test fun `tldr section and spoken chapter parse from the daily note`() {
        val d = DailyBrief.parse(TLDR_NOTE)!!
        assertEquals(3, d.tldr.size)
        assertEquals("TLDR", d.tldr[0].edition)
        assertEquals("OpenAI chip verticalization", d.tldr[0].headline)
        assertEquals("Shows OpenAI moving to own hardware, cutting reliance on Nvidia", d.tldr[0].why)
        assertEquals("TLDR AI", d.tldr[1].edition)
        assertEquals("Headline two", d.tldr[1].headline)
        assertEquals("One-line why it matters", d.tldr[1].why)
        assertEquals("TLDR Web Dev", d.tldr[2].edition)
        assertTrue(d.tldr[2].why.contains("plain label"))
        assertFalse(d.tldr[2].why.contains("[["))
        assertEquals(listOf("coming", "email", "tldr", "stop"), d.chapters.map { it.key })
        assertEquals("TLDR", d.chapters[2].title)
        assertEquals(
            listOf(
                "On Sat 2: 10:30 Bearhugs · 18:30 Food with Nats Dad.",
                "In the last day, 39 emails came in, and 30 are unread.",
                "OpenAI is moving to own more of its chips.",
                "Stop at four.",
            ),
            DailyBrief.listenScript(d),
        )
        val back = DailyBrief.parse(DailyBrief.render(d))!!
        assertEquals(d.tldr, back.tldr)
        assertEquals(listOf("coming", "email", "tldr", "stop"), back.chapters.map { it.key })
        assertEquals(2, d.news.size)
        assertEquals("news", DailyBrief.parse(BOX_NOTE)!!.chapters.last().key)
    }

    @Test fun `tldr rows tolerate two fields and a missing section stays hidden`() {
        val two = DailyBrief.parseTldr(listOf("TLDR | OpenAI chip verticalization", "TLDR AI | Headline two | Why it matters"))
        assertEquals("TLDR", two[0].edition)
        assertEquals("OpenAI chip verticalization", two[0].headline)
        assertEquals("", two[0].why)
        assertEquals("Why it matters", two[1].why)
        assertTrue(DailyBrief.parseTldr(emptyList()).isEmpty())
        assertTrue(DailyBrief.parse("---\ndate: 2026-11-25\n---\n## TLDR\n\n")!!.tldr.isEmpty())
        assertEquals("Note", DailyBrief.plainBrief("[[Note]]"))
        assertEquals("label", DailyBrief.plainBrief("[[Note|label]]"))
    }

    private companion object {
        val BOX_NOTE = """
            ---
            date: 2026-11-25
            writer: box
            made: "06:15"
            news: false
            heard: false
            opened: false
            ---

            ## Opening
            Quiet one.

            ## Stats
            - free time | 8h 30m
            - waiting on you | 1

            ## Today
            - 10:00–10:30 | Interview prep with Sam · Zoom

            ## Weather
            9° / 4° · Dry, then showers | Showers from three.

            ## Three things
            - Job hunt | medium | Send the B12 application | First step: open it.
            - Home | low | Clean car | First step: bin bag.
            - Admin | low | Pay Octopus | First step: log in.

            ## Coming up
            - Sat 28 | Clean car

            ## Bills & inbox
            - Pay Octopus £84 · Fri 27

            ## Hard stop
            16:00 | Dark by four.

            ## Audio
            ### Opening & today
            Morning Tom.
            ### The TL;DR
            One bit of news.

            ## Short
            Dry till three.
        """.trimIndent()

        val EMAIL_NOTE = """
            ---
            date: 2026-12-31
            writer: box
            made: "06:15"
            ---

            ## Coming up
            - Sat 2 | 10:30 Bearhugs · 18:30 Food with Nats Dad

            ## Email
            - Last 24 hours | 39 new, 30 unread · 15 still in the inbox · 24 filed by the sorter
            - PayPal | Receipt for your payment to Ticketmaster UK Limi... | Tom Lowndes, you've successfully sent a payment
            - iD Mobile | Thomas let’s make January a little less pricey!❄️ | No fluff, just the good stuff. Genuine iD email for Mobile ending [[code]] / View web version
            - Mozilla | Use 123456 to sign in | This code expires in 5 minutes. Did you sign in to Mozilla?
            - More important | 8 more in the inbox
            - Filed by the sorter | 24: Tom Lowndes (9), Amazon.co.uk (5), GitHub (3), cloudflare-workers-and-pages[bot] (2), LinkedIn Job Alerts (2)

            ## Hard stop
            16:00 | Dark by four.

            ## Audio
            ### Coming up
            On Sat 2: 10:30 Bearhugs · 18:30 Food with Nats Dad.
            ### Email
            In the last day, 39 emails came in, and 30 are unread.
            15 are still in your inbox.
            ### Hard stop
            Stop at four.
        """.trimIndent()

        val TLDR_NOTE = """
            ---
            date: 2026-12-31
            writer: box
            made: "06:15"
            ---

            ## Coming up
            - Sat 2 | 10:30 Bearhugs · 18:30 Food with Nats Dad

            ## Email
            - Last 24 hours | 39 new, 30 unread · 15 still in the inbox · 24 filed by the sorter
            - PayPal | Receipt for your payment to Ticketmaster UK Limi... | Tom Lowndes, you've successfully sent a payment

            ## TLDR
            - TLDR | OpenAI chip verticalization | Shows OpenAI moving to own hardware, cutting reliance on Nvidia
            - TLDR AI | Headline two | One-line why it matters
            - TLDR Web Dev | Headline three | Why [[plain label]] matters

            ## TL;DR
            - Design | Design system foundations | https://example.com/a | Start from what you use.
            - AI | Slides ships | https://example.com/b | Decks and exports.

            ## Hard stop
            16:00 | Dark by four.

            ## Audio
            ### Coming up
            On Sat 2: 10:30 Bearhugs · 18:30 Food with Nats Dad.
            ### Email
            In the last day, 39 emails came in, and 30 are unread.
            ### TLDR
            OpenAI is moving to own more of its chips.
            ### Hard stop
            Stop at four.
        """.trimIndent()
    }
}
