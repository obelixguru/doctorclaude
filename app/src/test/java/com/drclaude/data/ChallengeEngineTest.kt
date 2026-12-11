package com.drclaude.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.sin

/**
 * The 2-week challenge: zigzags halved, insulin BEFORE the meal, and the settings that come from the
 * server (the first day, what each step wins) — every figure below is an example.
 * What these lock in:
 *  - the calendar (day 0 = the first day of the deal; 14-day challenges,
 *    daylight-saving safe);
 *  - the zigzags = % hyper + 3 × % hypo (+ 2 × % under 54), scored against the fortnight before:
 *    nothing at the same level, everything at half — and trading hypers for hypos LOSES points;
 *  - a meal's dose counts in full BEFORE the first bite, half during, almost nothing after; one dose
 *    per meal; a rescue or a snack never asks for one; a meal started low may be eaten first;
 *  - the other half of the insulin is the routine: the slow one once a day, the rapid one of the
 *    evening. A second slow dose, or a dose without a meal at a good glucose, is worth nothing;
 *  - a challenge keeps the rules it began with: the second set starts with n°2;
 *  - an amount announced is never taken back, a late entry can only raise it;
 *  - a failed download is never read as "nothing noted".
 */
class ChallengeEngineTest {

    private val tz: TimeZone = TimeZone.getTimeZone("Europe/Paris")
    private val e = ChallengeEngine
    private val deal = ChallengeDeal(
        start = LocalDate.of(2024, 6, 3), // a Monday
        rewards = mapOf(ChallengeGrade.B to 10, ChallengeGrade.B_PLUS to 20, ChallengeGrade.A to 30, ChallengeGrade.A_PLUS to 40),
        ref = 45.0,
    )
    private val cal = ChallengeCalendar(deal, tz)
    private val ref50 = ChallengeRef(50.0, true)
    /** The quizzes of challenge 1 were read from the server: its result may be frozen. */
    private val quizRead = QuizScores(read = setOf(0))

    private fun at(day: Int, h: Int, m: Int = 0): Long = e.dayStartMs(day, cal) + h * 3_600_000L + m * 60_000L

    /** A calm curve (110 ± 20, never out of range), one reading every 5 min. */
    private fun calm(fromDay: Int, toDayExcl: Int, spikes: Map<Long, Int> = emptyMap()): List<GlucoseReading> {
        val out = ArrayList<GlucoseReading>()
        var t = e.dayStartMs(fromDay, cal)
        val end = e.dayStartMs(toDayExcl, cal)
        var i = 0
        while (t < end) {
            out.add(GlucoseReading(t, spikes[t] ?: (110 + 20 * sin(i / 12.0)).toInt()))
            t += 5 * 60_000L; i++
        }
        return out
    }

    /** A curve with exactly [hyperOf24] readings in 24 above 180 (250), [hypoOf24] under 70 (62) and
     *  [severeOf24] under 54 (48); the rest at 120. 288 readings a day = 12 whole cycles. */
    private fun curve(fromDay: Int, toDayExcl: Int, hyperOf24: Int, hypoOf24: Int = 0, severeOf24: Int = 0): List<GlucoseReading> {
        val out = ArrayList<GlucoseReading>()
        var t = e.dayStartMs(fromDay, cal)
        val end = e.dayStartMs(toDayExcl, cal)
        var i = 0
        while (t < end) {
            val k = i % 24
            val v = when {
                k < hyperOf24 -> 250
                k >= 24 - severeOf24 -> 48
                k >= 24 - severeOf24 - hypoOf24 -> 62
                else -> 120
            }
            out.add(GlucoseReading(t, v))
            t += 5 * 60_000L; i++
        }
        return out
    }

    private val fiveAWeek = setOf(0, 1, 2, 3, 4, 7, 8, 9, 10, 11)

    private data class Log(val food: List<ChallengeFood>, val doses: List<ChallengeDose>, val sport: List<Long>)

    private val none = Log(emptyList(), emptyList(), emptyList())

    /** Three noted meals of 50 g, each with its rapid dose 5 min BEFORE, the slow insulin at night;
     *  sport on [sportDays]. */
    private fun perfect(days: IntRange, sportDays: Set<Int> = emptySet()): Log {
        val food = ArrayList<ChallengeFood>()
        val doses = ArrayList<ChallengeDose>()
        val sport = ArrayList<Long>()
        for (d in days) {
            food += ChallengeFood(at(d, 8), 50); doses += ChallengeDose(at(d, 7, 55), false)
            food += ChallengeFood(at(d, 13), 50); doses += ChallengeDose(at(d, 12, 55), false)
            food += ChallengeFood(at(d, 20), 50); doses += ChallengeDose(at(d, 19, 55), false)
            doses += ChallengeDose(at(d, 21), true)
            if (d in sportDays) sport += at(d, 17)
        }
        return Log(food, doses, sport)
    }

    private fun data(log: Log, readings: List<GlucoseReading>, from: Long = e.challengeStartMs(-1, cal)) =
        ChallengeData(from, 0L, readings, log.food, log.doses, log.sport, expectsBasal = true)

    private fun day(food: List<ChallengeFood>, doses: List<ChallengeDose>, readings: List<GlucoseReading> = calm(0, 1), basal: Boolean = false, now: Long = at(1, 8)) =
        e.summarizeDay(0, now, cal, readings, food, doses, emptyList(), basal)

