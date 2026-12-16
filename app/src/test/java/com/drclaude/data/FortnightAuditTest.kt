package com.drclaude.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

/** The fortnight audit on made-up days: each test draws one pattern and checks what the audit says. */
class FortnightAuditTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private val min = 60_000L
    private val day = 24 * 60 * min
    // An invented Monday, midnight UTC.
    private val base = 1_772_409_600_000L
    private val days = 8
    private val end = base + days * day - 5 * min

    /** One reading every 5 minutes, [f] gives the value from the day and the minute of the day. */
    private fun series(n: Int = days, f: (Int, Int) -> Int): List<GlucoseReading> =
        (0 until n).flatMap { d -> (0 until 1440 step 5).map { m -> GlucoseReading(base + d * day + m * min, f(d, m)) } }

    /** Minutes since 23:00 for the night that runs to 08:00, -1 during the day. */
    private fun nightMin(m: Int) = when { m >= 23 * 60 -> m - 23 * 60; m < 8 * 60 -> m + 60; else -> -1 }

    private fun everyDay(minuteOfDay: Int, carbs: Int?) = (0 until days).map { AuditFood(base + it * day + minuteOfDay * min, carbs) }
    private fun rapidEveryDay(minuteOfDay: Int, units: Double = 4.0) = (0 until days).map { AuditDose(base + it * day + minuteOfDay * min, units, false) }
    private val basal = (0 until days).map { AuditDose(base + it * day + 7 * 60 * min + 30 * min, 10.0, true) }

    private fun audit(r: List<GlucoseReading>, doses: List<AuditDose>, food: List<AuditFood>) =
        FortnightAuditor.audit(r, doses, food, base, end, utc)

    /** Flat at 130, then from 23:00 up 100 in three hours, held until 08:00. */
    private val nightRise = series { _, m ->
        val n = nightMin(m)
        when { n < 0 -> 130; n <= 180 -> 130 + n * 100 / 180; else -> 230 }
    }

    @Test fun too_few_days_concludes_nothing() {
        val a = FortnightAuditor.audit(series(2) { _, _ -> 250 }, emptyList(), emptyList(), base, end, utc)
        assertFalse(a.enough)
        assertTrue(a.findings.isEmpty())
    }

    @Test fun steady_in_range_has_nothing_to_say() {
        val a = audit(series { _, _ -> 120 }, rapidEveryDay(13 * 60 + 50) + basal, everyDay(14 * 60, 60))
        assertTrue(a.enough)
        assertEquals(100, a.inPct)
        assertTrue(a.findings.isEmpty())
    }

    @Test fun a_rise_after_bedtime_with_dinner_dosed_on_time_asks_more_dinner_insulin() {
        val a = audit(nightRise, rapidEveryDay(20 * 60 + 50) + basal, everyDay(21 * 60, 50))
        val f = a.findings.first()
        assertEquals(AuditIssue.NIGHT_EARLY_RISE, f.issue)
        assertEquals(AuditLever.DINNER, f.lever)
        assertEquals(AuditMove.UP, f.move)
        assertEquals(100, f.mgdl)
    }

    @Test fun a_rise_after_bedtime_with_a_bare_snack_before_bed_points_at_the_snack() {
        val a = audit(nightRise, rapidEveryDay(20 * 60 + 50) + basal, everyDay(21 * 60, 50) + everyDay(22 * 60 + 30, 15))
        val f = a.findings.first { it.issue == AuditIssue.NIGHT_EARLY_RISE }
        assertEquals(AuditLever.LATE_SNACK, f.lever)
        assertEquals(AuditMove.COVER_OR_DROP, f.move)
        assertEquals(days, f.because)
    }

    @Test fun a_rise_after_bedtime_with_dinner_insulin_late_asks_it_before_the_meal() {
        val a = audit(nightRise, rapidEveryDay(21 * 60 + 45) + basal, everyDay(21 * 60, 50))
        val f = a.findings.first { it.issue == AuditIssue.NIGHT_EARLY_RISE }
        assertEquals(AuditLever.DINNER, f.lever)
        assertEquals(AuditMove.BEFORE_MEAL, f.move)
        assertEquals(days, f.because)
    }

    @Test fun a_rise_at_the_end_of_the_night_points_at_the_slow_insulin() {
        val r = series { _, m ->
            val n = nightMin(m)
            when { n < 240 -> 130; else -> 130 + (n - 240) * 80 / 240 }
        }
        val a = audit(r, rapidEveryDay(20 * 60 + 50) + basal, everyDay(21 * 60, 50))
        val f = a.findings.first()
        assertEquals(AuditIssue.NIGHT_LATE_RISE, f.issue)
        assertEquals(AuditLever.BASAL, f.lever)
        assertEquals(AuditMove.UP, f.move)
    }

    @Test fun lows_late_in_the_night_lower_the_slow_insulin_first() {
        val r = series { _, m -> if (nightMin(m) in 270..330) 60 else 120 }
        val a = audit(r, rapidEveryDay(20 * 60 + 50) + basal, everyDay(21 * 60, 50))
        val f = a.findings.first()
        assertEquals(AuditIssue.NIGHT_LOWS, f.issue)
        assertTrue(f.safety)
        assertEquals(AuditLever.BASAL to AuditMove.DOWN, a.changes.first())
    }

    @Test fun an_insulin_that_brings_lows_is_never_to_raise() {
        // Lunch at 14:00 dosed at 13:50: up to 290 within the hour, then under 70 from 16:15 to 17:30.
        val r = series { _, m ->
            when (m) {
                in 840 until 900 -> 120 + (m - 840) * 170 / 60
                in 900 until 990 -> 290 - (m - 900) * 230 / 90
                in 990 until 1050 -> 60
                in 1050 until 1110 -> 60 + (m - 1050)
                else -> 120
            }
        }
        val a = audit(r, rapidEveryDay(13 * 60 + 50) + basal, everyDay(14 * 60, 60))
        assertEquals(AuditLever.LUNCH to AuditMove.DOWN, a.changes.first())
        assertEquals(AuditIssue.MEAL_LOWS, a.findings.first().issue)
        val peaks = a.findings.first { it.issue == AuditIssue.MEAL_PEAKS }
        assertEquals(AuditMove.ASK_DOCTOR, peaks.move)
        assertTrue(a.changes.none { it.second == AuditMove.UP })
    }

    @Test fun many_lows_overall_are_flagged() {
        // Under 70 from 15:00 to 18:00 every day: an eighth of the time.
        val a = audit(series { _, m -> if (m in 900 until 1080) 65 else 120 }, basal, emptyList())
        assertTrue(a.lowPct >= FortnightAuditor.MANY_LOWS_PCT)
        assertTrue(a.manyLows)
    }

    @Test fun the_parts_of_the_day_cut_where_they_say() {
        assertEquals(AuditSlot.NIGHT, FortnightAuditor.slotOf(23 * 60))
        assertEquals(AuditSlot.NIGHT, FortnightAuditor.slotOf(6 * 60 + 59))
        assertEquals(AuditSlot.MORNING, FortnightAuditor.slotOf(7 * 60))
        assertEquals(AuditMeal.DINNER, FortnightAuditor.mealOf(21 * 60))
        assertEquals(AuditMeal.LATE_SNACK, FortnightAuditor.mealOf(23 * 60 + 30))
    }
}
