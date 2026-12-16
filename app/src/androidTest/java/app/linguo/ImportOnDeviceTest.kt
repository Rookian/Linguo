package app.linguo

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.linguo.core.Lang
import app.linguo.data.DictCcFinder
import app.linguo.data.ImportState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** The dict.cc import on a real Android runtime (its own SQLite), with a file shaped like the real download. */
@RunWith(AndroidJUnit4::class)
class ImportOnDeviceTest {
    private val app: LinguoApp get() = ApplicationProvider.getApplicationContext()

    private fun writeSample(f: File) = f.bufferedWriter().use { w ->
        w.write("# DE-EN vocabulary database\tcompiled by dict.cc\n")
        w.write("# Date and time\t2026-12-01 01:00\n")
        w.write("# License\tTHIS FILE IS NOT TO BE USED FOR ANY PUBLIC SERVICE\n")
        w.write("#\n")
        w.write("Ufer {n}\tbank [of a river]\tnoun\t[geogr.]\n")
        w.write("Bank {f} [Geldinstitut]\tbank\tnoun\t[fin.]\n")
        w.write("etw. auf die Bank bringen\tto bank sth.\tverb\t[fin.]\n")
        w.write("über\tover\tprep\t\n")
        w.write("Straße {f}\tstreet\tnoun\t[transp.]\n")
        for (i in 0 until 60_000) w.write("Wort$i {n} [Kommentar]\t(some) word$i <abbr.>\tnoun\t[ling.] [comp.]\n")
    }

    @Test
    fun importsALargeDictCcFileAndSearches() = runBlocking {
        val f = File(app.getExternalFilesDir(null), "dict-de-en.txt").apply { parentFile?.mkdirs(); writeSample(this) }
        assertTrue("finder recognises the file", DictCcFinder.isDictCc(f))
        app.dictionary.import(Uri.fromFile(f))
        val st = app.dictionary.importState.value
        assertTrue(st.toString(), st is ImportState.Done)
        assertTrue(app.dictionary.entryCount() > 60_000)
        val r = app.dictionary.search("bank", null)
        assertEquals(Lang.EN, r.dir)
        assertTrue(r.suggestions.first().preview.contains("Ufer") || r.suggestions.first().preview.contains("Bank"))
        assertEquals("Straße", app.dictionary.search("strasse", null).suggestions.first().headword)
    }
}
