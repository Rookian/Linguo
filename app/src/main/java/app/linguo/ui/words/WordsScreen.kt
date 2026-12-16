package app.linguo.ui.words

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.linguo.LinguoApp
import app.linguo.core.Lang
import app.linguo.data.SenseText
import app.linguo.ui.common.Article
import app.linguo.ui.common.StatusPill
import app.linguo.ui.theme.HeadwordStyle
import app.linguo.ui.theme.X

@Composable
fun WordsScreen(app: LinguoApp, initialFilter: String?, openWord: (Long) -> Unit, openLookup: (String, Lang) -> Unit) {
    val vm: WordsViewModel = viewModel { WordsViewModel(app, initialFilter) }
    val filter by vm.filter.collectAsStateWithLifecycle()
    val search by vm.search.collectAsStateWithLifecycle()
    val rows by vm.visible.collectAsStateWithLifecycle()
    val counts by vm.counts.collectAsStateWithLifecycle()
    val unchosen by vm.unchosen.collectAsStateWithLifecycle()
    val deleted by app.justDeleted.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(initialFilter) { if (initialFilter == "meaning") vm.filter.value = WordFilter.MEANING }
    LaunchedEffect(deleted) {
        val d = deleted ?: return@LaunchedEffect
        app.justDeleted.value = null
        val r = snackbar.showSnackbar("Deleted \"${d.second}\"", actionLabel = "Undo", withDismissAction = false,
            duration = androidx.compose.material3.SnackbarDuration.Short)
        if (r == SnackbarResult.ActionPerformed) vm.undoDelete(d.first)
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            item {
                Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 16.dp)) {
                    Text("Words", style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.width(10.dp))
                    Text("${counts[WordFilter.ALL] ?: 0} saved", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
                }
                OutlinedTextField(
                    value = search,
                    onValueChange = { vm.search.value = it },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    placeholder = { Text("Search saved words") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    ),
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 10.dp)) {
                    items(WordFilter.entries.toList()) { f ->
                        val n = counts[f] ?: 0
                        if (f == WordFilter.ALL || n > 0 || f == filter) {
                            FilterChip(
                                selected = f == filter,
                                onClick = { vm.filter.value = f },
                                label = { Text("${f.label} $n") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                            )
                        }
                    }
                }
            }
            unchosen?.let { u ->
                if (filter == WordFilter.ALL || filter == WordFilter.MEANING) item {
                    UnchosenCard(u, choose = { vm.choose(u.word, it) }, ignore = { vm.ignore(u.word) }, more = { openLookup(u.word.key, Lang.valueOf(u.word.dir)) })
                }
            }
            if (rows.isEmpty()) item {
                Text(
                    if (search.isBlank()) "Nothing here yet. Words you look up show up here." else "No saved word matches \"$search\".",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            }
            items(rows, key = { it.id }) { w ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable { openWord(w.id) }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(w.headword, style = HeadwordStyle.copy(fontSize = 18.sp))
                            val hint = hintOf(w)
                            if (hint.isNotEmpty()) Text("  $hint", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        translationOf(w)?.let { (art, tr) ->
                            Row { Article(art); if (art != null) Spacer(Modifier.width(4.dp)); Text(tr, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                    StatusPill(statusOf(w))
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(16.dp))
    }
}

@Composable
private fun UnchosenCard(u: Unchosen, choose: (app.linguo.data.DictRow) -> Unit, ignore: () -> Unit, more: () -> Unit) {
    val dir = Lang.valueOf(u.word.dir)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 14.dp)
            .background(X.c.amberSoft, RoundedCornerShape(16.dp))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(u.word.headword, style = HeadwordStyle)
            Text("  was saved without a meaning.", color = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        Text("Which one did you mean?", color = MaterialTheme.colorScheme.onSecondaryContainer)
        Spacer(Modifier.size(10.dp))
        u.options.forEach { row ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest, RoundedCornerShape(12.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                    .clickable { choose(row) }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (dir == Lang.EN) { Article(row.gender); if (row.gender != null) Spacer(Modifier.width(4.dp)) }
                Text(SenseText.word(row.target(dir), dir.other), fontWeight = FontWeight.SemiBold)
                val hint = SenseText.hint(row.en, row.de, row.subjects, dir)
                if (hint.isNotEmpty()) Text("  ($hint)", color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Row {
            TextButton(onClick = more) { Text("All meanings") }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = ignore) { Text("Don't learn") }
        }
    }
}
