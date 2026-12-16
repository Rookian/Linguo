package app.linguo.ui.words

import app.linguo.core.KNOWN_DAYS
import app.linguo.core.Lang
import app.linguo.data.SenseText
import app.linguo.data.WordRow
import app.linguo.data.WordStatus
import app.linguo.ui.common.Status

fun statusOf(w: WordRow): Status = when {
    w.status == WordStatus.IGNORED -> Status.IGNORED
    w.status == WordStatus.UNCHOSEN || w.senseCount == 0 -> Status.NEEDS_MEANING
    (w.reps ?: 0) == 0 -> Status.NEW
    w.minState == 2 && (w.minDays ?: 0) > KNOWN_DAYS -> Status.KNOWN
    else -> Status.LEARNING
}

/** The hint of the first chosen meaning, e.g. "of a river". */
fun hintOf(w: WordRow): String {
    val en = w.firstEn ?: return ""
    val de = w.firstDe ?: return ""
    val dir = Lang.valueOf(w.dir)
    val h = SenseText.hint(en, de, "", dir)
    return if (w.senseCount > 1) listOf(h, "+${w.senseCount - 1} more").filter { it.isNotEmpty() }.joinToString(" · ") else h
}

/** Article (for German translations) and the translation of the first chosen meaning. */
fun translationOf(w: WordRow): Pair<String?, String>? {
    val en = w.firstEn ?: return null
    val de = w.firstDe ?: return null
    return if (Lang.valueOf(w.dir) == Lang.EN) w.firstGender to SenseText.word(de, Lang.DE) else null to SenseText.word(en, Lang.EN)
}
