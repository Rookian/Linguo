package app.linguo.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** A card is "known" once its interval passes this many days (PRD C11). */
const val KNOWN_DAYS = 21

data class SenseInfo(
    val senseId: Long,
    val wordId: Long,
    val headword: String,
    val translation: String,
    val subjects: String,
    val createdAt: Long,
)

data class CardInfo(
    val id: Long,
    val senseId: Long,
    val kind: Int,               // 0 recognition, 1 production
    val state: CardState,
    val due: Long,
    val scheduledDays: Int,
    val reps: Int,
    val lapses: Int,
)

data class ReviewInfo(
    val cardId: Long,
    val at: Long,
    val rating: Int,
    val durationMs: Long,
    val scheduledDays: Int,
    val stateBefore: Int,
)

data class LookupInfo(val at: Long, val wordId: Long?)

data class WordInfo(val id: Long, val headword: String, val lookupCount: Int, val unchosen: Boolean, val ignored: Boolean)

enum class Period(val days: Int?, val label: String) {
    WEEK(7, "7 days"), MONTH(30, "30 days"), YEAR(365, "12 months"), ALL(null, "All time")
}

data class Point(val day: LocalDate, val value: Int)

data class Opportunity(
    val id: String,
    val title: String,
    val body: String,
    val items: List<String>,     // e.g. "bank → Ufer"
    val cardIds: List<Long>,
)

data class StatsReport(
    val period: Period,
    val knownNow: Int,
    val knownDelta: Int,
    val knownSeries: List<Point>,
    val retention: Double?,          // 0..1, null when no reviews
    val retentionPrev: Double?,
    val reviewsInPeriod: Int,
    val daysPractised: Int,
    val daysInPeriod: Int,
    val minutes: Int,
    val countNew: Int,
    val countLearning: Int,
    val countKnown: Int,
    val countUnchosen: Int,
    val forecast: List<Point>,       // next 7 days, today first (includes overdue)
    val heatmap: List<Point>,        // reviews per day, oldest first
    val lookupsPerWeek: List<Point>,
    val learnedPerWeek: List<Point>,
    val opportunities: List<Opportunity>,
)

