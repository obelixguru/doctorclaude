package com.drclaude.data

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.roundToInt

/*
 * THE FORTNIGHT AUDIT — what went wrong over the running challenge (or the last two weeks), and which
 * insulin to raise, lower or take differently. Computed on the phone from what the history screen
 * already has: the readings, the doses and the meals. No model, no server: the same rows always give
 * the same audit, and every sentence carries the numbers it stands on.
 *
 * It names a DIRECTION, never a number of units. A change of dose is the diabetes team's call; the
 * audit is what to bring them. Lows always come first, and an insulin that already causes lows is
 * never "to raise".
 */

/** A dose as the audit sees it. Basal = the slow, once-a-day insulin. */
data class AuditDose(val ts: Long, val units: Double, val basal: Boolean)

/** A food entry. Carbs = the row's total, null when unknown. */
data class AuditFood(val ts: Long, val carbsG: Int?)

/** The parts of the day it compares. The night starts at 23:00 and ends at 07:00. */
enum class AuditSlot { MORNING, MIDDAY, AFTERNOON, EVENING, NIGHT }

/** The meals it follows, by the time they start. */
enum class AuditMeal { BREAKFAST, LUNCH, SNACK, DINNER, LATE_SNACK }

/** What could be changed. */
enum class AuditLever { BASAL, BREAKFAST, LUNCH, SNACK, DINNER, LATE_SNACK, EVENING_RESCUE }

/** Which way. */
enum class AuditMove { UP, DOWN, BEFORE_MEAL, COVER_OR_DROP, SMALLER, ASK_DOCTOR }

enum class AuditIssue {
    NIGHT_LOWS, MEAL_LOWS,
    NIGHT_EARLY_RISE, NIGHT_REBOUND, BED_HIGH, NIGHT_LATE_RISE, NIGHT_FALL,
    MEAL_PEAKS,
}

data class AuditFinding(
    val issue: AuditIssue,
    /** The meal it is about (meal findings only). */
    val meal: AuditMeal? = null,
    val lever: AuditLever,
    val move: AuditMove,
    /** The typical size in mg/dL: a median rise or fall, or a median bedtime value. */
    val mgdl: Int? = null,
    /** How many times it happened, out of how many looked at. */
    val count: Int,
    val outOf: Int,
    /** For [AuditMove.BEFORE_MEAL] and [AuditMove.COVER_OR_DROP]: how many meals or snacks show why. */
    val because: Int = 0,
    /** A low: always listed before the highs. */
    val safety: Boolean,
    /** Ranking among the findings of the same kind: the share of out-of-range time it concerns. */
    val weight: Double,
)

/** Time below 70 / in 70-180 / above 180 in one part of the day, in %. */
data class SlotStat(val slot: AuditSlot, val lowPct: Int, val inPct: Int, val highPct: Int, val hours: Double)

data class FortnightAudit(
    val fromMs: Long,
    val toMs: Long,
    /** Days with at least 8 h of readings. */
    val daysWithData: Int,
    /** False below [FortnightAuditor.MIN_DAYS] days: nothing is concluded. */
    val enough: Boolean,
    val lowPct: Int,
    val inPct: Int,
    val highPct: Int,
    val slots: List<SlotStat>,
    /** Lows first, then the highs, the biggest first. */
    val findings: List<AuditFinding>,
    val mealsNoted: Int,
    val mealsWithoutRapid: Int,
    val rapidDoses: Int,
    val basalDoses: Int,
    /** Already many lows overall: change one thing at a time. */
    val manyLows: Boolean,
) {
    /** One move per lever, in the order of the findings. */
    val changes: List<Pair<AuditLever, AuditMove>>
        get() = findings.map { it.lever to it.move }.distinctBy { it.first }
}

object FortnightAuditor {
    const val MIN_DAYS = 3
    const val LOW = 70
    const val HIGH = 180
    /** Over this share of time below 70, the audit says to change one thing at a time. */
    const val MANY_LOWS_PCT = 8

    private const val MIN = 60_000L
    private const val HOUR = 60 * MIN
    /** A reading counts for the time until the next one, at most this long (a gap is not data). */
    private const val MAX_STEP_MS = 30 * MIN
    private const val NEAR_MS = 20 * MIN
    private const val MERGE_MS = 45 * MIN
    private const val PEAK_MS = 3 * HOUR
    private const val LOW_AFTER_MS = 4 * HOUR
    /** Under this many grams the moment is a snack: no insulin is asked for it (the late one excepted). */
    private const val MAIN_MEAL_CARBS = 20

