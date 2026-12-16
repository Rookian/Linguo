package app.linguo.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.linguo.LinguoApp
import app.linguo.core.Lang
import app.linguo.core.Period
import app.linguo.data.SearchResult
import app.linguo.data.WordRow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn

data class HomeState(
    val due: Int = 0,
    val unchosen: Int = 0,
    val weekKnown: Int? = null,
    val weekRetention: Double? = null,
    val recent: List<WordRow> = emptyList(),
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel(private val app: LinguoApp) : ViewModel() {
    private val repo = app.repo

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query

    /** Set by the swap button; cleared when the field is emptied. */
    private val forced = MutableStateFlow<Lang?>(null)

    val result: StateFlow<SearchResult> = combine(_query.debounce(90), forced) { q, f -> q to f }
        .mapLatest { (q, f) -> app.dictionary.search(q, f) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SearchResult(Lang.EN, emptyList(), true))

    fun setQuery(q: String) {
        _query.value = q
        if (q.isBlank()) forced.value = null
    }

    fun swap() { forced.value = result.value.dir.other }

    private val minuteTicker = flow { while (true) { emit(System.currentTimeMillis()); delay(60_000) } }

    private val dueCount = minuteTicker.flatMapLatest { now ->
        combine(repo.dueReviews(now), repo.newAvailable(now), repo.newIntroducedToday(), app.prefs.newPerDay, app.prefs.sessionSize) { due, fresh, introduced, perDay, _ ->
            due + minOf(fresh, (perDay - introduced).coerceAtLeast(0))
        }
    }

    private val week = repo.reviewCount().mapLatest { repo.stats(Period.WEEK) }

    val home: StateFlow<HomeState> = combine(dueCount, repo.unchosenCount(), week, repo.wordRows()) { due, unchosen, w, rows ->
        HomeState(
            due = due,
            unchosen = unchosen,
            weekKnown = if (w.reviewsInPeriod > 0 || w.knownNow > 0) w.knownDelta else null,
            weekRetention = w.retention,
            recent = rows.take(15),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HomeState())
}
