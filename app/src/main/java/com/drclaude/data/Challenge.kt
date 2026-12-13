package com.drclaude.data

import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// ── THE 2-WEEK CHALLENGE ───────────────────────────────────────────────────────────────────────────
// Two weeks to cut the ZIGZAGS — the time spent in hyper and in hypo — by half, with the insulin taken
// BEFORE eating rather than once already high. The steps of the ladder win something.
//
// THE DEAL IS NOT IN HERE: the first day, what each step wins and the yardstick are settings kept in
// the database ([ChallengeDeal]). No setting, no challenge. No name, no date, no amount, no measure of
// anyone is in this file.
//
// The score is computed ON THE PHONE from what the server already returns (history + sport list + the
// weekly quiz, see Quiz.kt). It rewards the dose BEFORE the meal and measures the result where it
// shows: the time out of range.
//
// SAFETY RULES OF THE SCORE:
//  - an hypo weighs 3 times an hyper (5 times under 54): cutting the hypers with more insulin
//    LOSES points — a dose too many can never earn one;
//  - one dose per meal at most; a hypo rescue (eaten under 70) never asks for insulin, and when the
//    meal starts low (under 90) eating first is the right call and scores like a dose before;
//  - nothing in here changes a dose, an alarm or an analysis.

/** The ladder. A+ is the top; B and above are the steps that pay. */
enum class ChallengeGrade(
    val label: String,
    val minPct: Int,
    /** 1 = gold, 2 = silver, 3 = bronze, 4 = the first paying step, 0 = nothing to win yet. */
    val podium: Int,
) {
    A_PLUS("A+", 95, 1),
    A("A", 90, 2),
    B_PLUS("B+", 80, 3),
    B("B", 70, 4),
    C("C", 60, 0),
    D("D", 50, 0),
    E("E", 0, 0);

    val onPodium: Boolean get() = podium > 0

    companion object {
        /** From the ROUNDED percentage shown on screen, so "80 %" can never sit next to a "B". */
        fun of(pct: Int): ChallengeGrade = entries.first { pct >= it.minPct }
        /** The steps that pay, from the lowest to the top. */
        val PAYING: List<ChallengeGrade> = entries.filter { it.onPodium }.sortedBy { it.minPct }
        /** The first step that pays. */
        val TARGET: ChallengeGrade = PAYING.first()
        /** The next step that pays more (null at the top). */
        fun nextUp(pct: Int): ChallengeGrade? = PAYING.firstOrNull { pct < it.minPct }
    }
}

/** The challenge settings, as the server keeps them (table mechabetics_challenge). */
data class ChallengeDeal(
    /** Day 0 of challenge n°1; the next ones follow without a gap. */
    val start: LocalDate,
    /** What each step wins, in euros. */
    val rewards: Map<ChallengeGrade, Int>,
    /** The yardstick of the zigzags when the phone cannot measure it itself. */
    val ref: Double? = null,
) {
    fun rewardOf(g: ChallengeGrade?): Int = g?.let { rewards[it] } ?: 0
    fun rewardAt(pct: Int?): Int = rewardOf(pct?.let { ChallengeGrade.of(it) })
    val topReward: Int get() = ChallengeGrade.PAYING.maxOf { rewardOf(it) }
    val fallbackRef: ChallengeRef get() = ChallengeRef(ref?.takeIf { it > 0 } ?: ChallengeEngine.NO_REF, false)
}

/** The days of a [deal] as this phone's clock sees them. */
class ChallengeCalendar(val deal: ChallengeDeal, val tz: TimeZone)

/** A logged food entry (one row of mechabetics_meals). Carbs = total for the row, null when unknown. */
data class ChallengeFood(val ts: Long, val carbsG: Int?)

/** A logged insulin dose. Basal = the slow, once-a-day insulin (Lantus, Tresiba…). */
data class ChallengeDose(val ts: Long, val basal: Boolean)

/** When the rapid insulin of a meal was noted. */
enum class DoseTiming(
    /** Share of the meal's insulin points. */
    val credit: Double,
) {
    /** From 1 h before to 5 min after the first bite: what the challenge asks. */
    BEFORE(1.0),
    /** The meal started low (70-90): eating first then the dose was the right call. */
    ATE_FIRST(1.0),
    /** 5-30 min after the start: during the meal. */
    DURING(0.5),
    /** Later: by then the glucose is already climbing — noted, but too late to stop the peak. */
    LATE(0.2),
    /** No rapid dose noted for this meal. */
    NONE(0.0),
    /** Today, just eaten: there is still time — not counted yet. */
    PENDING(0.0),
}

/** A meal that calls for rapid insulin, as checked. */
data class ChallengeMeal(
    val ts: Long,
    val carbsG: Int?,
    val timing: DoseTiming,
    /** Glucose when the meal started, and the highest point in the 3 h after (null = no sensor data). */
    val startMgDl: Int?,
    val peakMgDl: Int?,
)

