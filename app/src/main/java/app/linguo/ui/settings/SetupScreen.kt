package app.linguo.ui.settings

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.Settings
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.compose.ui.viewinterop.AndroidView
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

private enum class Step { INTRO, FORM, EMAIL, LINK }

/** Pulls a dict.cc download link out of text such as the clipboard. */
fun dictCcLink(text: String?): String? =
    text?.let { Regex("https?://\\S*dict\\.cc/\\S+").find(it)?.value?.trimEnd('.', ',', ')', '>', '"') }
        ?.takeUnless { it.contains("translation_file_request") }

/**
 * First start (and re-import): a guided setup that gets the user's dict.cc word list
 * without file handling. The dict.cc form and the download open inside Linguo; the only
 * step outside is reading dict.cc's email, which their terms require.
 */
@Composable
fun ImportScreen(app: LinguoApp, firstRun: Boolean, onDone: () -> Unit) {
    val state by app.dictionary.importState.collectAsStateWithLifecycle()
    var step by rememberSaveable { mutableStateOf(Step.INTRO) }
    var link by rememberSaveable { mutableStateOf<String?>(null) }
    val context = LocalContext.current

    LaunchedEffect(state) {
        if (state is ImportState.Done && !firstRun) { app.dictionary.resetImportState(); onDone() }
        if (state is ImportState.Failed && step == Step.LINK) step = Step.EMAIL
    }

    // Coming back from the email app: pick up a copied link, or a file the browser downloaded.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (step == Step.EMAIL && state !is ImportState.Running && state !is ImportState.Downloading) {
            clipboardLink(context)?.let { link = it; step = Step.LINK }
        }
    }

    val busy = state is ImportState.Running || state is ImportState.Downloading || state is ImportState.Done
    if (busy) { Progress(state); return }

    when (step) {
        Step.INTRO -> Intro(firstRun, start = { step = Step.FORM }, back = onDone, app = app, failed = (state as? ImportState.Failed)?.message)
        Step.FORM -> {
            BackHandler { step = Step.INTRO }
            Browser(
                app = app,
                url = DICTCC_REQUEST_URL,
                banner = "Step 1 of 3 · Type your email, choose \"EN -> DE\", tick both boxes and send the form.",
                bottomLabel = "I sent the form",
                onBottom = { step = Step.EMAIL },
                back = { step = Step.INTRO },
            )
        }
        Step.EMAIL -> {
            BackHandler { step = Step.FORM }
            EmailStep(
                app = app,
                failed = (state as? ImportState.Failed)?.message,
                back = { step = Step.FORM },
                useLink = { link = it; step = Step.LINK },
            )
        }
        Step.LINK -> {
            BackHandler { step = Step.EMAIL }
            Browser(
                app = app,
                url = link ?: DICTCC_REQUEST_URL,
                banner = "Step 3 of 3 · Tap the download link for the word list. Linguo takes it from there.",
                bottomLabel = null,
                onBottom = {},
                back = { step = Step.EMAIL },
            )
        }
    }
}

private fun clipboardLink(context: Context): String? = try {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    dictCcLink(cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString())
} catch (e: Exception) { null }

