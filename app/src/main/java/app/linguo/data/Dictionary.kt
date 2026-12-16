package app.linguo.data

import android.content.ContentResolver
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.OpenableColumns
import app.linguo.core.DictCc
import app.linguo.core.DictEntry
import app.linguo.core.Lang
import app.linguo.core.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.util.zip.ZipInputStream

/** A dictionary row as shown in the app. */
data class DictRow(
    val id: Long,
    val en: String,
    val de: String,
    val gender: String?,
    val wordClass: String,
    val subjects: String,
) {
    fun source(dir: Lang) = if (dir == Lang.EN) en else de
    fun target(dir: Lang) = if (dir == Lang.EN) de else en
}

/** One headword in the live result list, with a preview of its first translations. */
data class Suggestion(val key: String, val dir: Lang, val headword: String, val preview: String, val gender: String?)

data class SearchResult(
    val dir: Lang,
    val suggestions: List<Suggestion>,
    val autoDetected: Boolean,
    val didYouMean: Boolean = false,   // results come from typo or inflection matching
)

sealed interface ImportState {
    data object Idle : ImportState
    data class Downloading(val progress: Float?, val bytes: Long) : ImportState
    data class Running(val progress: Float, val entries: Int) : ImportState
    data class Done(val entries: Int) : ImportState
    data class Failed(val message: String) : ImportState
}

/**
 * The offline dictionary: a read-only SQLite file built on the phone from the user's
 * own dict.cc download. Kept apart from the user's data so a re-import never touches it.
 */
class Dictionary(private val context: Context) {
    private val file: File get() = context.getDatabasePath(DB_NAME)
    private var db: SQLiteDatabase? = null

    private val _state = MutableStateFlow<ImportState>(ImportState.Idle)
    val importState: StateFlow<ImportState> = _state.asStateFlow()

