package app.linguo.ui.words

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.linguo.LinguoApp
import app.linguo.core.Lang
import app.linguo.core.Text
import app.linguo.data.DictRow
import app.linguo.data.WordRow
import app.linguo.data.WordStatus
import app.linguo.ui.common.Status
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class WordFilter(val label: String, val status: Status?) {
    ALL("All", null), MEANING("Pick meaning", Status.NEEDS_MEANING), NEW("New", Status.NEW),
    LEARNING("Learning", Status.LEARNING), KNOWN("Known", Status.KNOWN), IGNORED("Not learning", Status.IGNORED),
}

/** The first word without a chosen meaning, with its likeliest meanings to pick from right in the list (PRD S4). */
data class Unchosen(val word: WordRow, val options: List<DictRow>)

@OptIn(ExperimentalCoroutinesApi::class)
class WordsViewModel(private val app: LinguoApp, initialFilter: String?) : ViewModel() {
    private val repo = app.repo
    val filter = MutableStateFlow(if (initialFilter == "meaning") WordFilter.MEANING else WordFilter.ALL)
    val search = MutableStateFlow("")

    private val rows = repo.wordRows().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val counts: StateFlow<Map<WordFilter, Int>> = rows.map { list ->
        WordFilter.entries.associateWith { f -> if (f.status == null) list.count { statusOf(it) != Status.IGNORED } else list.count { statusOf(it) == f.status } }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val visible: StateFlow<List<WordRow>> = combine(rows, filter, search) { list, f, q ->
        val key = Text.fold(q)
        list.filter { w ->
            val st = statusOf(w)
            (if (f.status == null) st != Status.IGNORED else st == f.status) &&
                (key.isEmpty() || Text.fold(w.headword).contains(key) || Text.fold(w.firstDe ?: "").contains(key) || Text.fold(w.firstEn ?: "").contains(key))
        }.sortedByDescending { it.lastLookupAt }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val unchosen: StateFlow<Unchosen?> = rows.map { list -> list.firstOrNull { it.status == WordStatus.UNCHOSEN } }
        .distinctUntilChanged { a, b -> a?.id == b?.id }
        .mapLatest { w -> w?.let { Unchosen(it, app.dictionary.entriesAsync(it.key, Lang.valueOf(it.dir), limit = 3)) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun choose(word: WordRow, row: DictRow) = viewModelScope.launch { repo.chooseSense(word.id, row) }
    fun ignore(word: WordRow) = viewModelScope.launch { repo.setStatus(word.id, WordStatus.IGNORED) }
    fun undoDelete(id: Long) = viewModelScope.launch { repo.restore(id) }
}
