package app.linguo.ui.lookup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.linguo.LinguoApp
import app.linguo.core.Lang
import app.linguo.data.DictRow
import app.linguo.data.SenseText
import app.linguo.data.WordEntity
import app.linguo.data.WordStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class LookupState(val loading: Boolean = true, val headword: String = "", val rows: List<DictRow> = emptyList())

@OptIn(ExperimentalCoroutinesApi::class)
class LookupViewModel(private val app: LinguoApp, private val key: String, private val dir: Lang, query: String) : ViewModel() {
    private val repo = app.repo
    val state = MutableStateFlow(LookupState(headword = key))
    private val wordId = MutableStateFlow<Long?>(null)

    val word: StateFlow<WordEntity?> = wordId.filterNotNull().flatMapLatest { repo.word(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** dictionary id -> sense id of the meanings picked for this word */
    private val senseByDictId: StateFlow<Map<Long, Long>> = wordId.filterNotNull().flatMapLatest { id ->
        repo.senses(id).map { list -> list.filter { it.dictId != null }.associate { it.dictId!! to it.id } }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val chosen: StateFlow<Set<Long>> = senseByDictId.map { it.keys }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    init {
        viewModelScope.launch {
            val rows = app.dictionary.entriesAsync(key, dir)
            val head = app.dictionary.headword(rows, dir).ifBlank { key }
            state.value = LookupState(false, head, rows)
            // Saved automatically: no separate "save" step (PRD S1).
            val w = repo.recordLookup(query.ifBlank { head }, key, dir, head)
            wordId.value = w.id
        }
    }

    fun toggle(row: DictRow) {
        val id = wordId.value ?: return
        app.scope.launch {
            val senseId = senseByDictId.value[row.id]
            if (senseId != null) repo.removeSense(senseId) else repo.chooseSense(id, row)
        }
    }

    fun unchoose(row: DictRow) {
        app.scope.launch {
            // the sense may not be in the map yet if Undo is very fast
            repeat(10) {
                senseByDictId.value[row.id]?.let { repo.removeSense(it); return@launch }
                delay(50)
            }
        }
    }

    fun cardLabel(row: DictRow): String {
        val hint = SenseText.hint(row.en, row.de, row.subjects, dir)
        val src = state.value.headword + if (hint.isNotEmpty()) " ($hint)" else ""
        val other = if (dir == Lang.EN) listOfNotNull(row.gender?.removeSuffix(" (pl)"), SenseText.word(row.de, Lang.DE)).joinToString(" ")
        else SenseText.word(row.en, Lang.EN)
        return "$src ↔ $other"
    }

    private var noteJob: Job? = null
    fun setNote(text: String) {
        val id = wordId.value ?: return
        noteJob?.cancel()
        noteJob = app.scope.launch { delay(400); repo.setNote(id, text) }
    }

    fun ignore() { wordId.value?.let { id -> app.scope.launch { repo.setStatus(id, WordStatus.IGNORED) } } }
    fun restore() { wordId.value?.let { id -> app.scope.launch { repo.restore(id) } } }
}
