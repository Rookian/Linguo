package app.linguo.ui.settings

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.outlined.Check
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.linguo.LinguoApp
import app.linguo.data.DictCcFinder
import app.linguo.data.FoundFile
import app.linguo.data.ImportState
import app.linguo.ui.common.Panel
import app.linguo.ui.theme.X
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** dict.cc's own request form for the word list (they email the download link). */
const val DICTCC_REQUEST_URL = "https://www1.dict.cc/translation_file_request.php?l=e"

private enum class Step(val label: String) { REQUEST("Request"), EMAIL("Email"), FIND("Bring in"), SETUP("Set up") }

/** Pulls a dict.cc download link out of text such as the clipboard. */
fun dictCcLink(text: String?): String? =
    text?.let { Regex("https?://\\S*dict\\.cc/\\S+").find(it)?.value?.trimEnd('.', ',', ')', '>', '"') }
        ?.takeUnless { it.contains("translation_file_request") }

/**
 * First start (and "replace dictionary"): a step-by-step wizard that gets the user's dict.cc
 * word list. dict.cc's form and email open in the phone's own browser and email app; Linguo
 * says what to do and why at each step, then finds the downloaded file by itself.
 */
@Composable
fun ImportScreen(app: LinguoApp, firstRun: Boolean, onDone: () -> Unit) {
    val state by app.dictionary.importState.collectAsStateWithLifecycle()
    var step by rememberSaveable { mutableStateOf(Step.REQUEST) }
    var formOpened by rememberSaveable { mutableStateOf(false) }
    var emailOpened by rememberSaveable { mutableStateOf(false) }
    var triedLink by rememberSaveable { mutableStateOf<String?>(null) }
    val startedAt = rememberSaveable { System.currentTimeMillis() }
    val context = LocalContext.current

    LaunchedEffect(state) {
        if (state is ImportState.Done && !firstRun) { app.dictionary.resetImportState(); onDone() }
    }
    // Coming back from the email app or the browser: move on by itself.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (step == Step.EMAIL && emailOpened) step = Step.FIND
    }

    val busy = state is ImportState.Running || state is ImportState.Downloading || state is ImportState.Done
    val current = if (busy) Step.SETUP else step
    val back: (() -> Unit)? = when {
        busy -> null
        step == Step.REQUEST -> if (firstRun) null else onDone
        else -> { { step = Step.entries[step.ordinal - 1] } }
    }
    if (back != null) BackHandler { back() }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (back != null) IconButton(onClick = back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
            Text(
                if (firstRun) "Welcome to Linguo" else "Set up the dictionary",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Stepper(current)
        when (current) {
            Step.REQUEST -> {
                StepHeader(1, "Request the word list")
                Why(
                    (if (firstRun) "Linguo needs dict.cc's free English–German word list once. After that everything works offline. " else "") +
                        "dict.cc gives the list away free for personal use, but only through a short form. They then email you a personal download link.",
                )
                Panel {
                    Todo(1, "Tap \"Open dict.cc form\". Your browser opens.")
                    Todo(2, "Type your email, choose \"EN -> DE\" and tick both boxes.")
                    Todo(3, "Send the form, then come back to Linguo.")
                }
                if (!formOpened) {
                    Primary("Open dict.cc form") { formOpened = true; openUrl(context, DICTCC_REQUEST_URL) }
                } else {
                    Primary("I sent the form") { step = Step.EMAIL }
                    OutlinedButton(onClick = { openUrl(context, DICTCC_REQUEST_URL) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(14.dp)) {
                        Text("Open the form again")
                    }
                }
                TextButton(onClick = { step = Step.FIND }) { Text("I already have the file") }
            }
            Step.EMAIL -> {
                StepHeader(2, "Open dict.cc's email")
                Why("The email holds your personal download link. It can take a few minutes to arrive. Check your spam folder too.")
                Panel {
                    Todo(1, "Open the email from dict.cc.")
                    Todo(2, "Tap the download link. Your browser saves a .zip file to Downloads. Don't unzip it.")
                    Todo(3, "Come back to Linguo. It finds the file by itself.")
                }
                Primary("Open my email app") {
                    emailOpened = true
                    val intent = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_EMAIL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try { context.startActivity(intent) } catch (e: Exception) { }
                }
                TextButton(onClick = { step = Step.FIND }) { Text("I downloaded it: next step") }
            }
            Step.FIND -> FindStep(app, startedAt, (state as? ImportState.Failed)?.message, triedLink) { triedLink = it }
            Step.SETUP -> Progress(state)
        }
    }
}

private fun openUrl(context: Context, url: String) {
    try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { }
}

private fun clipboardLink(context: Context): String? = try {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    dictCcLink(cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString())
} catch (e: Exception) { null }

/** Shows where the user is: Request, Email, Bring in, Set up. */
@Composable
private fun Stepper(current: Step) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Step.entries.forEachIndexed { i, s ->
            val done = s.ordinal < current.ordinal
            val now = s == current
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                val bg = if (done || now) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
                val fg = if (done || now) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                androidx.compose.foundation.layout.Box(Modifier.size(32.dp).background(bg, CircleShape), contentAlignment = Alignment.Center) {
                    if (done) Icon(Icons.Outlined.Check, contentDescription = "Done", tint = fg, modifier = Modifier.size(18.dp))
                    else Text("${i + 1}", color = fg, fontWeight = FontWeight.Bold)
                }
                Text(
                    s.label,
                    fontSize = 12.sp,
                    fontWeight = if (now) FontWeight.Bold else FontWeight.Normal,
                    color = if (now) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun StepHeader(n: Int, title: String) {
    Column {
        Text("Step $n of 4", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text(title, style = MaterialTheme.typography.headlineMedium)
    }
}

@Composable
private fun Why(text: String) {
    Row(Modifier.fillMaxWidth().background(X.c.amberSoft, RoundedCornerShape(12.dp)).padding(12.dp)) {
        Text("Why: ", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSecondaryContainer)
        Text(text, color = MaterialTheme.colorScheme.onSecondaryContainer)
    }
}

@Composable
private fun Primary(label: String, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = RoundedCornerShape(14.dp)) {
        Text(label, fontSize = 17.sp)
    }
}

@Composable
private fun Todo(n: Int, text: String) {
    Row(Modifier.padding(vertical = 6.dp)) {
        Text("$n", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(end = 12.dp))
        Text(text)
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

/**
 * Step 3: finds the downloaded file in Download/Documents by itself (and imports a file that
 * arrived during this setup straight away), or downloads from a copied link, or lets the user pick it.
 */
@Composable
private fun FindStep(app: LinguoApp, startedAt: Long, failed: String?, triedLink: String?, tried: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var found by remember { mutableStateOf<List<FoundFile>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var access by remember { mutableStateOf(DictCcFinder.hasAccess(context)) }
    var copied by remember { mutableStateOf<String?>(null) }

    fun import(uri: Uri) { app.scope.launch { app.dictionary.import(uri) } }
    fun scan(auto: Boolean) {
        searching = true
        scope.launch {
            val list = withContext(Dispatchers.IO) { DictCcFinder.find() }
            found = list; searching = false
            // A file that arrived while the user was in this setup is surely the one: take it.
            val fresh = list.firstOrNull { it.modified >= startedAt - 60_000 }
            if (auto && failed == null && fresh != null) import(Uri.fromFile(fresh.file))
        }
    }
    fun check() {
        access = DictCcFinder.hasAccess(context)
        if (access && !searching) scan(auto = true)
        copied = clipboardLink(context)
        val link = copied
        if (link != null && link != triedLink && found.isNullOrEmpty()) {
            tried(link)
            app.scope.launch { app.dictionary.downloadAndImport(link, null, null, null) }
        }
    }

    val pick = rememberLauncherForActivityResult(OpenInDownloads()) { uri -> if (uri != null) import(uri) }
    val allFilesAccess = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { check() }
    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { check() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { check() }

    StepHeader(3, "Bring the file into Linguo")
    Why(
        if (access) "Linguo turns dict.cc's file into an offline dictionary. It looks in your Downloads folder for it."
        else "Linguo turns dict.cc's file into an offline dictionary. To find the file in Downloads by itself, Android asks you to allow file access once.",
    )
    Text(
        "No need to unzip: Linguo reads the .zip file just as dict.cc sends it (an unzipped .txt works too).",
        fontWeight = FontWeight.SemiBold,
    )
    if (failed != null) ErrorBox(failed)

    val list = found
    when {
        !access -> Primary("Allow access and find the file") {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))
                try { allFilesAccess.launch(intent) } catch (e: Exception) { allFilesAccess.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
            } else storagePermission.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        !list.isNullOrEmpty() -> {
            Text(if (list.size == 1) "Found a dict.cc file on your phone:" else "Found ${list.size} dict.cc files (newest first):", fontWeight = FontWeight.SemiBold)
            list.forEach { f -> FoundRow(f) { import(Uri.fromFile(f.file)) } }
        }
        else -> {
            Panel {
                Text(if (searching) "Looking in Downloads…" else "No dict.cc file in Downloads yet.", fontWeight = FontWeight.SemiBold)
                Text(
                    "Tap the download link in dict.cc's email, then come back. Linguo looks again by itself.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            OutlinedButton(onClick = { scan(auto = true) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(14.dp)) {
                Text("Look again")
            }
        }
    }
    val link = copied
    if (link != null) {
        TextButton(onClick = { tried(link); app.scope.launch { app.dictionary.downloadAndImport(link, null, null, null) } }) {
            Text("Download from the link you copied")
        }
        if (failed != null) TextButton(onClick = { openUrl(context, link) }) { Text("Open the link in my browser instead") }
    }
    TextButton(onClick = { pick.launch(arrayOf("*/*")) }) { Text("Pick the file myself") }
}

@Composable
private fun Progress(state: ImportState) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        StepHeader(4, "Set up the dictionary")
        when (state) {
            is ImportState.Downloading -> {
                Text("Downloading the word list…", style = MaterialTheme.typography.titleLarge)
                if (state.progress != null) LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth(), trackColor = X.c.line)
                else LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), trackColor = X.c.line)
                Text("%.1f MB".format(state.bytes / 1_048_576.0), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            is ImportState.Running -> {
                Text("Setting up your dictionary…", style = MaterialTheme.typography.titleLarge)
                LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth(), trackColor = X.c.line)
                Text("%,d entries".format(state.entries), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            is ImportState.Done -> {
                Text("All set: %,d entries.".format(state.entries), style = MaterialTheme.typography.titleLarge, color = X.c.good)
                Text("Type your first word!")
            }
            else -> {}
        }
        if (state !is ImportState.Done) Text("Keep Linguo open. This takes a minute or two.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ErrorBox(message: String) {
    androidx.compose.foundation.text.selection.SelectionContainer {
        Text(
            message,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(12.dp)).padding(12.dp),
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
                Text("%.1f MB · %s".format(f.size / 1_048_576.0, date), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Button(onClick = onUse, shape = RoundedCornerShape(12.dp)) { Text("Use this") }
        }
    }
}

