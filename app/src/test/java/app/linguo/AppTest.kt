package app.linguo

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import app.linguo.core.Lang
import app.linguo.core.Period
import app.linguo.core.Rating
import app.linguo.data.groupSensesIntoContexts
import app.linguo.data.ImportState
import app.linguo.data.ReviewMode
import app.linguo.ui.LinguoNav
import app.linguo.ui.settings.DICTCC_REQUEST_URL
import app.linguo.ui.settings.dictCcLink
import app.linguo.data.DictCcFinder
import app.linguo.ui.review.ReviewScreen
import app.linguo.ui.settings.SettingsScreen
import app.linguo.ui.stats.StatsScreen
import app.linguo.ui.words.WordsScreen
import app.linguo.ui.theme.LinguoTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A small file in dict.cc's download format, padded with filler so it passes the size check. */
internal val SAMPLE = buildString {
    appendLine("# English-German vocabulary database\tcompiled by dict.cc")
    appendLine("# Date and time\t2026-12-01")
    appendLine("bank [of a river]\tUfer {n}\tnoun\t[geogr.]")
    appendLine("bank\tBank {f}\tnoun\t[fin.]")
    appendLine("bank [bench]\tBank {f}\tnoun\t")
    appendLine("bank [of lights]\tReihe {f}\tnoun\t[electr.]")
    appendLine("to bank sth.\tetw. auf die Bank bringen\tverb\t[fin.]")
    appendLine("over\tüber\tprep\t")
    appendLine("street\tStraße {f}\tnoun\t[transp.]")
    appendLine("to go\tgehen\tverb\t")
    appendLine("house\tHaus {n}\tnoun\t")
    appendLine("to sustain sth.\tetw. aufrechterhalten\tverb\t")
    appendLine("to sustain sth. [injury]\tetw. erleiden\tverb\t[med.]")
    for (i in 0 until 600) appendLine("filler$i\tFüllwort$i {n}\tnoun\t")
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DataFlowTest {
    private val app: LinguoApp get() = ApplicationProvider.getApplicationContext()

    private suspend fun importSample() {
        val f = File(app.cacheDir, "dict.txt").apply { writeText(SAMPLE) }
        app.dictionary.import(Uri.fromFile(f))
    }

    @Test
    fun importSearchSaveReviewStats() = runBlocking {
        val f = File(app.cacheDir, "dict.txt").apply { writeText(SAMPLE) }
        app.dictionary.import(Uri.fromFile(f))
        val st = app.dictionary.importState.value
        assertTrue(st.toString(), st is ImportState.Done)

        val en = app.dictionary.search("bank", null)
        assertEquals(Lang.EN, en.dir)
        assertEquals("bank", en.suggestions.first().key)

        assertEquals(Lang.DE, app.dictionary.search("Ufer", null).dir)
        assertEquals("über", app.dictionary.search("ueber", null).suggestions.first().headword)
        assertEquals("Straße", app.dictionary.search("strasse", null).suggestions.first().headword)
        val went = app.dictionary.search("went", null)
        assertTrue(went.didYouMean); assertEquals("go", went.suggestions.first().key)
        val typo = app.dictionary.search("houze", null)
        assertEquals("house", typo.suggestions.first().key)

        val rows = app.dictionary.entries("bank", Lang.EN)
        assertTrue(rows.size >= 4)
        val word = app.repo.recordLookup("bank", "bank", Lang.EN, "bank")
        app.repo.chooseSense(word.id, rows.first { it.de.startsWith("Ufer") })

        val queue = app.repo.sessionQueue(null)
        assertEquals(1, queue.size) // production card waits until tomorrow
        app.repo.answer(queue[0], Rating.GOOD, 4000)

        val stats = app.repo.stats(Period.MONTH)
        assertEquals(1, stats.reviewsInPeriod)
        assertEquals(1, stats.countLearning)
        assertTrue(app.repo.exportCsv().contains("Ufer"))

        // looking it up again counts and brings the card back today
        val again = app.repo.recordLookup("bank", "bank", Lang.EN, "bank")
        assertEquals(2, again.lookupCount)
        assertEquals(1, app.repo.sessionQueue(null).size)
    }

    @Test
    fun findsDictCcFilesInFolders() {
        val root = File(app.cacheDir, "Download").apply { mkdirs() }
        File(root, "my-dict.txt").writeText(SAMPLE)
        File(root, "sub").mkdirs()
        ZipOutputStream(File(root, "sub/7a3f9b.zip").outputStream()).use { z ->
            z.putNextEntry(ZipEntry("dict.txt")); z.write(SAMPLE.toByteArray()); z.closeEntry()
        }
        File(root, "notes.txt").writeText("just some notes\n".repeat(2000))
        val found = app.linguoFind(root)
        assertEquals(listOf("7a3f9b.zip", "my-dict.txt"), found.map { it.file.name }.sorted())
    }

    @Test
    fun meaningsPickedInOneLookupAreOneCard() = runBlocking {
        importSample()
        val rows = app.dictionary.entries("sustain", Lang.EN)
        val w = app.repo.recordLookup("sustain", "sustain", Lang.EN, "sustain")
        val (_, ctx) = app.repo.chooseSense(w.id, rows[0])
        app.repo.chooseSense(w.id, rows[1], ctx)
        val queue = app.repo.sessionQueue(null)
        assertEquals(1, queue.size)
        assertEquals(2, app.repo.sensesInContextNow(ctx).size)

        // a later lookup picking an already learned meaning reuses that card
        val (_, again) = app.repo.chooseSense(w.id, rows[1])
        assertEquals(ctx, again)
        assertEquals(1, app.repo.sessionQueue(null).size)

        // removing the card-holding meaning keeps the card on the other one
        app.repo.removeSense(app.repo.sensesInContextNow(ctx).first().id)
        assertEquals(1, app.repo.sessionQueue(null).size)
    }

    @Test
    fun startupUpdateMergesOldPerMeaningCards() = runBlocking {
        importSample()
        val rows = app.dictionary.entries("sustain", Lang.EN)
        val w = app.repo.recordLookup("sustain", "sustain", Lang.EN, "sustain")
        // the old model: each meaning its own context-less sense with two cards
        val sql = app.repo.db.openHelper.writableDatabase
        app.repo.chooseSense(w.id, rows[0]); app.repo.chooseSense(w.id, rows[1], null)
        sql.execSQL("UPDATE senses SET context_id = NULL")
        sql.execSQL("DELETE FROM contexts")
        val q = app.repo.sessionQueue(null)
        app.repo.answer(q[0], Rating.GOOD, 1000)
        app.repo.answer(q[1], Rating.AGAIN, 1000)
        sql.query("SELECT COUNT(*) FROM cards WHERE kind = 0").use { it.moveToFirst(); assertEquals(2, it.getInt(0)) }

        groupSensesIntoContexts(sql)

        sql.query("SELECT COUNT(*) FROM cards WHERE kind = 0").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
        sql.query("SELECT COUNT(*) FROM reviews").use { it.moveToFirst(); assertEquals(2, it.getInt(0)) }
        sql.query("SELECT COUNT(DISTINCT card_id) FROM reviews").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
        sql.query("SELECT COUNT(*) FROM contexts").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
    }

    @Test
    fun recognisesDictCcLinks() {
        assertEquals("https://www1.dict.cc/download/abc123/", dictCcLink("Hi, here: https://www1.dict.cc/download/abc123/ Thanks."))
        assertEquals(null, dictCcLink("https://example.com/file.zip"))
        assertEquals(null, dictCcLink(DICTCC_REQUEST_URL))
    }

    @Test
    fun importsGzipAndFindsItWithoutUnpacking() = runBlocking {
        val root = File(app.cacheDir, "gz").apply { mkdirs() }
        val f = File(root, "dictcc.txt.gz")
        java.util.zip.GZIPOutputStream(f.outputStream()).use { it.write(SAMPLE.toByteArray()) }
        assertEquals(listOf("dictcc.txt.gz"), app.linguoFind(root).map { it.file.name })
        app.dictionary.import(Uri.fromFile(f))
        assertTrue(app.dictionary.importState.value.toString(), app.dictionary.importState.value is ImportState.Done)
    }

    @Test
    fun importsZip() = runBlocking {
        val f = File(app.cacheDir, "dict.zip")
        ZipOutputStream(f.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("readme.html")); z.write("hi".toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("cc-dict.txt")); z.write(SAMPLE.toByteArray()); z.closeEntry()
        }
        app.dictionary.import(Uri.fromFile(f))
        assertTrue(app.dictionary.importState.value is ImportState.Done)
        assertTrue(app.dictionary.entryCount() > 300)
    }
}

