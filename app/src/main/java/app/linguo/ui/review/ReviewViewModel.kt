package app.linguo.ui.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.linguo.LinguoApp
import app.linguo.core.Rating
import app.linguo.core.intervalLabel
import app.linguo.data.CardView
import app.linguo.data.toSched
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface ReviewState {
    data object Loading : ReviewState
    data class Showing(
        val card: CardView,
        val revealed: Boolean,
        val position: Int,
        val total: Int,
        val intervals: Map<Rating, String>,
        val siblings: List<CardView>,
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

    private fun showNext(emptyAtStart: Boolean = false) {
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
        _state.value = ReviewState.Showing(next, false, reviewed + 1, maxOf(total, reviewed + queue.size), intervals, siblings)
    }

    fun reveal() {
        val s = _state.value as? ReviewState.Showing ?: return
        _state.value = s.copy(revealed = true)
    }

    fun answer(rating: Rating) {
        val s = _state.value as? ReviewState.Showing ?: return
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
