package app.linguo.ui.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.linguo.LinguoApp
import app.linguo.core.Rating
import app.linguo.core.intervalLabel
import app.linguo.data.CardKind
import app.linguo.data.CardView
import app.linguo.data.SenseEntity
import app.linguo.data.SenseText
import app.linguo.core.DictCc
import app.linguo.core.Lang
import app.linguo.data.toSched
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.linguo.core.KNOWN_DAYS
import app.linguo.data.ReviewMode

sealed interface ReviewState {
    data object Loading : ReviewState
    data class Showing(
        val card: CardView,
        val revealed: Boolean,
        val position: Int,
        val total: Int,
        val intervals: Map<Rating, String>,
        val siblings: List<CardView>,
        val alsoMeans: List<String> = emptyList(),
        /** All meanings of the card's context, the card's own first; any of them is right. */
        val synonyms: List<SenseEntity> = emptyList(),
        /** Quiz answers in random order, or null when the card is asked as a flip card. */
        val options: List<String>? = null,
        val rightIndex: Int = -1,
        val picked: Int? = null,
        val mode: ReviewMode = ReviewMode.AUTO,
    ) : ReviewState
    data class Done(val reviewed: Int, val correct: Int, val minutes: Int, val emptyAtStart: Boolean) : ReviewState
}

class ReviewViewModel(private val app: LinguoApp) : ViewModel() {
    private val repo = app.repo
    private val _state = MutableStateFlow<ReviewState>(ReviewState.Loading)
    val state: StateFlow<ReviewState> = _state

    private val queue = ArrayDeque<CardView>()
    private var siblingsByWord: Map<Long, List<CardView>> = emptyMap()
    private var total = 0
    private var reviewed = 0
    private var correct = 0
    private val started = System.currentTimeMillis()
    private var shownAt = 0L
    private var busy = false

    init {
        viewModelScope.launch {
            val practise = app.practiseCardIds
            app.practiseCardIds = null
            val cards = repo.sessionQueue(practise)
            siblingsByWord = cards.groupBy { it.wordId }
            queue.addAll(cards)
            total = cards.size
            showNext(emptyAtStart = cards.isEmpty())
        }
    }

    private suspend fun showNext(emptyAtStart: Boolean = false) {
        val overTime = System.currentTimeMillis() - started > SESSION_MS
        val next = queue.firstOrNull()
        if (next == null || (overTime && reviewed > 0)) {
            val minutes = ((System.currentTimeMillis() - started) / 60_000).toInt()
            _state.value = ReviewState.Done(reviewed, correct, minutes, emptyAtStart)
            return
        }
        shownAt = System.currentTimeMillis()
        val now = System.currentTimeMillis()
        val intervals = repo.fsrs().preview(next.toSched(), now).mapValues { intervalLabel(now, it.value.due) }
        val siblings = (siblingsByWord[next.wordId] ?: emptyList()).filter { it.senseId != next.senseId && it.kind == next.kind }.distinctBy { it.senseId }
        val synonyms = next.contextId?.let { repo.sensesInContextNow(it) }.orEmpty().sortedBy { it.id != next.senseId }
        val also = alsoMeans(next, synonyms)
        _state.value = withQuiz(ReviewState.Showing(next, false, reviewed + 1, maxOf(total, reviewed + queue.size), intervals, siblings, also, synonyms))
    }

    private fun asQuiz(card: CardView, mode: ReviewMode) = when (mode) {
        ReviewMode.QUIZ -> true
        ReviewMode.RECALL -> false
        ReviewMode.AUTO -> card.scheduledDays < KNOWN_DAYS
    }