/** What each part of the score is worth. With the quiz ([QuizRules.MAX_BONUS]) they make 100. */
data class ChallengeRules(
    val zigzag: Double,
    val insulin: Double,
    val meals: Double,
    val sport: Double,
    /** The share of the insulin part for the doses before the meals; the rest is the daily routine: the
     *  slow one of the morning and the rapid one of the evening. */
    val insulinBefore: Double,
    /** What 0, 1, 2 and 3 noted meals are worth. */
    val mealCredit: List<Double>,
) {
    /** Everything but the quiz. */
    val total: Double get() = zigzag + insulin + meals + sport

    fun mealScore(noted: Int, expected: Int): Double? = when {
        noted >= expected -> if (expected == 0 && noted == 0) null else 1.0
        else -> mealCredit[noted] / mealCredit[expected]
    }
}

/** One day of the challenge, as scored. Scores are 0..1, null when nothing is due yet (or no data). */
data class ChallengeDay(
    /** Days since the first one of the deal (negative = before the first challenge). */
    val dayIdx: Int,
    val key: String,
    val startMs: Long,
    val complete: Boolean,
    /** Moments where food was noted (a dish and its dessert within 90 min are one moment). */
    val foodMoments: Int,
    val mealsExpected: Int,
    val mealScore: Double?,
    /** The moments that call for rapid insulin (not a hypo rescue, not a small snack). */
    val meals: List<ChallengeMeal>,
    val rapidDoses: Int,
    /** The slow insulin of the day: noted, missing, or not due (null). Never asked for twice a day. */
    val morning: Boolean?,
    /** The rapid insulin of the evening: noted, missing, or not due (null: nothing eaten called for it). */
    val evening: Boolean?,
    val insulinScore: Double?,
    /** Sensor readings used (one per 5 min); the three % below are null under half a day's worth. */
    val readings: Int,
    /** % of the time above 180. */
    val hyperPct: Double?,
    /** % of the time under 70. */
    val hypoPct: Double?,
    /** % of the time under 54 (counted on top of the hypo). */
    val severePct: Double?,
    val sport: Boolean,
) {
    val pendingMeals: Int get() = meals.count { it.timing == DoseTiming.PENDING }
    val evaluatedMeals: Int get() = meals.size - pendingMeals
    val mealsBefore: Int get() = meals.count { it.timing == DoseTiming.BEFORE || it.timing == DoseTiming.ATE_FIRST }

    /** The zigzag figure of the day: % hyper + 3 × % hypo + 2 × % under 54. */
    val zigzag: Double? get() = ChallengeEngine.weighted(hyperPct, hypoPct, severePct)

    /** The same day scored with [rules]: from what was noted, whatever rules it was first scored with. */
    fun under(rules: ChallengeRules): ChallengeDay {
        val evaluated = meals.filter { it.timing != DoseTiming.PENDING }
        val before: Double? = when {
            evaluated.isNotEmpty() -> evaluated.sumOf { it.timing.credit } / evaluated.size
            complete && foodMoments == 0 && rapidDoses == 0 -> 0.0  // a whole day with nothing noted
            else -> null                                            // nothing that asked for a meal dose
        }
        val routine: Double? = listOfNotNull(morning, evening).takeIf { it.isNotEmpty() }
            ?.let { l -> l.count { it }.toDouble() / l.size }
        return copy(
            mealScore = rules.mealScore(foodMoments, mealsExpected),
            insulinScore = if (before != null && routine != null) rules.insulinBefore * before + (1 - rules.insulinBefore) * routine
            else before ?: routine,
        )
    }

    /** The day on its own, for its tile (sport is counted over the whole challenge, not per day). */
    fun dayScore(ref: ChallengeRef): Double? {
        val r = ChallengeEngine.RULES
        var sw = 0.0; var s = 0.0
        mealScore?.let { s += r.meals * it; sw += r.meals }
        insulinScore?.let { s += r.insulin * it; sw += r.insulin }
        zigzag?.let { s += r.zigzag * ref.score(it); sw += r.zigzag }
        return if (sw > 0) s / sw else null
    }

    /** Finished, and green in the calendar: it opens more quiz the day after ([QuizBook.opened]). */
    fun isGreen(ref: ChallengeRef): Boolean =
        complete && dayScore(ref)?.let { ChallengeGrade.of((it * 100).roundToInt()).onPodium } == true
}

/**
 * The zigzag yardstick: the fortnight before the first challenge ([baseline], weighted %) and the
 * goal, half of it. No points at the baseline or worse, all of them at half or better.
 */
data class ChallengeRef(val baseline: Double, val measured: Boolean) {
    val target: Double get() = max(baseline * ChallengeEngine.ZIGZAG_CUT, ChallengeEngine.ZIGZAG_FLOOR)
    private val zeroAt: Double get() = max(baseline, target + 10.0)
    fun score(w: Double): Double = ((zeroAt - w) / (zeroAt - target)).coerceIn(0.0, 1.0)
    /** How much the zigzags went down vs before (0.5 = halved), negative when worse. */
    fun cut(w: Double): Double = if (baseline > 0) 1.0 - w / baseline else 0.0
}

