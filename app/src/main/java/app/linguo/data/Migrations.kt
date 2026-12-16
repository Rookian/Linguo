package app.linguo.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * v1 -> v2: one card per lookup context instead of one card per meaning.
 * Meanings of a word picked in the same lookup become synonyms on one card;
 * their review history moves onto the card that is kept.
 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `contexts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `word_id` INTEGER NOT NULL, " +
                "`note` TEXT NOT NULL, `created_at` INTEGER NOT NULL, " +
                "FOREIGN KEY(`word_id`) REFERENCES `words`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_contexts_word_id` ON `contexts` (`word_id`)")
        db.execSQL("ALTER TABLE `senses` ADD COLUMN `context_id` INTEGER")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_senses_context_id` ON `senses` (`context_id`)")
        groupSensesIntoContexts(db)
    }
}

/** Groups senses without a context by the lookup they were picked in, and merges their cards. Safe to run again. */
fun groupSensesIntoContexts(db: SupportSQLiteDatabase) {
    data class S(val id: Long, val wordId: Long, val createdAt: Long)
    val senses = mutableListOf<S>()
    db.query("SELECT id, word_id, created_at FROM senses WHERE context_id IS NULL ORDER BY word_id, created_at, id").use { c ->
        while (c.moveToNext()) senses += S(c.getLong(0), c.getLong(1), c.getLong(2))
    }
    for ((wordId, list) in senses.groupBy { it.wordId }) {
        val lookups = mutableListOf<Long>()
        db.query("SELECT at FROM lookups WHERE word_id = ? ORDER BY at", arrayOf<Any>(wordId)).use { c -> while (c.moveToNext()) lookups += c.getLong(0) }
        var note = ""
        db.query("SELECT note FROM words WHERE id = ?", arrayOf<Any>(wordId)).use { c -> if (c.moveToFirst()) note = c.getString(0) ?: "" }
        // The lookup a sense was picked in: the last lookup at or before it was saved.
        val groups = list.groupBy { s -> lookups.lastOrNull { it <= s.createdAt } ?: 0L }
        for ((_, group) in groups) {
            val anchor = group.first()
            db.execSQL("INSERT INTO contexts (word_id, note, created_at) VALUES (?, ?, ?)", arrayOf<Any>(wordId, note, anchor.createdAt))
            var ctx = 0L
            db.query("SELECT last_insert_rowid()").use { c -> if (c.moveToFirst()) ctx = c.getLong(0) }
            for (s in group) db.execSQL("UPDATE senses SET context_id = ? WHERE id = ?", arrayOf<Any>(ctx, s.id))
            val ids = group.joinToString(",") { it.id.toString() }
            for (kind in 0..1) {
                val cards = mutableListOf<Pair<Long, Int>>()
                db.query("SELECT id, reps FROM cards WHERE kind = $kind AND sense_id IN ($ids) ORDER BY reps DESC, id").use { c ->
                    while (c.moveToNext()) cards += c.getLong(0) to c.getInt(1)
                }
                if (cards.isEmpty()) continue
                val keep = cards.first().first
                db.execSQL("UPDATE cards SET sense_id = ? WHERE id = ?", arrayOf<Any>(anchor.id, keep))
                for ((other, _) in cards.drop(1)) {
                    db.execSQL("UPDATE reviews SET card_id = ? WHERE card_id = ?", arrayOf<Any>(keep, other))
                    db.execSQL("DELETE FROM cards WHERE id = ?", arrayOf<Any>(other))
                }
            }
        }
    }
}
