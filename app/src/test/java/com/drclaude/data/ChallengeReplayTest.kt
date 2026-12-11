package com.drclaude.data

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/**
 * The challenge replayed from a file of readings, meals and doses that you provide —
 * the test is skipped without one. Point CHALLENGE_REPLAY (env) or
 * -Dchallenge.replay at the file. Format, one line each:
 *   RD=bucket:mgdl,...      (bucket = epoch seconds / 300, one per 5 min; only what the phone can
 *                            read — the history serves the newest ~20 000 raw rows)
 *   ML=tsMs:carbs:planned,...
 *   INS=tsMs:units:rapid|basal:name,...
 *   ACT=tsMs,...
 *   DEAL=yyyy-mm-dd,B euros,B+ euros,A euros,A+ euros,reference
 * It prints what the phone shows now and what the rest of the challenge can still bring.
 */
class ChallengeReplayTest {

    private val tz: TimeZone = TimeZone.getTimeZone("Europe/Paris")
    private val e = ChallengeEngine
    private val fmt = SimpleDateFormat("EEE dd/MM HH:mm", Locale.FRANCE).apply { timeZone = tz }
    private val min = 60_000L
    private val hour = 60 * min

    private class Export(val readings: List<GlucoseReading>, val food: List<ChallengeFood>, val doses: List<ChallengeDose>, val sport: List<Long>, val deal: ChallengeDeal)

    private lateinit var cal: ChallengeCalendar

    private fun load(): Export? {
        val path = System.getProperty("challenge.replay") ?: System.getenv("CHALLENGE_REPLAY") ?: return null
        val f = File(path)
        if (!f.isFile) return null
        val lines = f.readLines().associate { l -> l.substringBefore('=') to l.substringAfter('=', "") }
        fun items(k: String) = lines[k].orEmpty().split(',').filter { it.isNotBlank() }.map { it.split(':') }
        return Export(
            readings = items("RD").map { GlucoseReading(it[0].toLong() * 300_000L, it[1].toInt()) }.sortedBy { it.timestampMs },
            food = items("ML").map { ChallengeFood(it[0].toLong(), it.getOrNull(1)?.toIntOrNull()) },
            doses = items("INS").map { ChallengeDose(it[0].toLong(), it.getOrNull(2) == "basal") },
            sport = items("ACT").map { it[0].toLong() },
            deal = lines.getValue("DEAL").split(',').let { d ->
                ChallengeDeal(LocalDate.parse(d[0]), ChallengeGrade.PAYING.withIndex().associate { (i, g) -> g to d[1 + i].toInt() }, d[5].toDouble())
            },
        )
    }

    private fun data(x: Export, from: Long = e.challengeStartMs(-1, cal)) =
        ChallengeData(from, 0L, x.readings, x.food, x.doses, x.sport, expectsBasal = true)

    private fun f1(v: Double?) = v?.let { String.format(Locale.FRANCE, "%.1f", it) } ?: "—"

    private fun describe(label: String, r: ChallengeResult, meals: Boolean = true) {
        println("── $label: ${r.pct ?: "—"} % ${r.grade?.label ?: ""}${if (r.finished) "  → gagné ${r.rewardEur} €" else ""}")
        println("   zigzags: hyper ${f1(r.hyperPct)} % · hypo ${f1(r.hypoPct)} % · <54 ${f1(r.severePct)} % → indice ${f1(r.zigzag)}" +
            " (réf ${f1(r.ref.baseline)}${if (r.ref.measured) "" else " par défaut"}, objectif ${f1(r.ref.target)}, " +
            "baisse ${r.zigzag?.let { (r.ref.cut(it) * 100).roundToInt() } ?: "—"} %) → ${f1(r.zigzagPts)}/${r.rules.zigzag.roundToInt()}")
        println("   insuline: avant ${r.mealsBeforeTotal}/${r.mainMealsTotal} repas · matin ${r.mornings}/${r.morningsDue} · soir ${r.evenings}/${r.eveningsDue} → ${f1(r.insulinPts)}/${r.rules.insulin.roundToInt()}")
        println("   repas notés: ${f1(r.foodPerDay)} par jour → ${f1(r.mealsPts)}/${r.rules.meals.roundToInt()} · sport ${r.sportDays} j → ${f1(r.sportPts)}/10")
        for (d in r.days) {
            if (d == null) { println("   (jour à venir / non lu)"); continue }
            println("   ${d.key}  repas ${d.foodMoments}/${d.mealsExpected}  vrais ${d.evaluatedMeals} dont avant ${d.mealsBefore}  matin ${d.morning ?: "–"} soir ${d.evening ?: "–"}" +
                "  hyper ${f1(d.hyperPct)} hypo ${f1(d.hypoPct)} → ${f1(d.zigzag)}  (${d.readings} mesures)  note du jour ${d.dayScore(r.ref)?.let { (it * 100).roundToInt() } ?: "—"}")
        }
        if (meals) for (m in r.mealChecks.sortedBy { it.ts }) {
            println("     ${fmt.format(Date(m.ts))}  ${m.carbsG ?: "?"} g  ${m.timing}  ${m.startMgDl ?: "?"} → pic ${m.peakMgDl ?: "?"}")
        }
    }