/** A whole challenge (index 0 = challenge n°1; -1 = the two weeks before, kept as the reference). */
data class ChallengeResult(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val started: Boolean,
    val finished: Boolean,
    /** 14 slots; null = a future day, or a past day whose data could not be read. */
    val days: List<ChallengeDay?>,
    val ref: ChallengeRef,
    val mealsAvg: Double?,
    val insulinAvg: Double?,
    /** Over the challenge so far, weighted by the readings of each day. */
    val hyperPct: Double?,
    val hypoPct: Double?,
    val severePct: Double?,
    /** Points of the zigzag part, 0..1 (null without sensor data). */
    val zigzagScore: Double?,
    val sportDays: Int,
    val sportExpected: Double,
    val sportScore: Double,
    /** Null until there is something to score. */
    val pct: Int?,
    val grade: ChallengeGrade?,
    /** Frozen result (a finished challenge past its grace period). */
    val frozen: Boolean = false,
    /** Fewer days than the challenge had could be read (old data no longer served). */
    val partial: Boolean = false,
    /** The points of the quizzes of these two weeks, already in [pct]. */
    val quizPts: Double = 0.0,
    /** The points of its course, already in [pct], and the most the course can bring (0 = no course). */
    val coursePts: Double = 0.0,
    val courseMax: Double = 0.0,
    /** What it won, once finished. */
    val rewardEur: Int = 0,
) {
    val won: Boolean get() = finished && grade?.onPodium == true

    /** The zigzag figure over the challenge: % hyper + 3 × % hypo + 2 × % under 54. */
    val zigzag: Double? get() = ChallengeEngine.weighted(hyperPct, hypoPct, severePct)

    val rules: ChallengeRules get() = ChallengeEngine.RULES

    // Points per part, out of their weight.
    val mealsPts: Double? get() = mealsAvg?.let { it * rules.meals }
    val insulinPts: Double? get() = insulinAvg?.let { it * rules.insulin }
    val zigzagPts: Double? get() = zigzagScore?.let { it * rules.zigzag }
    val sportPts: Double get() = sportScore * rules.sport
    val sportPerWeek: Int get() = ChallengeEngine.sportPerWeek(index)
    val sportTarget: Int get() = sportPerWeek * ChallengeEngine.LENGTH_DAYS / 7

    private val scored: List<ChallengeDay> get() = days.filterNotNull()
    val completeDays: Int get() = scored.count { it.complete }
    /** Average food moments per finished day (null before the first full day). */
    val foodPerDay: Double? get() = scored.filter { it.complete }.takeIf { it.isNotEmpty() }?.let { d -> d.sumOf { it.foodMoments }.toDouble() / d.size }
    val mainMealsTotal: Int get() = scored.sumOf { it.evaluatedMeals }
    val mealsBeforeTotal: Int get() = scored.sumOf { it.mealsBefore }
    /** The meals' own part of the insulin, 0..1 (null before the first one). */
    val beforeAvg: Double? get() = scored.flatMap { it.meals }.filter { it.timing != DoseTiming.PENDING }
        .takeIf { it.isNotEmpty() }?.let { m -> m.sumOf { it.timing.credit } / m.size }
    val morningsDue: Int get() = scored.count { it.morning != null }
    val mornings: Int get() = scored.count { it.morning == true }
    val eveningsDue: Int get() = scored.count { it.evening != null }
    val evenings: Int get() = scored.count { it.evening == true }
    /** The main meals, newest first, with their timing and their peak. */
    val mealChecks: List<ChallengeMeal> get() = scored.flatMap { it.meals }.sortedByDescending { it.ts }
    val greenDays: Int get() = scored.count { it.isGreen(ref) }
}

/** What a finished challenge left behind once frozen (kept on the phone after the data is gone). */
data class ChallengeFinal(
    val index: Int,
    val pct: Int,
    val won: Boolean,
    val partial: Boolean = false,
    /** Its time in hyper / hypo / under 54 (for the reference fortnight, -1: the yardstick of every
     *  challenge). */
    val hyperPct: Double? = null,
    val hypoPct: Double? = null,
    val severePct: Double? = null,
) {
    val zigzag: Double? get() = ChallengeEngine.weighted(hyperPct, hypoPct, severePct)
}

/** Everything the phone remembers between two openings, per person. */
data class ChallengeMemory(
    /** Finished days, by dayIdx: a day stays known even once the server no longer returns it. */
    val days: Map<Int, ChallengeDay> = emptyMap(),
    /** Frozen results, by challenge index (-1 = the reference fortnight). */
    val finals: Map<Int, ChallengeFinal> = emptyMap(),
    /** End-of-challenge screen already shown on this phone: index → the % it announced. */
    val announced: Map<Int, Int> = emptyMap(),
    /** The last score computed, shown at once on the next opening while the new one loads. */
    val lastIndex: Int = -99,
    val lastPct: Int? = null,
    /** The first day this memory counts from ("yyyy-MM-dd", null in older memories): the
     *  numbers above mean nothing under another calendar. */
    val start: String? = null,
)

/** The server's answer for one refresh, already mapped. */
data class ChallengeData(
    /** First instant the request covered. */
    val fetchedFromMs: Long,
    /** First instant whose meals / doses / sport are complete (a list capped by the server starts later). */
    val reliableFromMs: Long,
    val readings: List<GlucoseReading>,
    val food: List<ChallengeFood>,
    val doses: List<ChallengeDose>,
    val sport: List<Long>,
    val expectsBasal: Boolean,
)

/** A finished challenge to announce (the "réussi / terminé" screen), once per phone. */
data class ChallengeCelebration(
    val result: ChallengeResult,
    val won: Boolean,
    val rewardEur: Int,
    val totalWonEur: Int,
    val nextIndex: Int,
    /** The most the next challenge can win. */
    val topReward: Int,
)

