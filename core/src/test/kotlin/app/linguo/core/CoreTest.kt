package app.linguo.core

import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class TextTest {
    @Test fun foldsUmlautsAndSharpS() {
        assertEquals(Text.fold("Straße"), Text.fold("Strasse"))
        assertEquals(Text.fold("über"), Text.fold("uber"))
        assertEquals(Text.fold("über"), Text.fold("ueber"))
    }
    @Test fun baseForms() {
        assertTrue("go" in Text.baseForms("went", Lang.EN))
        assertTrue("run" in Text.baseForms("running", Lang.EN))
        assertTrue("study" in Text.baseForms("studies", Lang.EN))
        assertTrue("haus" in Text.baseForms("häuser", Lang.DE))
    }
    @Test fun levenshtein() {
        assertEquals(1, Text.levenshtein("bank", "bunk"))
        assertEquals(3, Text.levenshtein("abc", "xyz"))
    }
}

class DictCcTest {
    private val sample = listOf(
        "# EN-DE vocabulary database\tcompiled by dict.cc",
        "bank [of a river]\tUfer {n}\tnoun\t[geogr.]",
        "bank\tBank {f}\tnoun\t[fin.]",
        "to bank sth.\tetw. auf die Bank bringen\tverb\t[fin.]",
        "(river) bank\tFlussufer {n}\tnoun\t",
    )
    @Test fun detectsGermanColumn() {
        assertEquals(1, DictCc.detectGermanColumn(sample.asSequence()))
        val swapped = sample.map { l -> l.split('\t').let { c -> if (c.size >= 2) (listOf(c[1], c[0]) + c.drop(2)).joinToString("\t") else l } }
        assertEquals(0, DictCc.detectGermanColumn(swapped.asSequence()))
    }
    @Test fun parsesEntries() {
        val e = DictCc.parse(sample[1], 1)
        assertNotNull(e)
        assertEquals("bank", e.enKey)
        assertEquals("ufer", e.deKey)
        assertEquals("das", e.gender)
        assertEquals("noun", e.wordClass)
        assertEquals(listOf("geography"), DictCc.subjectNames(e.subjects))
        assertEquals(listOf("of a river"), DictCc.hints(e.en))
        val v = DictCc.parse(sample[3], 1)!!
        assertEquals("bank", v.enKey)
        assertEquals("auf die bank bringen", v.deKey)
        assertEquals("bank", DictCc.parse(sample[4], 1)!!.enKey)
        assertEquals(null, DictCc.parse(sample[0], 1))
    }
}

class FsrsTest {
    private val f = Fsrs()
    private val day = Fsrs.DAY_MS
    @Test fun newCardIntervalsAreOrdered() {
        val p = f.preview(Sched(), 0)
        assertEquals(CardState.LEARNING, p[Rating.AGAIN]!!.state)
        val h = p[Rating.HARD]!!.scheduledDays; val g = p[Rating.GOOD]!!.scheduledDays; val e = p[Rating.EASY]!!.scheduledDays
        assertTrue(h in 1 until g && g < e, "h=$h g=$g e=$e")
    }
    @Test fun goodAnswersGrowIntervals() {
        var c = Sched(); var t = 0L
        val seen = mutableListOf<Int>()
        repeat(5) { c = f.review(c, Rating.GOOD, t); seen += c.scheduledDays; t = c.due }
        assertTrue(seen.zipWithNext().all { (a, b) -> b > a }, seen.toString())
        assertTrue(seen.last() > KNOWN_DAYS)
    }
    @Test fun lapseCountsAndRelearns() {
        var c = f.review(Sched(), Rating.GOOD, 0)
        c = f.review(c, Rating.AGAIN, c.due)
        assertEquals(1, c.lapses); assertEquals(CardState.RELEARNING, c.state)
        val again = f.review(c, Rating.GOOD, c.due)
        assertEquals(CardState.REVIEW, again.state)
        assertTrue(again.scheduledDays >= 1)
    }
    @Test fun labels() {
        assertEquals("1 min", intervalLabel(0, 60_000))
        assertEquals("6 days", intervalLabel(0, 6 * day))
    }
}

class StatsTest {
    @Test fun computesBasics() {
        val day = Fsrs.DAY_MS
        val now = 100 * day
        val senses = listOf(SenseInfo(1, 1, "bank", "Ufer", "[geogr.]", 0), SenseInfo(2, 2, "sustain", "aufrechterhalten", "", 0))
        val cards = listOf(
            CardInfo(1, 1, 0, CardState.REVIEW, now + 30 * day, 30, 4, 0),
            CardInfo(2, 2, 0, CardState.REVIEW, now + day, 3, 2, 1),
        )
        val reviews = listOf(
            ReviewInfo(1, now - 40 * day, 3, 5000, 10, 0),
            ReviewInfo(1, now - 5 * day, 3, 5000, 30, 2),
            ReviewInfo(2, now - 3 * day, 1, 5000, 0, 2),
            ReviewInfo(2, now - 2 * day, 3, 5000, 3, 3),
        )
        val words = listOf(WordInfo(1, "bank", 4, false, false), WordInfo(2, "sustain", 1, false, false), WordInfo(3, "x", 1, true, false))
        val r = StatsCalc.compute(Period.MONTH, now, ZoneId.of("UTC"), words, senses, cards, reviews, listOf(LookupInfo(now - day, 1)))
        assertEquals(1, r.knownNow)
        assertEquals(1, r.knownDelta)
        assertEquals(1, r.countKnown); assertEquals(1, r.countLearning); assertEquals(0, r.countNew)
        assertEquals(1, r.countUnchosen)
        assertEquals(2.0 / 3, r.retention!!, 1e-9)
        assertEquals(3, r.daysPractised)
        assertEquals(1, r.forecast[1].value)
        assertTrue(r.opportunities.any { it.id == "repeated" })
        assertTrue(r.opportunities.any { it.id == "hardest" })
    }
}