    private fun timingOf(doseAt: Long?, mealAt: Long = at(0, 13), readings: List<GlucoseReading> = calm(0, 1)): DoseTiming =
        day(listOf(ChallengeFood(mealAt, 60)), listOfNotNull(doseAt?.let { ChallengeDose(it, false) }), readings).meals.single().timing

    // ── Calendar ──────────────────────────────────────────────────────────────────────────────

    @Test
    fun dayZero_isTheDealsFirstDay_atLocalMidnight() {
        val c = Calendar.getInstance(tz).apply { timeInMillis = e.dayStartMs(0, cal) }
        assertEquals(2024, c.get(Calendar.YEAR))
        assertEquals(Calendar.JUNE, c.get(Calendar.MONTH))
        assertEquals(3, c.get(Calendar.DAY_OF_MONTH))
        assertEquals(0, c.get(Calendar.HOUR_OF_DAY))
        assertEquals(-1, e.dayIdxOf(at(-1, 23, 59), cal))
        // 14 days later, at midnight, the second one opens on the same day of the week.
        val end = Calendar.getInstance(tz).apply { timeInMillis = e.challengeEndMs(0, cal) }
        assertEquals(17, end.get(Calendar.DAY_OF_MONTH))
        assertEquals(Calendar.MONDAY, end.get(Calendar.DAY_OF_WEEK))
        assertEquals(-1, e.challengeIndexAt(at(-1, 23), cal))
        assertEquals(0, e.challengeIndexAt(at(0, 0, 1), cal))
        assertEquals(0, e.challengeIndexAt(at(13, 23, 59), cal))
        assertEquals(1, e.challengeIndexAt(at(14, 0, 1), cal))
        assertEquals(e.dayStartMs(14, cal), e.challengeEndMs(0, cal))
        // Another first day.
        val other = ChallengeCalendar(deal.copy(start = LocalDate.of(2024, 6, 6)), tz)
        assertEquals(at(3, 0), e.dayStartMs(0, other))
    }

    @Test
    fun dayIndex_survivesDaylightSavingChanges() {
        // Spans the autumn and spring clock changes.
        for (i in -30..400) {
            assertEquals("day $i", i, e.dayIdxOf(e.dayStartMs(i, cal) + 60_000L, cal))
            assertEquals("day $i evening", i, e.dayIdxOf(e.dayStartMs(i + 1, cal) - 60_000L, cal))
        }
    }

    // ── Grades and money ──────────────────────────────────────────────────────────────────────

    @Test
    fun grades_followTheLadder_andPayWhatTheDealSays() {
        assertEquals(ChallengeGrade.A_PLUS, ChallengeGrade.of(100))
        assertEquals(ChallengeGrade.A_PLUS, ChallengeGrade.of(95))
        assertEquals(ChallengeGrade.A, ChallengeGrade.of(94))
        assertEquals(ChallengeGrade.A, ChallengeGrade.of(90))
        assertEquals(ChallengeGrade.B_PLUS, ChallengeGrade.of(89))
        assertEquals(ChallengeGrade.B_PLUS, ChallengeGrade.of(80))
        assertEquals(ChallengeGrade.B, ChallengeGrade.of(79))
        assertEquals(ChallengeGrade.B, ChallengeGrade.of(70))
        assertEquals(ChallengeGrade.C, ChallengeGrade.of(69))
        assertEquals(ChallengeGrade.C, ChallengeGrade.of(60))
        assertEquals(ChallengeGrade.D, ChallengeGrade.of(50))
        assertEquals(ChallengeGrade.E, ChallengeGrade.of(49))
        assertEquals(ChallengeGrade.E, ChallengeGrade.of(0))
        assertEquals(40, deal.rewardAt(95))
        assertEquals(30, deal.rewardAt(90))
        assertEquals(20, deal.rewardAt(80))
        assertEquals(10, deal.rewardAt(79))
        assertEquals(10, deal.rewardAt(70))
        assertEquals(0, deal.rewardAt(69))
        assertEquals(0, deal.rewardAt(null))
        assertEquals(ChallengeGrade.B, ChallengeGrade.TARGET)
        assertEquals(ChallengeGrade.B, ChallengeGrade.nextUp(42))
        assertEquals(ChallengeGrade.B_PLUS, ChallengeGrade.nextUp(70))
        assertEquals(ChallengeGrade.A, ChallengeGrade.nextUp(85))
        assertEquals(ChallengeGrade.A_PLUS, ChallengeGrade.nextUp(92))
        assertNull(ChallengeGrade.nextUp(96))
        assertEquals(listOf(10, 20, 30, 40), ChallengeGrade.PAYING.map { deal.rewardOf(it) })
        assertEquals(40, deal.topReward)
        assertEquals(0, deal.rewardOf(null))
        assertEquals(0, deal.copy(rewards = emptyMap()).rewardAt(100))
        assertTrue(ChallengeGrade.B.onPodium)
        assertFalse(ChallengeGrade.C.onPodium)
    }

    // ── Zigzags ───────────────────────────────────────────────────────────────────────────────