    // The night's checkpoints (minutes of the day): bedtime, the middle, then the waking.
    private const val BED = 23 * 60
    private const val MID = 2 * 60
    private const val LATE = 3 * 60
    private const val WAKE = 7 * 60

    fun slotOf(minuteOfDay: Int): AuditSlot = when (minuteOfDay) {
        in WAKE until 11 * 60 + 30 -> AuditSlot.MORNING
        in 11 * 60 + 30 until 16 * 60 -> AuditSlot.MIDDAY
        in 16 * 60 until 19 * 60 + 30 -> AuditSlot.AFTERNOON
        in 19 * 60 + 30 until BED -> AuditSlot.EVENING
        else -> AuditSlot.NIGHT
    }

    fun mealOf(minuteOfDay: Int): AuditMeal = when (minuteOfDay) {
        in 5 * 60 until 11 * 60 + 30 -> AuditMeal.BREAKFAST
        in 11 * 60 + 30 until 16 * 60 + 30 -> AuditMeal.LUNCH
        in 16 * 60 + 30 until 19 * 60 + 30 -> AuditMeal.SNACK
        in 19 * 60 + 30 until BED -> AuditMeal.DINNER
        else -> AuditMeal.LATE_SNACK
    }

    private fun leverOf(m: AuditMeal): AuditLever = when (m) {
        AuditMeal.BREAKFAST -> AuditLever.BREAKFAST
        AuditMeal.LUNCH -> AuditLever.LUNCH
        AuditMeal.SNACK -> AuditLever.SNACK
        AuditMeal.DINNER -> AuditLever.DINNER
        AuditMeal.LATE_SNACK -> AuditLever.LATE_SNACK
    }

    private enum class Timing { BEFORE, DURING, LATE, NONE }

    private class MealCheck(
        val start: Long,
        val meal: AuditMeal,
        val carbs: Int?,
        val main: Boolean,
        val timing: Timing,
        val startMgDl: Int?,
        val peakMgDl: Int?,
        val lowAfter: Boolean,
        val rescue: Boolean,
    ) {
        val dosed get() = timing != Timing.NONE
    }