    /** From [from] to [to], one reading every 5 min: [hyperOf24] in 24 at 250, the rest at 120. */
    private fun curve(from: Long, to: Long, hyperOf24: Int): List<GlucoseReading> {
        val out = ArrayList<GlucoseReading>()
        var t = from - from % (5 * min) + 5 * min
        var i = 0
        while (t < to) {
            out.add(GlucoseReading(t, if (i % 24 < hyperOf24) 250 else 120))
            t += 5 * min; i++
        }
        return out
    }

    /** The rest of the challenge noted perfectly from [from]: 3 meals with the insulin 10 min before,
     *  the slow insulin every day, sport on 4 days, at made-up hours; the curve at [hyperOf24]/24 in hyper. */
    private fun rest(x: Export, from: Long, end: Long, hyperOf24: Int): Export {
        val food = ArrayList(x.food)
        val doses = ArrayList(x.doses)
        val sport = ArrayList(x.sport)
        var d = e.dayIdxOf(from, cal)
        var sports = 0
        while (e.dayStartMs(d, cal) < end) {
            val s = e.dayStartMs(d, cal)
            if (s + 10 * hour > from) doses += ChallengeDose(s + 10 * hour, true)
            for (h in listOf(8, 13, 20)) {
                val t = s + h * hour
                if (t > from) { food += ChallengeFood(t, 60); doses += ChallengeDose(t - 10 * min, false) }
            }
            if (s + 17 * hour > from && sports < 4) { sport += s + 17 * hour; sports++ }
            d++
        }
        return Export(x.readings + curve(from, end, hyperOf24), food, doses, sport, x.deal)
    }

    @Test
    fun replay_from_an_export() {
        val x = load()
        assumeTrue("no replay file (CHALLENGE_REPLAY)", x != null)
        x!!
        cal = ChallengeCalendar(x.deal, tz)
        val now = x.readings.last().timestampMs + min
        println("Export: ${x.readings.size} mesures (${fmt.format(Date(x.readings.first().timestampMs))} → ${fmt.format(Date(x.readings.last().timestampMs))}), " +
            "${x.food.size} repas, ${x.doses.size} doses, ${x.sport.size} sport")

        // 1. At the date of the export, as the phone computes it at the first opening of the update (empty memory).
        val (st, mem) = e.update(now, cal, data(x), ChallengeMemory())
        val base = st.baseline
        assertNotNull("the fortnight before must be readable", base)
        describe("Les 2 semaines avant le défi (référence)", base!!, meals = false)
        assertTrue(base.ref.measured)
        assertNotNull("the reference freezes at once: it is over", mem.finals[-1])
        val cur = st.current
        assertTrue(cur.started)
        describe("Défi n°1, à la date du fichier", cur)
        println("   fin dans ${((cur.endMs - now) / hour)} h · bannière: ${cur.pct ?: "—"} %")

        // 2. What the rest of the challenge can still bring: every meal noted with its insulin
        //    BEFORE, the slow one each day, sport on 4 days — and the zigzags of the coming days…
        val end = cur.endMs
        println("── Jusqu'au ${fmt.format(Date(end - min))}, en notant tout (insuline AVANT, lente, 4 jours de sport) :")
        val ref = base.ref.baseline
        for ((label, h) in listOf(
            "zigzags comme avant" to (24 * ref / 100).roundToInt().coerceIn(0, 24),
            "zigzags ÷2" to (24 * ref / 200).roundToInt().coerceIn(0, 24),
            "aucun zigzag" to 0,
        )) {
            val y = rest(x, now, end, h)
            val (fin, _) = e.update(end + hour, cal, data(y), ChallengeMemory())
            val r = fin.finished.first { it.index == 0 }
            println("   $label (hyper ${f1(h * 100.0 / 24)} %) → ${r.pct} % ${r.grade?.label} → ${r.rewardEur} €" +
                "  [zigzags ${f1(r.zigzagPts)} · insuline ${f1(r.insulinPts)} · repas ${f1(r.mealsPts)} · sport ${f1(r.sportPts)}]")
        }

        // 3. The next challenge whole, at the same effort.
        val n2s = e.challengeStartMs(1, cal)
        val n2e = e.challengeEndMs(1, cal)
        println("── Défi n°2 (${fmt.format(Date(n2s))} → ${fmt.format(Date(n2e - min))}), tout noté + 4 jours de sport :")
        for (cut in listOf(0.0, 0.1, 0.2, 0.3, 0.4, 0.5)) {
            val w = ref * (1 - cut)
            val pct = e.RULES.let { it.meals + it.insulin + it.sport + it.zigzag * base.ref.score(w) }.roundToInt()
            println("   zigzags −${(cut * 100).roundToInt()} % (indice ${f1(w)}) → $pct % ${ChallengeGrade.of(pct).label} ${x.deal.rewardAt(pct)} €")
        }
    }
}