    @Test
    fun zigzags_countTheHypoThreeTimes_andUnder54FiveTimes() {
        assertEquals(30.0, e.weighted(30.0, 0.0, 0.0)!!, 1e-9)
        assertEquals(15.0, e.weighted(0.0, 5.0, 0.0)!!, 1e-9)
        assertEquals(5.0 * 3 + 2.0 * 2, e.weighted(0.0, 5.0, 2.0)!!, 1e-9)   // 2 % under 54 is in the 5 % under 70
        assertNull(e.weighted(null, 1.0, 0.0))
        val d = day(emptyList(), emptyList(), curve(0, 1, hyperOf24 = 6, hypoOf24 = 1, severeOf24 = 1))
        assertEquals(25.0, d.hyperPct!!, 1e-9)
        assertEquals(100.0 * 2 / 24, d.hypoPct!!, 1e-9)                    // both the 62 and the 48
        assertEquals(100.0 / 24, d.severePct!!, 1e-9)
        assertEquals(25.0 + 3 * 100.0 * 2 / 24 + 2 * 100.0 / 24, d.zigzag!!, 1e-9)
    }

    @Test
    fun theYardstick_nothingAtTheSameLevel_everythingAtHalf() {
        assertEquals(25.0, ref50.target, 1e-9)
        assertEquals(0.0, ref50.score(50.0), 1e-9)
        assertEquals(0.0, ref50.score(70.0), 1e-9)       // worse than before: no points, never below 0
        assertEquals(0.5, ref50.score(37.5), 1e-9)
        assertEquals(1.0, ref50.score(25.0), 1e-9)
        assertEquals(1.0, ref50.score(5.0), 1e-9)
        assertEquals(0.5, ref50.cut(25.0), 1e-9)
        // Already low before: the goal never goes under the floor.
        val low = ChallengeRef(12.0, true)
        assertEquals(e.ZIGZAG_FLOOR, low.target, 1e-9)
        assertEquals(1.0, low.score(10.0), 1e-9)
        assertTrue(low.score(12.0) > 0.0)
    }

    @Test
    fun tradingHypersForHypos_losesPoints() {
        // Before: 33 % hyper. "More insulin": 17 % hyper but 8 % hypo — fewer hypers, a worse score.
        val hyperOnly = day(emptyList(), emptyList(), curve(0, 1, hyperOf24 = 8))
        val swapped = day(emptyList(), emptyList(), curve(0, 1, hyperOf24 = 4, hypoOf24 = 2))
        assertTrue(swapped.hyperPct!! < hyperOnly.hyperPct!!)
        assertTrue("${swapped.zigzag} vs ${hyperOnly.zigzag}", swapped.zigzag!! > hyperOnly.zigzag!!)
        assertTrue(ref50.score(swapped.zigzag!!) < ref50.score(hyperOnly.zigzag!!))
    }

    @Test
    fun tooFewReadings_noZigzagFigure() {
        val few = calm(0, 1).take(20)
        val d = day(emptyList(), emptyList(), few)
        assertNull(d.hyperPct)
        assertNull(d.zigzag)
    }

    // ── Insulin BEFORE ────────────────────────────────────────────────────────────────────────

    @Test
    fun perfectDay_isFullMarks() {
        val log = perfect(0..0, setOf(0))
        val d = e.summarizeDay(0, at(1, 8), cal, calm(0, 1), log.food, log.doses, log.sport, true)
        assertTrue(d.complete)
        assertEquals(3, d.foodMoments)
        assertEquals(3, d.evaluatedMeals)
        assertEquals(3, d.mealsBefore)
        assertEquals(1.0, d.mealScore!!, 1e-9)
        assertEquals(1.0, d.insulinScore!!, 1e-9)
        assertEquals(0.0, d.zigzag!!, 1e-9)
        assertTrue(d.sport)
        assertEquals(1.0, d.dayScore(ref50)!!, 1e-9)
    }

    @Test
    fun theDose_countsInFullBefore_halfDuring_almostNothingAfter() {
        val meal = at(0, 13)
        assertEquals(DoseTiming.BEFORE, timingOf(meal - 50 * 60_000L))
        assertEquals(DoseTiming.BEFORE, timingOf(meal - 5 * 60_000L))
        assertEquals(DoseTiming.BEFORE, timingOf(meal))                     // noted with the meal
        assertEquals(DoseTiming.BEFORE, timingOf(meal + 5 * 60_000L))
        assertEquals(DoseTiming.DURING, timingOf(meal + 20 * 60_000L))
        assertEquals(DoseTiming.LATE, timingOf(meal + 90 * 60_000L))       // the correction, once high
        assertEquals(DoseTiming.NONE, timingOf(meal + 4 * 3_600_000L))     // too far: not this meal's
        assertEquals(DoseTiming.NONE, timingOf(meal - 2 * 3_600_000L))     // too early: not this meal's
        assertEquals(DoseTiming.NONE, timingOf(null))
        assertEquals(1.0, DoseTiming.BEFORE.credit, 1e-9)
        assertEquals(0.5, DoseTiming.DURING.credit, 1e-9)
        assertTrue(DoseTiming.LATE.credit < DoseTiming.DURING.credit)
        assertEquals(0.0, DoseTiming.NONE.credit, 1e-9)
    }

    @Test
    fun aMealStartedLow_mayBeEatenFirst() {
        val meal = at(0, 13)
        val low = calm(0, 1, mapOf(meal to 82))
        assertEquals(DoseTiming.ATE_FIRST, timingOf(meal + 20 * 60_000L, meal, low))
        assertEquals(DoseTiming.BEFORE, timingOf(meal - 10 * 60_000L, meal, low))
        assertEquals(DoseTiming.ATE_FIRST.credit, DoseTiming.BEFORE.credit, 1e-9)
        // Not low: the same dose is "during".
        assertEquals(DoseTiming.DURING, timingOf(meal + 20 * 60_000L, meal, calm(0, 1, mapOf(meal to 150))))
    }

