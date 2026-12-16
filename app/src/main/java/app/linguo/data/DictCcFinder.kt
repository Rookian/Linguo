package app.linguo.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

/** A dict.cc word list found on the phone. */
data class FoundFile(val file: File, val size: Long, val modified: Long)

/**
 * Looks for the user's dict.cc download in the usual folders (Download, Documents),
 * so they don't have to browse for it. Needs file access, which a sideloaded personal
 * app may ask for ("All files access" on Android 11+, storage permission before).
 */
object DictCcFinder {
    fun hasAccess(context: Context): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
        else context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    } catch (e: Exception) { false }

    fun defaultRoots(): List<File> = listOf(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
    )

    /** dict.cc files under [roots] (two folder levels deep), newest first. */
    fun find(roots: List<File> = defaultRoots()): List<FoundFile> {
        val out = mutableListOf<FoundFile>()
        fun walk(dir: File, depth: Int) {
            val children = dir.listFiles() ?: return
            for (f in children) {
                if (f.isDirectory) { if (depth < 2 && !f.name.startsWith(".")) walk(f, depth + 1); continue }
                val name = f.name.lowercase()
                if (!(name.endsWith(".txt") || name.endsWith(".zip"))) continue
                if (f.length() < MIN_SIZE) continue
                if (isDictCc(f)) out += FoundFile(f, f.length(), f.lastModified())
            }
        }
        roots.forEach { if (it.isDirectory) walk(it, 0) }
        return out.distinctBy { it.file.canonicalPath }.sortedByDescending { it.modified }
    }

    fun isDictCc(f: File): Boolean = try {
        f.inputStream().buffered().use { input ->
            if (f.name.lowercase().endsWith(".zip")) {
                val zip = ZipInputStream(input)
                var ok = false
                while (!ok) {
                    val e = zip.nextEntry ?: break
                    if (!e.isDirectory && e.name.lowercase().endsWith(".txt")) ok = looksLikeDictCc(zip)
                }
                ok
            } else looksLikeDictCc(input)
        }
    } catch (e: Exception) { false }

    /** dict.cc lists start with "#" comment lines naming dict.cc, then tab-separated pairs. */
    private fun looksLikeDictCc(input: InputStream): Boolean {
        val buf = ByteArray(16 * 1024)
        var n = 0
        while (n < buf.size) { val r = input.read(buf, n, buf.size - n); if (r <= 0) break; n += r }
        val head = String(buf, 0, n, Charsets.UTF_8)
        val lines = head.lineSequence().take(40).toList()
        val mentionsDictCc = lines.take(10).any { it.startsWith("#") && it.contains("dict.cc", ignoreCase = true) }
        val tabbed = lines.count { !it.startsWith("#") && it.count { c -> c == '\t' } >= 1 }
        return mentionsDictCc && tabbed >= 3
    }

    private const val MIN_SIZE = 1_000L
}
