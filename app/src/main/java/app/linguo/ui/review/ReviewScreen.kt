package app.linguo.ui.review

import app.linguo.data.ReviewMode
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.material3.TextButton
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Check
import androidx.compose.foundation.layout.Box
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.linguo.LinguoApp
import app.linguo.core.DictCc
import app.linguo.core.Lang
import app.linguo.core.Rating
import app.linguo.data.CardKind
import app.linguo.data.CardView
import app.linguo.data.SenseText
import app.linguo.ui.common.Article
import app.linguo.ui.common.Panel
import app.linguo.ui.common.genderColor
import app.linguo.ui.theme.Headword
import app.linguo.ui.theme.X

@Composable
fun ReviewScreen(app: LinguoApp, onClose: () -> Unit) {
    val vm: ReviewViewModel = viewModel { ReviewViewModel(app) }
    val state by vm.state.collectAsStateWithLifecycle()
    BackHandler { onClose() }

    when (val s = state) {
        ReviewState.Loading -> Column(Modifier.fillMaxSize()) {}
        is ReviewState.Done -> DoneView(s, onClose)
        is ReviewState.Showing -> CardPage(app, s, onClose = { vm.stop() }, reveal = vm::reveal, answer = vm::answer, pick = vm::pick, next = vm::continueAfterWrong, setMode = vm::setMode)
    }
}

