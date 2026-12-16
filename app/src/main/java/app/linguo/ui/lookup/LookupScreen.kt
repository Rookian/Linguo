package app.linguo.ui.lookup

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.linguo.LinguoApp
import app.linguo.core.DictCc
import app.linguo.core.Lang
import app.linguo.data.DictRow
import app.linguo.data.SenseText
import app.linguo.data.WordStatus
import app.linguo.ui.common.Article
import app.linguo.ui.common.genderColor
import app.linguo.ui.theme.Headword
import app.linguo.ui.theme.X
import kotlinx.coroutines.launch

@Composable
fun LookupScreen(app: LinguoApp, key: String, dir: Lang, query: String, onBack: () -> Unit) {
    val vm: LookupViewModel = viewModel(key = "lookup-$dir-$key") { LookupViewModel(app, key, dir, query) }
    val state by vm.state.collectAsStateWithLifecycle()
    val chosen by vm.chosen.collectAsStateWithLifecycle()
    val word by vm.word.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var showAll by remember { mutableStateOf(false) }
    val savedBefore by vm.savedBefore.collectAsStateWithLifecycle()
    var note by remember { mutableStateOf("") }

    Box(Modifier.fillMaxSize().imePadding()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 96.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
                    Text(if (dir == Lang.EN) "EN → DE" else "DE → EN", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "More") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            if (word?.status == WordStatus.IGNORED) {
                                DropdownMenuItem(text = { Text("Learn this word again") }, onClick = { menu = false; vm.restore() })
                            } else {
                                DropdownMenuItem(text = { Text("Don't learn this") }, onClick = { menu = false; vm.ignore(); onBack() })
                            }
                        }
                    }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    if (dir == Lang.DE) {
                        Article(state.rows.firstOrNull()?.gender, size = 22)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(state.headword, fontFamily = Headword, fontWeight = FontWeight.SemiBold, fontSize = 38.sp, color = MaterialTheme.colorScheme.onSurface)
                    IconButton(onClick = { app.speaker.speak(state.headword, dir) }) {
                        Icon(Icons.AutoMirrored.Outlined.VolumeUp, contentDescription = "Pronounce", tint = MaterialTheme.colorScheme.primary)
                    }
                }
                val classes = state.rows.map { it.wordClass }.filter { it.isNotBlank() }.flatMap { it.split(' ') }.distinct().take(3).joinToString(", ")
                val times = word?.lookupCount ?: 1
                Text(
                    listOfNotNull(classes.ifBlank { null }, if (times > 1) "looked up $times×" else null).joinToString(" · "),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (word?.status == WordStatus.IGNORED) {
                    Text("You chose not to learn this word.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontStyle = FontStyle.Italic, modifier = Modifier.padding(top = 6.dp))
                }
                Text(
                    if (state.rows.size > 1) "Tap the meaning you meant" else "Tap to learn this meaning",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 20.dp),
                )
                if (state.rows.size > 1) Text(
                    "Several fit here? Tap them all: they become one card, and any of them counts as right.",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.size(10.dp))
                if (state.loading) Text("…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!state.loading && state.rows.isEmpty()) Text("No entries found.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val rows = if (showAll) state.rows else state.rows.take(INITIAL)
            items(rows, key = { it.id }) { row ->
                SenseOption(row, dir, selected = row.id in chosen, savedBefore = row.id in savedBefore && row.id !in chosen) {
                    val wasChosen = row.id in chosen
                    val first = chosen.isEmpty()
                    vm.toggle(row)
                    if (!wasChosen) scope.launch {
                        snackbar.currentSnackbarData?.dismiss()
                        val r = snackbar.showSnackbar(
                            if (first) "Saved as a card: ${vm.cardLabel(row)}" else "Added to the same card as another right answer",
                            actionLabel = "Undo",
                            duration = SnackbarDuration.Short,
                        )
                        if (r == SnackbarResult.ActionPerformed) vm.unchoose(row)
                    }
                }
                Spacer(Modifier.size(8.dp))
            }
            if (!showAll && state.rows.size > INITIAL) item {
                TextButton(onClick = { showAll = true }) { Text("Show ${state.rows.size - INITIAL} more meanings") }
            }
            item {
                Text("Where did you see it? (optional)", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it; vm.setNote(it) },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Paste the sentence, e.g. We sat on the bank of the river") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    shape = RoundedCornerShape(14.dp),
                    minLines = 2,
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    ),
                )
                Text(
                    "Your sentence is shown on the card, so you learn the word in the context you met it.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(16.dp))
    }
}

private const val INITIAL = 25

@Composable
private fun SenseOption(row: DictRow, dir: Lang, selected: Boolean, savedBefore: Boolean, onClick: () -> Unit) {
    val border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    val bg = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .background(bg, RoundedCornerShape(14.dp))
            .border(border, RoundedCornerShape(14.dp))
            .clickable(role = Role.Checkbox, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            val hint = SenseText.hint(row.en, row.de, row.subjects, dir)
            if (hint.isNotEmpty()) {
                Text(hint, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(verticalAlignment = Alignment.Bottom) {
                if (dir == Lang.EN && row.gender != null) {
                    Article(row.gender, size = 17)
                    Spacer(Modifier.width(6.dp))
                }
                val target = DictCc.display(row.target(dir))
                Text(target, fontFamily = Headword, fontWeight = FontWeight.SemiBold, fontSize = 19.sp, color = if (dir == Lang.EN) genderColor(null) else MaterialTheme.colorScheme.onSurface)
            }
            val src = DictCc.display(row.source(dir))
            Text(src, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (savedBefore) Text("Already learning this from an earlier lookup", fontSize = 12.sp, color = X.c.good)
        }
        Icon(
            if (selected) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
            contentDescription = if (selected) "Chosen" else "Not chosen",
            tint = if (selected) MaterialTheme.colorScheme.primary else X.c.line,
        )
    }
}
