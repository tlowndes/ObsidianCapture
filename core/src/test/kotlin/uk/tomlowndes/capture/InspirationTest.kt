package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDateTime

/** Mirrors the vault's Inspiration script (loadRules, siteRule, pickTags, readMeta, titleFor, buildNote, capture). */
class InspirationTest {
    @get:Rule val tmp = TemporaryFolder()

    private val at = LocalDateTime.of(2026, 12, 13, 13, 55, 51)

    private val rulesText = """
        # Tag rules
        Edit me.

        ## Sites
        - `pinterest.com`, `pin.it` → `site/pinterest`
        - `dribbble.com` -> `#site/dribbble`
        - `awwwards.com` → `site/awwwards`
        Some other line
        - `behance.net` no arrow here

        ## Words
        - `poster`, `flyer` → `insp/print`
        - `logo`, `brand identity` → `insp/branding`
        - `logo` → `insp/logo`
        - `box` → `insp/packaging`
        - `art` → `creative`

        ## Notes
        - `ignored` → `nope`
    """.trimIndent()

    private val rules = Inspiration.parseRules(rulesText)

    @Test fun `rules are read from Sites and Words only`() {
        assertEquals(3, rules.sites.size)
        assertEquals(listOf("pinterest.com", "pin.it"), rules.sites[0].values)
        assertEquals("site/dribbble", rules.sites[1].tag)
        assertEquals(5, rules.words.size)
        assertTrue(rules.words.none { it.tag == "nope" })
        assertEquals(Inspiration.Rules.NONE, Inspiration.parseRules(null))
    }

    @Test fun `site rules match the host and subdomains, first wins`() {
        assertEquals("site/pinterest", Inspiration.siteTag(rules, "uk.pinterest.com"))
        assertEquals("site/pinterest", Inspiration.siteTag(rules, "pin.it"))
        assertEquals("site/dribbble", Inspiration.siteTag(rules, Inspiration.host("https://www.dribbble.com/shots/1")))
        assertNull(Inspiration.siteTag(rules, "notpinterest.com"))
    }

    @Test fun `words match whole words with an s or es ending, case-insensitive`() {
        assertTrue(Inspiration.wordMatch("poster", "Two POSTERS for the gig"))
        assertTrue(Inspiration.wordMatch("box", "cereal boxes"))
        assertTrue(Inspiration.wordMatch("brand identity", "A brand  identity for coffee"))
        assertFalse(Inspiration.wordMatch("art", "a smart idea"))
        assertFalse(Inspiration.wordMatch("logo", "logotype"))
    }

    @Test fun `tags come in order with no repeats and never creative`() {
        val tags = Inspiration.pickTags(rules, "https://dribbble.com/shots/1", "logo, art", "Nordic Coffee – Brand identity", "A poster too")
        assertEquals(listOf("inspiration", "site/dribbble", "insp/print", "insp/branding", "insp/logo"), tags)
        assertEquals(listOf("inspiration"), Inspiration.pickTags(Inspiration.Rules.NONE, "https://x.com/a", "logo", null, null))
    }

    @Test fun `meta reads og then twitter then the title`() {
        val html = """<html><head><title>Fallback</title>
            <meta property="og:title" content="Nordic Coffee | Dribbble">
            <meta name="description" content="Brand work">
            <meta name="twitter:image" content="/img/shot.png"></head><body></body></html>"""
        val m = Inspiration.readMeta(html, "https://dribbble.com/shots/1")
        assertEquals("Nordic Coffee | Dribbble", m.title)
        assertEquals("Brand work", m.description)
        assertEquals("https://dribbble.com/img/shot.png", m.image)
        assertEquals("Fallback", Inspiration.readMeta("<title>Fallback</title>", "https://a.com").title)
    }

    @Test fun `titles lose the site suffix, generic ones fall back`() {
        assertEquals("Nordic Coffee", Inspiration.titleFor("https://dribbble.com/s/1", "Nordic Coffee | Dribbble", "", at))
        assertEquals("Forma Studio", Inspiration.titleFor("https://awwwards.com/s", "Forma Studio - Awwwards", "", at))
        assertEquals("logo idea", Inspiration.titleFor("https://instagram.com/p/1", "Instagram", "logo idea", at))
        assertEquals("instagram.com 2026-12-13 135551", Inspiration.titleFor("https://www.instagram.com/p/1", "Log in • Instagram", "", at))
        assertEquals("Screenshot 2026-12-13 135551", Inspiration.titleFor("", null, "", at))
        assertEquals("poster type", Inspiration.titleFor("", null, "poster type", at))
        assertEquals("instagram.com 2026-12-13 135551", Inspiration.titleFor("https://instagram.com/p/1", "Just a moment...", "", at))
    }