object StatsCalc {
    fun compute(
        period: Period,
        now: Long,
        zone: ZoneId,
        words: List<WordInfo>,
        senses: List<SenseInfo>,
        cards: List<CardInfo>,
        reviews: List<ReviewInfo>,
        lookups: List<LookupInfo>,
    ): StatsReport {
        val today = day(now, zone)
        val firstActivity = (reviews.map { it.at } + lookups.map { it.at } + senses.map { it.createdAt }).minOrNull() ?: now
        val start: LocalDate = period.days?.let { today.minusDays((it - 1).toLong()) } ?: day(firstActivity, zone)
        val startMs = start.atStartOfDay(zone).toInstant().toEpochMilli()
        val daysInPeriod = (ChronoUnit.DAYS.between(start, today) + 1).toInt()

        val cardsById = cards.associateBy { it.id }
        val sensesById = senses.associateBy { it.senseId }
        val recognitionBySense = cards.filter { it.kind == 0 }.associateBy { it.senseId }
        val reviewsByCard = reviews.groupBy { it.cardId }.mapValues { (_, v) -> v.sortedBy { it.at } }

        // Known now: the sense's recognition card is past KNOWN_DAYS.
        val knownSenses = senses.filter { s -> recognitionBySense[s.senseId]?.let { it.state == CardState.REVIEW && it.scheduledDays > KNOWN_DAYS } == true }
        val knownNow = knownSenses.size

        // Known at the end of a given day, from each recognition card's review log.
        fun knownAt(endMs: Long): Int = recognitionBySense.values.count { c ->
            val last = reviewsByCard[c.id]?.lastOrNull { it.at < endMs }
            last != null && last.rating > 1 && last.scheduledDays > KNOWN_DAYS
        }
        val seriesStep = maxOf(1, daysInPeriod / 60)
        val knownSeries = buildList {
            var d = start
            while (!d.isAfter(today)) {
                val end = d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                add(Point(d, if (d.isEqual(today)) knownNow else knownAt(end)))
                d = d.plusDays(seriesStep.toLong())
            }
            if (isEmpty() || !last().day.isEqual(today)) add(Point(today, knownNow))
        }
        val knownAtStart = knownAt(startMs)

        // Retention: answers on cards that had been learned before (not brand new), correct = not "Again".
        fun retention(from: Long, to: Long): Double? {
            val rs = reviews.filter { it.at in from until to && it.stateBefore != CardState.NEW.value }
            return if (rs.isEmpty()) null else rs.count { it.rating > 1 }.toDouble() / rs.size
        }
        val periodLen = daysInPeriod.toLong() * Fsrs.DAY_MS
        val inPeriod = reviews.filter { it.at >= startMs }
        val retentionNow = retention(startMs, Long.MAX_VALUE)
        val retentionPrev = retention(startMs - periodLen, startMs)
        val practisedDays = inPeriod.map { day(it.at, zone) }.toSet()
        val minutes = (inPeriod.sumOf { it.durationMs.coerceAtMost(120_000) } / 60_000).toInt()

        // Pipeline by sense.
        var cNew = 0; var cLearning = 0; var cKnown = 0
        for (s in senses) {
            val rc = recognitionBySense[s.senseId]
            when {
                rc == null || rc.reps == 0 -> cNew++
                rc.state == CardState.REVIEW && rc.scheduledDays > KNOWN_DAYS -> cKnown++
                else -> cLearning++
            }
        }
        val unchosen = words.count { it.unchosen && !it.ignored }

        // Forecast: cards already in learning or review, by due day.
        val forecast = (0 until 7).map { i ->
            val d = today.plusDays(i.toLong())
            val end = d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val begin = if (i == 0) Long.MIN_VALUE else d.atStartOfDay(zone).toInstant().toEpochMilli()
            Point(d, cards.count { it.state != CardState.NEW && it.due in begin until end })
        }

        // Heatmap of reviews per day (up to 26 weeks).
        val heatStart = maxOf(start, today.minusDays(7L * 26 - 1))
        val perDay = reviews.groupingBy { day(it.at, zone) }.eachCount()
        val heatmap = generateSequence(heatStart) { it.plusDays(1) }.takeWhile { !it.isAfter(today) }
            .map { Point(it, perDay[it] ?: 0) }.toList()

        // Lookups vs words learned, per week (last 12 weeks within the period).
        val weekStart = maxOf(start, today.minusWeeks(11)).let { it.minusDays((it.dayOfWeek.value - 1).toLong()) }
        val weeks = generateSequence(weekStart) { it.plusWeeks(1) }.takeWhile { !it.isAfter(today) }.toList()
        val lookupsPerWeek = weeks.map { w -> Point(w, lookups.count { val d = day(it.at, zone); !d.isBefore(w) && d.isBefore(w.plusWeeks(1)) }) }
        val firstKnownDay = recognitionBySense.values.mapNotNull { c ->
            reviewsByCard[c.id]?.firstOrNull { it.rating > 1 && it.scheduledDays > KNOWN_DAYS }?.let { day(it.at, zone) }
        }
        val learnedPerWeek = weeks.map { w -> Point(w, firstKnownDay.count { !it.isBefore(w) && it.isBefore(w.plusWeeks(1)) }) }

        val opportunities = opportunities(startMs, words, senses, sensesById, cards, cardsById, reviews)

        return StatsReport(
            period, knownNow, knownNow - knownAtStart, knownSeries, retentionNow, retentionPrev, inPeriod.size,
            practisedDays.size, daysInPeriod, minutes, cNew, cLearning, cKnown, unchosen, forecast, heatmap,
            lookupsPerWeek, learnedPerWeek, opportunities,
        )
    }