    /** Adds 4 shuffled answers when the card is asked as a quiz: the right one, then the word's other meanings, then random words. */
    private suspend fun withQuiz(s: ReviewState.Showing): ReviewState.Showing {
        val mode = app.prefs.reviewMode.value
        if (!asQuiz(s.card, mode)) return s.copy(options = null, rightIndex = -1, picked = null, mode = mode)
        val c = s.card
        val recognition = c.kind == CardKind.RECOGNITION
        val right = shown(if (recognition) c.de else c.en, c.gender, recognition)
        val answers = (s.synonyms.map { shown(if (recognition) it.de else it.en, it.gender, recognition) } + right).map { it.lowercase() }.toSet()
        val random = withContext(Dispatchers.IO) { app.dictionary.randomEntries(c.wordClass, 12) }
            .map { shown(if (recognition) it.de else it.en, it.gender, recognition) }
        val wrong = (s.alsoMeans.shuffled() + random)
            .filter { w -> w.isNotBlank() && w.lowercase() !in answers && answers.none { a -> bare(w) == bare(a) } }
            .distinctBy { bare(it) }
            .take(3)
        if (wrong.size < 2) return s.copy(options = null, rightIndex = -1, picked = null, mode = mode)
        val options = (wrong + right).shuffled()
        return s.copy(options = options, rightIndex = options.indexOf(right), picked = null, mode = mode)
    }

    private fun bare(w: String) = w.lowercase().removePrefix("der ").removePrefix("die ").removePrefix("das ").trim()

    private fun shown(raw: String, gender: String?, german: Boolean): String {
        val word = SenseText.word(raw, if (german) Lang.DE else Lang.EN)
        return if (german && gender != null) "${gender.removeSuffix(" (pl)")} $word" else word
    }

    /** Quiz: the user tapped an answer. Right moves on by itself; wrong waits so the answer can sink in. */
    fun pick(i: Int) {
        val s = _state.value as? ReviewState.Showing ?: return
        if (s.picked != null || s.options == null) return
        _state.value = s.copy(picked = i, revealed = true)
        if (i == s.rightIndex) viewModelScope.launch { delay(900); answer(Rating.GOOD) }
    }

    /** Quiz: after a wrong pick. */
    fun continueAfterWrong() { answer(Rating.AGAIN) }

    fun setMode(mode: ReviewMode) {
        app.prefs.setReviewMode(mode)
        val s = _state.value as? ReviewState.Showing ?: return
        if (s.revealed) { _state.value = s.copy(mode = mode); return }
        viewModelScope.launch { _state.value = withQuiz(s) }
    }

    /** Other translations of the same word in the dictionary ("also means …"). */
    private suspend fun alsoMeans(c: CardView, synonyms: List<SenseEntity>): List<String> {
        val recognition = c.kind == CardKind.RECOGNITION
        val from = if (recognition) Lang.EN else Lang.DE
        val key = DictCc.key(if (recognition) c.en else c.de, from)
        val answers = (synonyms.map { if (recognition) it.de else it.en } + (if (recognition) c.de else c.en))
            .map { SenseText.word(it, from.other).lowercase() }.toSet()
        return app.dictionary.entriesAsync(key, from, limit = 40)
            .map { row ->
                val word = SenseText.word(row.target(from), from.other)
                if (recognition && row.gender != null) "${row.gender.removeSuffix(" (pl)")} $word" else word
            }
            .filter { m -> answers.none { m.lowercase().endsWith(it) } }
            .distinct()
            .take(5)
    }

    fun reveal() {
        val s = _state.value as? ReviewState.Showing ?: return
        _state.value = s.copy(revealed = true)
    }

    fun answer(rating: Rating) {
        val s = _state.value as? ReviewState.Showing ?: return
        if (s.options != null && s.picked == null) return
        if (busy) return
        busy = true
        viewModelScope.launch {
            val duration = System.currentTimeMillis() - shownAt
            val after = repo.answer(s.card, rating, duration)
            queue.removeFirst()
            reviewed++
            if (rating != Rating.AGAIN) correct++
            if (rating == Rating.AGAIN) {
                // comes back later in this session
                queue.addLast(
                    s.card.copy(
                        state = after.state.value, due = after.due, stability = after.stability, difficulty = after.difficulty,
                        scheduledDays = after.scheduledDays, reps = after.reps, lapses = after.lapses, lastReview = after.lastReview,
                    ),
                )
            }
            busy = false
            showNext()
        }
    }

    fun stop() {
        val minutes = ((System.currentTimeMillis() - started) / 60_000).toInt()
        _state.value = ReviewState.Done(reviewed, correct, minutes, false)
    }

    companion object { const val SESSION_MS = 5 * 60_000L }
}
