package dev.fischmacro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppraiseTest {
    @Test fun prices() {
        assertEquals(77L, Appraise.price("""1. ["Can you appraise it again? [77 C$]"]"""))
        assertEquals(1250L, Appraise.price("""["Can you appraise it again? [1,250 C$]"]"""))
        assertEquals(1200L, Appraise.price("""["Can you appraise it again? [1.2K C$]"]"""))
        assertNull(Appraise.price("""["How does 'appraising' work?"]"""))
    }

    @Test fun hits() {
        val want = listOf("Aether", "Hades' Curse", "Frozen")
        assertEquals("Frozen", Appraise.hit("Appraised Frozen Giant Grouper (×4)", want, false))
        assertNull(Appraise.hit("Appraised Giant Grouper (×5)", want, true))
        assertEquals("Shiny", Appraise.hit("Appraised Shiny Albino Giant Grouper", want, true))
        assertNull(Appraise.hit("Appraised Shiny Albino Giant Grouper", want, false))
        assertEquals("Hades' Curse", Appraise.hit("Appraised Hades' Curse Pike (×2)", want, false))
        assertEquals("Hades' Curse", Appraise.hit("Appraised Hades Curse Pike", want, false))          // OCR lost the '
        assertNull(Appraise.hit("Weight Depressed", want, true))                                     // not an "Appraised" line
        assertNull(Appraise.hit("Appraised Giant Grouper (×3) Frozen", want, false))                 // after the count: older text
    }

    /** Infobox parsing as on the wiki (Albino page, 2026-12-12). */
    @Test fun wikiPages() {
        val albino = "{{MutationInfobox\n|image = Mutation Albino.png\n|type = Mutations\n|source = Natural;[[Appraisal]];[[Enchantments]];[[Admin Events]]\n|value = 1.5\n|weight = 30\n}}"
        val m = Appraise.fromWikitext("Albino", albino)!!
        assertEquals("Albino", m.name); assertEquals(1.5f, m.mult, 0f); assertEquals(false, m.event)
        val aether = "{{MutationInfobox\n|type = Mutations\n|value = 15\n|source = Natural;[[Companions]]\n}}"
        assertNull(Appraise.fromWikitext("Aether", aether))                       // not appraisable
        val jack = "{{MutationInfobox\n|type = Event Mutations\n|value = 9.5\n|source = Weather;Appraisal\n}}"
        assertEquals(true, Appraise.fromWikitext("Jack-o' (Mutation)", jack)!!.event)
        assertEquals("Jack-o'", Appraise.fromWikitext("Jack-o' (Mutation)", jack)!!.name)
        assertNull(Appraise.fromWikitext("Shiny", "|type = Attributes\n|value = 1.85\n|source = Appraisal"))
    }

    /** The Appraiser page's chance table (rendered HTML, 2026-12-12) and the built-in list agreeing with it. */
    @Test fun chances() {
        val html = "<h2>Appraisal Chances</h2><table><tr><th>Name</th><th>Base Chance</th></tr>" +
            "<tr><td><span>Albino</span></td><td>~0.652%</td><td>~0.717%</td></tr>" +
            "<tr><td>Petrified</td><td>~0.065%</td><td>~0.072%</td></tr></table>"
        assertEquals(mapOf("Albino" to 0.652f, "Petrified" to 0.065f), Appraise.chanceTable(html))
        val permanent = Appraise.MUTATIONS.filter { !it.event }
        assertEquals(33, permanent.count { it.chance != null })                  // the table's 33 rows
        assertNull(Appraise.MUTATIONS.first { it.name == "Alpha" }.chance)       // attribute, not in the table
    }

    /** Real OCR lines from the first live run (2026-12-12, tune/appraise/appr_macro1.log). */
    @Test fun liveOcr() {
        assertEquals(117L, Appraise.price("""1 Can you appraise it again? (117C$]")"""))
        assertEquals(60L, Appraise.price("""1. ["Can you appraise it again? (60 CS))"""))
        assertEquals(111L, Appraise.price("""1. ("Can you appraise it again? 111 C$]"]"""))
        // the Sparkling it missed at try #30
        assertEquals("Sparkling", Appraise.hit("Appraised spakkIng Ont GkOUper (x31)*", listOf("Sparkling"), false))
        assertEquals("Sparkling", Appraise.hit("Appraised spakKUNg lant GKOUper (X31", listOf("Sparkling"), false))
        // plain Giant Grouper garbles must not match anything picked
        val want = listOf("Sparkling", "Albino", "Petrified", "Mythical", "Coral", "Lunar", "Frozen")
        for (t in listOf("AppraisediGlantGroulpr", "Appraised GlaaR6roUNBeT", "Appraised Glatt GrouN", "SAppraised GanGrOUDex10",
                "Appraised GlalnGKOUDe1e", "Appraised Glant GrOUpe1", "Appraised GlanGroupieYx26)", "SAppraised Glan GrOUDerx2"))
            assertNull(t, Appraise.hit(t, want, false))
        // the weight line is never the result line
        assertNull(Appraise.hit("Werght Appraised 4462.3sa", want, true))
        assertEquals("Appraised Glant GrOUpe1", Appraise.appraisedLine(listOf("WeightAppraised 075k", "Appraised Glant GrOUpe1")))
        assertNull(Appraise.appraisedLine(listOf("Welght Appraised o")))
    }

    @Test fun yesChoice() {
        assertEquals(true, Appraise.isYes("""1. ["Yes!"]"""))
        assertEquals(true, Appraise.isYes("""1.["Ves!"]"""))
        assertEquals(false, Appraise.isYes("""2. ["No"]"""))
        assertEquals(false, Appraise.isYes("""Is there anything else I can help you with?"""))
        assertEquals(180L, Appraise.price("Sure! That'll cost 180 C$. Ready?"))
    }
}