    @Test
    fun theDoseBefore_winsOverALaterOne_andServesOneMealOnly() {
        // Dose before lunch, a correction later: lunch is "before".
        val lunch = day(listOf(ChallengeFood(at(0, 13), 60)), listOf(ChallengeDose(at(0, 12, 50), false), ChallengeDose(at(0, 14), false)))
        assertEquals(DoseTiming.BEFORE, lunch.meals.single().timing)
        // Two meals 3 h apart, one dose before the first: the second has none.
        val two = day(
            listOf(ChallengeFood(at(0, 13), 60), ChallengeFood(at(0, 16), 60)),
            listOf(ChallengeDose(at(0, 12, 55), false)),
        )
        assertEquals(listOf(DoseTiming.BEFORE, DoseTiming.NONE), two.meals.map { it.timing })
        // A dose between them is the second's "before", not the first's "late".
        val three = day(
            listOf(ChallengeFood(at(0, 13), 60), ChallengeFood(at(0, 16), 60)),
            listOf(ChallengeDose(at(0, 12, 55), false), ChallengeDose(at(0, 15, 45), false)),
        )
        assertEquals(listOf(DoseTiming.BEFORE, DoseTiming.BEFORE), three.meals.map { it.timing })
        // A dose just before the next meal, still inside the first one's "late" window: it is the
        // next meal's "before", never the first one's "late".
        val near = day(
            listOf(ChallengeFood(at(0, 13), 60), ChallengeFood(at(0, 15), 60)),
            listOf(ChallengeDose(at(0, 14, 50), false)),
        )
        assertEquals(listOf(DoseTiming.NONE, DoseTiming.BEFORE), near.meals.map { it.timing })
    }

    @Test
    fun dishAndDessert_areOneMeal() {
        val food = listOf(ChallengeFood(at(0, 13), 40), ChallengeFood(at(0, 13, 40), 25))
        val d = day(food, listOf(ChallengeDose(at(0, 13), false)))
        assertEquals(1, d.foodMoments)
        assertEquals(1, d.meals.size)
        assertEquals(65, d.meals.single().carbsG)
        assertEquals(1, d.mealsBefore)
    }

    /** Lunch and dinner with their insulin before, the slow one at 7:00. */
    private val routineFood = listOf(ChallengeFood(at(0, 13), 60), ChallengeFood(at(0, 21), 60))
    private val lunchDose = ChallengeDose(at(0, 12, 50), false)
    private val dinnerDose = ChallengeDose(at(0, 20, 50), false)
    private val slow = ChallengeDose(at(0, 7), true)

    @Test
    fun theInsulin_isHalfBeforeTheMeals_halfMorningAndEvening() {
        fun of(vararg doses: ChallengeDose, food: List<ChallengeFood> = routineFood) = day(food, doses.toList(), basal = true)
        val all = of(slow, lunchDose, dinnerDose)
        assertEquals(true, all.morning); assertEquals(true, all.evening)
        assertEquals(1.0, all.insulinScore!!, 1e-9)
        // The slow one forgotten: a quarter less.
        val noSlow = of(lunchDose, dinnerDose)
        assertEquals(false, noSlow.morning)
        assertEquals(0.75, noSlow.insulinScore!!, 1e-9)
        // The dinner's forgotten: half of the meals' part, and the evening.
        val noDinner = of(slow, lunchDose)
        assertEquals(false, noDinner.evening)
        assertEquals(0.5, noDinner.insulinScore!!, 1e-9)
        // The dinner's noted after eating: the evening is done, the "before" is not.
        val late = of(slow, lunchDose, ChallengeDose(at(0, 22), false))
        assertEquals(true, late.evening)
        assertEquals(0.5 * (1 + DoseTiming.LATE.credit) / 2 + 0.5, late.insulinScore!!, 1e-9)
        // Nothing noted at all in the evening of a finished day: missing.
        assertEquals(false, of(slow, lunchDose, food = routineFood.take(1)).evening)
        // Who takes no slow insulin is not asked for one.
        assertNull(day(routineFood, listOf(lunchDose, dinnerDose)).morning)
        assertEquals(1.0, day(routineFood, listOf(lunchDose, dinnerDose)).insulinScore!!, 1e-9)
    }

    @Test
    fun aSecondSlowDose_orADoseForNothing_isWorthNothing() {
        // The slow insulin is once a day: a second one in the evening changes nothing at all.
        val once = day(routineFood.take(1), listOf(slow, lunchDose), basal = true)
        val twice = day(routineFood.take(1), listOf(slow, lunchDose, ChallengeDose(at(0, 19), true)), basal = true)
        assertEquals(once.insulinScore!!, twice.insulinScore!!, 1e-9)
        assertEquals(once.evening, twice.evening)
        // A rapid dose in the evening without a meal, at a good glucose: nothing gained.
        val alone = ChallengeDose(at(0, 22), false)
        assertEquals(once.insulinScore!!, day(routineFood.take(1), listOf(slow, lunchDose, alone), basal = true).insulinScore!!, 1e-9)
        // The same one at 250: a correction, the evening was looked after.
        assertEquals(true, day(routineFood.take(1), listOf(slow, lunchDose, alone), calm(0, 1, mapOf(at(0, 22) to 250)), basal = true).evening)
    }