    @Test fun `file names drop bad characters and keep to 80`() {
        assertEquals("A B C D", Inspiration.safeName("A/B: C#D"))
        assertEquals("name", Inspiration.safeName("..name. "))
        assertEquals(80, Inspiration.safeName("x".repeat(120)).length)
    }

    @Test fun `the note matches the Alt+I format`() {
        val note = Inspiration.buildNote(
            "https://dribbble.com/shots/1", "99 - Meta/Assets/Inspiration 2026-12-13 135551.jpg", null,
            "typed words", listOf("inspiration", "site/dribbble", "insp/ui"), at
        )
        assertEquals("""
            ---
            type: inspiration
            source: "dribbble.com"
            url: "https://dribbble.com/shots/1"
            image: "[[99 - Meta/Assets/Inspiration 2026-12-13 135551.jpg]]"
            captured: 2026-12-13
            tags:
              - inspiration
              - site/dribbble
              - insp/ui
            ai_tagged: false
            ---

            ![[99 - Meta/Assets/Inspiration 2026-12-13 135551.jpg]]

            typed words

            [Open on dribbble.com](https://dribbble.com/shots/1)

        """.trimIndent(), note)
        assertFalse(note.contains("description"))
    }

    @Test fun `remote image and screenshot-only notes`() {
        val remote = Inspiration.buildNote("https://a.com/x", null, "https://a.com/i.png", "", listOf("inspiration"), at)
        assertTrue(remote.contains("image: \"https://a.com/i.png\""))
        assertTrue(remote.contains("![](https://a.com/i.png)"))
        val shot = Inspiration.buildNote("", "99 - Meta/Assets/Inspiration 2026-12-13 135551.jpg", null, "poster", listOf("inspiration"), at)
        assertTrue(shot.contains("source: \"screenshot\""))
        assertTrue(shot.contains("url: \"\""))
        assertFalse(shot.contains("[Open on"))
        val bare = Inspiration.buildNote("https://a.com/x", null, null, "", listOf("inspiration"), at)
        assertTrue(bare.contains("image: \"\""))
    }

    @Test fun `quotes are JSON and come back out`() {
        assertEquals("\"a \\\"b\\\" c\\\\d\"", Inspiration.quote("a \"b\" c\\d"))
        assertEquals("https://a.com/?q=\"x\"", Inspiration.urlOf("---\nurl: ${Inspiration.quote("https://a.com/?q=\"x\"")}\n---\n"))
    }

    @Test fun `save writes the picture and note, then refuses the same url`() {
        val v = FileVault(tmp.root)
        File(tmp.root, Inspiration.DIR).mkdirs()
        File(tmp.root, Inspiration.RULES).writeText(rulesText)
        val d = Inspiration.Draft("https://dribbble.com/shots/1", "Nordic Coffee | Dribbble", null, null, "logo", byteArrayOf(1, 2, 3), at)
        val saved = Inspiration.save(v, d) { it } as Inspiration.Result.Saved
        assertEquals("Nordic Coffee", saved.name)
        assertTrue(File(tmp.root, "99 - Meta/Assets/Inspiration 2026-12-13 135551.jpg").isFile)
        val text = File(tmp.root, saved.path).readText()
        assertTrue(text.contains("  - site/dribbble\n  - insp/branding\n  - insp/logo\n"))
        assertEquals(Inspiration.Result.Duplicate("Nordic Coffee"), Inspiration.save(v, d) { it })

        // A screenshot with the same title doesn't overwrite: it gets " 2", and so does its picture.
        val again = Inspiration.save(v, d.copy(url = "", title = null, words = "Nordic Coffee")) { it } as Inspiration.Result.Saved
        assertEquals("Nordic Coffee 2", again.name)
        assertTrue(File(tmp.root, "99 - Meta/Assets/Inspiration 2026-12-13 135551 2.jpg").isFile)
    }

    @Test fun `no rules file still saves with just inspiration`() {
        val v = FileVault(tmp.root)
        val r = Inspiration.save(v, Inspiration.Draft("", null, null, null, "", null, at)) { it } as Inspiration.Result.Saved
        val text = File(tmp.root, r.path).readText()
        assertTrue(text.contains("tags:\n  - inspiration\nai_tagged: false"))
        assertTrue(text.contains("image: \"\""))
    }
}

class InspirationPayloadTest {
    @Test fun `a draft survives the outbox`() {
        val at = LocalDateTime.of(2026, 12, 13, 13, 55, 51)
        val d = Inspiration.Draft("https://a.com/x", "Title", null, "https://a.com/i.png", "logo", null, at)
        val p = Inspiration.payload(d, "/data/outbox-inspiration/1.jpg")
        assertEquals(d, Inspiration.fromPayload(p, null))
        assertEquals("/data/outbox-inspiration/1.jpg", Inspiration.fileOf(p))
        assertNull(Inspiration.fileOf(Inspiration.payload(d, null)))
    }
}
