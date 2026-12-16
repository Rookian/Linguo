package app.linguo.data

import android.content.Context
import androidx.room.withTransaction
import app.linguo.core.CardInfo
import app.linguo.core.CardState
import app.linguo.core.DictCc
import app.linguo.core.Fsrs
import app.linguo.core.Lang
import app.linguo.core.LookupInfo
import app.linguo.core.Period
import app.linguo.core.Rating
import app.linguo.core.ReviewInfo
import app.linguo.core.Sched
import app.linguo.core.SenseInfo
import app.linguo.core.StatsCalc
import app.linguo.core.StatsReport
import app.linguo.core.WordInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

/** User settings, kept in SharedPreferences. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("linguo", Context.MODE_PRIVATE)

    private val _retention = MutableStateFlow(sp.getInt("retention", 90))
    val retention: StateFlow<Int> = _retention.asStateFlow()
    fun setRetention(v: Int) { sp.edit().putInt("retention", v).apply(); _retention.value = v }

    private val _newPerDay = MutableStateFlow(sp.getInt("new_per_day", 10))
    val newPerDay: StateFlow<Int> = _newPerDay.asStateFlow()
    fun setNewPerDay(v: Int) { sp.edit().putInt("new_per_day", v).apply(); _newPerDay.value = v }

    private val _sessionSize = MutableStateFlow(sp.getInt("session_size", 20))
    val sessionSize: StateFlow<Int> = _sessionSize.asStateFlow()
    fun setSessionSize(v: Int) { sp.edit().putInt("session_size", v).apply(); _sessionSize.value = v }

    private val _reviewMode = MutableStateFlow(ReviewMode.from(sp.getString("review_mode", null)))
    val reviewMode: StateFlow<ReviewMode> = _reviewMode.asStateFlow()
    fun setReviewMode(v: ReviewMode) { sp.edit().putString("review_mode", v.name).apply(); _reviewMode.value = v }
}

/** How cards are asked: multiple choice, flip card, or quiz until a card is mature. */
enum class ReviewMode(val label: String, val explain: String) {
    AUTO("Auto", "Quiz while a card is new, then recall once you know it well (3+ weeks)."),
    QUIZ("Quiz", "Pick the right answer from 4. Graded for you."),
    RECALL("Recall", "Think of the answer, flip the card, rate yourself.");
    companion object { fun from(s: String?) = entries.firstOrNull { it.name == s } ?: AUTO }
}

/** Display helpers for a saved meaning. */
object SenseText {
    fun word(raw: String, lang: Lang): String {
        var s = DictCc.bare(raw).replace(Regex("\\s+"), " ").trim()
        if (lang == Lang.EN && s.startsWith("to ")) s = s.removePrefix("to ")
        return s
    }

    /** "river, geography" style hint that tells this meaning apart from the others. */
    fun hint(en: String, de: String, subjects: String, dir: Lang): String {
        val src = if (dir == Lang.EN) en else de
        val parts = DictCc.hints(src) + DictCc.subjectNames(subjects)
        return parts.distinct().joinToString(", ")
    }
}