/** What the screens draw. */
data class ChallengeState(
    val deal: ChallengeDeal,
    val current: ChallengeResult,
    /** Finished challenges, newest first. */
    val finished: List<ChallengeResult>,
    /** The fortnight before the first challenge, to compare. */
    val baseline: ChallengeResult?,
    val totalWonEur: Int,
    val wonCount: Int,
    val celebration: ChallengeCelebration?,
    val computedAt: Long,
    /** Computed from a fresh server answer (false = from the phone's memory alone: today is missing). */
    val fresh: Boolean = true,
) {
    /** [dayIdx] counts from the first day of the deal. A day that could not be read is not green. */
    fun isGreenDay(dayIdx: Int): Boolean {
        val r = (listOf(current) + finished + listOfNotNull(baseline))
            .firstOrNull { it.index == Math.floorDiv(dayIdx, ChallengeEngine.LENGTH_DAYS) } ?: return false
        return r.days.getOrNull(Math.floorMod(dayIdx, ChallengeEngine.LENGTH_DAYS))?.isGreen(r.ref) == true
    }
}

object ChallengeEngine {
    const val LENGTH_DAYS = 14

    /** The score, out of 100 with the 5 points of the quiz. The zigzags carry half of it, they are what the
     *  challenge is for. The insulin part is half before the meals, half every morning and every evening; two
     *  meals a day are nearly everything. One scale for every challenge, the running one included. */
    val RULES = ChallengeRules(
        zigzag = 50.0, insulin = 20.0, meals = 15.0, sport = 10.0,
        insulinBefore = 0.5, mealCredit = listOf(0.0, 0.4, 0.8, 1.0),
    )

    const val MEALS_PER_DAY = 3
    /** Sport days a week for full sport points: two in the first challenge, five from the next one on. A goal
     *  never moves while its challenge is running. */
    fun sportPerWeek(index: Int): Int = if (index <= 0) 2 else 5
    /** A finished challenge stays open this long for a late entry (yesterday's dinner noted this
     *  morning), then its result is frozen. It can only ever go UP during the grace: an amount
     *  already announced is never taken back. */
    const val GRACE_MS = 12 * 3_600_000L
    /** Past this, a result is frozen even if the quiz could never be read from the server. */
    const val QUIZ_WAIT_MS = 7 * 24 * 3_600_000L
    /** The server lists at most this many meals / doses / sessions: a full answer may be cut. */
    const val MEALS_CAP = 100
    const val DOSES_CAP = 200
    const val SPORT_CAP = 50

    // ZIGZAGS. Full points at half the reference, none at the reference or worse.
    const val ZIGZAG_CUT = 0.5
    /** Never ask for better than this (already deep in the clinical targets). */
    const val ZIGZAG_FLOOR = 10.0
    const val HYPO_WEIGHT = 3.0
    /** Added on top of the hypo weight for the time under 54. */
    const val SEVERE_EXTRA = 2.0
    /** The yardstick when the fortnight before can neither be read nor was written in the deal. A round, arbitrary default. */
    const val NO_REF = 40.0

    const val HIGH = 180
    const val LOW = 70
    const val SEVERE = 54

    private const val MIN = 60_000L
    private const val DAY = 24 * 3_600_000L
    private const val CLUSTER_MS = 90 * MIN
    private const val BEFORE_MS = 60 * MIN
    private const val BEFORE_GRACE_MS = 5 * MIN
    private const val DURING_MS = 30 * MIN
    private const val LATE_AFTER_END_MS = 120 * MIN
    private const val PEAK_WINDOW_MS = 3 * 3_600_000L
    /** Under this many grams the moment is a snack: no insulin is asked for it. */
    const val MAIN_MEAL_CARBS = 20
    /** Eaten while under this: a hypo rescue, which must never "need" insulin. */
    const val RESCUE_BELOW = 70
    /** A meal started under this: eating first, then the dose, is the right call. */
    const val EAT_FIRST_BELOW = 90
    private const val GLUCOSE_LOOK_MS = 15 * MIN
    /** The evening starts here (minutes of the day) and runs until 2 h past midnight. */
    private const val EVENING_FROM = 18 * 60

    /** Meal deadlines for TODAY, kept late on purpose: breakfast is "due" from 10:30, lunch from 15:30,
     *  dinner from 22:00. */
    private val DEADLINES = listOf(10 * 60 + 30, 15 * 60 + 30, 22 * 60)

    fun weighted(hyper: Double?, hypo: Double?, severe: Double?): Double? =
        if (hyper == null || hypo == null) null else hyper + HYPO_WEIGHT * hypo + SEVERE_EXTRA * (severe ?: 0.0)

    // ── Calendar ───────────────────────────────────────────────────────────────────────────────

    fun dayStartMs(dayIdx: Int, cal: ChallengeCalendar): Long = Calendar.getInstance(cal.tz).apply {
        val d = cal.deal.start
        clear(); set(d.year, d.monthValue - 1, d.dayOfMonth, 0, 0, 0); add(Calendar.DAY_OF_MONTH, dayIdx)
    }.timeInMillis