    @Test
    fun theEvening_isNotAskedBeforeItIsOver() {
        // 20:00, nothing noted since lunch: the evening is not missing yet.
        assertNull(day(routineFood.take(1), listOf(slow, lunchDose), basal = true, now = at(0, 20)).evening)
        // Dinner just eaten, its dose not noted yet: still time.
        assertNull(day(routineFood, listOf(slow, lunchDose), basal = true, now = at(0, 21, 30)).evening)
    }

    @Test
    fun twoMealsADay_areNearlyEverything() {
        fun of(n: Int) = day(List(n) { ChallengeFood(at(0, 8 + 5 * it), 50) }, emptyList()).mealScore!!
        assertEquals(listOf(0.0, 0.4, 0.8, 1.0, 1.0), (0..3).map { of(it) } + 1.0)
    }

    @Test
    fun theParts_andTheQuiz_makeAHundred() {
        assertEquals(listOf(50.0, 20.0, 15.0, 10.0, 5.0), e.RULES.let { listOf(it.zigzag, it.insulin, it.meals, it.sport) } + QuizRules.MAX_BONUS)
        assertEquals(100.0, e.RULES.total + QuizRules.MAX_BONUS, 1e-9)
    }

    @Test
    fun theRunningChallenge_isScoredWithTheSameScaleAsTheNextOnes() {
        // Two meals noted, lunch with its insulin before, a forgotten dinner dose, the slow one taken.
        for (dayIdx in listOf(0, 14)) {
            val shift = e.dayStartMs(dayIdx, cal) - e.dayStartMs(0, cal)
            val d = e.summarizeDay(dayIdx, at(dayIdx + 1, 8), cal, calm(dayIdx, dayIdx + 1),
                routineFood.map { it.copy(ts = it.ts + shift) }, listOf(slow, lunchDose).map { it.copy(ts = it.ts + shift) }, emptyList(), true)
            assertEquals(0.8, d.mealScore!!, 1e-9)
            assertEquals(0.5 * 0.5 + 0.5 * 0.5, d.insulinScore!!, 1e-9)
        }
    }

    @Test
    fun aDayRememberedWithOtherRules_isScoredAgain() {
        // The days kept on the phone may have been scored with the scale of an earlier version.
        val log = perfect(0..12)
        val food = log.food.filterIndexed { i, _ -> i % 3 != 0 }   // two meals a day
        val readings = calm(0, 13)
        val days = List(14) { d ->
            if (d > 12) null
            else e.summarizeDay(d, at(13, 8), cal, readings, food, log.doses, emptyList(), true).under(e.RULES.copy(insulinBefore = 0.75, mealCredit = listOf(0.0, 1.0 / 3, 2.0 / 3, 1.0)))
        }
        val r = e.aggregate(0, at(13, 8), cal, days, ref50)
        assertEquals(0.8, r.days[0]!!.mealScore!!, 1e-9)
        assertEquals(15.0 * 0.8, r.mealsPts!!, 1e-9)
        assertEquals(50.0, r.zigzagPts!!, 1e-9)
    }

    @Test
    fun hypoRescue_andSmallSnack_neverAskForInsulin() {
        val lowAt = at(0, 16)
        val readings = calm(0, 1, mapOf(lowAt to 58))
        val food = listOf(
            ChallengeFood(lowAt, 40),          // eaten at 58 mg/dL: a rescue, whatever the grams
            ChallengeFood(at(0, 18), 12),      // a 12 g snack
        )
        val d = day(food, emptyList(), readings)
        assertEquals(2, d.foodMoments)
        assertTrue(d.meals.isEmpty())
        // Food noted, none of it needed insulin: the insulin side is neutral, not a zero.
        assertNull(d.insulinScore)
        val withBasal = e.summarizeDay(0, at(1, 8), cal, readings, food, listOf(ChallengeDose(at(0, 21), true)), emptyList(), true)
        assertEquals(1.0, withBasal.insulinScore!!, 1e-9)
    }

    @Test
    fun unknownCarbs_countAsARealMeal() {
        val d = day(listOf(ChallengeFood(at(0, 13), null)), emptyList())
        assertEquals(1, d.meals.size)
        assertEquals(DoseTiming.NONE, d.meals.single().timing)
        assertEquals(0.0, d.insulinScore!!, 1e-9)
    }

    @Test
    fun extraDoses_neverEarnMore() {
        val log = perfect(0..0)
        val extra = log.doses + ChallengeDose(at(0, 15), false) + ChallengeDose(at(0, 16), false) + ChallengeDose(at(0, 23), false)
        val d = e.summarizeDay(0, at(1, 8), cal, calm(0, 1), log.food, extra, emptyList(), true)
        assertEquals(3, d.mealsBefore)                  // one dose per meal, at most
        assertEquals(1.0, d.insulinScore!!, 1e-9)       // already the ceiling
    }

    @Test
    fun thePeak_isTheHighestIn3hAfterTheMeal() {
        val meal = at(0, 13)
        val readings = calm(0, 1, mapOf(meal to 140, meal + 90 * 60_000L to 260, meal + 4 * 3_600_000L to 330))
        val m = day(listOf(ChallengeFood(meal, 60)), emptyList(), readings).meals.single()
        assertEquals(140, m.startMgDl)
        assertEquals(260, m.peakMgDl)                   // the 330 is 4 h later: not this meal's
    }