private fun LinguoApp.linguoFind(root: File) = DictCcFinder.find(listOf(root))

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ScreensTest {
    @get:Rule val rule = createComposeRule()
    private val app: LinguoApp get() = ApplicationProvider.getApplicationContext()

    private fun importSample() = runBlocking {
        val f = File(app.cacheDir, "dict.txt").apply { writeText(SAMPLE) }
        app.dictionary.import(Uri.fromFile(f))
    }

    private fun saveBank() = runBlocking {
        val rows = app.dictionary.entries("bank", Lang.EN)
        val w = app.repo.recordLookup("bank", "bank", Lang.EN, "bank")
        app.repo.chooseSense(w.id, rows.first { it.de.startsWith("Ufer") })
        app.repo.setNote(w.id, "We sat on the bank of the river.")
        app.repo.recordLookup("sustain", "sustain", Lang.EN, "sustain") // left without a meaning
    }

    private fun ComposeContentTestRule.waitForText(text: String, timeout: Long = 10_000) {
        waitUntil(timeout) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun firstRunAsksForTheDictCcFile() {
        rule.setContent { LinguoTheme { LinguoNav(app, null) {} } }
        rule.waitForText("Welcome to Linguo")
        rule.waitForText("Step 1 of 4")
        rule.onNodeWithText("Open dict.cc form").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForText("I sent the form")
        rule.onNodeWithText("I sent the form").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForText("I downloaded it: next step")
        rule.onNodeWithText("I downloaded it: next step").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForText("Bring the file into Linguo")
        rule.waitForText("Pick the file myself")
    }

    @Test
    fun lookUpAndPickMeaning() {
        importSample()
        rule.setContent { LinguoTheme { LinguoNav(app, null) {} } }
        rule.waitForText("Type a word")
        rule.onNode(hasSetTextAction()).performTextInput("bank")
        rule.waitForText("Ufer")
        // the suggestion row (its preview lists the translations), not the text field
        rule.onAllNodesWithText("Ufer", substring = true).onFirst().performClick()
        rule.waitForText("Tap the meaning you meant")
        // first (most likely) meaning; the rest may be below the small test window
        rule.waitForText("finance")
        rule.onAllNodesWithText("finance", substring = true).onFirst().performClick()
        rule.waitForText("Saved as a card")
    }

    @Test
    fun homeShowsDueCardsAndUnchosenWords() {
        importSample(); saveBank()
        rule.setContent { LinguoTheme { LinguoNav(app, null) {} } }
        rule.waitForText("1 card due")
        rule.waitForText("1 word still needs a meaning chosen")
        rule.waitForText("Recent lookups")
    }

    @Test
    fun reviewSession() {
        importSample(); saveBank()
        app.prefs.setReviewMode(ReviewMode.RECALL)
        rule.setContent { LinguoTheme { ReviewScreen(app) {} } }
        rule.waitForText("Show answer")
        rule.waitForText("What is it in German, in this context?")
        rule.onNodeWithText("Show answer").performClick()
        rule.waitForText("How well did you know it?")
        rule.onNodeWithText("Good").performClick()
        rule.waitForText("Session done")
    }

    @Test
    fun quizReviewGradesTheTappedAnswer() {
        importSample(); saveBank()
        app.prefs.setReviewMode(ReviewMode.QUIZ)
        rule.setContent { LinguoTheme { ReviewScreen(app) {} } }
        rule.waitForText("Which German word fits this context?")
        rule.onNodeWithText("das Ufer").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForText("Session done")
        runBlocking { assertEquals(1, app.repo.stats(Period.MONTH).reviewsInPeriod) }
    }

    @Test
    fun removingTheDictionaryRestartsSetupAndKeepsWords() {
        importSample(); saveBank()
        app.dictionary.remove()
        rule.setContent { LinguoTheme { LinguoNav(app, null) {} } }
        rule.waitForText("Step 1 of 4")
        runBlocking { assertEquals(1, app.repo.sessionQueue(null).size) }
    }

    @Test
    fun wordsListOffersMeaningsForUnchosenWord() {
        importSample(); saveBank()
        rule.setContent { LinguoTheme { WordsScreen(app, null, openWord = {}, openLookup = { _, _ -> }) } }
        rule.waitForText("was saved without a meaning")
        rule.waitForText("aufrechterhalten")
        rule.onAllNodesWithText("aufrechterhalten", substring = true).onFirst().performClick()
        rule.waitUntil(10_000) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            rule.onAllNodesWithText("was saved without a meaning", substring = true).fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun statsAndWordDetailRender() {
        importSample(); saveBank()
        rule.setContent { LinguoTheme { StatsScreen(app) {} } }
        rule.waitForText("Words known")
        rule.waitForText("From looked up to learned")
        rule.waitForText("Cards due, next 7 days")
    }

    @Test
    fun settingsRender() {
        importSample()
        rule.setContent { LinguoTheme { SettingsScreen(app, onBack = {}, reimport = {}) } }
        rule.waitForText("Target retention: 90%")
        rule.waitForText("entries from your dict.cc file")
    }
}
