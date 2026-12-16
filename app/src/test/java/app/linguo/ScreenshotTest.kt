package app.linguo

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import android.graphics.Bitmap
import android.net.Uri
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasSetTextAction
import androidx.activity.ComponentActivity
import android.graphics.Canvas
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import app.linguo.core.Lang
import app.linguo.data.ReviewMode
import app.linguo.ui.LinguoNav
import app.linguo.ui.review.ReviewScreen
import app.linguo.ui.settings.SettingsScreen
import app.linguo.ui.stats.StatsScreen
import app.linguo.ui.words.WordDetailScreen
import app.linguo.ui.words.WordsScreen
import app.linguo.ui.theme.LinguoTheme
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/** Renders each screen to app/build/screens as PNG files so the UI can be reviewed without a phone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val app: LinguoApp get() = ApplicationProvider.getApplicationContext()

    private fun data(words: Boolean = true) = runBlocking {
        val f = File(app.cacheDir, "dict.txt").apply { writeText(SAMPLE) }
        app.dictionary.import(Uri.fromFile(f))
        if (!words) return@runBlocking
        val rows = app.dictionary.entries("bank", Lang.EN)
        val w = app.repo.recordLookup("bank", "bank", Lang.EN, "bank")
        val (_, ctx) = app.repo.chooseSense(w.id, rows.first { it.de.startsWith("Ufer") }, null, "We sat on the bank of the river.")
        rows.firstOrNull { it.de.startsWith("Uferböschung") }?.let { app.repo.chooseSense(w.id, it, ctx) }
        app.repo.recordLookup("sustain", "sustain", Lang.EN, "sustain")
    }

    private fun idle(ms: Long = 600) {
        repeat((ms / 50).toInt()) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50)) }
        rule.waitForIdle()
    }

    private fun waitFor(text: String) = rule.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun snap(name: String) {
        idle()
        val dir = File("build/screens").apply { mkdirs() }
        // captureToImage waits for a redraw that never comes under Robolectric, so draw the window ourselves
        val view = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bmp))
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun show(dark: Boolean = false, content: @Composable () -> Unit) {
        if (dark) RuntimeEnvironment.setQualifiers("+night")
        rule.setContent {
            LinguoTheme { androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() } }
        }
    }

    @Test fun s01_setup() {
        show { LinguoNav(app, null) {} }; waitFor("Welcome"); snap("01-setup-1")
        rule.onAllNodesWithText("Open dict.cc form").onFirst().performClick(); waitFor("I sent the form")
        rule.onAllNodesWithText("I sent the form").onFirst().performSemanticsAction(SemanticsActions.OnClick); waitFor("Open my email app"); snap("01-setup-2")
        rule.onAllNodesWithText("I downloaded it", substring = true).onFirst().performSemanticsAction(SemanticsActions.OnClick); waitFor("Bring the file"); snap("01-setup-3")
    }

    @Test fun s02_home() { data(); show { LinguoNav(app, null) {} }; waitFor("Recent lookups"); snap("02-home") }

    @Test fun s02_home_dark() { data(); show(dark = true) { LinguoNav(app, null) {} }; waitFor("Recent lookups"); snap("02-home-dark") }

    @Test fun s03_typing() {
        data(); show { LinguoNav(app, null) {} }; waitFor("Type a word")
        rule.onNode(hasSetTextAction()).performTextInput("ban"); waitFor("Ufer"); snap("03-typing")
    }

    @Test fun s04_lookup() {
        data(words = false); show { LinguoNav(app, null) {} }; waitFor("Type a word")
        rule.onNode(hasSetTextAction()).performTextInput("bank"); waitFor("Ufer")
        rule.onAllNodesWithText("Ufer", substring = true).onFirst().performClick()
        waitFor("Tap the meaning"); snap("04-lookup")
        rule.onAllNodesWithText("finance", substring = true).onFirst().performClick()
        waitFor("Saved as a card"); snap("05-lookup-picked")
    }

    @Test fun s06_quiz() {
        data(); app.prefs.setReviewMode(ReviewMode.QUIZ); show { ReviewScreen(app) {} }; waitFor("Which German"); snap("06-quiz")
        rule.onAllNodesWithText("die Bank").onFirst().performSemanticsAction(SemanticsActions.OnClick); waitFor("Continue"); snap("06-quiz-wrong")
    }

    @Test fun s06_review() {
        data(); app.prefs.setReviewMode(ReviewMode.RECALL); show { ReviewScreen(app) {} }; waitFor("Show answer"); snap("06-review")
        rule.onAllNodesWithText("Show answer").onFirst().performClick(); waitFor("How well"); snap("07-review-answer")
    }

    @Test fun s07_review_dark() {
        data(); app.prefs.setReviewMode(ReviewMode.RECALL); show(dark = true) { ReviewScreen(app) {} }; waitFor("Show answer")
        rule.onAllNodesWithText("Show answer").onFirst().performClick(); waitFor("How well"); snap("07-review-answer-dark")
    }

    @Test fun s08_words() { data(); show { WordsScreen(app, null, {}, { _, _ -> }) }; waitFor("bank"); snap("08-words") }

    @Test fun s09_detail() {
        data(); val id = runBlocking { app.repo.recordLookup("bank", "bank", Lang.EN, "bank").id }
        show { WordDetailScreen(app, id, {}, { _, _ -> }) }; waitFor("Cards"); snap("09-word-detail")
    }

    @Test fun s10_stats() { data(); show { StatsScreen(app) {} }; waitFor("Words known"); snap("10-stats") }

    @Test fun s11_settings() { data(false); show { SettingsScreen(app, {}, {}) }; waitFor("Target retention"); snap("11-settings") }
}