@Composable
private fun CardPage(
    app: LinguoApp,
    s: ReviewState.Showing,
    onClose: () -> Unit,
    reveal: () -> Unit,
    answer: (Rating) -> Unit,
    pick: (Int) -> Unit,
    next: () -> Unit,
    setMode: (ReviewMode) -> Unit,
) {
    val card = s.card
    val recognition = card.kind == CardKind.RECOGNITION
    val en = SenseText.word(card.en, Lang.EN)
    val de = SenseText.word(card.de, Lang.DE)
    val promptLang = if (recognition) Lang.EN else Lang.DE
    val prompt = if (recognition) en else (s.synonyms.map { SenseText.word(it.de, Lang.DE) }.distinct().ifEmpty { listOf(de) }).joinToString(" / ")
    val promptHint = SenseText.hint(card.en, card.de, card.subjects, promptLang)

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, contentDescription = "End session") }
            LinearProgressIndicator(
                progress = { (s.position - 1).toFloat() / s.total.coerceAtLeast(1) },
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                trackColor = X.c.line,
            )
            Text("${s.position} / ${s.total}", color = MaterialTheme.colorScheme.onSurfaceVariant)
            ModeMenu(s.mode, setMode)
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 16.dp)) {
            Text(
                if (recognition) "English → German" else "German → English",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                if (!recognition) { Article(card.gender, size = 22); Spacer(Modifier.width(8.dp)) }
                Text(prompt, fontFamily = Headword, fontWeight = FontWeight.SemiBold, fontSize = 40.sp)
                IconButton(onClick = { app.speaker.speak(prompt, promptLang) }) {
                    Icon(Icons.AutoMirrored.Outlined.VolumeUp, contentDescription = "Pronounce", tint = MaterialTheme.colorScheme.primary)
                }
            }
            val sub = listOfNotNull(card.wordClass.ifBlank { null }, promptHint.ifBlank { null }).joinToString(" · ")
            if (sub.isNotEmpty()) Text(sub, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (card.note.isNotBlank()) {
                Panel(Modifier.padding(top = 16.dp)) {
                    Text(
                        contextSentence(card.note, en, hide = !recognition && !s.revealed),
                        fontFamily = Headword,
                        fontStyle = FontStyle.Italic,
                        fontSize = 18.sp,
                    )
                }
            }

            val options = s.options
            if (options != null) {
                Text(
                    if (recognition) "Which German word fits this context?" else "Which English word is it?",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 24.dp, bottom = 4.dp),
                )
                options.forEachIndexed { i, o -> QuizOption(o, i, s) { pick(i) } }
                if (s.picked != null) Answer(card, recognition, s.alsoMeans, s.synonyms)
            } else if (!s.revealed) {
                Text(
                    if (recognition) "What is it in German, in this context?" else "What is it in English?",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 28.dp),
                )
                Text("Say it to yourself, then check.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Answer(card, recognition, s.alsoMeans, s.synonyms)
            }
        }

        if (options != null) {
            when {
                s.picked == null -> Text("Tap an answer. It's graded for you.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 16.dp))
                s.picked == s.rightIndex -> Text("Right!", color = X.c.good, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(bottom = 16.dp))
                else -> {
                    Button(
                        onClick = next,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(bottom = 4.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) { Text("Continue", fontSize = 17.sp) }
                    Text("It comes back later in this session.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 12.dp))
                }
            }
        } else if (!s.revealed) {
            Button(
                onClick = reveal,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(bottom = 4.dp),
                shape = RoundedCornerShape(14.dp),
            ) { Text("Show answer", fontSize = 17.sp) }
            Spacer(Modifier.size(12.dp))
        } else {
            Text("How well did you know it?", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                RateButton("Again", s.intervals[Rating.AGAIN], X.c.again, Modifier.weight(1f)) { answer(Rating.AGAIN) }
                RateButton("Hard", s.intervals[Rating.HARD], MaterialTheme.colorScheme.onSurface, Modifier.weight(1f)) { answer(Rating.HARD) }
                RateButton("Good", s.intervals[Rating.GOOD], MaterialTheme.colorScheme.primary, Modifier.weight(1f), filled = true) { answer(Rating.GOOD) }
                RateButton("Easy", s.intervals[Rating.EASY], X.c.good, Modifier.weight(1f)) { answer(Rating.EASY) }
            }
        }
    }
}

@Composable
private fun Answer(card: CardView, recognition: Boolean, alsoMeans: List<String>, synonyms: List<app.linguo.data.SenseEntity>) {
    Panel(Modifier.padding(top = 20.dp)) {
        // Other right answers picked in the same lookup (synonyms here).
        val extra = synonyms.drop(1).map { o ->
            if (recognition) listOfNotNull(o.gender?.removeSuffix(" (pl)"), SenseText.word(o.de, Lang.DE)).joinToString(" ") else SenseText.word(o.en, Lang.EN)
        }.distinct()
        Row(verticalAlignment = Alignment.Bottom) {
            if (recognition && card.gender != null) {
                Article(card.gender, size = 24)
                Spacer(Modifier.width(8.dp))
            }
            val answer = if (recognition) SenseText.word(card.de, Lang.DE) else SenseText.word(card.en, Lang.EN)
            Text(
                answer,
                fontFamily = Headword,
                fontWeight = FontWeight.SemiBold,
                fontSize = 34.sp,
                color = if (recognition) genderColor(card.gender).takeIf { card.gender != null } ?: MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface,
            )
        }
        if (extra.isNotEmpty()) Text("Also right: ${extra.joinToString(", ")}", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
        // The full dictionary line, only when it adds something (comments, optional parts).
        val full = "${DictCc.display(card.en)}  ↔  ${DictCc.display(card.de)}"
        val enExtra = DictCc.display(card.en).removePrefix("to ") != SenseText.word(card.en, Lang.EN)
        val deExtra = DictCc.display(card.de) != SenseText.word(card.de, Lang.DE)
        if (enExtra || deExtra) {
            Text(full, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
        }
        if (alsoMeans.isNotEmpty()) {
            Text("It also means: ${alsoMeans.joinToString(", ")}", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun RateButton(label: String, interval: String?, color: Color, modifier: Modifier, filled: Boolean = false, onClick: () -> Unit) {
    val content: @Composable () -> Unit = {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(interval ?: "", fontSize = 12.sp)
        }
    }
    if (filled) {
        Button(onClick = onClick, modifier = modifier.heightIn(min = 60.dp), shape = RoundedCornerShape(14.dp), contentPadding = ButtonDefaults.TextButtonContentPadding) { content() }
    } else {
        OutlinedButton(
            onClick = onClick,
            modifier = modifier.heightIn(min = 60.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = color, containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
            contentPadding = ButtonDefaults.TextButtonContentPadding,
        ) { content() }
    }
}

/** The user's sentence with the word in bold, or blanked out when it would give the answer away. */
private fun contextSentence(note: String, word: String, hide: Boolean): AnnotatedString {
    val text = "“${note.trim().trim('"', '“', '”')}”"
    val stem = word.lowercase().take(maxOf(3, word.length - 2))
    val regex = Regex("\\b\\w*${Regex.escape(stem)}\\w*\\b", RegexOption.IGNORE_CASE)
    val match = if (stem.isNotBlank()) regex.find(text) else null
    return buildAnnotatedString {
        if (match == null) { append(text); return@buildAnnotatedString }
        append(text.substring(0, match.range.first))
        withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Normal)) {
            append(if (hide) "_____" else match.value)
        }
        append(text.substring(match.range.last + 1))
    }
}

@Composable
private fun DoneView(s: ReviewState.Done, onClose: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (s.emptyAtStart) {
            Text("Nothing to review right now", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text("Look up words and tap their meaning to make new cards.", color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        } else {
            Text("Session done", style = MaterialTheme.typography.headlineMedium)
            val pct = if (s.reviewed > 0) s.correct * 100 / s.reviewed else 0
            Text(
                "${s.reviewed} ${if (s.reviewed == 1) "card" else "cards"} · $pct% right" + if (s.minutes > 0) " · ${s.minutes} min" else "",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        Button(onClick = onClose, modifier = Modifier.padding(top = 28.dp).heightIn(min = 52.dp), shape = RoundedCornerShape(14.dp)) {
            Text("Back", modifier = Modifier.padding(horizontal = 24.dp))
        }
    }
}


@Composable
private fun QuizOption(text: String, i: Int, s: ReviewState.Showing, onClick: () -> Unit) {
    val picked = s.picked
    val right = i == s.rightIndex
    val (border, bg) = when {
        picked == null -> MaterialTheme.colorScheme.outlineVariant to MaterialTheme.colorScheme.surfaceContainerLowest
        right -> X.c.good to X.c.goodSoft
        i == picked -> X.c.again to MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.outlineVariant to MaterialTheme.colorScheme.surfaceContainerLowest
    }
    OutlinedButton(
        onClick = onClick,
        enabled = picked == null,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 4.dp),
        shape = RoundedCornerShape(14.dp),
        border = androidx.compose.foundation.BorderStroke(if (picked != null && (right || i == picked)) 2.dp else 1.dp, border),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = bg, contentColor = MaterialTheme.colorScheme.onSurface,
            disabledContainerColor = bg, disabledContentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Text(text, fontSize = 18.sp, modifier = Modifier.weight(1f))
        if (picked != null && right) Icon(Icons.Outlined.Check, contentDescription = "Right answer", tint = X.c.good)
        if (picked != null && i == picked && !right) Icon(Icons.Outlined.Close, contentDescription = "Your answer", tint = X.c.again)
    }
}

/** Quiz / Recall / Auto, changeable during a session. */
@Composable
private fun ModeMenu(mode: ReviewMode, setMode: (ReviewMode) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Text(mode.label, fontWeight = FontWeight.SemiBold)
            Icon(Icons.Outlined.ArrowDropDown, contentDescription = "Change review style")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            ReviewMode.entries.forEach { m ->
                DropdownMenuItem(
                    text = {
                        Column(Modifier.padding(vertical = 4.dp)) {
                            Text(m.label, fontWeight = if (m == mode) FontWeight.Bold else FontWeight.Normal)
                            Text(m.explain, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    leadingIcon = { if (m == mode) Icon(Icons.Outlined.Check, contentDescription = null) else Spacer(Modifier.size(24.dp)) },
                    onClick = { open = false; setMode(m) },
                )
            }
        }
    }
}