    fun audit(
        readings: List<GlucoseReading>,
        doses: List<AuditDose>,
        food: List<AuditFood>,
        fromMs: Long,
        toMs: Long,
        tz: TimeZone = TimeZone.getDefault(),
    ): FortnightAudit {
        val pts = readings.filter { it.timestampMs in fromMs..toMs }
            .sortedBy { it.timestampMs }.distinctBy { it.timestampMs }
        val ts = LongArray(pts.size) { pts[it].timestampMs }
        val cal = Calendar.getInstance(tz)
        fun minuteOfDay(ms: Long): Int { cal.timeInMillis = ms; return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE) }
        fun dayKey(ms: Long): Int { cal.timeInMillis = ms; return cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR) }

        // ── Time in each part of the day ──────────────────────────────────────────────────────
        val low = DoubleArray(AuditSlot.entries.size)
        val inR = DoubleArray(AuditSlot.entries.size)
        val high = DoubleArray(AuditSlot.entries.size)
        val perDay = HashMap<Int, Double>()
        for (k in 0 until pts.size - 1) {
            val w = (pts[k + 1].timestampMs - pts[k].timestampMs).coerceAtMost(MAX_STEP_MS).toDouble() / MIN
            if (w <= 0) continue
            val s = slotOf(minuteOfDay(pts[k].timestampMs)).ordinal
            val v = pts[k].valueMgDl
            when { v < LOW -> low[s] += w; v > HIGH -> high[s] += w; else -> inR[s] += w }
            val d = dayKey(pts[k].timestampMs)
            perDay[d] = (perDay[d] ?: 0.0) + w
        }
        fun pct(x: Double, t: Double) = if (t <= 0) 0 else (x / t * 100).roundToInt()
        val slots = AuditSlot.entries.map { s ->
            val t = low[s.ordinal] + inR[s.ordinal] + high[s.ordinal]
            SlotStat(s, pct(low[s.ordinal], t), pct(inR[s.ordinal], t), pct(high[s.ordinal], t), t / 60.0)
        }
        val total = low.sum() + inR.sum() + high.sum()
        val lowPct = pct(low.sum(), total)
        val highPct = pct(high.sum(), total)
        val inPct = if (total <= 0) 0 else 100 - lowPct - highPct
        val daysWithData = perDay.values.count { it >= 8 * 60 }

        val rapid = doses.filter { !it.basal && it.units > 0 && it.ts in (fromMs - HOUR)..toMs }.sortedBy { it.ts }
        val basalCount = doses.count { it.basal && it.ts in fromMs..toMs }

        // ── Reading helpers ───────────────────────────────────────────────────────────────────
        fun lowerBound(t: Long): Int {
            var lo = 0; var hi = ts.size
            while (lo < hi) { val m = (lo + hi) ushr 1; if (ts[m] < t) lo = m + 1 else hi = m }
            return lo
        }
        fun valueNear(t: Long, tol: Long = NEAR_MS): Int? {
            if (ts.isEmpty()) return null
            val i = lowerBound(t)
            val cands = listOfNotNull(i.takeIf { it < ts.size }, (i - 1).takeIf { it >= 0 })
            val best = cands.minByOrNull { kotlin.math.abs(ts[it] - t) } ?: return null
            return if (kotlin.math.abs(ts[best] - t) <= tol) pts[best].valueMgDl else null
        }
        fun inWindow(a: Long, b: Long): List<Int> {
            val out = ArrayList<Int>()
            var i = lowerBound(a)
            while (i < ts.size && ts[i] <= b) { out += pts[i].valueMgDl; i++ }
            return out
        }
        /** Two readings under 70 in a row: one alone can be the sensor. */
        fun lowIn(a: Long, b: Long): Boolean = inWindow(a, b).zipWithNext().any { (x, y) -> x < LOW && y < LOW }

        // ── Meals ─────────────────────────────────────────────────────────────────────────────
        val moments = ArrayList<Triple<Long, Int, Boolean>>() // start, known carbs, any unknown
        for (f in food.filter { it.ts in fromMs..toMs }.sortedBy { it.ts }) {
            val last = moments.lastOrNull()
            if (last != null && f.ts - last.first <= MERGE_MS) {
                moments[moments.size - 1] = Triple(last.first, last.second + (f.carbsG ?: 0), last.third || f.carbsG == null)
            } else moments += Triple(f.ts, f.carbsG ?: 0, f.carbsG == null)
        }
        val meals = ArrayList<MealCheck>()
        var lastDinnerAt: Long? = null
        for ((start, carbs, unknown) in moments) {
            val mod = minuteOfDay(start)
            var meal = mealOf(mod)
            // A second evening meal an hour after dinner is the snack before bed.
            if (meal == AuditMeal.DINNER && lastDinnerAt != null && start - lastDinnerAt!! >= HOUR && start - lastDinnerAt!! <= 5 * HOUR) {
                meal = AuditMeal.LATE_SNACK
            }
            if (meal == AuditMeal.DINNER) lastDinnerAt = start
            val startV = valueNear(start, 15 * MIN)
            val known = if (unknown && carbs == 0) null else carbs
            val main = unknown || carbs >= MAIN_MEAL_CARBS
            val rescue = startV != null && startV < LOW
            val timing = run {
                val ds = rapid.filter { it.ts in (start - HOUR)..(start + 150 * MIN) }
                when {
                    ds.any { it.ts <= start + 5 * MIN } -> Timing.BEFORE
                    ds.any { it.ts <= start + 30 * MIN } -> Timing.DURING
                    ds.isNotEmpty() -> Timing.LATE
                    else -> Timing.NONE
                }
            }
            val peak = if (start + PEAK_MS <= toMs) inWindow(start, start + PEAK_MS).maxOrNull() else null
            val lowAfter = start + LOW_AFTER_MS <= toMs && lowIn(start + 30 * MIN, start + LOW_AFTER_MS)
            meals += MealCheck(start, meal, known, main, timing, startV, peak, lowAfter, rescue)
        }
        val mainMeals = meals.filter { it.main && !it.rescue && it.meal != AuditMeal.LATE_SNACK }

        // ── Nights ────────────────────────────────────────────────────────────────────────────
        class Night(val bed: Int?, val mid: Int?, val late: Int?, val wake: Int?, val low: Boolean?, val lowEarly: Boolean, val eveningLow: Boolean)
        val nights = ArrayList<Night>()
        val day = Calendar.getInstance(tz).apply {
            timeInMillis = fromMs
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_MONTH, -1)
        }
        fun at(base: Calendar, plusDays: Int, minuteOfDay: Int): Long = (base.clone() as Calendar).apply {
            add(Calendar.DAY_OF_MONTH, plusDays)
            set(Calendar.HOUR_OF_DAY, minuteOfDay / 60); set(Calendar.MINUTE, minuteOfDay % 60)
        }.timeInMillis
        while (day.timeInMillis <= toMs) {
            val tBed = at(day, 0, BED)
            val tMid = at(day, 1, MID)
            val tLate = at(day, 1, LATE)
            val tWake = at(day, 1, WAKE)
            fun v(t: Long) = if (t in fromMs..toMs) valueNear(t) else null
            val covered = tBed >= fromMs && tWake <= toMs && inWindow(tBed, tWake).size >= 36 // ~6 h at 5 min
            nights += Night(
                bed = v(tBed), mid = v(tMid), late = v(tLate), wake = v(tWake),
                low = if (covered) lowIn(tBed, tWake) else null,
                lowEarly = covered && lowIn(tBed, tMid),
                eveningLow = lowIn(at(day, 0, 20 * 60), tBed),
            )
            day.add(Calendar.DAY_OF_MONTH, 1)
        }

        // ── Findings ──────────────────────────────────────────────────────────────────────────
        val found = ArrayList<AuditFinding>()
        val nightStat = slots[AuditSlot.NIGHT.ordinal]
        fun median(xs: List<Int>): Int = xs.sorted().let { s -> if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2 }

        val dinners = mainMeals.filter { it.meal == AuditMeal.DINNER && it.startMgDl != null }
        val dinnersLateOrNone = dinners.count { it.timing == Timing.NONE || it.timing == Timing.LATE }
        fun dinnerMove(): Pair<AuditMove, Int> =
            if (dinners.size >= 2 && dinnersLateOrNone * 2 >= dinners.size) AuditMove.BEFORE_MEAL to dinnersLateOrNone
            else AuditMove.UP to 0

        // Lows at night.
        val measuredNights = nights.filter { it.low != null }
        val lowNights = measuredNights.filter { it.low == true }
        if (lowNights.size >= 2 && lowNights.size * 5 >= measuredNights.size) {
            // Mostly before 2:00: the dinner's insulin is still working. Later: the slow one.
            val mostlyEarly = lowNights.count { it.lowEarly } * 2 > lowNights.size
            found += AuditFinding(
                AuditIssue.NIGHT_LOWS, lever = if (mostlyEarly) AuditLever.DINNER else AuditLever.BASAL, move = AuditMove.DOWN,
                count = lowNights.size, outOf = measuredNights.size, safety = true,
                weight = nightStat.lowPct.toDouble(),
            )
        }

        // Lows after a meal with its insulin.
        for (m in listOf(AuditMeal.BREAKFAST, AuditMeal.LUNCH, AuditMeal.SNACK, AuditMeal.DINNER)) {
            val dosed = mainMeals.filter { it.meal == m && it.dosed && it.start + LOW_AFTER_MS <= toMs }
            val lows = dosed.count { it.lowAfter }
            if (lows >= 2 && lows * 10 >= dosed.size * 3) {
                found += AuditFinding(
                    AuditIssue.MEAL_LOWS, meal = m, lever = leverOf(m), move = AuditMove.DOWN,
                    count = lows, outOf = dosed.size, safety = true, weight = lows.toDouble() / dosed.size * 100,
                )
            }
        }

        // The first half of the night: from bedtime to 2:00.
        val early = nights.filter { it.bed != null && it.mid != null }.map { it to it.mid!! - it.bed!! }
        val rising = early.filter { it.second >= 30 }
        if (early.size >= 3 && median(early.map { it.second }) >= 40 && rising.size * 2 >= early.size) {
            val rebound = rising.count { it.first.eveningLow }
            val lateSnacks = meals.filter { it.meal == AuditMeal.LATE_SNACK && !it.rescue }
            val bare = lateSnacks.count { !it.dosed }
            val (lever, move, because) = when {
                rebound * 2 >= rising.size -> Triple(AuditLever.EVENING_RESCUE, AuditMove.SMALLER, rebound)
                bare >= 2 -> Triple(AuditLever.LATE_SNACK, AuditMove.COVER_OR_DROP, bare)
                else -> dinnerMove().let { Triple(AuditLever.DINNER, it.first, it.second) }
            }
            found += AuditFinding(
                if (lever == AuditLever.EVENING_RESCUE) AuditIssue.NIGHT_REBOUND else AuditIssue.NIGHT_EARLY_RISE,
                lever = lever, move = move, mgdl = median(early.map { it.second }),
                count = rising.size, outOf = early.size, because = because, safety = false,
                weight = nightStat.highPct.toDouble() + 1,
            )
        } else if (early.size >= 3 && median(early.map { it.second }) <= -40) {
            val falling = early.count { it.second <= -30 }
            if (falling * 2 >= early.size) {
                found += AuditFinding(
                    AuditIssue.NIGHT_FALL, lever = AuditLever.DINNER, move = AuditMove.DOWN,
                    mgdl = median(early.map { it.second }), count = falling, outOf = early.size, safety = false,
                    weight = nightStat.lowPct.toDouble() * 3,
                )
            }
        }

        // Already high at bedtime.
        val beds = nights.mapNotNull { it.bed }
        if (beds.size >= 3 && median(beds) >= 200) {
            val (move, because) = dinnerMove()
            found += AuditFinding(
                AuditIssue.BED_HIGH, lever = AuditLever.DINNER, move = move, mgdl = median(beds),
                count = beds.count { it > HIGH }, outOf = beds.size, because = because, safety = false,
                weight = slots[AuditSlot.EVENING.ordinal].highPct.toDouble(),
            )
        }

        // The second half: from 3:00 to waking — what the slow insulin holds.
        val late = nights.filter { it.late != null && it.wake != null }.map { it.wake!! - it.late!! }
        if (late.size >= 3) {
            val med = median(late)
            val up = late.count { it >= 25 }
            val down = late.count { it <= -25 }
            if (med >= 30 && up * 2 >= late.size) {
                found += AuditFinding(
                    AuditIssue.NIGHT_LATE_RISE, lever = AuditLever.BASAL, move = AuditMove.UP, mgdl = med,
                    count = up, outOf = late.size, safety = false, weight = nightStat.highPct.toDouble(),
                )
            } else if (med <= -30 && down * 2 >= late.size && found.none { it.issue == AuditIssue.NIGHT_LOWS }) {
                found += AuditFinding(
                    AuditIssue.NIGHT_FALL, lever = AuditLever.BASAL, move = AuditMove.DOWN, mgdl = med,
                    count = down, outOf = late.size, safety = false, weight = nightStat.lowPct.toDouble() * 3,
                )
            }
        }

        // Peaks after the meals.
        val slotOfMeal = mapOf(
            AuditMeal.BREAKFAST to AuditSlot.MORNING, AuditMeal.LUNCH to AuditSlot.MIDDAY,
            AuditMeal.SNACK to AuditSlot.AFTERNOON, AuditMeal.DINNER to AuditSlot.EVENING,
        )
        for (m in listOf(AuditMeal.BREAKFAST, AuditMeal.LUNCH, AuditMeal.SNACK, AuditMeal.DINNER)) {
            val withPeak = mainMeals.filter { it.meal == m && it.startMgDl != null && it.peakMgDl != null }
            if (withPeak.size < 3) continue
            val rise = median(withPeak.map { it.peakMgDl!! - it.startMgDl!! })
            val over = withPeak.count { it.peakMgDl!! > 250 }
            if (rise < 90 && over * 2 < withPeak.size) continue
            val notBefore = withPeak.count { it.timing != Timing.BEFORE }
            val move = if (notBefore * 2 >= withPeak.size) AuditMove.BEFORE_MEAL else AuditMove.UP
            found += AuditFinding(
                AuditIssue.MEAL_PEAKS, meal = m, lever = leverOf(m), move = move, mgdl = rise,
                count = over, outOf = withPeak.size, because = if (move == AuditMove.BEFORE_MEAL) notBefore else 0,
                safety = false, weight = slots[slotOfMeal.getValue(m).ordinal].highPct.toDouble(),
            )
        }

        // An insulin that already brings lows is never "to raise", nor to take earlier: mixed signals
        // are for the diabetes team.
        val lowered = found.filter { it.move == AuditMove.DOWN }.map { it.lever }.toSet()
        val settled = found.map {
            if (it.lever in lowered && (it.move == AuditMove.UP || it.move == AuditMove.BEFORE_MEAL)) it.copy(move = AuditMove.ASK_DOCTOR) else it
        }
        val ordered = settled.filter { it.safety }.sortedByDescending { it.weight } +
            settled.filter { !it.safety }.sortedByDescending { it.weight }

        return FortnightAudit(
            fromMs = fromMs, toMs = toMs, daysWithData = daysWithData, enough = daysWithData >= MIN_DAYS,
            lowPct = lowPct, inPct = inPct, highPct = highPct, slots = slots,
            findings = if (daysWithData >= MIN_DAYS) ordered else emptyList(),
            mealsNoted = mainMeals.size,
            mealsWithoutRapid = mainMeals.count { !it.dosed },
            rapidDoses = rapid.count { it.ts >= fromMs },
            basalDoses = basalCount,
            manyLows = lowPct >= MANY_LOWS_PCT,
        )
    }
}
