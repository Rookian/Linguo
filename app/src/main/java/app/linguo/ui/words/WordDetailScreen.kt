package app.linguo.ui.words

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.linguo.LinguoApp
import app.linguo.core.KNOWN_DAYS
import app.linguo.core.Lang
import app.linguo.data.CardEntity
import app.linguo.data.CardKind
import app.linguo.data.LookupEntity
import app.linguo.data.ReviewEntity
import app.linguo.data.SenseEntity
import app.linguo.data.SenseText
import app.linguo.data.WordEntity
import app.linguo.data.WordStatus
import app.linguo.ui.common.Article
import app.linguo.ui.common.Panel
import app.linguo.ui.common.SectionTitle
import app.linguo.ui.theme.HeadwordStyle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

class WordDetailViewModel(private val app: LinguoApp, private val wordId: Long) : ViewModel() {
    private val repo = app.repo
    val word: StateFlow<WordEntity?> = repo.word(wordId).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val senses: StateFlow<List<SenseEntity>> = repo.senses(wordId).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val cards: StateFlow<List<CardEntity>> = repo.cardsOfWord(wordId).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val reviews: StateFlow<List<ReviewEntity>> = repo.reviewsOfWord(wordId).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val lookups: StateFlow<List<LookupEntity>> = repo.lookupsOfWord(wordId).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val contexts: StateFlow<List<app.linguo.data.ContextEntity>> = repo.contexts(wordId).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private var noteJob: Job? = null
    fun setNote(text: String) { noteJob?.cancel(); noteJob = app.scope.launch { delay(400); repo.setNote(wordId, text) } }
    fun removeSense(id: Long) = app.scope.launch { repo.removeSense(id) }
    fun ignore() = app.scope.launch { repo.setStatus(wordId, WordStatus.IGNORED) }
    fun restore() = app.scope.launch { repo.restore(wordId) }
    fun delete(headword: String) = app.scope.launch {
        repo.setStatus(wordId, WordStatus.DELETED)
        app.justDeleted.value = wordId to headword
    }
}

private val dateFmt = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
private val dateTimeFmt = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
private fun fmtDate(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(dateFmt)
private fun fmtDateTime(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(dateTimeFmt)

@Composable
fun WordDetailScreen(app: LinguoApp, wordId: Long, onBack: () -> Unit, openLookup: (String, Lang) -> Unit) {
    val vm: WordDetailViewModel = viewModel(key = "word-$wordId") { WordDetailViewModel(app, wordId) }
    val word by vm.word.collectAsStateWithLifecycle()
    val senses by vm.senses.collectAsStateWithLifecycle()
    val cards by vm.cards.collectAsStateWithLifecycle()
    val reviews by vm.reviews.collectAsStateWithLifecycle()
    val lookups by vm.lookups.collectAsStateWithLifecycle()
    val contexts by vm.contexts.collectAsStateWithLifecycle()
    val w = word ?: return
    val dir = Lang.valueOf(w.dir)

    LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { vm.delete(w.headword); onBack() }) { Icon(Icons.Outlined.Delete, contentDescription = "Delete word") }
            }
            Text(w.headword, style = HeadwordStyle.copy(fontSize = 34.sp))
            Text(
                "Looked up ${w.lookupCount}× · first on ${fmtDate(w.createdAt)}" + if (w.status == WordStatus.IGNORED) " · not learning" else "",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SectionTitle("Cards (one per lookup context)")
            if (senses.isEmpty()) {
                Text("No meaning chosen yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // One card per lookup context; its meanings are synonyms.
        val groups = senses.groupBy { it.contextId ?: -it.id }.values.toList()
        items(groups, key = { it.first().contextId ?: -it.first().id }) { group ->
            Panel(Modifier.padding(bottom = 8.dp)) {
                val note = group.first().contextId?.let { id -> contexts.firstOrNull { it.id == id }?.note }.orEmpty()
                if (note.isNotBlank()) Text("“$note”", fontStyle = androidx.compose.ui.text.font.FontStyle.Italic, modifier = Modifier.padding(bottom = 4.dp))
                group.forEach { s ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (dir == Lang.EN) { Article(s.gender, size = 16); if (s.gender != null) Spacer(Modifier.width(6.dp)) }
                        Column(Modifier.weight(1f)) {
                            Text(SenseText.word(if (dir == Lang.EN) s.de else s.en, dir.other), fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                            val hint = SenseText.hint(s.en, s.de, s.subjects, dir)
                            if (hint.isNotEmpty()) Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                        }
                        TextButton(onClick = { vm.removeSense(s.id) }) { Text("Remove") }
                    }
                }
                val ids = group.map { it.id }.toSet()
                cards.filter { it.senseId in ids }.forEach { c ->
                    val kind = if (c.kind == CardKind.RECOGNITION) "English → German" else "German → English"
                    val status = when {
                        c.reps == 0 -> "new"
                        c.state == 2 && c.scheduledDays > KNOWN_DAYS -> "known · next ${fmtDate(c.due)}"
                        else -> "learning · next ${fmtDate(c.due)}"
                    }
                    val lapses = if (c.lapses > 0) " · forgotten ${c.lapses}×" else ""
                    Text("$kind: $status$lapses", fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        item {
            OutlinedButton(onClick = { openLookup(w.key, dir) }, shape = RoundedCornerShape(12.dp)) { Text("Look it up again (new context)") }
            Spacer(Modifier.size(12.dp))
            if (w.status == WordStatus.IGNORED) OutlinedButton(onClick = { vm.restore() }) { Text("Learn this word again") }
            else TextButton(onClick = { vm.ignore() }) { Text("Don't learn this word") }
            SectionTitle("History")
        }
        val history = (lookups.map { it.at to "Looked up" } + reviews.map { r ->
            r.reviewedAt to ("Reviewed: " + when (r.rating) { 1 -> "Again"; 2 -> "Hard"; 3 -> "Good"; else -> "Easy" } +
                if (r.scheduledDays > 0) " → next in ${r.scheduledDays} ${if (r.scheduledDays == 1) "day" else "days"}" else "")
        }).sortedByDescending { it.first }.take(60)
        items(history) { (at, text) ->
            Column(Modifier.padding(vertical = 4.dp)) {
                Text(text)
                Text(fmtDateTime(at), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
