package app.linguo.ui.settings

import app.linguo.data.ReviewMode
import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.linguo.BuildConfigInfo
import app.linguo.LinguoApp
import app.linguo.data.DictCcFinder
import app.linguo.data.FoundFile
import app.linguo.data.ImportState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import app.linguo.ui.common.Panel
import app.linguo.ui.common.SectionTitle
import app.linguo.ui.theme.X
import kotlinx.coroutines.launch
import java.time.LocalDate

@Composable
fun SettingsScreen(app: LinguoApp, onBack: () -> Unit, reimport: () -> Unit) {
    val retention by app.prefs.retention.collectAsStateWithLifecycle()
    val newPerDay by app.prefs.newPerDay.collectAsStateWithLifecycle()
    val session by app.prefs.sessionSize.collectAsStateWithLifecycle()
    val mode by app.prefs.reviewMode.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var slider by remember { mutableIntStateOf(retention) }
    var confirmRemove by remember { mutableStateOf(false) }
    if (confirmRemove) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove the dictionary?") },
            text = { Text("Linguo deletes the dict.cc word list and starts the setup again. Your saved words, cards and stats stay.") },
            confirmButton = { TextButton(onClick = { confirmRemove = false; app.dictionary.remove() }) { Text("Remove", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
        )
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) scope.launch {
            val csv = app.repo.exportCsv()
            context.contentResolver.openOutputStream(uri)?.use { it.write(csv.toByteArray()) }
            Toast.makeText(context, "Exported", Toast.LENGTH_SHORT).show()
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
            Text("Settings", style = MaterialTheme.typography.titleLarge)
        }

        SectionTitle("Learning")
        Panel {
            Text("Target retention: $slider%", fontWeight = FontWeight.SemiBold)
            Text("How sure you want to be to remember a card when it comes back. Higher means more reviews.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Slider(
                value = slider.toFloat(),
                onValueChange = { slider = it.toInt() },
                onValueChangeFinished = { app.prefs.setRetention(slider) },
                valueRange = 80f..95f,
                steps = 14,
            )
            Spacer(Modifier.size(8.dp))
            Text("New cards per day", fontWeight = FontWeight.SemiBold)
            Choice(listOf(5, 10, 15, 20, 30), newPerDay) { app.prefs.setNewPerDay(it) }
            Spacer(Modifier.size(12.dp))
            Text("Cards per session", fontWeight = FontWeight.SemiBold)
            Choice(listOf(10, 20, 30, 50), session) { app.prefs.setSessionSize(it) }
            Text("A session also ends after about 5 minutes. You can stop any time.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.size(12.dp))
            Text("Review style", fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                ReviewMode.entries.forEach { m ->
                    FilterChip(
                        selected = m == mode,
                        onClick = { app.prefs.setReviewMode(m) },
                        label = { Text(m.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    )
                }
            }
            Text(mode.explain, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        SectionTitle("Dictionary")
        Panel {
            val count = remember { app.dictionary.entryCount() }
            Text("%,d entries from your dict.cc file".format(count))
            Text("Import a newer dict.cc file to update it. Your words and cards are kept.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = reimport, modifier = Modifier.padding(top = 8.dp)) { Text("Update from a new dict.cc file") }
            TextButton(onClick = { confirmRemove = true }) { Text("Remove dictionary and set it up again", color = MaterialTheme.colorScheme.error) }
        }

        SectionTitle("Your data")
        Panel {
            Text("Everything stays on this phone. Android's own backup keeps your words and cards (not the dictionary).", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = { export.launch("linguo-words-${LocalDate.now()}.csv") }, modifier = Modifier.padding(top = 8.dp)) { Text("Export words as CSV") }
        }

        Text("Linguo ${BuildConfigInfo.version(context)}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 20.dp))
    }
}

@Composable
private fun Choice(options: List<Int>, value: Int, onPick: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
        options.forEach { o ->
            FilterChip(
                selected = o == value,
                onClick = { onPick(o) },
                label = { Text("$o") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                ),
            )
        }
    }
}

