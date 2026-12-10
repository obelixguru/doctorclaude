package com.drclaude.ai

import android.util.Log
import com.drclaude.data.ChallengeCalendar
import com.drclaude.data.ChallengeData
import com.drclaude.data.ChallengeDay
import com.drclaude.data.ChallengeDose
import com.drclaude.data.ChallengeEngine
import com.drclaude.data.ChallengeFinal
import com.drclaude.data.ChallengeFood
import com.drclaude.data.ChallengeMeal
import com.drclaude.data.DoseTiming
import com.drclaude.data.ChallengeMemory
import com.drclaude.data.ChallengeState
import com.drclaude.data.CredentialsStore
import com.drclaude.data.GlucoseReading
import com.drclaude.data.QuizBook
import com.drclaude.data.QuizRules
import com.drclaude.data.cleanGlucoseSeries
import com.drclaude.data.isBasalInsulin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.TimeZone

/**
 * Feeds the 2-week challenge ([ChallengeEngine]) from what the server already serves: the history
 * endpoint (readings, meals, insulin), the sport list, and the deal with its weekly quiz ([QuizService]).
 * The child's phone and the parent's phone compute the same score from the same rows.
 *
 * What the phone keeps ([ChallengeMemory]) is only what the server can no longer give back: finished
 * days older than its window, frozen results, and which celebration this phone already showed.
 */
