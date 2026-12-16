package app.linguo.ui.lookup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.linguo.LinguoApp
import app.linguo.core.Lang
import app.linguo.data.DictRow
import app.linguo.data.SenseEntity
import app.linguo.data.SenseText
import app.linguo.data.WordEntity
import app.linguo.data.WordStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class LookupState(val loading: Boolean = true, val headword: String = "", val rows: List<DictRow> = emptyList())

@OptIn(ExperimentalCoroutinesApi::class)
class LookupViewModel(private val app: LinguoApp, private val key: String, private val dir: Lang, query: String) : ViewModel() {
    private val repo = app.repo
    val state = MutableStateFlow(LookupState(headword = key))
    private val wordId = MutableStateFlow<Long?>(null)

    val word: StateFlow<WordEntity?> = wordId.filterNotNull().flatMapLatest { repo.word(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** This lookup's context: meanings picked here are synonyms on one card. */
    val contextId = MutableStateFlow<Long?>(null)
    private var pendingNote = ""
    private val mutex = Mutex()

    private val allSenses: StateFlow<List<SenseEntity>> = wordId.filterNotNull().flatMapLatest { repo.senses(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** dictionary id -> sense id, for the meanings picked in this lookup */
    private val senseByDictId: StateFlow<Map<Long, Long>> = combine(allSenses, contextId) { list, ctx ->
        if (ctx == null) emptyMap() else list.filter { it.contextId == ctx && it.dictId != null }.associate { it.dictId!! to it.id }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val chosen: StateFlow<Set<Long>> = senseByDictId.map { it.keys }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** Meanings already learned from an earlier lookup (another context). */
    val savedBefore: StateFlow<Set<Long>> = combine(allSenses, contextId) { list, ctx ->
        list.filter { it.contextId != ctx }.mapNotNull { it.dictId }.toSet()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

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
            mutex.withLock {
                val senseId = senseByDictId.value[row.id]
                    ?: contextId.value?.let { ctx -> repo.sensesInContextNow(ctx).firstOrNull { it.dictId == row.id }?.id }
                if (senseId != null) {
                    repo.removeSense(senseId)
                    val ctx = contextId.value
                    if (ctx != null && repo.sensesInContextNow(ctx).isEmpty()) contextId.value = null
                } else {
                    contextId.value = repo.chooseSense(id, row, contextId.value, pendingNote).second
                }
            }
        }
    }

    fun unchoose(row: DictRow) {
        app.scope.launch {
            mutex.withLock {
                val ctx = contextId.value ?: return@withLock
                repo.sensesInContextNow(ctx).firstOrNull { it.dictId == row.id }?.let { repo.removeSense(it.id) }
                if (repo.sensesInContextNow(ctx).isEmpty()) contextId.value = null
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
        pendingNote = text
        noteJob?.cancel()
        noteJob = app.scope.launch { delay(400); contextId.value?.let { repo.setContextNote(it, text) } }
    }

    fun ignore() { wordId.value?.let { id -> app.scope.launch { repo.setStatus(id, WordStatus.IGNORED) } } }
    fun restore() { wordId.value?.let { id -> app.scope.launch { repo.restore(id) } } }
}