    fun dayIdxOf(ms: Long, cal: ChallengeCalendar): Int {
        val c = Calendar.getInstance(cal.tz).apply {
            timeInMillis = ms
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        // Whole local days; the rounding absorbs the hour a daylight-saving change adds or removes.
        return Math.round((c.timeInMillis - dayStartMs(0, cal)) / DAY.toDouble()).toInt()
    }

    fun challengeIndexAt(ms: Long, cal: ChallengeCalendar): Int = Math.floorDiv(dayIdxOf(ms, cal), LENGTH_DAYS)
    fun challengeStartMs(index: Int, cal: ChallengeCalendar): Long = dayStartMs(index * LENGTH_DAYS, cal)
    fun challengeEndMs(index: Int, cal: ChallengeCalendar): Long = dayStartMs((index + 1) * LENGTH_DAYS, cal)

    private fun minuteOfDayMs(dayStart: Long, minuteOfDay: Int, cal: ChallengeCalendar): Long = Calendar.getInstance(cal.tz).apply {
        timeInMillis = dayStart
        set(Calendar.HOUR_OF_DAY, minuteOfDay / 60); set(Calendar.MINUTE, minuteOfDay % 60)
    }.timeInMillis

    // ── One day ────────────────────────────────────────────────────────────────────────────────

    private class Moment(val start: Long) {
        var end = start
        var carbsKnown = 0
        var anyKnown = false
        var anyUnknown = false
        fun add(f: ChallengeFood) {
            end = max(end, f.ts)
            if (f.carbsG != null) { carbsKnown += f.carbsG; anyKnown = true } else anyUnknown = true
        }
        val carbs: Int? get() = if (anyUnknown && !anyKnown) null else carbsKnown
    }

    private fun timingOf(doseTs: Long, m: Moment, lowStart: Boolean): DoseTiming = when {
        doseTs <= m.start + BEFORE_GRACE_MS -> DoseTiming.BEFORE
        lowStart -> DoseTiming.ATE_FIRST
        doseTs <= m.start + DURING_MS -> DoseTiming.DURING
        else -> DoseTiming.LATE
    }

    fun summarizeDay(
        dayIdx: Int,
        now: Long,
        cal: ChallengeCalendar,
        readings: List<GlucoseReading>,
        food: List<ChallengeFood>,
        doses: List<ChallengeDose>,
        sport: List<Long>,
        expectsBasal: Boolean,
    ): ChallengeDay {
        val start = dayStartMs(dayIdx, cal)
        val end = dayStartMs(dayIdx + 1, cal)
        val complete = now >= end
        val cut = min(now, end)
        val key = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = cal.tz }.format(Date(start))
        // Readings around the day (the peak of a late dinner falls after midnight).
        val near = readings.filter { it.timestampMs >= start - GLUCOSE_LOOK_MS && it.timestampMs < end + PEAK_WINDOW_MS && it.timestampMs <= now }

        // FOOD — moments, not rows: a dish and its dessert noted ten minutes apart are one meal.
        val moments = ArrayList<Moment>()
        for (f in food.filter { it.ts >= start && it.ts < end && it.ts <= now + 5 * MIN }.sortedBy { it.ts }) {
            val last = moments.lastOrNull()
            if (last != null && f.ts - last.start <= CLUSTER_MS) last.add(f)
            else moments.add(Moment(f.ts).also { it.add(f) })
        }
        val expected = if (complete) MEALS_PER_DAY
        else DEADLINES.count { now >= minuteOfDayMs(start, it, cal) }
        val n = moments.size

        // INSULIN — each meal that calls for rapid insulin should have its dose BEFORE the first bite.
        fun glucoseNear(t: Long): Int? = near
            .filter { abs(it.timestampMs - t) <= GLUCOSE_LOOK_MS }
            .minByOrNull { abs(it.timestampMs - t) }?.valueMgDl
        fun peakAfter(t: Long): Int? = near
            .filter { it.timestampMs >= t && it.timestampMs <= t + PEAK_WINDOW_MS }
            .maxOfOrNull { it.valueMgDl }
        val rapid = doses.filter { !it.basal && it.ts <= now + 5 * MIN }.sortedBy { it.ts }
        val used = BooleanArray(rapid.size)
        // The moments that call for rapid insulin. Unknown carbs: assume a real meal (the generous
        // reading, "no dose needed", would hand out insulin points for nothing).
        val real = moments.mapNotNull { m ->
            val g0 = glucoseNear(m.start)
            val rescue = (g0 ?: 999) < RESCUE_BELOW
            if (rescue || !(m.anyUnknown || (m.carbs ?: 0) >= MAIN_MEAL_CARBS)) null else m to g0
        }
        // One dose per meal, never counted twice. First every meal takes the dose just BEFORE it
        // (the closest to the first bite); only then do the meals left without one take the
        // earliest dose after — so a dose before the next meal is never spent as this one's "late".
        val pick = arrayOfNulls<Int>(real.size)
        for ((k, p) in real.withIndex()) {
            val m = p.first
            val i = rapid.indices.filter { !used[it] && rapid[it].ts >= m.start - BEFORE_MS && rapid[it].ts <= m.start + BEFORE_GRACE_MS }
                .maxByOrNull { rapid[it].ts } ?: continue
            used[i] = true; pick[k] = i
        }
        for ((k, p) in real.withIndex()) {
            if (pick[k] != null) continue
            val m = p.first
            val i = rapid.indices.filter { !used[it] && rapid[it].ts > m.start + BEFORE_GRACE_MS && rapid[it].ts <= m.end + LATE_AFTER_END_MS }
                .minByOrNull { rapid[it].ts } ?: continue
            used[i] = true; pick[k] = i
        }
        val meals = real.mapIndexed { k, (m, g0) ->
            val lowStart = g0 != null && g0 < EAT_FIRST_BELOW
            val i = pick[k]
            val timing = when {
                i != null -> timingOf(rapid[i].ts, m, lowStart)
                !complete && now < m.end + LATE_AFTER_END_MS -> DoseTiming.PENDING
                else -> DoseTiming.NONE
            }
            ChallengeMeal(m.start, m.carbs, timing, g0, peakAfter(m.start))
        }
        val rapidInDay = rapid.count { it.ts >= start && it.ts < end }
        val evaluated = meals.filter { it.timing != DoseTiming.PENDING }
        // MORNING AND EVENING — the slow insulin of the day, and the rapid one of the evening. The slow
        // one is taken once a day: a second one the same day is never asked for, nor worth anything.
        val morning: Boolean? = when {
            !expectsBasal -> null
            doses.any { it.basal && it.ts >= start && it.ts < end && it.ts <= now + 5 * MIN } -> true
            complete -> false
            else -> null                                    // today: there is still time
        }
        val eveStart = minuteOfDayMs(start, EVENING_FROM, cal)
        val dinners = evaluated.filter { it.ts >= eveStart }
        val evening: Boolean? = when {
            dinners.any { it.timing != DoseTiming.NONE } -> true
            // Without a meal, only a correction counts: a dose at a good glucose earns nothing.
            rapid.any { it.ts >= eveStart && it.ts < end + LATE_AFTER_END_MS && (glucoseNear(it.ts) ?: 0) > HIGH } -> true
            dinners.isNotEmpty() -> false
            moments.any { it.start >= eveStart } -> null    // eaten, and nothing that calls for insulin (yet)
            complete -> false
            else -> null
        }

        // ZIGZAGS — the share of the time out of the green zone (70-180).
        val dayR = near.filter { it.timestampMs >= start && it.timestampMs < cut }
        val expectedPts = (cut - start) / (5 * MIN)
        var hyper: Double? = null
        var hypo: Double? = null
        var severe: Double? = null
        if (dayR.size >= 24 && dayR.size >= expectedPts * 0.5) {
            val c = dayR.size.toDouble()
            hyper = dayR.count { it.valueMgDl > HIGH } * 100.0 / c
            hypo = dayR.count { it.valueMgDl < LOW } * 100.0 / c
            severe = dayR.count { it.valueMgDl < SEVERE } * 100.0 / c
        }

        val sported = sport.any { it >= start && it < end && it <= now + 5 * MIN }

        return ChallengeDay(
            dayIdx = dayIdx, key = key, startMs = start, complete = complete,
            foodMoments = n, mealsExpected = expected, mealScore = null,
            meals = meals, rapidDoses = rapidInDay, morning = morning, evening = evening, insulinScore = null,
            readings = dayR.size, hyperPct = hyper, hypoPct = hypo, severePct = severe, sport = sported,
        ).under(RULES)
    }