    private fun opportunities(
        startMs: Long,
        words: List<WordInfo>,
        senses: List<SenseInfo>,
        sensesById: Map<Long, SenseInfo>,
        cards: List<CardInfo>,
        cardsById: Map<Long, CardInfo>,
        reviews: List<ReviewInfo>,
    ): List<Opportunity> {
        val out = mutableListOf<Opportunity>()
        fun label(c: CardInfo): String? = sensesById[c.senseId]?.let { "${it.headword} → ${it.translation}" }

        // Hardest words: most lapses.
        val hardest = cards.filter { it.lapses > 0 }.sortedByDescending { it.lapses }.distinctBy { it.senseId }.take(10)
        if (hardest.isNotEmpty()) out += Opportunity(
            "hardest", "Hardest words",
            "${hardest.size} ${plural(hardest.size, "word")} you forgot after learning ${if (hardest.size == 1) "it" else "them"}.",
            hardest.mapNotNull { c -> label(c)?.let { "$it  ·  forgotten ${c.lapses}×" } },
            cards.filter { c -> hardest.any { it.senseId == c.senseId } }.map { it.id },
        )

        // Forgotten in this period.
        val forgotten = reviews.filter { it.at >= startMs && it.rating == 1 && it.stateBefore == CardState.REVIEW.value }
            .mapNotNull { cardsById[it.cardId] }.distinctBy { it.id }
        if (forgotten.isNotEmpty()) out += Opportunity(
            "forgotten", "Slipped recently",
            "${forgotten.size} ${plural(forgotten.size, "card")} you had learned but missed in this period.",
            forgotten.mapNotNull { label(it) }.distinct().take(10), forgotten.map { it.id },
        )

        // Looked up again and again.
        val repeated = words.filter { it.lookupCount >= 3 && !it.ignored }.sortedByDescending { it.lookupCount }
        if (repeated.isNotEmpty()) {
            val ids = repeated.map { it.id }.toSet()
            val senseIds = senses.filter { it.wordId in ids }.map { it.senseId }.toSet()
            out += Opportunity(
                "repeated", "Looked up again and again",
                "${repeated.size} ${plural(repeated.size, "word")} you looked up 3 times or more.",
                repeated.take(10).map { "${it.headword}  ·  ${it.lookupCount}×" },
                cards.filter { it.senseId in senseIds }.map { it.id },
            )
        }

        // Weak subject areas: retention by dict.cc subject tag.
        val bySubject = HashMap<String, MutableList<ReviewInfo>>()
        for (r in reviews) {
            if (r.stateBefore == CardState.NEW.value) continue
            val s = cardsById[r.cardId]?.let { sensesById[it.senseId] } ?: continue
            for (name in DictCc.subjectNames(s.subjects)) bySubject.getOrPut(name) { mutableListOf() } += r
        }
        val weak = bySubject.filter { it.value.size >= 5 }
            .map { (k, v) -> k to v.count { it.rating > 1 }.toDouble() / v.size }
            .filter { it.second < 0.85 }.sortedBy { it.second }
        if (weak.isNotEmpty()) {
            val names = weak.map { it.first }.toSet()
            val senseIds = senses.filter { s -> DictCc.subjectNames(s.subjects).any { it in names } }.map { it.senseId }.toSet()
            out += Opportunity(
                "subjects", "Weak subject areas",
                "Lowest retention: ${weak.take(3).joinToString { "${it.first} ${(it.second * 100).toInt()}%" }}.",
                weak.map { "${it.first}  ·  ${(it.second * 100).toInt()}% right" },
                cards.filter { it.senseId in senseIds }.map { it.id },
            )
        }

        // Leeches: failed 6 times or more (PRD C9).
        val leeches = cards.filter { it.lapses >= 6 }
        if (leeches.isNotEmpty()) out += Opportunity(
            "leeches", "Stubborn cards",
            "${leeches.size} ${plural(leeches.size, "card")} failed 6 times or more. A note with your own sentence often helps.",
            leeches.mapNotNull { label(it) }.distinct(), leeches.map { it.id },
        )
        return out
    }

    fun plural(n: Int, word: String) = if (n == 1) word else word + "s"

    fun day(ms: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
}