    @Test
    fun today_countsOnlyTheMealTimesAlreadyPassed() {
        val breakfast = listOf(ChallengeFood(at(0, 8), 50))
        val dose = listOf(ChallengeDose(at(0, 7, 50), false))
        // 9:00 — nothing due yet: no meal score at all (not a zero).
        val early = e.summarizeDay(0, at(0, 9), cal, calm(0, 1), emptyList(), emptyList(), emptyList(), true)
        assertEquals(0, early.mealsExpected)
        assertNull(early.mealScore)
        assertNull(early.insulinScore)                  // the slow insulin may come tonight
        // 12:00 — breakfast is due and was noted, its insulin before.
        val noon = e.summarizeDay(0, at(0, 12), cal, calm(0, 1), breakfast, dose, emptyList(), true)
        assertEquals(1, noon.mealsExpected)
        assertEquals(1.0, noon.mealScore!!, 1e-9)
        assertEquals(1.0, noon.insulinScore!!, 1e-9)
        // 16:00 — lunch is due too, and missing.
        val after = e.summarizeDay(0, at(0, 16), cal, calm(0, 1), breakfast, dose, emptyList(), true)
        assertEquals(2, after.mealsExpected)
        assertEquals(0.5, after.mealScore!!, 1e-9)
    }

    @Test
    fun aMealJustEaten_isPending_until2hAfter() {
        val meal = listOf(ChallengeFood(at(0, 13), 60))
        val soon = day(meal, emptyList(), now = at(0, 14))
        assertEquals(1, soon.pendingMeals)
        assertEquals(DoseTiming.PENDING, soon.meals.single().timing)
        assertNull(soon.insulinScore)                   // not counted against anyone yet
        val late = day(meal, emptyList(), now = at(0, 15, 30))
        assertEquals(0, late.pendingMeals)
        assertEquals(0.0, late.insulinScore!!, 1e-9)
    }

    @Test
    fun aDayWithNothingNoted_isZeroNotEmpty() {
        val d = e.summarizeDay(0, at(1, 8), cal, calm(0, 1), emptyList(), emptyList(), emptyList(), true)
        assertEquals(0.0, d.mealScore!!, 1e-9)
        assertEquals(0.0, d.insulinScore!!, 1e-9)
    }

    // ── A whole challenge ─────────────────────────────────────────────────────────────────────

    @Test
    fun sport_givesTheBenefitOfTheDoubtEarlyOn() {
        val r = e.aggregate(0, at(0, 12), cal, List(14) { null }, ref50)
        assertTrue(r.sportScore > 0.8)
        assertNull(r.pct)                                // nothing else to score yet
        val late = e.aggregate(0, at(13, 12), cal, List(14) { null }, ref50)
        assertTrue(late.sportScore < 0.1)
    }

    @Test
    fun sport_twoDaysAWeekAtFirst_thenFive_andTodayIsNeverHeldAgainstIt() {
        fun score(index: Int, sportDays: List<Int>, now: Long): Double {
            val log = perfect(0..27, sportDays.map { index * 14 + it }.toSet())
            val days = List(14) { e.summarizeDay(index * 14 + it, now, cal, emptyList(), log.food, log.doses, log.sport, true) }
            return e.aggregate(index, now, cal, days, ref50).sportScore
        }
        assertEquals(1.0, score(0, listOf(1, 4, 8, 11), at(14, 1)), 1e-9)
        assertEquals(0.4, score(1, listOf(1, 4, 8, 11), at(28, 1)), 1e-9)
        assertEquals(1.0, score(1, fiveAWeek.toList(), at(28, 1)), 1e-9)
        // Two days done, both with sport: nothing is lost while the third one is still running.
        assertEquals(1.0, score(1, listOf(0, 1), at(16, 20)), 1e-9)
    }

    @Test
    fun noScore_fromTheCurveAlone() {
        // The first morning, 9:00: a night in hyper, nothing to note yet — no "E" before breakfast.
        val d = e.summarizeDay(0, at(0, 9), cal, curve(0, 1, hyperOf24 = 12).filter { it.timestampMs < at(0, 9) }, emptyList(), emptyList(), emptyList(), false)
        assertNotNull(d.zigzag)
        val r = e.aggregate(0, at(0, 9), cal, listOf(d) + List(13) { null }, ref50)
        assertNotNull(r.zigzagScore)
        assertNull(r.pct)
    }

    @Test
    fun beforeTheStart_nothingIsScored() {
        val (st, mem) = e.update(at(-1, 18), cal, data(none, emptyList()), ChallengeMemory())
        // The fortnight before is still running (the last evening counts): not frozen yet.
        assertNotNull(st.baseline)
        assertNull(mem.finals[-1])
        assertEquals(0, st.current.index)
        assertFalse(st.current.started)
        assertNull(st.current.pct)
        assertTrue(st.finished.isEmpty())
        assertNull(st.celebration)
    }