class ChallengeService(
    private val ai: AnalysisService,
    private val meals: MealsService,
    private val quiz: QuizService,
    private val store: CredentialsStore,
) {
    private val lock = Mutex()

    private fun calendarOf(book: QuizBook): ChallengeCalendar? = book.deal?.let { ChallengeCalendar(it, TimeZone.getDefault()) }

    /** The deal and the quizzes this phone knows, at once, without the network. */
    fun book(patientId: String): QuizBook = quiz.cached(patientId)

    /** One answer, given on this phone; sent with the next refresh. */
    fun answer(patientId: String, week: Int, questionId: String, choice: Int): QuizBook =
        quiz.answer(patientId, week, questionId, choice)

    /**
     * Fetch and score. [live] = the readings already in memory (fresher than the server copy).
     * [expectsBasal] = the profile names a slow insulin; null when the profile could not be read
     * (then: whether any slow dose was ever noted). Null result = nothing could be read at all, or
     * there is no deal for this person.
     */
    suspend fun refresh(patientId: String, live: List<GlucoseReading>, expectsBasal: Boolean?): ChallengeState? = coroutineScope {
        val sync = async { quiz.sync(patientId) }
        // The very first time, the deal has to come before anything can be counted.
        if (quiz.cached(patientId).deal == null) sync.await()
        val known = calendarOf(quiz.cached(patientId)) ?: return@coroutineScope null
        val now = System.currentTimeMillis()
        val from = lock.withLock { ChallengeEngine.fetchFromMs(now, known, ChallengeEngine.memoryFor(known, load(patientId))) }
        val days = ChallengeEngine.daysToFetch(now, from)
        val h = ai.history(patientId, days)
        val acts = meals.listActivityOrNull(patientId)
        sync.await()
        val book = quiz.cached(patientId)
        val cal = calendarOf(book) ?: return@coroutineScope null
        // Off the main thread from here: a month of readings is sorted and scored day by day.
        withContext(Dispatchers.Default) {
            val data: ChallengeData? = if (h.failed || acts == null) null else {
                val food = h.meals.map { ChallengeFood(it.ts, it.carbsG) }
                val doses = h.insulin.map { ChallengeDose(it.ts, it.kind == "basal" || isBasalInsulin(it.name)) }
                val sport = acts.mapNotNull { parseTs(it.ts) }
                val reliable = maxOf(
                    ChallengeEngine.reliableFrom(h.meals.minOfOrNull { it.ts }, h.meals.size, ChallengeEngine.MEALS_CAP, cal),
                    ChallengeEngine.reliableFrom(h.insulin.minOfOrNull { it.ts }, h.insulin.size, ChallengeEngine.DOSES_CAP, cal),
                    ChallengeEngine.reliableFrom(sport.minOrNull(), acts.size, ChallengeEngine.SPORT_CAP, cal),
                )
                ChallengeData(
                    fetchedFromMs = now - days * 24L * 3_600_000L,
                    reliableFromMs = reliable,
                    readings = cleanGlucoseSeries(h.readings + live, 61L * 24 * 3_600_000L),
                    food = food,
                    doses = doses,
                    sport = sport,
                    expectsBasal = expectsBasal ?: doses.any { it.basal },
                )
            }
            lock.withLock {
                // Re-read: a celebration dismissed while the request was out must not come back.
                val (state, mem) = ChallengeEngine.update(System.currentTimeMillis(), cal, data, load(patientId), QuizRules.scores(book))
                save(patientId, mem)
                if (data == null && state.current.pct == null) null else state
            }
        }
    }

    /** The last score this phone computed for this person, for the banner before anything loads. */
    fun lastPct(patientId: String): Int? {
        val cal = calendarOf(quiz.cached(patientId)) ?: return null
        val m = ChallengeEngine.memoryFor(cal, load(patientId))
        return m.lastPct.takeIf { m.lastIndex == ChallengeEngine.challengeIndexAt(System.currentTimeMillis(), cal).coerceAtLeast(0) }
    }

    /** The phone showed the end of challenge [index] at [pct]. */
    suspend fun markCelebrated(patientId: String, index: Int, pct: Int) = withContext(Dispatchers.Default) {
        lock.withLock { save(patientId, ChallengeEngine.markCelebrated(load(patientId), index, pct)) }
    }

    private fun keyOf(patientId: String): String =
        MessageDigest.getInstance("SHA-256").digest(patientId.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }.take(16)

    private fun load(patientId: String): ChallengeMemory = ChallengeMemoryCodec.decode(store.challengeMemory(keyOf(patientId)))
    private fun save(patientId: String, m: ChallengeMemory) = store.setChallengeMemory(keyOf(patientId), ChallengeMemoryCodec.encode(m))

    private fun parseTs(s: String?): Long? {
        if (s.isNullOrBlank()) return null
        return runCatching { java.time.OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching { java.time.Instant.parse(s).toEpochMilli() }.getOrNull()
            // Postgres sometimes writes "+00" without the minutes.
            ?: runCatching { java.time.OffsetDateTime.parse(s.replace(" ", "T").replace(Regex("([+-]\\d{2})$"), "$1:00")).toInstant().toEpochMilli() }.getOrNull()
    }
}

/** JSON for [ChallengeMemory] (kept in the encrypted prefs). Unknown or broken → empty memory. */
object ChallengeMemoryCodec {
    fun encode(m: ChallengeMemory): String {
        val o = JSONObject()
        val d = JSONObject()
        for ((k, v) in m.days) d.put(k.toString(), day(v))
        o.put("d", d)
        val f = JSONObject()
        for ((k, v) in m.finals) {
            f.put(k.toString(), JSONObject().put("p", v.pct).put("w", v.won).put("pa", v.partial)
                .putD("hy", v.hyperPct).putD("ho", v.hypoPct).putD("sv", v.severePct))
        }
        o.put("f", f)
        val a = JSONObject()
        for ((k, v) in m.announced) a.put(k.toString(), v)
        o.put("a", a)
        o.put("li", m.lastIndex)
        m.lastPct?.let { o.put("lp", it) }
        m.start?.let { o.put("st", it) }
        return o.toString()
    }

    fun decode(s: String?): ChallengeMemory {
        if (s.isNullOrBlank()) return ChallengeMemory()
        return try {
            val o = JSONObject(s)
            val days = HashMap<Int, ChallengeDay>()
            o.optJSONObject("d")?.let { d -> d.keys().forEach { k -> runCatching { days[k.toInt()] = day(d.getJSONObject(k)) } } }
            val finals = HashMap<Int, ChallengeFinal>()
            o.optJSONObject("f")?.let { f ->
                f.keys().forEach { k ->
                    runCatching {
                        val x = f.getJSONObject(k)
                        finals[k.toInt()] = ChallengeFinal(
                            k.toInt(), x.getInt("p"), x.optBoolean("w"), x.optBoolean("pa"),
                            x.d("hy"), x.d("ho"), x.d("sv"),
                        )
                    }
                }
            }
            val announced = HashMap<Int, Int>()
            o.optJSONObject("a")?.let { a -> a.keys().forEach { k -> runCatching { announced[k.toInt()] = a.getInt(k) } } }
            ChallengeMemory(
                days = days, finals = finals, announced = announced,
                lastIndex = o.optInt("li", -99),
                lastPct = if (o.has("lp") && !o.isNull("lp")) o.optInt("lp") else null,
                start = o.optString("st").ifBlank { null },
            )
        } catch (e: Exception) {
            Log.e("Challenge", "memory unreadable, starting afresh", e)
            ChallengeMemory()
        }
    }

    private fun JSONObject.putD(k: String, v: Double?): JSONObject = if (v == null) this else put(k, v)
    private fun JSONObject.putI(k: String, v: Int?): JSONObject = if (v == null) this else put(k, v)
    private fun JSONObject.putB(k: String, v: Boolean?): JSONObject = if (v == null) this else put(k, v)
    private fun JSONObject.b(k: String): Boolean? = if (has(k) && !isNull(k)) optBoolean(k) else null
    private fun JSONObject.d(k: String): Double? = if (has(k) && !isNull(k)) optDouble(k).takeIf { !it.isNaN() } else null
    private fun JSONObject.i(k: String): Int? = if (has(k) && !isNull(k)) optInt(k) else null

    private fun day(v: ChallengeDay): JSONObject {
        val meals = JSONArray()
        for (m in v.meals) {
            meals.put(JSONObject().put("t", m.ts).putI("c", m.carbsG).put("m", m.timing.name).putI("g", m.startMgDl).putI("pk", m.peakMgDl))
        }
        return JSONObject()
            .put("i", v.dayIdx).put("k", v.key).put("s", v.startMs).put("c", v.complete)
            .put("fm", v.foodMoments).put("me", v.mealsExpected).putD("ms", v.mealScore)
            .put("ml", meals)
            .put("rd", v.rapidDoses).putB("mo", v.morning).putB("ev", v.evening).putD("is", v.insulinScore)
            .put("n", v.readings).putD("hy", v.hyperPct).putD("ho", v.hypoPct).putD("sv", v.severePct).put("sp", v.sport)
    }

    private fun day(o: JSONObject): ChallengeDay {
        val meals = ArrayList<ChallengeMeal>()
        o.optJSONArray("ml")?.let { arr ->
            for (i in 0 until arr.length()) {
                val m = arr.getJSONObject(i)
                val timing = runCatching { DoseTiming.valueOf(m.optString("m")) }.getOrDefault(DoseTiming.NONE)
                meals.add(ChallengeMeal(m.optLong("t"), m.i("c"), timing, m.i("g"), m.i("pk")))
            }
        }
        return ChallengeDay(
            dayIdx = o.getInt("i"), key = o.optString("k"), startMs = o.optLong("s"), complete = o.optBoolean("c"),
            foodMoments = o.optInt("fm"), mealsExpected = o.optInt("me"), mealScore = o.d("ms"),
            meals = meals,
            rapidDoses = o.optInt("rd"),
            // "be"/"bl" = the slow insulin, due and noted, in the memories of before 4.7.
            morning = o.b("mo") ?: o.b("bl").takeIf { o.optBoolean("be") }, evening = o.b("ev"),
            insulinScore = o.d("is"), readings = o.optInt("n"),
            hyperPct = o.d("hy"), hypoPct = o.d("ho"), severePct = o.d("sv"), sport = o.optBoolean("sp"),
        )
    }
}