    /** A fresh day read with fewer sensor readings than the one remembered (the server serves a few
     *  weeks of readings at most) keeps the remembered glucose figures; the notes are the fresh ones. */
    fun merge(fresh: ChallengeDay, cached: ChallengeDay?): ChallengeDay {
        if (cached == null || cached.readings <= fresh.readings) return fresh
        val byTs = cached.meals.associateBy { it.ts }
        return fresh.copy(
            readings = cached.readings, hyperPct = cached.hyperPct, hypoPct = cached.hypoPct, severePct = cached.severePct,
            meals = fresh.meals.map { m ->
                val c = byTs[m.ts]
                if (c == null) m else m.copy(startMgDl = m.startMgDl ?: c.startMgDl, peakMgDl = c.peakMgDl ?: m.peakMgDl)
            },
        )
    }

    // ── One challenge ──────────────────────────────────────────────────────────────────────────

    /** Score a challenge from its days (null = future, or unknown) against the zigzag yardstick. */
    fun aggregate(
        index: Int, now: Long, cal: ChallengeCalendar, days: List<ChallengeDay?>, ref: ChallengeRef, quizPts: Double = 0.0,
        coursePts: Double = 0.0, courseMax: Double = 0.0,
    ): ChallengeResult {
        val quizBonus = quizPts.coerceIn(0.0, QuizRules.MAX_BONUS)
        val courseCap = courseMax.coerceIn(0.0, QuizRules.MAX_BONUS)
        val courseBonus = coursePts.coerceIn(0.0, courseCap)
        val bonus = quizBonus + courseBonus
        val rules = RULES
        val start = challengeStartMs(index, cal)
        val end = challengeEndMs(index, cal)
        val started = now >= start
        val finished = now >= end
        // A day remembered by an earlier version may have been scored with other rules.
        val scored = days.map { it?.under(rules) }
        val known = scored.filterNotNull()
        fun avg(f: (ChallengeDay) -> Double?): Double? = known.mapNotNull(f).takeIf { it.isNotEmpty() }?.average()
        val meals = avg { it.mealScore }
        val insulin = avg { it.insulinScore }
        // Over the whole challenge, each day weighted by how much of it the sensor saw.
        val read = known.filter { it.hyperPct != null && it.hypoPct != null && it.readings > 0 }
        val totalR = read.sumOf { it.readings }.toDouble()
        val hyper = if (totalR > 0) read.sumOf { it.hyperPct!! * it.readings } / totalR else null
        val hypo = if (totalR > 0) read.sumOf { it.hypoPct!! * it.readings } / totalR else null
        val severe = if (totalR > 0) read.sumOf { (it.severePct ?: 0.0) * it.readings } / totalR else null
        val zig = weighted(hyper, hypo, severe)?.let { ref.score(it) }
        val sportDays = known.count { it.sport }
        // Over the finished days alone: today can still be a sport day.
        val daysDone = (dayIdxOf(now, cal) - index * LENGTH_DAYS).coerceIn(0, LENGTH_DAYS)
        val sportExpected = sportPerWeek(index) * daysDone / 7.0
        val sportScore = if (sportDays == 0) (1.0 - sportExpected).coerceIn(0.0, 1.0)
        else min(1.0, sportDays / max(1.0, sportExpected))
        var w = 0.0; var s = 0.0
        meals?.let { s += rules.meals * it; w += rules.meals }
        insulin?.let { s += rules.insulin * it; w += rules.insulin }
        zig?.let { s += rules.zigzag * it; w += rules.zigzag }
        // No score from the curve alone: on the first morning the night would hand out an "E" before
        // anything could be noted. A score starts with the first meal (or meal time) to note.
        val pct: Int? = if (meals != null || insulin != null) {
            s += rules.sport * sportScore; w += rules.sport
            // The quiz can only add: an unplayed one leaves its 5 points out, a wrong answer costs nothing. So does
            // a course, on top.
            (s / w * rules.total + bonus).roundToInt().coerceIn(0, 100)
        } else null
        // A day that has begun but could not be read counts as partial (past days only).
        val todayIdx = dayIdxOf(now, cal)
        val partial = days.withIndex().any { (i, d) -> d == null && index * LENGTH_DAYS + i < todayIdx }
        return ChallengeResult(
            index = index, startMs = start, endMs = end, started = started, finished = finished,
            days = scored, ref = ref, mealsAvg = meals, insulinAvg = insulin,
            hyperPct = hyper, hypoPct = hypo, severePct = severe, zigzagScore = zig,
            sportDays = sportDays, sportExpected = sportExpected, sportScore = sportScore,
            pct = pct, grade = pct?.let { ChallengeGrade.of(it) }, partial = partial, quizPts = quizBonus,
            coursePts = courseBonus, courseMax = courseCap,
        )
    }