class Repository(
    val db: UserDb,
    private val prefs: Prefs,
) {
    private val dao = db.dao()
    private val zone: ZoneId get() = ZoneId.systemDefault()

    fun fsrs() = Fsrs(requestRetention = prefs.retention.value / 100.0)

    fun startOfToday(): Long = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()

    // ---------- lookups and saving ----------

    /**
     * Saves a lookup automatically (PRD S1). A word looked up again counts as a sign it is
     * not known yet (S9) and its cards come back today (C8).
     */
    suspend fun recordLookup(query: String, key: String, dir: Lang, headword: String): WordEntity = db.withTransaction {
        val now = System.currentTimeMillis()
        val existing = dao.word(key, dir.name)
        val word = if (existing == null) {
            val id = dao.insertWord(WordEntity(key = key, dir = dir.name, headword = headword, createdAt = now, lastLookupAt = now))
            dao.wordById(id)!!
        } else {
            val revived = existing.status == WordStatus.DELETED
            val revivedStatus = if (dao.senses(existing.id).isEmpty()) WordStatus.UNCHOSEN else WordStatus.ACTIVE
            val w = existing.copy(
                lookupCount = existing.lookupCount + 1,
                lastLookupAt = now,
                status = if (revived) revivedStatus else existing.status,
            )
            dao.updateWord(w)
            if (w.status == WordStatus.ACTIVE) dao.makeWordDue(w.id, now)
            w
        }
        dao.insertLookup(LookupEntity(query = query, wordId = word.id, at = now))
        word
    }

    /**
     * Picks a meaning in a lookup. The first pick of a lookup starts a context with its two cards
     * (recognition now, production from tomorrow); further picks in the same lookup ([contextId])
     * are synonyms on those cards. Picking a meaning that an earlier context already has reuses
     * that context instead of making a duplicate card. Returns (sense id, context id).
     */
    suspend fun chooseSense(wordId: Long, row: DictRow, contextId: Long? = null, note: String = ""): Pair<Long, Long> = db.withTransaction {
        val now = System.currentTimeMillis()
        if (contextId == null) {
            dao.senses(wordId).firstOrNull { it.dictId == row.id && it.contextId != null }?.let { existing ->
                dao.makeWordDue(wordId, now)
                return@withTransaction existing.id to existing.contextId!!
            }
        }
        val ctx = contextId ?: dao.insertContext(ContextEntity(wordId = wordId, note = note.trim(), createdAt = now))
        val senseId = dao.insertSense(
            SenseEntity(wordId = wordId, dictId = row.id, en = row.en, de = row.de, gender = row.gender, wordClass = row.wordClass, subjects = row.subjects, createdAt = now, contextId = ctx),
        )
        if (contextId == null) {
            dao.insertCard(CardEntity(senseId = senseId, kind = CardKind.RECOGNITION, due = now, availableAt = now, createdAt = now))
            dao.insertCard(CardEntity(senseId = senseId, kind = CardKind.PRODUCTION, due = now + Fsrs.DAY_MS, availableAt = startOfToday() + Fsrs.DAY_MS, createdAt = now))
        }
        dao.setWordStatus(wordId, WordStatus.ACTIVE, now)
        senseId to ctx
    }

    /** Removes a meaning. Its context keeps its cards while it has other meanings; the last one takes the cards with it. */
    suspend fun removeSense(senseId: Long) = db.withTransaction {
        val s = dao.sense(senseId) ?: return@withTransaction
        val others = s.contextId?.let { dao.sensesInContext(it) }.orEmpty().filter { it.id != senseId }
        if (others.isNotEmpty()) {
            dao.moveCards(senseId, others.first().id)
        } else {
            dao.deleteReviewsOfSense(senseId)
            dao.deleteCardsOfSense(senseId)
            s.contextId?.let { dao.deleteContext(it) }
        }
        dao.deleteSense(senseId)
        if (dao.senses(s.wordId).isEmpty()) {
            val w = dao.wordById(s.wordId)
            if (w != null && w.status == WordStatus.ACTIVE) dao.setWordStatus(w.id, WordStatus.UNCHOSEN, System.currentTimeMillis())
        }
    }

    suspend fun setNote(wordId: Long, note: String) = dao.setNote(wordId, note.trim())
    suspend fun setContextNote(contextId: Long, note: String) = dao.setContextNote(contextId, note.trim())
    fun contexts(wordId: Long) = dao.observeContexts(wordId)
    fun sensesInContext(contextId: Long) = dao.observeSensesInContext(contextId)
    suspend fun sensesInContextNow(contextId: Long) = dao.sensesInContext(contextId)

    suspend fun setStatus(wordId: Long, status: Int) = dao.setWordStatus(wordId, status, System.currentTimeMillis())

    /** Puts a word back after "Don't learn" or delete. */
    suspend fun restore(wordId: Long) {
        val hasSenses = dao.senses(wordId).isNotEmpty()
        dao.setWordStatus(wordId, if (hasSenses) WordStatus.ACTIVE else WordStatus.UNCHOSEN, System.currentTimeMillis())
    }

    /** Removes words deleted more than a minute ago (the undo window has passed). */
    suspend fun purgeDeleted() = db.withTransaction {
        for (id in dao.deletedWordIds(System.currentTimeMillis() - 60_000)) {
            for (s in dao.senses(id)) { dao.deleteReviewsOfSense(s.id); dao.deleteCardsOfSense(s.id); dao.deleteSense(s.id) }
            dao.deleteContextsOfWord(id)
            dao.detachLookups(id)
            dao.deleteWord(id)
        }
    }

    fun word(id: Long) = dao.observeWord(id)
    suspend fun wordNow(id: Long) = dao.wordById(id)
    suspend fun wordByKey(key: String, dir: Lang) = dao.word(key, dir.name)
    fun senses(wordId: Long) = dao.observeSenses(wordId)
    fun cardsOfWord(wordId: Long) = dao.observeCardsOfWord(wordId)
    fun reviewsOfWord(wordId: Long) = dao.observeReviewsOfWord(wordId)
    fun lookupsOfWord(wordId: Long) = dao.observeLookupsOfWord(wordId)
    fun wordRows() = dao.observeWordRows()
    fun unchosenCount() = dao.observeUnchosenCount()
    fun dueReviews(now: Long) = dao.observeDueReviews(now)
    fun newAvailable(now: Long) = dao.observeNewAvailable(now)
    fun newIntroducedToday() = dao.observeNewIntroducedSince(startOfToday())
    fun reviewCount() = dao.observeReviewCount()

    // ---------- review ----------

    /**
     * The cards for one session: due cards first, then new ones up to today's limit (C5).
     * With [only], a focused session on those cards ("Practise these").
     */
    suspend fun sessionQueue(only: List<Long>?): List<CardView> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val all = dao.activeCardViews()
        val size = prefs.sessionSize.value
        if (only != null) {
            val set = only.toSet()
            return@withContext all.filter { it.cardId in set && it.state != 0 }.sortedBy { it.due }.take(size)
        }
        val due = all.filter { it.state != 0 && it.due <= now }.sortedBy { it.due }
        val newLeft = (prefs.newPerDay.value - dao.newIntroducedSince(startOfToday())).coerceAtLeast(0)
        val availableAt = dao.activeCards().associate { it.id to it.availableAt }
        val fresh = all.filter { it.state == 0 && (availableAt[it.cardId] ?: 0) <= now }
            .sortedWith(compareBy({ it.kind }, { it.cardId })).take(newLeft)
        (due + fresh).take(size)
    }

    suspend fun answer(card: CardView, rating: Rating, durationMs: Long): Sched = db.withTransaction {
        val now = System.currentTimeMillis()
        val entity = dao.card(card.cardId) ?: error("card gone")
        val before = entity.toSched()
        val after = fsrs().review(before, rating, now)
        dao.updateCard(
            entity.copy(
                state = after.state.value, due = after.due, stability = after.stability, difficulty = after.difficulty,
                scheduledDays = after.scheduledDays, reps = after.reps, lapses = after.lapses, lastReview = after.lastReview,
            ),
        )
        dao.insertReview(ReviewEntity(cardId = card.cardId, rating = rating.value, reviewedAt = now, durationMs = durationMs, scheduledDays = after.scheduledDays, stateBefore = before.state.value))
        after
    }

    // ---------- stats ----------

    suspend fun stats(period: Period): StatsReport = withContext(Dispatchers.Default) {
        val words = dao.allWords().filter { it.status != WordStatus.DELETED }
        val wordById = words.associateBy { it.id }
        val activeWordIds = words.filter { it.status == WordStatus.ACTIVE }.map { it.id }.toSet()
        val allSenses = dao.allSenses().filter { it.wordId in activeWordIds }
        val allIds = allSenses.map { it.id }.toSet()
        val cards = dao.activeCards().filter { it.senseId in allIds }
        // One entry per context: its anchor sense (the one holding the cards), with all its synonyms.
        val anchorIds = cards.map { it.senseId }.toSet()
        val senses = allSenses.filter { it.id in anchorIds }
        val synonyms = allSenses.groupBy { it.contextId ?: -it.id }
        val cardIds = cards.map { it.id }.toSet()
        StatsCalc.compute(
            period = period,
            now = System.currentTimeMillis(),
            zone = zone,
            words = words.map { WordInfo(it.id, it.headword, it.lookupCount, it.status == WordStatus.UNCHOSEN, it.status == WordStatus.IGNORED) },
            senses = senses.map { s ->
                val dir = Lang.valueOf(wordById[s.wordId]?.dir ?: "EN")
                val group = synonyms[s.contextId ?: -s.id] ?: listOf(s)
                val head = SenseText.word(if (dir == Lang.EN) s.en else s.de, dir)
                val hint = SenseText.hint(s.en, s.de, s.subjects, dir)
                val label = if (hint.isNotEmpty()) "$head ($hint)" else head
                val translation = group.map { SenseText.word(if (dir == Lang.EN) it.de else it.en, dir.other) }.distinct().joinToString(" / ")
                SenseInfo(s.id, s.wordId, label, translation, group.joinToString(" ") { it.subjects }, s.createdAt)
            },
            cards = cards.map { CardInfo(it.id, it.senseId, it.kind, CardState.of(it.state), it.due, it.scheduledDays, it.reps, it.lapses) },
            reviews = dao.allReviews().filter { it.cardId in cardIds }.map { ReviewInfo(it.cardId, it.reviewedAt, it.rating, it.durationMs, it.scheduledDays, it.stateBefore) },
            lookups = dao.allLookups().map { LookupInfo(it.at, it.wordId) },
        )
    }

    // ---------- export ----------

    suspend fun exportCsv(): String = withContext(Dispatchers.IO) {
        val words = dao.allWords().filter { it.status != WordStatus.DELETED }.associateBy { it.id }
        val cards = dao.activeCards().groupBy { it.senseId }
        val sb = StringBuilder("headword,direction,english,german,gender,word_class,subjects,note,lookups,status,recognition_interval_days,recognition_reps,lapses\n")
        fun q(s: String?) = "\"" + (s ?: "").replace("\"", "\"\"") + "\""
        for (s in dao.allSenses()) {
            val w = words[s.wordId] ?: continue
            val rc = cards[s.id]?.firstOrNull { it.kind == CardKind.RECOGNITION }
            val status = when (w.status) { WordStatus.IGNORED -> "not learning"; else -> when {
                rc == null || rc.reps == 0 -> "new"
                rc.state == 2 && rc.scheduledDays > 21 -> "known"
                else -> "learning"
            } }
            sb.append(listOf(q(w.headword), w.dir, q(s.en), q(s.de), q(s.gender), q(s.wordClass), q(s.subjects), q(w.note), w.lookupCount.toString(), status,
                (rc?.scheduledDays ?: 0).toString(), (rc?.reps ?: 0).toString(), (cards[s.id]?.sumOf { it.lapses } ?: 0).toString()).joinToString(",")).append('\n')
        }
        for (w in words.values.filter { it.status == WordStatus.UNCHOSEN }) {
            sb.append(listOf(q(w.headword), w.dir, "", "", "", "", "", q(w.note), w.lookupCount.toString(), "meaning not chosen", "0", "0", "0").joinToString(",")).append('\n')
        }
        sb.toString()
    }
}

fun CardEntity.toSched() = Sched(CardState.of(state), due, stability, difficulty, scheduledDays, reps, lapses, lastReview)
fun CardView.toSched() = Sched(CardState.of(state), due, stability, difficulty, scheduledDays, reps, lapses, lastReview)