@Composable
private fun Intro(firstRun: Boolean, start: () -> Unit, back: () -> Unit, app: LinguoApp, failed: String?) {
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (!firstRun) IconButton(onClick = back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
        Text(if (firstRun) "Welcome to Linguo" else "Update the dictionary", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
        if (failed != null) ErrorBox(failed)
        Text("Linguo needs dict.cc's free English–German word list once. After that everything works offline.", fontSize = 17.sp)
        Panel {
            Step(1, "Fill in dict.cc's short form, right here in Linguo.")
            Step(2, "dict.cc emails you a link. Copy it and come back.")
            Step(3, "Linguo downloads the list and sets everything up.")
        }
        Text("About 2 minutes. dict.cc only gives the list out this way, so it can't happen without the email.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = start, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = RoundedCornerShape(14.dp)) {
            Text("Start", fontSize = 17.sp)
        }
        HaveFile(app)
    }
}

@Composable
private fun EmailStep(app: LinguoApp, failed: String?, back: () -> Unit, useLink: (String) -> Unit) {
    val context = LocalContext.current
    var noLink by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        IconButton(onClick = back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
        Text("Step 2 of 3", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text("Check your email", style = MaterialTheme.typography.headlineMedium)
        Panel {
            Step(1, "Open the email from dict.cc (it can take a few minutes; check spam too).")
            Step(2, "Press and hold the download link, then tap \"Copy link\".")
            Step(3, "Come back to Linguo. It notices the link and continues by itself.")
        }
        if (failed != null) ErrorBox(failed)
        Button(
            onClick = {
                val intent = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_EMAIL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try { context.startActivity(intent) } catch (e: Exception) { }
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            shape = RoundedCornerShape(14.dp),
        ) { Text("Open my email app", fontSize = 17.sp) }
        OutlinedButton(
            onClick = { clipboardLink(context)?.let(useLink) ?: run { noLink = true } },
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            shape = RoundedCornerShape(14.dp),
        ) { Text("I copied the link") }
        if (noLink) Text("No dict.cc link on the clipboard yet. Copy the link in the email, then tap again.", color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
        Text("Tapped the link instead and it downloaded? That works too:", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HaveFile(app)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun Browser(app: LinguoApp, url: String, banner: String, bottomLabel: String?, onBottom: () -> Unit, back: () -> Unit) {
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.background(X.c.amberSoft).fillMaxWidth().padding(end = 12.dp)) {
            IconButton(onClick = back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
            Text(banner, color = MaterialTheme.colorScheme.onSecondaryContainer, fontSize = 14.sp, modifier = Modifier.padding(vertical = 10.dp))
        }
        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView, url: String?) {
                            // Pre-select the English–German list on dict.cc's form.
                            view.evaluateJavascript(
                                """
                                (function(){
                                  document.querySelectorAll('select option').forEach(function(o){
                                    if (/EN\s*->\s*DE/.test(o.text)) { o.selected = true; o.parentElement.dispatchEvent(new Event('change')); }
                                  });
                                })();
                                """.trimIndent(), null,
                            )
                        }
                    }
                    setDownloadListener { dlUrl, userAgent, contentDisposition, mimeType, _ ->
                        app.scope.launch { app.dictionary.downloadAndImport(dlUrl, userAgent, contentDisposition, mimeType) }
                    }
                    loadUrl(url)
                }
            },
        )
        if (bottomLabel != null) {
            Button(
                onClick = onBottom,
                modifier = Modifier.fillMaxWidth().padding(12.dp).heightIn(min = 52.dp),
                shape = RoundedCornerShape(14.dp),
            ) { Text(bottomLabel, fontSize = 16.sp) }
        }
    }
}

@Composable
private fun Progress(state: ImportState) {
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
    ) {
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

/** Opens the system file picker in the Download folder. */
private class OpenInDownloads : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(
            DocumentsContract.EXTRA_INITIAL_URI,
            Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload"),
        )
}

/** "I already have the file": finds it in Download/Documents by itself, or lets the user pick it. */
@Composable
private fun HaveFile(app: LinguoApp) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var found by remember { mutableStateOf<List<FoundFile>?>(null) }
    var searching by remember { mutableStateOf(false) }

    fun scan() {
        searching = true
        scope.launch { found = withContext(Dispatchers.IO) { DictCcFinder.find() }; searching = false }
    }
    fun import(uri: Uri) { app.scope.launch { app.dictionary.import(uri) } }

    val pick = rememberLauncherForActivityResult(OpenInDownloads()) { uri -> if (uri != null) import(uri) }
    val allFilesAccess = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (DictCcFinder.hasAccess(context)) scan()
    }
    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) scan() }
    LaunchedEffect(Unit) { if (DictCcFinder.hasAccess(context)) scan() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (DictCcFinder.hasAccess(context) && !searching) scan() }

    val list = found
    if (!list.isNullOrEmpty()) {
        Text(if (list.size == 1) "Found a dict.cc file on your phone:" else "Found ${list.size} dict.cc files (newest first):", fontWeight = FontWeight.SemiBold)
        list.forEach { f -> FoundRow(f) { import(Uri.fromFile(f.file)) } }
    }
    TextButton(onClick = {
        when {
            DictCcFinder.hasAccess(context) -> scan()
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))
                try { allFilesAccess.launch(intent) } catch (e: Exception) { allFilesAccess.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
            }
            else -> storagePermission.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }) { Text(if (searching) "Looking…" else "I already downloaded the file: find it") }
    if (list != null && list.isEmpty()) Text("No dict.cc file in Download or Documents yet.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    TextButton(onClick = { pick.launch(arrayOf("*/*")) }) { Text("Pick the file myself") }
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

@Composable
private fun Step(n: Int, text: String) {
    Row(Modifier.padding(vertical = 6.dp)) {
        Text("$n", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(end = 12.dp))
        Text(text)
    }
}