    // ── The whole picture ──────────────────────────────────────────────────────────────────────

    /** Where the next request must start: the current challenge, plus whatever is not frozen yet. */
    fun fetchFromMs(now: Long, cal: ChallengeCalendar, mem: ChallengeMemory): Long {
        val cur = max(0, challengeIndexAt(now, cal))
        var from = challengeStartMs(cur, cal)
        if (cur >= 1 && mem.finals[cur - 1] == null) from = challengeStartMs(cur - 1, cal)
        if (mem.finals[-1] == null) from = min(from, challengeStartMs(-1, cal))
        return min(from, now)
    }

    /** Days to ask the server for (it serves at most 60): whole days back to [fromMs], plus one for
     *  a daylight-saving hour. */
    fun daysToFetch(now: Long, fromMs: Long): Int =
        (((now - fromMs) + DAY - 1) / DAY + 1).toInt().coerceIn(1, 60)

    /** Where a capped list stops being complete: the day after its oldest row (0 = not capped). */
    fun reliableFrom(oldestTs: Long?, size: Int, cap: Int, cal: ChallengeCalendar): Long =
        if (oldestTs == null || size < cap) 0L else dayStartMs(dayIdxOf(oldestTs, cal) + 1, cal)

    /** Days counted from another first day mean nothing here: start afresh. */
    fun memoryFor(cal: ChallengeCalendar, mem: ChallengeMemory): ChallengeMemory =
        if (mem.start == null || mem.start == cal.deal.start.toString()) mem else ChallengeMemory()