    @Test
    fun theFortnightBefore_isTheYardstick_frozenWithItsHyperAndHypo() {
        val log = perfect(-14..-1)
        val (st, mem) = e.update(at(0, 9), cal, data(log, curve(-14, 0, hyperOf24 = 12)), ChallengeMemory())
        assertNotNull(st.baseline)
        assertEquals(-1, st.baseline!!.index)
        val f = mem.finals[-1]
        assertNotNull(f)
        assertEquals(50.0, f!!.hyperPct!!, 1e-6)
        assertEquals(50.0, f.zigzag!!, 1e-6)
        assertEquals(50.0, st.current.ref.baseline, 1e-6)
        assertTrue(st.current.ref.measured)
        // Once frozen it is no longer fetched, and it stays the yardstick with no data at all.
        assertEquals(e.challengeStartMs(0, cal), e.fetchFromMs(at(3, 9), cal, mem))
        assertEquals(e.challengeStartMs(-1, cal), e.fetchFromMs(at(3, 9), cal, ChallengeMemory()))
        val (later, _) = e.update(at(3, 9), cal, null, mem)
        assertEquals(50.0, later.current.ref.baseline, 1e-6)
    }

    @Test
    fun withoutAnyReference_theDealsOwnIsUsed() {
        val (st, _) = e.update(at(2, 9), cal, data(perfect(0..1), calm(0, 3)), ChallengeMemory())
        assertFalse(st.current.ref.measured)
        assertEquals(45.0, st.current.ref.baseline, 1e-9)
        val bare = ChallengeCalendar(deal.copy(ref = null), tz)
        val (none, _) = e.update(at(2, 9), bare, data(perfect(0..1), calm(0, 3)), ChallengeMemory())
        assertEquals(e.NO_REF, none.current.ref.baseline, 1e-9)
    }

    /** Challenge 1 with every note perfect, sport five days a week, the fortnight before at 50 % hyper. */
    private fun fortnight(hyperOf24: Int): Pair<ChallengeState, ChallengeMemory> {
        val log = perfect(0..13, fiveAWeek)
        val readings = curve(-14, 0, hyperOf24 = 12) + curve(0, 14, hyperOf24 = hyperOf24)
        return e.update(e.challengeEndMs(0, cal) + 3_600_000L, cal, data(log, readings), ChallengeMemory())
    }

    @Test
    fun theZigzagsDecideTheMoney() {
        // Same zigzags as before: notes alone are 45 % — nothing won.
        val (same, _) = fortnight(12)
        assertEquals(45, same.finished.single().pct)
        assertEquals(0, same.totalWonEur)
        // 37.5 % hyper (−25 %): B.
        val (b, _) = fortnight(9)
        assertEquals(70, b.finished.single().pct)
        assertEquals(10, b.finished.single().rewardEur)
        // 29 % hyper (−42 %): B+.
        val (bPlus, _) = fortnight(7)
        assertEquals(ChallengeGrade.B_PLUS, bPlus.finished.single().grade)
        assertEquals(20, bPlus.totalWonEur)
        // 25 % hyper (halved): A+, even without a quiz.
        val (aPlus, _) = fortnight(6)
        assertEquals(95, aPlus.finished.single().pct)
        assertEquals(40, aPlus.totalWonEur)
    }

    @Test
    fun perfectFortnight_isAnA_plus_andIsAnnouncedOnce() {
        val (st, mem) = fortnight(6)
        val now = e.challengeEndMs(0, cal) + 3_600_000L
        assertEquals(1, st.current.index)
        val ch1 = st.finished.single()
        assertEquals(ChallengeGrade.A_PLUS, ch1.grade)
        assertTrue(ch1.won)
        val cel = st.celebration
        assertNotNull(cel)
        assertTrue(cel!!.won)
        assertEquals(40, cel.rewardEur)
        assertEquals(40, cel.totalWonEur)
        assertEquals(1, cel.nextIndex)
        // Seen on this phone: not again.
        val seen = e.markCelebrated(mem, 0, ch1.pct!!)
        val log = perfect(0..13, fiveAWeek)
        val (again, _) = e.update(now + 60_000L, cal, data(log, curve(-14, 0, 12) + curve(0, 14, 6)), seen)
        assertNull(again.celebration)
        assertEquals(40, again.totalWonEur)
    }

    @Test
    fun aLateEntryThatRaisesTheAmount_isAnnouncedAgain_neverTheOtherWay() {
        val (st, _) = fortnight(6)                      // 95 % now
        val now = e.challengeEndMs(0, cal) + 3_600_000L
        val log = perfect(0..13, fiveAWeek)
        val readings = curve(-14, 0, 12) + curve(0, 14, 6)
        // Announced as a loss (60 %), then a win: announced again.
        val (up, _) = e.update(now, cal, data(log, readings), e.markCelebrated(ChallengeMemory(), 0, 60))
        assertNotNull(up.celebration)
        assertTrue(up.celebration!!.won)
        // Announced at B+ (20 €), now A+ (40 €): announced again.
        val (more, _) = e.update(now, cal, data(log, readings), e.markCelebrated(ChallengeMemory(), 0, 82))
        assertEquals(40, more.celebration!!.rewardEur)
        // Announced at A+ already: nothing new.
        val (same, _) = e.update(now, cal, data(log, readings), e.markCelebrated(ChallengeMemory(), 0, st.finished.single().pct!!))
        assertNull(same.celebration)
        // markCelebrated keeps the best announced.
        assertEquals(97, e.markCelebrated(e.markCelebrated(ChallengeMemory(), 0, 97), 0, 82).announced[0])
    }