    private val _ready = MutableStateFlow(file.exists())
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    @Synchronized
    private fun open(): SQLiteDatabase? {
        db?.let { return it }
        if (!file.exists()) return null
        return SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).also { db = it }
    }

    /** Deletes the dictionary (not the user's words or cards), so setup runs again. */
    fun remove() {
        synchronized(this) { db?.close(); db = null; file.delete() }
        _state.value = ImportState.Idle
        _ready.value = false
    }

    fun entryCount(): Int = open()?.let { d ->
        d.rawQuery("SELECT value FROM meta WHERE key='count'", null).use { c -> if (c.moveToFirst()) c.getString(0).toIntOrNull() else null }
    } ?: 0

    // ---------- search ----------

    suspend fun search(query: String, forced: Lang?): SearchResult = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty() || open() == null) return@withContext SearchResult(forced ?: Lang.EN, emptyList(), false)
        val key = Text.fold(q)
        if (forced != null) {
            val list = suggestions(key, forced)
            return@withContext if (list.isNotEmpty()) SearchResult(forced, list, false)
            else fallback(q, key, forced)?.let { SearchResult(forced, it, false, true) } ?: SearchResult(forced, emptyList(), false)
        }
        val en = suggestions(key, Lang.EN)
        val de = suggestions(key, Lang.DE)
        val enExact = en.firstOrNull()?.key == key
        val deExact = de.firstOrNull()?.key == key
        val dir = when {
            Text.looksGerman(q) && de.isNotEmpty() -> Lang.DE
            enExact -> Lang.EN
            deExact -> Lang.DE
            en.isNotEmpty() -> Lang.EN
            de.isNotEmpty() -> Lang.DE
            else -> null
        }
        if (dir != null) return@withContext SearchResult(dir, if (dir == Lang.EN) en else de, true)
        val guess = if (Text.looksGerman(q)) Lang.DE else Lang.EN
        fallback(q, key, guess)?.let { return@withContext SearchResult(guess, it, true, true) }
        fallback(q, key, guess.other)?.let { return@withContext SearchResult(guess.other, it, true, true) }
        SearchResult(guess, emptyList(), true)
    }

    private fun col(dir: Lang) = if (dir == Lang.EN) "en_key" else "de_key"

    private fun suggestions(key: String, dir: Lang): List<Suggestion> {
        val d = open() ?: return emptyList()
        val keys = mutableListOf<String>()
        d.rawQuery(
            "SELECT DISTINCT ${col(dir)} FROM entry WHERE ${col(dir)} >= ? AND ${col(dir)} < ? ORDER BY ${col(dir)} LIMIT 300",
            arrayOf(key, key + "￿"),
        ).use { c -> while (c.moveToNext()) keys += c.getString(0) }
        val ranked = keys.sortedWith(compareBy({ it != key }, { it.count { ch -> ch == ' ' } }, { it.length }, { it })).take(MAX_SUGGESTIONS)
        return ranked.mapNotNull { preview(it, dir) }
    }

    private fun preview(key: String, dir: Lang): Suggestion? {
        val rows = entries(key, dir, limit = 4)
        if (rows.isEmpty()) return null
        val head = headword(rows, dir)
        val preview = rows.map { DictCc.bare(it.target(dir)) }.distinct().take(3).joinToString(", ")
        val gender = if (dir == Lang.EN) rows.first().gender else DictCc.genderOf(rows.first().de)
        return Suggestion(key, dir, head, preview, gender)
    }

    /** Base forms ("went" -> go) first, then close spellings ("recieve" -> receive). */
    private fun fallback(q: String, key: String, dir: Lang): List<Suggestion>? {
        val d = open() ?: return null
        val bases = Text.baseForms(q, dir).map { Text.fold(it) }.distinct()
        val baseHits = bases.mapNotNull { b -> if (hasKey(b, dir)) preview(b, dir) else null }
        if (baseHits.isNotEmpty()) return baseHits
        if (key.length < 3) return null
        val maxDist = if (key.length <= 5) 1 else 2
        val prefix = key.take(2)
        val candidates = mutableListOf<String>()
        d.rawQuery(
            "SELECT DISTINCT ${col(dir)} FROM entry WHERE ${col(dir)} >= ? AND ${col(dir)} < ? LIMIT 6000",
            arrayOf(prefix, prefix + "￿"),
        ).use { c -> while (c.moveToNext()) candidates += c.getString(0) }
        val close = candidates.asSequence()
            .filter { kotlin.math.abs(it.length - key.length) <= maxDist }
            .map { it to Text.levenshtein(it, key, maxDist) }
            .filter { it.second <= maxDist }
            .sortedWith(compareBy({ it.second }, { it.first.length }))
            .take(8).mapNotNull { preview(it.first, dir) }.toList()
        return close.ifEmpty { null }
    }

    private fun hasKey(key: String, dir: Lang): Boolean = open()?.rawQuery(
        "SELECT 1 FROM entry WHERE ${col(dir)} = ? LIMIT 1", arrayOf(key),
    )?.use { it.moveToFirst() } ?: false

    /** Random entries, same word class first: wrong answers for the quiz when a word has few other meanings. */
    fun randomEntries(wordClass: String, n: Int): List<DictRow> {
        val d = open() ?: return emptyList()
        val max = d.rawQuery("SELECT max(id) FROM entry", null).use { if (it.moveToFirst()) it.getLong(0) else 0L }
        if (max <= 0L) return emptyList()
        val ids = List(300) { kotlin.random.Random.nextLong(1, max + 1) }.distinct().joinToString(",")
        val out = mutableListOf<DictRow>()
        d.rawQuery("SELECT id, en, de, gender, wclass, subjects FROM entry WHERE id IN ($ids)", null).use { c ->
            while (c.moveToNext()) out += DictRow(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4) ?: "", c.getString(5) ?: "")
        }
        val short = out.filter { DictCc.bare(it.en).split(' ').size <= 3 && DictCc.bare(it.de).split(' ').size <= 3 }
        return (short.filter { it.wordClass == wordClass } + short).distinctBy { it.id }.take(n)
    }

    /** All meanings of a headword, most likely first. */
    fun entries(key: String, dir: Lang, limit: Int = 80): List<DictRow> {
        val d = open() ?: return emptyList()
        val out = mutableListOf<DictRow>()
        d.rawQuery(
            "SELECT id, en, de, gender, wclass, subjects FROM entry WHERE ${col(dir)} = ? ORDER BY rank, id LIMIT $limit",
            arrayOf(key),
        ).use { c ->
            while (c.moveToNext()) out += DictRow(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4) ?: "", c.getString(5) ?: "")
        }
        return out
    }

    suspend fun entriesAsync(key: String, dir: Lang, limit: Int = 80) = withContext(Dispatchers.IO) { entries(key, dir, limit) }

    /** The headword as written in the dictionary ("Ufer", not "ufer"), without "to" or annotations. */
    fun headword(rows: List<DictRow>, dir: Lang): String {
        val raw = rows.minByOrNull { DictCc.bare(it.source(dir)).length }?.source(dir) ?: return ""
        var s = DictCc.bare(raw).replace(Regex("\\([^)]*\\)"), " ").replace(Regex("\\s+"), " ").trim()
        if (dir == Lang.EN && s.startsWith("to ")) s = s.removePrefix("to ")
        return s
    }

    // ---------- import ----------

    /** Builds the dictionary from the user's dict.cc file (.txt or .zip). Safe to call again to update. */
    suspend fun import(uri: Uri) = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val total = sizeOf(resolver, uri)
        val tmp = context.getDatabasePath(TMP_NAME)
        tmp.parentFile?.mkdirs()
        tmp.delete()
        _state.value = ImportState.Running(0f, 0)
        try {
            var count = 0
            val raw = (if (uri.scheme == "file") File(uri.path ?: "").inputStream() else resolver.openInputStream(uri))
                ?: error("Could not open the file")
            val cs = CountingStream(raw)
            BufferedInputStream(cs, 1 shl 16).use { buffered ->
                val text: InputStream = openText(buffered)
                val reader = BufferedReader(InputStreamReader(text, Charsets.UTF_8), 1 shl 16)
                val sample = ArrayList<String>(3000)
                while (sample.size < 3000) { sample += reader.readLine() ?: break }
                val germanCol = DictCc.detectGermanColumn(sample.asSequence())
                val out = SQLiteDatabase.openOrCreateDatabase(tmp, null)
                out.use { db ->
                    db.rawQuery("PRAGMA journal_mode=OFF", null).use { it.moveToFirst() }
                    db.execSQL("PRAGMA synchronous=OFF")
                    db.execSQL("CREATE TABLE entry(id INTEGER PRIMARY KEY, en TEXT NOT NULL, de TEXT NOT NULL, en_key TEXT NOT NULL, de_key TEXT NOT NULL, gender TEXT, wclass TEXT, subjects TEXT, rank INTEGER NOT NULL)")
                    db.execSQL("CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT)")
                    val stmt = db.compileStatement("INSERT INTO entry(en, de, en_key, de_key, gender, wclass, subjects, rank) VALUES (?,?,?,?,?,?,?,?)")
                    fun insert(e: DictEntry) {
                        stmt.clearBindings()
                        stmt.bindString(1, e.en); stmt.bindString(2, e.de)
                        stmt.bindString(3, e.enKey); stmt.bindString(4, e.deKey)
                        if (e.gender != null) stmt.bindString(5, e.gender) else stmt.bindNull(5)
                        stmt.bindString(6, e.wordClass); stmt.bindString(7, e.subjects)
                        stmt.bindLong(8, e.rank.toLong())
                        stmt.executeInsert()
                        count++
                    }
                    var lastBatch = 0
                    db.beginTransaction()
                    try {
                        for (line in sample) DictCc.parse(line, germanCol)?.let(::insert)
                        while (true) {
                            val line = reader.readLine() ?: break
                            DictCc.parse(line, germanCol)?.let(::insert)
                            if (count - lastBatch >= 5000) {
                                lastBatch = count
                                db.setTransactionSuccessful(); db.endTransaction(); db.beginTransaction()
                                val p = if (total > 0) (cs.count.toFloat() / total).coerceIn(0f, 1f) * 0.85f else 0.4f
                                _state.value = ImportState.Running(p, count)
                            }
                        }
                        db.setTransactionSuccessful()
                    } finally {
                        db.endTransaction()
                    }
                    if (count < 100) error("This doesn't look like a dict.cc word list (found $count entries). Please pick the English–German .txt or .zip file from dict.cc.")
                    _state.value = ImportState.Running(0.88f, count)
                    db.execSQL("CREATE INDEX idx_en ON entry(en_key)")
                    _state.value = ImportState.Running(0.94f, count)
                    db.execSQL("CREATE INDEX idx_de ON entry(de_key)")
                    db.execSQL("INSERT INTO meta VALUES ('count', '$count'), ('imported_at', '${System.currentTimeMillis()}')")
                    db.execSQL("ANALYZE")
                }
            }
            synchronized(this@Dictionary) {
                db?.close(); db = null
                file.delete()
                if (!tmp.renameTo(file)) error("Could not save the dictionary")
            }
            _ready.value = true
            _state.value = ImportState.Done(count)
        } catch (t: Throwable) {
            tmp.delete()
            android.util.Log.e("Linguo", "import failed", t)
            val detail = if (t is IllegalStateException) t.message else "${t.javaClass.simpleName}: ${t.message}"
            _state.value = ImportState.Failed("The import didn't work. $detail")
        }
    }

    /**
     * Downloads the word list from the link dict.cc gives you (caught inside the in-app browser,
     * with its cookies), then imports it. No file handling for the user.
     */
    suspend fun downloadAndImport(url: String, userAgent: String?, contentDisposition: String?, mimeType: String?) = withContext(Dispatchers.IO) {
        val name = android.webkit.URLUtil.guessFileName(url, contentDisposition, mimeType)
        val dir = File(context.filesDir, "download").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val target = File(dir, if (name.endsWith(".zip", true) || name.endsWith(".txt", true)) name else "$name.zip")
        _state.value = ImportState.Downloading(null, 0)
        try {
            var conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            var redirects = 0
            while (true) {
                conn.instanceFollowRedirects = false
                android.webkit.CookieManager.getInstance().getCookie(conn.url.toString())?.let { conn.setRequestProperty("Cookie", it) }
                if (userAgent != null) conn.setRequestProperty("User-Agent", userAgent)
                conn.connectTimeout = 20_000; conn.readTimeout = 60_000
                val code = conn.responseCode
                if (code in 300..399 && redirects < 5) {
                    val next = java.net.URL(conn.url, conn.getHeaderField("Location"))
                    conn.disconnect(); conn = next.openConnection() as java.net.HttpURLConnection; redirects++
                    continue
                }
                if (code !in 200..299) error("dict.cc answered with error $code. Please try the link again.")
                break
            }
            val total = conn.contentLengthLong
            var done = 0L
            conn.inputStream.use { input ->
                target.outputStream().use { out ->
                    val buf = ByteArray(1 shl 16)
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n); done += n
                        _state.value = ImportState.Downloading(if (total > 0) done.toFloat() / total else null, done)
                    }
                }
            }
            conn.disconnect()
            if (!DictCcFinder.isDictCc(target)) {
                target.delete()
                error("That download isn't the dict.cc word list. Use the download link from dict.cc's email.")
            }
        } catch (t: Throwable) {
            target.delete()
            _state.value = ImportState.Failed(t.message ?: t.toString())
            return@withContext
        }
        import(Uri.fromFile(target))
        if (_state.value is ImportState.Done) target.delete()
    }

    fun resetImportState() { if (_state.value !is ImportState.Running) _state.value = ImportState.Idle }

    private fun openText(input: BufferedInputStream): InputStream {
        input.mark(4)
        val b0 = input.read(); val b1 = input.read()
        input.reset()
        if (b0 == 'P'.code && b1 == 'K'.code) {
            val zip = ZipInputStream(input)
            while (true) {
                val e = zip.nextEntry ?: error("The zip file has no .txt word list inside")
                if (!e.isDirectory && e.name.endsWith(".txt", ignoreCase = true)) return zip
            }
        }
        return input
    }

    private fun sizeOf(resolver: ContentResolver, uri: Uri): Long =
        if (uri.scheme == "file") File(uri.path ?: "").length() else resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
        } ?: -1L

    private class CountingStream(input: InputStream) : FilterInputStream(input) {
        @Volatile var count = 0L
        override fun read(): Int = super.read().also { if (it >= 0) count++ }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) count += it }
    }

    companion object {
        const val DB_NAME = "dictionary.db"
        const val TMP_NAME = "dictionary_tmp.db"
        const val MAX_SUGGESTIONS = 30
    }
}
