package app.linguo.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.linguo.LinguoApp
import app.linguo.core.Lang
import app.linguo.data.Suggestion
import app.linguo.data.WordRow
import app.linguo.ui.common.Article
import app.linguo.ui.common.Panel
import app.linguo.ui.common.SectionTitle
import app.linguo.ui.common.StatusPill
import app.linguo.ui.theme.HeadwordStyle
import app.linguo.ui.theme.X
import app.linguo.ui.words.hintOf
import app.linguo.ui.words.statusOf
import app.linguo.ui.words.translationOf

@Composable
fun SearchScreen(
    app: LinguoApp,
    incoming: String?,
    onIncomingConsumed: () -> Unit,
    openLookup: (String, Lang, String) -> Unit,
    startReview: () -> Unit,
    openUnchosen: () -> Unit,
    openSettings: () -> Unit,
) {
    val vm: SearchViewModel = viewModel { SearchViewModel(app) }
    val query by vm.query.collectAsStateWithLifecycle()
    val result by vm.result.collectAsStateWithLifecycle()
    val home by vm.home.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    // The last search is kept but fully selected, so typing a new word replaces it.
    var field by remember { mutableStateOf(TextFieldValue(query, TextRange(0, query.length))) }
    var selectAllOnTap by remember { mutableStateOf(false) }
    LaunchedEffect(query) {
        if (query != field.text) field = TextFieldValue(query, TextRange(query.length))
    }

    LaunchedEffect(incoming) {
        if (incoming != null) { vm.setQuery(incoming); onIncomingConsumed() }
    }
    // The keyboard opens on launch (PRD: the search screen is the home screen).
    LaunchedEffect(Unit) { focus.requestFocus() }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Linguo", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(10.dp))
            Text(
                "Offline",
                fontSize = 12.sp,
                color = X.c.good,
                modifier = Modifier.background(X.c.goodSoft, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp),
            )
            Spacer(Modifier.weight(1f))
            IconButton(onClick = openSettings) { Icon(Icons.Outlined.Settings, contentDescription = "Settings") }
        }

        OutlinedTextField(
            value = field,
            onValueChange = { v ->
                field = if (selectAllOnTap && v.text == field.text) {
                    // the tap that focused the box would place the cursor; keep everything selected instead
                    v.copy(selection = TextRange(0, v.text.length))
                } else v
                selectAllOnTap = false
                if (v.text != query) vm.setQuery(v.text)
            },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp).focusRequester(focus)
                .onFocusChanged {
                    if (it.isFocused) {
                        field = field.copy(selection = TextRange(0, field.text.length))
                        selectAllOnTap = true
                    } else selectAllOnTap = false
                },
            placeholder = { Text("Type a word") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { vm.setQuery("") }) { Icon(Icons.Outlined.Close, contentDescription = "Clear") }
                    }
                    TextButton(onClick = vm::swap, contentPadding = ButtonDefaults.TextButtonContentPadding) {
                        val dir = result.dir
                        Text(if (dir == Lang.EN) "EN" else "DE", fontWeight = FontWeight.Bold)
                        Icon(Icons.Outlined.SwapHoriz, contentDescription = "Swap language", modifier = Modifier.size(18.dp))
                        Text(if (dir == Lang.EN) "DE" else "EN", fontWeight = FontWeight.Bold)
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                result.suggestions.firstOrNull()?.let { keyboard?.hide(); openLookup(it.key, it.dir, query) }
            }),
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            ),
        )

        if (query.isNotBlank()) {
            Results(query, result.suggestions, result.didYouMean) { s -> keyboard?.hide(); openLookup(s.key, s.dir, query) }
        } else {
            Home(home, startReview, openUnchosen) { w -> openLookup(w.key, Lang.valueOf(w.dir), w.headword) }
        }
    }
}

@Composable
private fun Results(query: String, list: List<Suggestion>, didYouMean: Boolean, open: (Suggestion) -> Unit) {
    LazyColumn(Modifier.fillMaxSize().padding(top = 8.dp)) {
        if (list.isEmpty()) {
            item {
                Text(
                    "No match for \"$query\". Check the spelling, or swap the language.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            }
        }
        if (didYouMean && list.isNotEmpty()) {
            item { Text("Did you mean", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp)) }
        }
        items(list, key = { it.dir.name + it.key }) { s ->
            Column(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { open(s) }.padding(vertical = 10.dp),
            ) {
                Row(verticalAlignment = Alignment.Bottom) {
                    if (s.dir == Lang.DE) { Article(s.gender, size = 16); Spacer(Modifier.width(6.dp)) }
                    Text(s.headword, style = HeadwordStyle)
                }
                Text(s.preview, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun Home(home: HomeState, startReview: () -> Unit, openUnchosen: () -> Unit, openRecent: (WordRow) -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
        item {
            Spacer(Modifier.size(16.dp))
            ReviewCard(home.due, startReview)
        }
        if (home.weekKnown != null) item {
            Spacer(Modifier.size(12.dp))
            Panel {
                Text("This week", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.Bottom) {
                    Text("+${home.weekKnown} known", style = MaterialTheme.typography.titleLarge, color = X.c.good)
                    Spacer(Modifier.width(20.dp))
                    Text("Retention ", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(home.weekRetention?.let { "${(it * 100).toInt()}%" } ?: "–", style = MaterialTheme.typography.titleLarge)
                }
            }
        }
        if (home.unchosen > 0) item {
            Spacer(Modifier.size(12.dp))
            Row(
                Modifier.fillMaxWidth().background(X.c.amberSoft, RoundedCornerShape(14.dp)).clickable(onClick = openUnchosen).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                Spacer(Modifier.width(10.dp))
                Text(
                    if (home.unchosen == 1) "1 word still needs a meaning chosen" else "${home.unchosen} words still need a meaning chosen",
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Text("Fix", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            }
        }
        if (home.recent.isNotEmpty()) {
            item { SectionTitle("Recent lookups") }
            items(home.recent, key = { it.id }) { w ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { openRecent(w) }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(w.headword, style = HeadwordStyle.copy(fontSize = 18.sp))
                            val hint = hintOf(w)
                            if (hint.isNotEmpty()) Text("  $hint", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        translationOf(w)?.let { (art, tr) ->
                            Row { Article(art); if (art != null) Spacer(Modifier.width(4.dp)); Text(tr, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                    StatusPill(statusOf(w))
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        } else {
            item {
                Text(
                    "Look up any English or German word. Tap the meaning you meant, and Linguo turns it into a card for you.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 24.dp),
                )
            }
        }
    }
}

@Composable
private fun ReviewCard(due: Int, start: () -> Unit) {
    Panel(padding = 18) {
        if (due > 0) {
            Text("Ready to review", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(if (due == 1) "1 card due" else "$due cards due", style = MaterialTheme.typography.headlineSmall)
                    val minutes = maxOf(1, (due * 10 + 59) / 60)
                    Text("About $minutes ${if (minutes == 1) "minute" else "minutes"}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Button(
                    onClick = start,
                    modifier = Modifier.heightIn(min = 52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = X.c.amber, contentColor = X.c.onAmber),
                ) { Text("Start", fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 12.dp)) }
            }
        } else {
            Text("All done for now", style = MaterialTheme.typography.titleMedium)
            Text(
                "New cards appear as you look up words. Come back later for the next reviews.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}
