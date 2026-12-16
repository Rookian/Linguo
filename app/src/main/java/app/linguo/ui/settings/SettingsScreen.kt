package app.linguo.ui.settings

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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var slider by remember { mutableIntStateOf(retention) }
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
        }

        SectionTitle("Dictionary")
        Panel {
            val count = remember { app.dictionary.entryCount() }
            Text("%,d entries from your dict.cc file".format(count))
            Text("Import a newer dict.cc file to update it. Your words and cards are kept.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = reimport, modifier = Modifier.padding(top = 8.dp)) { Text("Import a new dict.cc file") }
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

/** Opens the system file picker in the Download folder. */
private class OpenInDownloads : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(
            DocumentsContract.EXTRA_INITIAL_URI,
            Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload"),
        )
}

/** First start (and re-import): build the offline dictionary from the user's dict.cc file. */
@Composable
fun ImportScreen(app: LinguoApp, firstRun: Boolean, onDone: () -> Unit) {
    val state by app.dictionary.importState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var found by remember { mutableStateOf<List<FoundFile>?>(null) }
    var searching by remember { mutableStateOf(false) }

    fun scan() {
        searching = true
        scope.launch {
            found = withContext(Dispatchers.IO) { DictCcFinder.find() }
            searching = false
        }
    }
    fun import(uri: Uri) { app.scope.launch { app.dictionary.import(uri) } }

    val pick = rememberLauncherForActivityResult(OpenInDownloads()) { uri -> if (uri != null) import(uri) }
    val allFilesAccess = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (DictCcFinder.hasAccess(context)) scan() else found = null
    }
    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scan()
    }
    fun findOnPhone() {
        when {
            DictCcFinder.hasAccess(context) -> scan()
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))
                try { allFilesAccess.launch(intent) } catch (e: Exception) { allFilesAccess.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
            }
            else -> storagePermission.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    // Already allowed (e.g. on re-import): look right away.
    LaunchedEffect(Unit) { if (DictCcFinder.hasAccess(context)) scan() }
    LaunchedEffect(state) {
        if (state is ImportState.Done && !firstRun) { app.dictionary.resetImportState(); onDone() }
    }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!firstRun) {
            IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
        }
        Text(if (firstRun) "Welcome to Linguo" else "Update the dictionary", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
        Text(
            "Linguo works fully offline. It builds its dictionary once from your own dict.cc word list.",
            fontSize = 17.sp,
        )
        Panel {
            Step(1, "On dict.cc, open the download page for English–German and request the file. dict.cc emails you a link.")
            Step(2, "Download the file (.zip or .txt) to this phone. Leave it in Downloads.")
            Step(3, "Tap \"Find it on my phone\". Linguo looks in Download and Documents and shows the dict.cc files it finds.")
        }
        when (val s = state) {
            is ImportState.Running -> {
                Text("Building your dictionary… %,d entries".format(s.entries), fontWeight = FontWeight.SemiBold)
                LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth(), trackColor = X.c.line)
                Text("Keep Linguo open until it finishes. It takes a minute or two.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            is ImportState.Done -> {
                Text("Done: %,d entries. Type your first word!".format(s.entries), fontWeight = FontWeight.SemiBold, color = X.c.good)
            }
            else -> {
                if (s is ImportState.Failed) Text(s.message, color = MaterialTheme.colorScheme.error)
                val list = found
                when {
                    searching -> Text("Looking for dict.cc files…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    list == null -> PickButton("Find it on my phone") { findOnPhone() }
                    list.isEmpty() -> {
                        Text("No dict.cc file found in Download or Documents.", fontWeight = FontWeight.SemiBold)
                        OutlinedButton(onClick = { scan() }) { Text("Look again") }
                    }
                    else -> {
                        Text(if (list.size == 1) "Found your dict.cc file:" else "Found ${list.size} dict.cc files (newest first):", fontWeight = FontWeight.SemiBold)
                        list.forEach { f -> FoundRow(f) { import(Uri.fromFile(f.file)) } }
                    }
                }
                OutlinedButton(
                    onClick = { pick.launch(arrayOf("*/*")) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    shape = RoundedCornerShape(14.dp),
                ) { Text("Choose the file myself") }
                if (list == null && !searching) Text(
                    "To find the file, Linguo asks Android for access to your files. It only reads the dict.cc list and never sends anything anywhere.",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            "The file stays on your phone. Linguo is for your personal use, as dict.cc's download terms ask.",
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private val foundDate = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

@Composable
private fun FoundRow(f: FoundFile, onUse: () -> Unit) {
    Panel(padding = 12) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(f.file.name, fontWeight = FontWeight.SemiBold, maxLines = 1)
                val date = Instant.ofEpochMilli(f.modified).atZone(ZoneId.systemDefault()).format(foundDate)
                Text("%.1f MB · %s · %s".format(f.size / 1_048_576.0, date, f.file.parentFile?.name ?: ""), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Button(onClick = onUse, shape = RoundedCornerShape(12.dp)) { Text("Use this") }
        }
    }
}

@Composable
private fun PickButton(label: String, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = RoundedCornerShape(14.dp)) {
        Text(label, fontSize = 17.sp)
    }
}

@Composable
private fun Step(n: Int, text: String) {
    Row(Modifier.padding(vertical = 6.dp)) {
        Text("$n", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(end = 12.dp))
        Text(text)
    }
}