    @Test
    fun finishingAtB_wins_andStaysWonOnceFrozen() {
        val now = e.challengeEndMs(0, cal) + 3_600_000L
        val mem = e.markCelebrated(ChallengeMemory(), 0, 74)          // B, 10 € announced
        val (st, mem2) = e.update(now, cal, data(none, emptyList()), mem)
        assertEquals(ChallengeGrade.B, st.finished.single().grade)
        assertTrue(st.finished.single().won)
        assertEquals(10, st.totalWonEur)
        assertEquals(1, st.wonCount)
        val (frozen, _) = e.update(e.challengeEndMs(0, cal) + e.GRACE_MS + 60_000L, cal, null, mem2, quizRead)
        assertTrue(frozen.finished.single().frozen)
        assertEquals(10, frozen.totalWonEur)
        // Announced at B, the late entries bring A+: announced again with the new amount.
        val log = perfect(0..13, fiveAWeek)
        val (up, _) = e.update(now, cal, data(log, curve(-14, 0, 12) + curve(0, 14, 6)), mem)
        assertEquals(40, up.celebration!!.rewardEur)
    }

    @Test
    fun anAnnouncedAmount_isNeverTakenBack() {
        val now = e.challengeEndMs(0, cal) + 3_600_000L
        val mem = e.markCelebrated(ChallengeMemory(), 0, 92)          // A, 30 € announced
        // Even if the data now reads as nothing noted at all.
        val (st, mem2) = e.update(now, cal, data(none, emptyList()), mem)
        assertTrue(st.finished.single().won)
        assertEquals(ChallengeGrade.A, st.finished.single().grade)
        assertEquals(30, st.totalWonEur)
        assertNull(st.celebration)
        // ...and still after the grace, once frozen.
        val (frozen, _) = e.update(e.challengeEndMs(0, cal) + e.GRACE_MS + 60_000L, cal, null, mem2, quizRead)
        assertTrue(frozen.finished.single().frozen)
        assertTrue(frozen.finished.single().won)
        assertEquals(30, frozen.totalWonEur)
    }

    @Test
    fun aFinishedChallenge_freezesAfterTheGrace_withItsZigzags() {
        val (_, mem) = fortnight(6)
        assertNull(mem.finals[0])
        val log = perfect(0..13, fiveAWeek)
        val readings = curve(-14, 0, 12) + curve(0, 14, 6)
        val (st, mem2) = e.update(e.challengeEndMs(0, cal) + e.GRACE_MS + 60_000L, cal, data(log, readings), mem, quizRead)
        val f = mem2.finals[0]
        assertNotNull(f)
        assertTrue(f!!.won)
        assertEquals(25.0, f.hyperPct!!, 1e-6)
        assertTrue(st.finished.single().frozen)
        // Frozen: the data can be gone, the result stays — zigzag cut included.
        val (later, _) = e.update(e.challengeEndMs(1, cal) + 3_600_000L, cal, null, mem2)
        assertEquals(2, later.current.index)
        val ch1 = later.finished.last()
        assertEquals(95, ch1.pct)
        assertEquals(0.5, ch1.ref.cut(ch1.zigzag!!), 1e-6)
        assertEquals(40, later.totalWonEur)
    }

    @Test
    fun aFailedDownload_isNeverReadAsNothingNoted() {
        val log = perfect(0..2)
        val now = at(3, 7)
        val (fresh, mem) = e.update(now, cal, data(log, calm(0, 4)), ChallengeMemory())
        assertTrue(fresh.fresh)
        val pct = fresh.current.pct
        assertNotNull(pct)
        // Offline: the finished days come back from memory, not as zeros.
        val (offline, mem2) = e.update(now + 60_000L, cal, null, mem)
        assertFalse(offline.fresh)
        assertEquals(3, offline.current.days.count { it != null })
        assertEquals(1.0, offline.current.mealsAvg!!, 1e-9)
        assertEquals(3, offline.current.mealChecks.count { it.ts < at(1, 0) })
        // ...and the score kept for the next opening is still the one computed with today.
        assertEquals(pct, mem2.lastPct)
    }

    @Test
    fun aDayReadWithFewerReadings_keepsTheRememberedZigzags() {
        val log = perfect(0..0)
        val full = e.summarizeDay(0, at(1, 8), cal, curve(0, 1, 6), log.food, log.doses, emptyList(), true)
        // Later the server serves only the end of that day (its readings window moved on).
        val cut = e.summarizeDay(0, at(1, 8), cal, curve(0, 1, 6).drop(200), log.food, log.doses, emptyList(), true)
        val m = e.merge(cut, full)
        assertEquals(full.readings, m.readings)
        assertEquals(full.hyperPct!!, m.hyperPct!!, 1e-9)
        assertEquals(full.meals.map { it.peakMgDl }, m.meals.map { it.peakMgDl })
        // A richer fresh day wins.
        assertEquals(full, e.merge(full, cut))
    }

    @Test
    fun aCappedList_isOnlyTrustedFromTheDayAfterItsOldestRow() {
        assertEquals(0L, e.reliableFrom(at(2, 10), 40, e.MEALS_CAP, cal))
        assertEquals(e.dayStartMs(3, cal), e.reliableFrom(at(2, 10), e.MEALS_CAP, e.MEALS_CAP, cal))
        // Days before that are not re-read (they could look emptier than they were).
        val log = perfect(0..5)
        val d = data(log, calm(0, 6)).copy(reliableFromMs = e.dayStartMs(3, cal))
        val (st, _) = e.update(at(6, 7), cal, d, ChallengeMemory())
        assertNull(st.current.days[0]); assertNull(st.current.days[2])
        assertNotNull(st.current.days[3])
        assertTrue(st.current.partial)
    }
}
