package app.linguo.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

object WordStatus {
    const val UNCHOSEN = 0   // looked up, no meaning picked yet
    const val ACTIVE = 1     // at least one meaning picked -> cards
    const val IGNORED = 2    // "Don't learn this"
    const val DELETED = 3    // deleted, can still be undone for a few seconds
}

/** A looked-up headword. `dir` is the language of the headword: "EN" or "DE". */
@Entity(tableName = "words", indices = [Index(value = ["key", "dir"], unique = true)])
data class WordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val key: String,
    val dir: String,
    val headword: String,
    val status: Int = WordStatus.UNCHOSEN,
    val note: String = "",
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "lookup_count") val lookupCount: Int = 1,
    @ColumnInfo(name = "last_lookup_at") val lastLookupAt: Long,
    @ColumnInfo(name = "status_changed_at") val statusChangedAt: Long = 0,
)

/**
 * One lookup's context: the meanings picked together in one lookup are synonyms on one card
 * (and its reverse card). Looking the word up again for another meaning makes a new context.
 */
@Entity(
    tableName = "contexts",
    foreignKeys = [ForeignKey(entity = WordEntity::class, parentColumns = ["id"], childColumns = ["word_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("word_id")],
)
data class ContextEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "word_id") val wordId: Long,
    val note: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

/**
 * A chosen meaning: a copy of the dictionary text, so a dictionary update never breaks a card.
 * Cards hang off the first sense of a context (its "anchor"); the context's other senses are synonyms.
 */
@Entity(
    tableName = "senses",
    foreignKeys = [ForeignKey(entity = WordEntity::class, parentColumns = ["id"], childColumns = ["word_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("word_id"), Index("context_id")],
)
data class SenseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "word_id") val wordId: Long,
    @ColumnInfo(name = "dict_id") val dictId: Long?,
    val en: String,
    val de: String,
    val gender: String?,
    @ColumnInfo(name = "word_class") val wordClass: String,
    val subjects: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "context_id") val contextId: Long? = null,
)

object CardKind {
    const val RECOGNITION = 0  // English (+context) -> German
    const val PRODUCTION = 1   // German (+hint) -> English
}

@Entity(
    tableName = "cards",
    foreignKeys = [ForeignKey(entity = SenseEntity::class, parentColumns = ["id"], childColumns = ["sense_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("sense_id"), Index("due")],
)
data class CardEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "sense_id") val senseId: Long,
    val kind: Int,
    val state: Int = 0,
    val due: Long,
    val stability: Double = 0.0,
    val difficulty: Double = 0.0,
    @ColumnInfo(name = "scheduled_days") val scheduledDays: Int = 0,
    val reps: Int = 0,
    val lapses: Int = 0,
    @ColumnInfo(name = "last_review") val lastReview: Long? = null,
    @ColumnInfo(name = "available_at") val availableAt: Long,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

@Entity(tableName = "reviews", indices = [Index("card_id"), Index("reviewed_at")])
data class ReviewEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "card_id") val cardId: Long,
    val rating: Int,
    @ColumnInfo(name = "reviewed_at") val reviewedAt: Long,
    @ColumnInfo(name = "duration_ms") val durationMs: Long,
    @ColumnInfo(name = "scheduled_days") val scheduledDays: Int,
    @ColumnInfo(name = "state_before") val stateBefore: Int,
)

@Entity(tableName = "lookups", indices = [Index("at"), Index("word_id")])
data class LookupEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val query: String,
    @ColumnInfo(name = "word_id") val wordId: Long?,
    val at: Long,
)

/** A card with everything needed to show it. */
data class CardView(
    val cardId: Long,
    val kind: Int,
    val state: Int,
    val due: Long,
    val stability: Double,
    val difficulty: Double,
    val scheduledDays: Int,
    val reps: Int,
    val lapses: Int,
    val lastReview: Long?,
    val senseId: Long,
    val en: String,
    val de: String,
    val gender: String?,
    val wordClass: String,
    val subjects: String,
    val wordId: Long,
    val headword: String,
    val dir: String,
    val note: String,
    val contextId: Long?,
)

/** A word row for the Words list. */
data class WordRow(
    val id: Long,
    val key: String,
    val dir: String,
    val headword: String,
    val status: Int,
    val note: String,
    val createdAt: Long,
    val lookupCount: Int,
    val lastLookupAt: Long,
    val senseCount: Int,
    val firstEn: String?,
    val firstDe: String?,
    val firstGender: String?,
    val reps: Int?,
    val minDays: Int?,
    val minState: Int?,
)

@Dao
interface UserDao {
    // words
    @Query("SELECT * FROM words WHERE `key` = :key AND dir = :dir")
    suspend fun word(key: String, dir: String): WordEntity?

    @Query("SELECT * FROM words WHERE id = :id")
    suspend fun wordById(id: Long): WordEntity?

    @Query("SELECT * FROM words WHERE id = :id")
    fun observeWord(id: Long): Flow<WordEntity?>

    @Insert suspend fun insertWord(w: WordEntity): Long
    @Update suspend fun updateWord(w: WordEntity)

    @Query("UPDATE words SET status = :status, status_changed_at = :at WHERE id = :id")
    suspend fun setWordStatus(id: Long, status: Int, at: Long)

    @Query("UPDATE words SET note = :note WHERE id = :id")
    suspend fun setNote(id: Long, note: String)

    @Query("DELETE FROM words WHERE status = 3 AND status_changed_at < :before")
    suspend fun purgeDeleted(before: Long)

    @Query("SELECT * FROM words")
    suspend fun allWords(): List<WordEntity>

    @Query(
        """
        SELECT w.id, w.`key`, w.dir, w.headword, w.status, w.note, w.created_at AS createdAt, w.lookup_count AS lookupCount,
               w.last_lookup_at AS lastLookupAt,
               (SELECT COUNT(*) FROM senses s WHERE s.word_id = w.id) AS senseCount,
               (SELECT s.en FROM senses s WHERE s.word_id = w.id ORDER BY s.id LIMIT 1) AS firstEn,
               (SELECT s.de FROM senses s WHERE s.word_id = w.id ORDER BY s.id LIMIT 1) AS firstDe,
               (SELECT s.gender FROM senses s WHERE s.word_id = w.id ORDER BY s.id LIMIT 1) AS firstGender,
               (SELECT MAX(c.reps) FROM cards c JOIN senses s ON c.sense_id = s.id WHERE s.word_id = w.id AND c.kind = 0) AS reps,
               (SELECT MIN(c.scheduled_days) FROM cards c JOIN senses s ON c.sense_id = s.id WHERE s.word_id = w.id AND c.kind = 0) AS minDays,
               (SELECT MIN(c.state) FROM cards c JOIN senses s ON c.sense_id = s.id WHERE s.word_id = w.id AND c.kind = 0) AS minState
        FROM words w WHERE w.status != 3 ORDER BY w.last_lookup_at DESC
        """
    )
    fun observeWordRows(): Flow<List<WordRow>>

    @Query("SELECT COUNT(*) FROM words WHERE status = 0")
    fun observeUnchosenCount(): Flow<Int>

    // senses
    @Insert suspend fun insertSense(s: SenseEntity): Long

    @Query("SELECT * FROM senses WHERE word_id = :wordId ORDER BY id")
    fun observeSenses(wordId: Long): Flow<List<SenseEntity>>

    @Query("SELECT * FROM senses WHERE word_id = :wordId ORDER BY id")
    suspend fun senses(wordId: Long): List<SenseEntity>

    @Query("SELECT * FROM senses WHERE id = :id")
    suspend fun sense(id: Long): SenseEntity?

    @Query("DELETE FROM senses WHERE id = :id")
    suspend fun deleteSense(id: Long)

    @Query("DELETE FROM cards WHERE sense_id = :senseId")
    suspend fun deleteCardsOfSense(senseId: Long)

    @Query("DELETE FROM reviews WHERE card_id IN (SELECT id FROM cards WHERE sense_id = :senseId)")
    suspend fun deleteReviewsOfSense(senseId: Long)

    @Query("SELECT id FROM words WHERE status = 3 AND status_changed_at < :before")
    suspend fun deletedWordIds(before: Long): List<Long>

    @Query("DELETE FROM words WHERE id = :id")
    suspend fun deleteWord(id: Long)

    @Query("UPDATE lookups SET word_id = NULL WHERE word_id = :wordId")
    suspend fun detachLookups(wordId: Long)

    @Query("SELECT s.* FROM senses s JOIN words w ON s.word_id = w.id WHERE w.status = 1")
    suspend fun activeSenses(): List<SenseEntity>

    @Query("SELECT * FROM senses")
    suspend fun allSenses(): List<SenseEntity>

    // contexts
    @Insert suspend fun insertContext(c: ContextEntity): Long

    @Query("SELECT * FROM contexts WHERE id = :id")
    suspend fun context(id: Long): ContextEntity?

    @Query("SELECT * FROM contexts WHERE word_id = :wordId ORDER BY created_at")
    fun observeContexts(wordId: Long): Flow<List<ContextEntity>>

    @Query("UPDATE contexts SET note = :note WHERE id = :id")
    suspend fun setContextNote(id: Long, note: String)

    @Query("DELETE FROM contexts WHERE id = :id")
    suspend fun deleteContext(id: Long)

    @Query("DELETE FROM contexts WHERE word_id = :wordId")
    suspend fun deleteContextsOfWord(wordId: Long)

    @Query("SELECT * FROM senses WHERE context_id = :contextId ORDER BY id")
    suspend fun sensesInContext(contextId: Long): List<SenseEntity>

    @Query("SELECT * FROM senses WHERE context_id = :contextId ORDER BY id")
    fun observeSensesInContext(contextId: Long): Flow<List<SenseEntity>>

    @Query("UPDATE cards SET sense_id = :to WHERE sense_id = :from")
    suspend fun moveCards(from: Long, to: Long)

    @Query("SELECT COUNT(*) FROM cards WHERE sense_id = :senseId")
    suspend fun cardCount(senseId: Long): Int

    // cards
    @Insert suspend fun insertCard(c: CardEntity): Long
    @Update suspend fun updateCard(c: CardEntity)

    @Query("SELECT * FROM cards WHERE id = :id")
    suspend fun card(id: Long): CardEntity?

    @Query("SELECT c.* FROM cards c JOIN senses s ON c.sense_id = s.id WHERE s.word_id = :wordId ORDER BY c.sense_id, c.kind")
    fun observeCardsOfWord(wordId: Long): Flow<List<CardEntity>>

    @Query("UPDATE cards SET due = :now WHERE state != 0 AND due > :now AND sense_id IN (SELECT id FROM senses WHERE word_id = :wordId)")
    suspend fun makeWordDue(wordId: Long, now: Long)

    @Query(
        """
        SELECT c.id AS cardId, c.kind, c.state, c.due, c.stability, c.difficulty, c.scheduled_days AS scheduledDays, c.reps, c.lapses,
               c.last_review AS lastReview, s.id AS senseId, s.en, s.de, s.gender, s.word_class AS wordClass, s.subjects,
               w.id AS wordId, w.headword, w.dir, CASE WHEN x.note IS NULL OR x.note = '' THEN w.note ELSE x.note END AS note, s.context_id AS contextId
        FROM cards c JOIN senses s ON c.sense_id = s.id JOIN words w ON s.word_id = w.id
        LEFT JOIN contexts x ON s.context_id = x.id
        WHERE w.status = 1
        """
    )
    suspend fun activeCardViews(): List<CardView>

    @Query(
        """
        SELECT COUNT(*) FROM cards c JOIN senses s ON c.sense_id = s.id JOIN words w ON s.word_id = w.id
        WHERE w.status = 1 AND c.state != 0 AND c.due <= :now
        """
    )
    fun observeDueReviews(now: Long): Flow<Int>

    @Query(
        """
        SELECT COUNT(*) FROM cards c JOIN senses s ON c.sense_id = s.id JOIN words w ON s.word_id = w.id
        WHERE w.status = 1 AND c.state = 0 AND c.available_at <= :now
        """
    )
    fun observeNewAvailable(now: Long): Flow<Int>

    @Query("SELECT * FROM cards c WHERE c.sense_id IN (SELECT s.id FROM senses s JOIN words w ON s.word_id = w.id WHERE w.status = 1)")
    suspend fun activeCards(): List<CardEntity>

    // reviews
    @Insert suspend fun insertReview(r: ReviewEntity): Long

    @Query("SELECT COUNT(*) FROM reviews WHERE state_before = 0 AND reviewed_at >= :since")
    fun observeNewIntroducedSince(since: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM reviews WHERE state_before = 0 AND reviewed_at >= :since")
    suspend fun newIntroducedSince(since: Long): Int

    @Query("SELECT * FROM reviews ORDER BY reviewed_at")
    suspend fun allReviews(): List<ReviewEntity>

    @Query("SELECT r.* FROM reviews r JOIN cards c ON r.card_id = c.id JOIN senses s ON c.sense_id = s.id WHERE s.word_id = :wordId ORDER BY r.reviewed_at DESC")
    fun observeReviewsOfWord(wordId: Long): Flow<List<ReviewEntity>>

    @Query("SELECT COUNT(*) FROM reviews")
    fun observeReviewCount(): Flow<Int>

    // lookups
    @Insert suspend fun insertLookup(l: LookupEntity): Long

    @Query("SELECT * FROM lookups ORDER BY at")
    suspend fun allLookups(): List<LookupEntity>

    @Query("SELECT * FROM lookups WHERE word_id = :wordId ORDER BY at DESC")
    fun observeLookupsOfWord(wordId: Long): Flow<List<LookupEntity>>
}

@Database(
    entities = [WordEntity::class, ContextEntity::class, SenseEntity::class, CardEntity::class, ReviewEntity::class, LookupEntity::class],
    version = 2,
    exportSchema = true,
)
abstract class UserDb : RoomDatabase() {
    abstract fun dao(): UserDao

    companion object {
        fun create(context: Context): UserDb =
            Room.databaseBuilder(context, UserDb::class.java, "linguo.db").addMigrations(MIGRATION_1_2).build()
    }
}
