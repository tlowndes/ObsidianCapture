package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class LoansTest {
    private val today = LocalDate.of(2026, 12, 31)

    @Test fun lentDrillToSamBecomesLoanDueInAMonth() {
        val loan = Loan.parse("lent drill to Sam", today)!!
        assertEquals(Loan.Kind.LENT, loan.kind)
        assertEquals("drill", loan.item)
        assertEquals("Sam", loan.person)
        assertEquals(LocalDate.of(2027, 1, 31), loan.due)
        assertEquals("- [ ] #task #lent Drill to Sam 📅 2027-01-31 (lent 2026-12-31)", loan.toLine())
    }

    @Test fun borrowedLadderFromDave() {
        val loan = Loan.parse("Borrowed ladder from Dave", today)!!
        assertEquals(Loan.Kind.BORROWED, loan.kind)
        assertEquals("- [ ] #task #borrowed Ladder from Dave 📅 2027-01-31 (borrowed 2026-12-31)", loan.toLine())
    }

    @Test fun mismatchedPrepositionsAreNotLoans() {
        assertNull(Loan.parse("lent drill from Sam", today))
        assertNull(Loan.parse("borrowed ladder to Dave", today))
    }

    @Test fun ordinaryTextIsNotALoan() {
        assertNull(Loan.parse("buy milk", today))
        assertNull(Loan.parse("lent to Sam", today))
    }

    @Test fun readsDatesBackFromTheLine() {
        val line = Loan.parse("lent drill to Sam", today)!!.toLine()
        assertTrue(Loan.isLoanLine(line))
        assertEquals(today to LocalDate.of(2027, 1, 31), Loan.dates(line))
    }

    @Test fun giveThemLongerAddsTwoWeeks() {
        val line = Loan.parse("lent drill to Sam", today)!!.toLine()
        assertEquals("- [ ] #task #lent Drill to Sam 📅 2027-02-14 (lent 2026-12-31)", Loan.extend(line))
    }

    @Test fun plainTaskIsNotALoan() {
        assertFalse(Loan.isLoanLine("- [ ] #task Buy milk 📅 2027-01-01"))
    }

    private fun task(text: String, due: String) = TaskItem("- [ ] #task $text 📅 $due", text, LocalDate.parse(due))

    @Test fun searchFindsTheLoanForAnItem() {
        val drill = task("#lent Drill to Sam (lent 2026-12-31)", "2027-01-31")
        val ladder = task("#borrowed Ladder from Dave (borrowed 2026-12-02)", "2027-01-02")
        val milk = task("Buy milk", "2027-01-01")
        assertEquals(listOf(drill), Loan.matching(listOf(drill, ladder, milk), "drill"))
    }

    @Test fun whoGotListsEveryLoanSoonestFirst() {
        val drill = task("#lent Drill to Sam (lent 2026-12-31)", "2027-01-31")
        val ladder = task("#borrowed Ladder from Dave (borrowed 2026-12-02)", "2027-01-02")
        assertEquals(listOf(ladder, drill), Loan.matching(listOf(drill, ladder), "who's got"))
        assertTrue(Loan.isAsk("Lent"))
        assertTrue(Loan.isAsk("Who’s got"))
        assertFalse(Loan.isAsk("lent drill to sam"))
    }

    @Test fun describesTheLoanForTheList() {
        val line = "- [ ] #task #lent Drill to Sam (lent 2026-12-31) 📅 2027-01-31"
        assertEquals("Drill, with Sam since 31 December", Loan.describe(line))
        assertEquals("Ladder, from Dave since 2 December", Loan.describe("- [ ] #task #borrowed Ladder from Dave (borrowed 2026-12-02) 📅 2027-01-02"))
    }

    private fun loan(line: String, due: String) = TaskItem(line, TaskViews.plainText(TaskItem(line, line, LocalDate.parse(due))), LocalDate.parse(due))

    @Test fun loansAreNeverNow() {
        val today = LocalDate.of(2026, 12, 31)
        val drill = loan("- [ ] #task #lent Drill to Sam (lent 2026-12-01) 📅 2026-12-31", "2026-12-31")
        val milk = TaskItem("- [ ] #task Buy milk 📅 2026-12-31", "Buy milk", today)
        assertEquals(milk, DayQueue.of(listOf(drill, milk), emptyList(), today).now)
        assertEquals(null, DayQueue.of(listOf(drill), emptyList(), today).now)
        assertTrue(DayQueue.of(listOf(drill), emptyList(), today).then.contains(drill))
    }

    @Test fun lowEnergyDayKeepsLoansInTheList() {
        val today = LocalDate.of(2026, 12, 31)
        val drill = loan("- [ ] #task #lent Drill to Sam (lent 2026-12-01) 📅 2026-12-31", "2026-12-31")
        val long = TaskItem("- [ ] #task Paint the shed ⏱ 90m 📅 2026-12-31", "Paint the shed ⏱ 90m", today)
        val q = DayQueue.of(listOf(drill, long), emptyList(), today, maxMinutes = 5)
        assertEquals(long, q.now)
        assertTrue(q.then.contains(drill))
    }

    @Test fun sublineGivesTheDates() {
        assertEquals("Lent since 1 December · back by 31 December", Loan.subline("- [ ] #task #lent Drill to Sam (lent 2026-12-01) 📅 2026-12-31"))
        assertEquals("Borrowed 2 December · give back 2 January", Loan.subline("- [ ] #task #borrowed Ladder from Dave (borrowed 2026-12-02) 📅 2027-01-02"))
        assertEquals(null, Loan.subline("- [ ] #task Buy milk"))
    }
}
