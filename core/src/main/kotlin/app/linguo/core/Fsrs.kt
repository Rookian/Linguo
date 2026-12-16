package app.linguo.core

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

enum class Rating(val value: Int) { AGAIN(1), HARD(2), GOOD(3), EASY(4);
    companion object { fun of(v: Int) = entries.first { it.value == v } }
}

enum class CardState(val value: Int) { NEW(0), LEARNING(1), REVIEW(2), RELEARNING(3);
    companion object { fun of(v: Int) = entries.first { it.value == v } }
}

/** Scheduling state of one card. Times are epoch milliseconds. */
data class Sched(
    val state: CardState = CardState.NEW,
    val due: Long = 0,
    val stability: Double = 0.0,
    val difficulty: Double = 0.0,
    val scheduledDays: Int = 0,
    val reps: Int = 0,
    val lapses: Int = 0,
    val lastReview: Long? = null,
)

/**
 * FSRS-5 scheduler (the open algorithm Anki uses), long-term mode: every answer
 * except "Again" schedules a whole number of days; "Again" brings the card back
 * after a minute in the same session.
 */
class Fsrs(
    val requestRetention: Double = 0.9,
    val maximumInterval: Int = 36500,
    private val w: DoubleArray = DEFAULT_W,
) {
    companion object {
        val DEFAULT_W = doubleArrayOf(
            0.40255, 1.18385, 3.173, 15.69105, 7.1949, 0.5345, 1.4604, 0.0046, 1.54575, 0.1192,
            1.01925, 1.9395, 0.11, 0.29605, 2.2698, 0.2315, 2.9898, 0.51655, 0.6621,
        )
        const val DECAY = -0.5
        val FACTOR = 0.9.pow(1 / DECAY) - 1 // 19/81
        const val DAY_MS = 86_400_000L
        const val AGAIN_DELAY_MS = 60_000L
    }

    fun retrievability(elapsedDays: Double, stability: Double): Double =
        if (stability <= 0) 0.0 else (1 + FACTOR * elapsedDays / stability).pow(DECAY)

    fun interval(stability: Double): Int {
        val i = stability / FACTOR * (requestRetention.pow(1 / DECAY) - 1)
        return min(max(i.roundToInt(), 1), maximumInterval)
    }

    private fun initStability(r: Rating) = max(w[r.value - 1], 0.1)
    private fun initDifficulty(r: Rating) = (w[4] - exp(w[5] * (r.value - 1)) + 1).coerceIn(1.0, 10.0)

    private fun nextDifficulty(d: Double, r: Rating): Double {
        val delta = -w[6] * (r.value - 3)
        val dp = d + delta * (10 - d) / 9
        val reverted = w[7] * initDifficulty(Rating.EASY) + (1 - w[7]) * dp
        return reverted.coerceIn(1.0, 10.0)
    }

    private fun recallStability(d: Double, s: Double, ret: Double, r: Rating): Double {
        val hard = if (r == Rating.HARD) w[15] else 1.0
        val easy = if (r == Rating.EASY) w[16] else 1.0
        return s * (exp(w[8]) * (11 - d) * s.pow(-w[9]) * (exp(w[10] * (1 - ret)) - 1) * hard * easy + 1)
    }

    private fun forgetStability(d: Double, s: Double, ret: Double): Double {
        val sf = w[11] * d.pow(-w[12]) * ((s + 1).pow(w[13]) - 1) * exp(w[14] * (1 - ret))
        return min(sf, s / exp(w[17] * w[18]))
    }

    private fun shortTermStability(s: Double, r: Rating): Double =
        max(0.1, s * exp(w[17] * (r.value - 3 + w[18])))

    /** Result of answering [card] with each rating at [now], for showing intervals on the buttons. */
    fun preview(card: Sched, now: Long): Map<Rating, Sched> = Rating.entries.associateWith { review(card, it, now) }

    fun review(card: Sched, rating: Rating, now: Long): Sched {
        val elapsedDays = card.lastReview?.let { max(0.0, (now - it).toDouble() / DAY_MS) } ?: 0.0
        val s: Double
        val d: Double
        var lapses = card.lapses
        if (card.state == CardState.NEW) {
            s = initStability(rating)
            d = initDifficulty(rating)
        } else {
            d = nextDifficulty(card.difficulty, rating)
            s = if (elapsedDays < 1.0) {
                shortTermStability(card.stability, rating)
            } else {
                val ret = retrievability(elapsedDays, card.stability)
                if (rating == Rating.AGAIN) forgetStability(card.difficulty, card.stability, ret)
                else recallStability(card.difficulty, card.stability, ret, rating)
            }
        }
        if (rating == Rating.AGAIN) {
            if (card.state == CardState.REVIEW) lapses++
            val state = if (card.state == CardState.NEW || card.state == CardState.LEARNING) CardState.LEARNING else CardState.RELEARNING
            return Sched(state, now + AGAIN_DELAY_MS, s, d, 0, card.reps + 1, lapses, now)
        }
        // Keep the buttons in order: Hard < Good < Easy.
        var days = interval(s)
        if (rating == Rating.GOOD) days = max(days, interval(previewStability(card, Rating.HARD, now, elapsedDays)) + 1)
        if (rating == Rating.EASY) days = max(days, interval(previewStability(card, Rating.GOOD, now, elapsedDays)) + 1)
        days = min(days, maximumInterval)
        return Sched(CardState.REVIEW, now + days * DAY_MS, s, d, days, card.reps + 1, lapses, now)
    }

    private fun previewStability(card: Sched, r: Rating, now: Long, elapsedDays: Double): Double {
        if (card.state == CardState.NEW) return initStability(r)
        return if (elapsedDays < 1.0) shortTermStability(card.stability, r)
        else recallStability(card.difficulty, card.stability, retrievability(elapsedDays, card.stability), r)
    }
}

/** Short label for an interval, as shown on the rating buttons ("1 min", "6 days", "3 mo"). */
fun intervalLabel(fromMs: Long, toMs: Long): String {
    val mins = (toMs - fromMs) / 60_000
    if (mins < 60) return "${max(1, mins)} min"
    val hours = mins / 60
    if (hours < 24) return "$hours h"
    val days = ((toMs - fromMs).toDouble() / Fsrs.DAY_MS).roundToInt()
    if (days == 1) return "1 day"
    if (days < 31) return "$days days"
    val months = days / 30.0
    if (months < 12) return "${months.roundToInt()} mo"
    return String.format("%.1f yr", days / 365.0)
}
