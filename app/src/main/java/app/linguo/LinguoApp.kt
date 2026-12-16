package app.linguo

import android.app.Application
import app.linguo.data.Dictionary
import app.linguo.data.Prefs
import app.linguo.data.Repository
import app.linguo.data.UserDb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Holds the app's long-lived objects (a tiny hand-made dependency container). */
class LinguoApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var dictionary: Dictionary
    lateinit var prefs: Prefs
    lateinit var repo: Repository
    lateinit var speaker: Speaker

    /** Cards for a focused "Practise these" session, handed from Stats to Review. */
    var practiseCardIds: List<Long>? = null

    /** A word just deleted on its detail page, so the Words list can offer Undo (PRD S8). */
    val justDeleted = kotlinx.coroutines.flow.MutableStateFlow<Pair<Long, String>?>(null)

    override fun onCreate() {
        super.onCreate()
        dictionary = Dictionary(this)
        prefs = Prefs(this)
        repo = Repository(UserDb.create(this), prefs)
        speaker = Speaker(this)
        scope.launch { repo.purgeDeleted() }
    }
}
