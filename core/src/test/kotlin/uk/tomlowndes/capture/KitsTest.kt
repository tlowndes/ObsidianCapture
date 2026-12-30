package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDateTime

class KitsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val day = LocalDateTime.of(2026, 11, 24, 8, 0)
    private fun trip(title: String? = "Dentist", rain: Int = 0, low: Int? = 9, hours: Long = 1) =
        Trip(title, day.withHour(9), day.withHour(9).plusHours(hours), null, null, rain, low)

    private val pocket = Kits.parse(Kits.POCKET, Kits.POCKET_STARTER)
    private val backpack = Kits.parse(Kits.BACKPACK, Kits.BACKPACK_STARTER)

    @Test fun `pocket is always on, backpack comes by its use when lines`() {
        assertNull(pocket.useWhen)
        assertEquals("👖", pocket.emoji)
        assertEquals("🎒", backpack.emoji)
        assertEquals(listOf(KitTrigger(KitRule.Kind.EVENT, "work"), KitTrigger(KitRule.Kind.LONG, "4")), backpack.useWhen)
        val kits = listOf(pocket, backpack)
        assertEquals(listOf("Pocket"), Kits.active(kits, trip()).map { it.name })
        assertEquals(listOf("Pocket", "Backpack"), Kits.active(kits, trip("Work · studio day")).map { it.name })
        assertEquals(listOf("Pocket", "Backpack"), Kits.active(kits, trip(), on = setOf("Backpack")).map { it.name })
        assertEquals(listOf("Pocket"), Kits.active(kits, trip("Work"), off = setOf("Backpack")).map { it.name })
    }

    @Test fun `packs group items by kit with no repeats and say why`() {
        val packs = Kits.packs(Kits.active(listOf(pocket, backpack), trip("Work", hours = 5)), trip("Work", hours = 5))
        assertEquals(listOf("Keys", "Wallet", "Phone", "Headphones"), packs[0].items.map { it.name })
        assertEquals(listOf("Laptop", "Charger", "Snack", "Power bank"), packs[1].items.map { it.name })
        assertEquals("work", packs[1].why)
        assertNull(packs[0].why)
        val tapped = Kits.packs(listOf(pocket, backpack), trip(), on = setOf("Backpack"))
        assertNull(tapped[1].why)
    }

    @Test fun `first load moves the old kit note into Kits and adds Backpack`() {
        val v = FileVault(tmp.root)
        v.mkdirs(FlightNotes.DIR)
        VaultIo.write(v, v.create(FlightNotes.DIR, "Launch Pad kit", "md"), "# Launch Pad kit\n\nMine.\n\n## Always\n- 🔑 Keys\n- 🧢 Hat\n")
        val kits = Kits.loadAll(v)
        assertEquals(listOf("Pocket", "Backpack"), kits.map { it.name })
        assertEquals(listOf("Keys", "Hat"), kits[0].always.map { it.name })
        assertNull(v.entry(LaunchPad.KIT))
        val text = v.read(Kits.path("Pocket"))!!
        assertTrue(text.startsWith("# 👖 Pocket") && text.contains("Mine.") && text.contains("## Charge"))
        // A second load leaves things alone, even if a kit was deleted.
        v.delete(Kits.path("Backpack"))
        assertEquals(listOf("Pocket"), Kits.loadAll(v).map { it.name })
    }

    @Test fun `a fresh vault gets both starter kits`() {
        val kits = Kits.loadAll(FileVault(tmp.root))
        assertEquals(listOf("Pocket", "Backpack"), kits.map { it.name })
        assertEquals(4, kits[0].always.size)
    }

    @Test fun `editing adds, moves, renames and removes items and round trips through the note`() {
        var k = backpack
        k = Kits.put(k, KitItem("✏️", "Sketchbook"), KitSlot())
        k = Kits.put(k, KitItem("🧤", "Gloves"), KitSlot(kind = KitRule.Kind.COLD))
        k = Kits.put(k, KitItem("🥪", "Lunch"), KitSlot(kind = KitRule.Kind.LONG, arg = "4"))
        assertEquals(listOf("Snack", "Power bank", "Lunch"), k.rules.first { it.kind == KitRule.Kind.LONG }.items.map { it.name })
        k = Kits.replace(k, KitSlot(), "Charger", KitItem("🔌", "USB-C charger"), KitSlot())
        assertEquals("USB-C charger", k.always[1].name)
        k = Kits.replace(k, KitSlot(kind = KitRule.Kind.RAIN), "Packable jacket", KitItem("🧥", "Packable jacket"), KitSlot())
        assertTrue(k.rules.none { it.kind == KitRule.Kind.RAIN })
        k = Kits.moveAlways(k, 0, 2)
        assertEquals("Laptop", k.always[2].name)
        k = Kits.remove(k, KitSlot(KitGroup.CHARGE), "Power bank")
        assertTrue(k.charge.isEmpty())
        k = Kits.removeTrigger(Kits.addTrigger(k, KitTrigger(KitRule.Kind.EVENT, "uni")), KitTrigger(KitRule.Kind.LONG, "4"))
        val text = Kits.render(k, Kits.BACKPACK_STARTER + "\n## Notes\nKeep this.\n")
        val back = Kits.parse("Backpack", text)
        assertEquals(k.always.map { it.name }, back.always.map { it.name })
        assertEquals(k.rules.map { it.kind to it.items.map { i -> i.name } }, back.rules.map { it.kind to it.items.map { i -> i.name } })
        assertEquals(listOf(KitTrigger(KitRule.Kind.EVENT, "work"), KitTrigger(KitRule.Kind.EVENT, "uni")), back.useWhen)
        assertTrue(text.contains("## Notes\nKeep this."))
        assertTrue(text.contains("Comes along when"))
    }

    @Test fun `removing every use when line leaves a kit you tap on`() {
        var k = backpack
        k.useWhen!!.forEach { k = Kits.removeTrigger(k, it) }
        assertEquals(emptyList<KitTrigger>(), Kits.parse("Backpack", Kits.render(k, "")).useWhen)
        assertFalse(Kits.auto(k, trip("Work")))
    }

    @Test fun `new kits and saves land in the Kits folder`() {
        val v = FileVault(tmp.root)
        Kits.loadAll(v)
        val gym = Kits.create(v, "Gym bag", "🏋️")
        Kits.save(v, Kits.put(gym, KitItem("🧴", "Towel"), KitSlot()))
        val all = Kits.loadAll(v)
        assertEquals(listOf("Pocket", "Backpack", "Gym bag"), all.map { it.name })
        assertEquals(listOf("Towel"), all[2].always.map { it.name })
        assertEquals("🏋️", all[2].emoji)
        Kits.delete(v, all[0])
        assertEquals(3, Kits.loadAll(v).size)
    }

    @Test fun `night pad packs the whole backpack and only pocket extras`() {
        val night = NightPad.items(listOf(pocket, backpack), trip("Work", rain = 80))
        val bag = night.filter { it.group == KitGroup.BAG }
        assertEquals(listOf("Umbrella", "Laptop", "Charger", "Packable jacket"), bag.map { it.item.name })
        assertEquals("Backpack", bag.first { it.item.name == "Laptop" }.kit)
        assertEquals(listOf("Phone", "Headphones", "Power bank"), night.filter { it.group == KitGroup.CHARGE }.map { it.item.name })
        // No backpack day: no backpack items, Power bank isn't charged.
        assertTrue(NightPad.items(listOf(pocket, backpack), trip()).none { it.kit == "Backpack" })
    }

    @Test fun `a kit prints Always, then each rule in words`() {
        val k = Kits.parse("Pocket", Kits.POCKET_STARTER)
        val d = Kits.printDoc(k, java.time.LocalDate.of(2026, 12, 2))
        assertEquals("👖 POCKET", d.title)
        assertEquals("ALWAYS", d.groups.first().heading)
        assertEquals(listOf("🔑 Keys", "👛 Wallet", "📱 Phone", "🎧 Headphones"), d.groups.first().items)
        assertTrue(d.groups.any { it.heading == "IF RAIN OVER ${LaunchPad.RAIN_AT}%" && it.items == listOf("☂️ Umbrella") })
        assertTrue(d.sub.startsWith("Wed 2 Dec · "))
    }

    @Test fun `the pass prints only what's still to grab`() {
        val k = Kits.parse("Pocket", Kits.POCKET_STARTER)
        val d = Kits.passDoc(listOf(KitPack(k, k.always)), setOf("Keys", "Wallet"), java.time.LocalDate.of(2026, 12, 2))
        assertEquals(listOf("📱 Phone", "🎧 Headphones"), d.groups.single().items)
        assertEquals(null, d.groups.single().heading)
        assertEquals("Wed 2 Dec · 2 to grab", d.sub)
    }

    @Test fun `night pad prints what's left by group with tomorrow's first event`() {
        val items = listOf(
            NightItem(KitGroup.CHARGE, KitItem("🎧", "Headphones")), NightItem(KitGroup.CHARGE, KitItem("💻", "Laptop")),
            NightItem(KitGroup.WEAR, KitItem("🧣", "Scarf", reason = "low 4°")),
        )
        val trip = Trip("Studio", java.time.LocalDateTime.of(2026, 12, 3, 9, 30), null, java.time.LocalDateTime.of(2026, 12, 3, 9, 5), 20, 70, 4)
        val d = NightPad.printDoc(items, setOf("Headphones"), trip, java.time.LocalDate.of(2026, 12, 3))
        assertEquals("☾ NIGHT PAD", d.title)
        assertEquals("Thu 3 Dec · 2 to do · Studio 09:30 · leave 09:05", d.sub)
        assertEquals(listOf("CHARGE", "WEAR"), d.groups.map { it.heading })
        assertEquals(listOf("💻 Laptop"), d.groups.first().items)
        assertEquals(listOf("🧣 Scarf · low 4°"), d.groups.last().items)
    }

    @Test fun `a kit reads as one list, each item once with its labels`() {
        val lines = Kits.lines(Kits.parse("Pocket", Kits.POCKET_STARTER))
        assertEquals(listOf("Keys", "Wallet", "Phone", "Headphones", "Umbrella", "Scarf", "Waterproof", "Warm coat"), lines.map { it.item.name })
        assertEquals(listOf(null, null, "charge night before", "charge night before", "if rain", "if cold", "wear if rain", "wear if cold"), lines.map { it.label })
        assertEquals(2, lines[2].slots.size)
    }

    @Test fun `the switcher says when a kit comes`() {
        assertEquals("every trip", Kits.comes(Kits.parse("Pocket", Kits.POCKET_STARTER)))
        assertEquals("work, out 4h+", Kits.comes(Kits.parse("Backpack", Kits.BACKPACK_STARTER)))
        assertEquals("when you bring it", Kits.comes(Kit(emptyList(), emptyList(), useWhen = emptyList())))
    }

    @Test fun `the switcher says what a list needs`() {
        val today = java.time.LocalDate.of(2026, 12, 22)
        fun list(kind: PackKind, vararg done: Boolean, checked: java.time.LocalDate? = null) =
            PackList("L", "x", kind, listOf(PackSection("S", done.mapIndexed { i, d -> PackItem("•", "i$i", done = d) })), checked = checked)
        assertEquals("1 of 2", PackLists.state(list(PackKind.PACK, true, false), emptyList(), today))
        assertEquals("all packed", PackLists.state(list(PackKind.PACK, true), emptyList(), today))
        assertEquals("check due", PackLists.state(list(PackKind.CHECK, false), emptyList(), today))
        assertEquals("checked 9 Dec", PackLists.state(list(PackKind.CHECK, false, checked = java.time.LocalDate.of(2026, 12, 9)), emptyList(), today))
        assertEquals("1 of 2", PackLists.state(list(PackKind.CHECK, true, false), emptyList(), today))
    }

    @Test fun `the headline says where and when to leave`() {
        val by = java.time.LocalDateTime.of(2026, 12, 22, 9, 5)
        val t = Trip("Dentist", by.plusMinutes(25), null, by, 20, 0, 4)
        fun at(now: java.time.LocalDateTime) = LaunchPad.headline(t, LaunchPad.timing(t, now))
        assertEquals("Dentist. Leave in 10 min", at(by.minusMinutes(10)))
        assertEquals("Dentist. Time to go", at(by))
        assertEquals("Dentist. Leave at 09:05", at(by.minusHours(2)))
        val none = Trip(null, null, null, null, null, 0, null)
        assertEquals("Heading out", LaunchPad.headline(none, LaunchPad.timing(none, by)))
    }

    @Test fun `index and moc notes are not kits, and generated backlinks are ignored`() {
        val v = FileVault(tmp.root)
        Kits.loadAll(v)
        VaultIo.write(v, v.create(Kits.DIR, "Kits", "md"), """
            ---
            type: moc
            ---
            # Kits
            ```dataviewjs
            dv.list(dv.pages('"99 - Meta/Kits"').file.link)
            ```
        """.trimIndent() + "\n")
        VaultIo.write(v, v.create(Kits.DIR, "Index", "md"), "---\ntype: moc\n---\n# Index\n")
        VaultIo.write(v, v.create(Kits.DIR, "Empty", "md"), "# Empty\n\nJust a note.\n")
        val pocket = Kits.parse("Pocket", Kits.POCKET_STARTER + """

            <!-- auto-backlinks:start -->
            ## Related
            - Mentions: [[Pocket]] done?
            <!-- auto-backlinks:end -->
        """.trimIndent() + "\n")
        assertEquals(listOf("Keys", "Wallet", "Phone", "Headphones"), pocket.always.map { it.name })
        assertTrue(pocket.wear.none { it.name.contains("Mentions") || it.name.contains("[[") })
        val kits = Kits.loadAll(v)
        assertEquals(listOf("Pocket", "Backpack"), kits.map { it.name })
        assertTrue(kits.none { it.name.equals("Kits", true) || it.name.equals("Index", true) || it.name.equals("Empty", true) })
    }

    @Test fun `work bag parses, gets a briefcase emoji, and sorts after Backpack`() {
        val work = Kits.parse(Kits.WORK_BAG, Kits.WORK_BAG_STARTER)
        assertEquals("💼", work.emoji)
        assertEquals(listOf(KitTrigger(KitRule.Kind.WEEKDAY), KitTrigger(KitRule.Kind.EVENT, "work")), work.useWhen)
        assertEquals(listOf("Laptop", "Charger", "ID badge"), work.always.map { it.name })
        assertEquals("weekday, work", Kits.comes(work))
        val untitled = Kits.parse(Kits.WORK_BAG, "## Use when\n- event work\n\n## Always\n- 💻 Laptop\n")
        assertEquals("💼", untitled.emoji)
        val v = FileVault(tmp.root)
        Kits.loadAll(v)
        VaultIo.write(v, v.create(Kits.DIR, "Work bag", "md"), Kits.WORK_BAG_STARTER)
        VaultIo.write(v, v.create(Kits.DIR, "Gym bag", "md"), "# 🏋️ Gym bag\n\n## Use when\n- event gym\n\n## Always\n- 🧴 Towel\n")
        assertEquals(listOf("Pocket", "Backpack", "Work bag", "Gym bag"), Kits.loadAll(v).map { it.name })
        val kits = Kits.loadAll(v)
        // Tuesday 24 Nov 2026: Work bag comes from weekday even without a work event.
        assertEquals(listOf("Pocket", "Work bag"), Kits.active(kits, trip()).map { it.name })
        assertEquals(listOf("Pocket", "Backpack", "Work bag"), Kits.active(kits, trip("Work · studio day")).map { it.name })
        val night = NightPad.items(kits, trip("Work", rain = 80))
        assertTrue(night.any { it.kit == "Work bag" && it.item.name == "Laptop" })
    }

    @Test fun `weekday parses under Use when and When, and round trips cleanly`() {
        val text = """
            # 💼 Work bag

            ## Use when
            - weekday
            - event work

            ## Always
            - 💻 Laptop

            ## When
            - weekday · 🪪 ID badge
            - rain · ☂️ Umbrella
        """.trimIndent() + "\n"
        val k = Kits.parse(Kits.WORK_BAG, text)
        assertEquals(listOf(KitTrigger(KitRule.Kind.WEEKDAY), KitTrigger(KitRule.Kind.EVENT, "work")), k.useWhen)
        assertEquals(KitRule.Kind.WEEKDAY, k.rules.first().kind)
        assertEquals("", k.rules.first().arg)
        assertEquals(listOf("ID badge"), k.rules.first().items.map { it.name })
        assertEquals("weekday", k.rules.first().items.single().reason)
        assertEquals("Monday to Friday", Kits.words(KitRule.Kind.WEEKDAY, ""))
        assertEquals("weekday", Kits.brief(KitRule.Kind.WEEKDAY, "ignored"))
        val rendered = Kits.render(k, text)
        assertTrue(rendered.contains("## Use when\n- weekday\n- event work"))
        assertTrue(rendered.contains("- weekday · 🪪 ID badge"))
        val back = Kits.parse(Kits.WORK_BAG, rendered)
        assertEquals(k.useWhen, back.useWhen)
        assertEquals(k.rules.map { it.kind to it.arg to it.items.map { i -> i.name } }, back.rules.map { it.kind to it.arg to it.items.map { i -> i.name } })
        assertEquals(KitTrigger(KitRule.Kind.WEEKDAY), Kits.trigger("weekday"))
        assertEquals(KitTrigger(KitRule.Kind.WEEKDAY), Kits.trigger("Weekday"))
        val whenRule = LaunchPad.rule("weekday · 🪪 ID badge")
        assertEquals(KitRule.Kind.WEEKDAY, whenRule?.kind)
        assertEquals("", whenRule?.arg)
    }

    @Test fun `launch pad brings a weekday kit Monday to Friday and leaves it at the weekend`() {
        val pocket = Kits.parse(Kits.POCKET, Kits.POCKET_STARTER)
        val work = Kits.parse(Kits.WORK_BAG, """
            # 💼 Work bag

            ## Use when
            - weekday

            ## Always
            - 💻 Laptop
        """.trimIndent() + "\n")
        val kits = listOf(pocket, work)
        // 23 Nov 2026 is Monday.
        val monday = java.time.LocalDate.of(2026, 11, 23)
        (0..6).forEach { i ->
            val day = monday.plusDays(i.toLong())
            val t = Trip("Dentist", day.atTime(9, 0), day.atTime(10, 0), null, null, 0, 9, day)
            val names = Kits.active(kits, t).map { it.name }
            if (day.dayOfWeek.value in 1..5) {
                assertEquals("$day", listOf("Pocket", "Work bag"), names)
                assertEquals("weekday", Kits.packs(Kits.active(kits, t), t)[1].why)
                assertTrue(LaunchPad.itemsFor(work.copy(always = emptyList(), rules = listOf(KitRule(KitRule.Kind.WEEKDAY, "", listOf(KitItem("🪪", "ID badge"))))), t).any { it.name == "ID badge" })
            } else {
                assertEquals("$day", listOf("Pocket"), names)
                assertFalse(Kits.auto(work, t))
            }
        }
        // No event: weekday still uses the packing date.
        val friday = Trip(null, null, null, null, null, 0, null, monday.plusDays(4))
        val saturday = Trip(null, null, null, null, null, 0, null, monday.plusDays(5))
        assertTrue(Kits.auto(work, friday))
        assertFalse(Kits.auto(work, saturday))
    }

    @Test fun `night pad packs a weekday kit Sunday to Thursday nights for the next weekday`() {
        val pocket = Kits.parse(Kits.POCKET, Kits.POCKET_STARTER)
        val work = Kits.parse(Kits.WORK_BAG, """
            # 💼 Work bag

            ## Use when
            - weekday

            ## Always
            - 💻 Laptop

            ## Charge
            - 💻 Laptop
        """.trimIndent() + "\n")
        val kits = listOf(pocket, work)
        // Sunday 22 Nov 2026 night packs Monday; Friday 27 Nov night packs Saturday.
        val sundayNight = java.time.LocalDate.of(2026, 11, 22)
        (0..6).forEach { i ->
            val tonight = sundayNight.plusDays(i.toLong())
            val tomorrow = tonight.plusDays(1)
            val t = Trip("Standup", tomorrow.atTime(9, 0), tomorrow.atTime(9, 30), null, null, 0, 9, tomorrow)
            val packed = NightPad.items(kits, t).any { it.kit == "Work bag" && it.item.name == "Laptop" }
            val weekdayTomorrow = tomorrow.dayOfWeek.value in 1..5
            assertEquals("$tonight night for $tomorrow", weekdayTomorrow, packed)
            assertEquals(weekdayTomorrow, Kits.auto(work, t))
        }
        // Friday night with no event still stays off; Sunday night with no event still packs.
        val fridayNight = Trip(null, null, null, null, null, 0, null, sundayNight.plusDays(6))
        val sundayNightTrip = Trip(null, null, null, null, null, 0, null, sundayNight.plusDays(1))
        assertFalse(Kits.auto(work, fridayNight))
        assertTrue(Kits.auto(work, sundayNightTrip))
        val sundayCharge = NightPad.items(kits, sundayNightTrip)
        assertTrue(sundayCharge.any { it.group == KitGroup.CHARGE && it.kit == "Work bag" && it.item.name == "Laptop" })
        assertTrue(sundayCharge.none { it.group == KitGroup.BAG && it.kit == "Work bag" })
    }
}