    fun update(
        now: Long, cal: ChallengeCalendar, data: ChallengeData?, memory: ChallengeMemory, quiz: QuizScores = QuizScores(),
    ): Pair<ChallengeState, ChallengeMemory> {
        val deal = cal.deal
        val mem = memoryFor(cal, memory)
        val todayIdx = dayIdxOf(now, cal)
        val curIdx = max(0, challengeIndexAt(now, cal))
        val days = HashMap(mem.days)

        // Fresh days: every day the request fully covered and whose lists were not cut.
        fun freshDay(idx: Int): ChallengeDay? {
            if (data == null) return null
            val start = dayStartMs(idx, cal)
            if (start < data.fetchedFromMs || start < data.reliableFromMs || idx > todayIdx) return null
            return summarizeDay(idx, now, cal, data.readings, data.food, data.doses, data.sport, data.expectsBasal)
        }
        fun dayOf(idx: Int): ChallengeDay? {
            if (idx > todayIdx) return null
            val f = freshDay(idx)
            if (f != null) {
                val m = merge(f, days[idx])
                if (m.complete) days[idx] = m
                return m
            }
            return days[idx]
        }
        fun daysOf(index: Int): List<ChallengeDay?> = (0 until LENGTH_DAYS).map { dayOf(index * LENGTH_DAYS + it) }

        val finals = HashMap(mem.finals)
        val announced = HashMap(mem.announced)

        // The reference fortnight (before challenge 1). Its zigzag figure is the yardstick of every
        // challenge; it is frozen once it is over and at least half of it could be read.
        val frozenRef = finals[-1]
        val baselineDays = if (frozenRef == null) daysOf(-1) else null
        val baselineZig: Double? = frozenRef?.zigzag ?: baselineDays?.let { d ->
            aggregate(-1, now, cal, d, deal.fallbackRef).zigzag
        }
        val ref = if (baselineZig != null && baselineZig > 0) ChallengeRef(baselineZig, true) else deal.fallbackRef
        val baseline: ChallengeResult? = if (frozenRef != null) frozenResult(frozenRef, cal, ref) else {
            val r = aggregate(-1, now, cal, baselineDays!!, ref)
            val readDays = r.days.count { it != null }
            if (r.pct != null && r.finished && readDays >= LENGTH_DAYS / 2) {
                finals[-1] = ChallengeFinal(-1, r.pct, false, readDays < LENGTH_DAYS, r.hyperPct, r.hypoPct, r.severePct)
            }
            if (r.pct != null) r else null
        }

        fun scored(k: Int) = aggregate(k, now, cal, daysOf(k), ref, quiz.pts[k] ?: 0.0, quiz.course[k] ?: 0.0, quiz.courseMax[k] ?: 0.0)
        val current = scored(curIdx)
        fun paid(r: ChallengeResult): ChallengeResult = r.copy(rewardEur = if (r.finished) deal.rewardOf(r.grade) else 0)

        // Finished challenges: frozen past the grace, live before it (a late entry still counts).
        val finished = ArrayList<ChallengeResult>()
        for (k in curIdx - 1 downTo 0) {
            val fz = finals[k]
            if (fz != null) { finished.add(paid(frozenResult(fz, cal, ref))); continue }
            val r = scored(k)
            // An amount announced on this phone is never taken back.
            val a = announced[k]
            val shown = paid(
                if (a != null && deal.rewardAt(a) > 0 && (r.pct ?: 0) < a) r.copy(pct = a, grade = ChallengeGrade.of(a)) else r,
            )
            val quizRead = k in quiz.read || now >= r.endMs + QUIZ_WAIT_MS
            if (now >= r.endMs + GRACE_MS && shown.pct != null && quizRead) {
                finals[k] = ChallengeFinal(k, shown.pct, shown.won, shown.partial, shown.hyperPct, shown.hypoPct, shown.severePct)
                finished.add(shown.copy(frozen = true))
            } else finished.add(shown)
        }

        val wonCount = finished.count { it.won }
        val total = finished.sumOf { it.rewardEur }

        // Announce the challenge that just ended — once per phone, and again only if a late entry
        // raised what it pays during the grace (never the other way round).
        val last = finished.firstOrNull()
        val celebration = last?.takeIf {
            it.pct != null && now - it.endMs < 7 * DAY &&
                (announced[it.index] == null || it.rewardEur > deal.rewardAt(announced[it.index]))
        }?.let { ChallengeCelebration(it, it.won, it.rewardEur, total, curIdx, deal.topReward) }

        // Forget days nobody needs any more: older than the previous challenge, once frozen.
        val keepFrom = min(
            if (finals[-1] == null) -LENGTH_DAYS else Int.MAX_VALUE,
            (curIdx - 1).coerceAtLeast(0) * LENGTH_DAYS,
        )
        val pruned = days.filterKeys { it >= keepFrom }

        val state = ChallengeState(
            deal = deal, current = current, finished = finished, baseline = baseline,
            totalWonEur = total, wonCount = wonCount, celebration = celebration, computedAt = now,
            fresh = data != null,
        )
        // The score remembered for the next opening: only one computed WITH today (a memory-only pass
        // misses today's meals and would overwrite the right figure with a lower one).
        val keptPct = mem.lastPct.takeIf { mem.lastIndex == curIdx }
        return state to ChallengeMemory(
            days = pruned, finals = finals, announced = announced,
            lastIndex = curIdx, lastPct = if (data != null) current.pct ?: keptPct else keptPct,
            start = deal.start.toString(),
        )
    }

    /** The phone showed the end of [index] at [pct]: remember it (the best one shown). */
    fun markCelebrated(mem: ChallengeMemory, index: Int, pct: Int): ChallengeMemory =
        mem.copy(announced = mem.announced + (index to max(pct, mem.announced[index] ?: Int.MIN_VALUE)))

    private fun frozenResult(f: ChallengeFinal, cal: ChallengeCalendar, ref: ChallengeRef): ChallengeResult = ChallengeResult(
        index = f.index, startMs = challengeStartMs(f.index, cal), endMs = challengeEndMs(f.index, cal),
        started = true, finished = true, days = List(LENGTH_DAYS) { null }, ref = ref,
        mealsAvg = null, insulinAvg = null,
        hyperPct = f.hyperPct, hypoPct = f.hypoPct, severePct = f.severePct,
        zigzagScore = ChallengeEngine.weighted(f.hyperPct, f.hypoPct, f.severePct)?.let { ref.score(it) }, sportDays = 0, sportExpected = 0.0, sportScore = 0.0,
        pct = f.pct, grade = ChallengeGrade.of(f.pct), frozen = true, partial = f.partial,
    )
}
