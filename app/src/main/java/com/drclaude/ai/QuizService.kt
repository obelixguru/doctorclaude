package com.drclaude.ai

import android.util.Log
import com.drclaude.data.ChallengeDeal
import com.drclaude.data.ChallengeGrade
import com.drclaude.data.CourseLesson
import com.drclaude.data.CredentialsStore
import com.drclaude.data.QuizBook
import com.drclaude.data.QuizCourse
import com.drclaude.data.QuizQuestion
import com.drclaude.data.QuizRules
import com.drclaude.data.QuizText
import com.drclaude.data.QuizWeek
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.time.LocalDate
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * The challenge's settings and its weekly quiz, from the `mechabetics-quiz` edge function. The last
 * answer of the server is kept on the phone (encrypted prefs), with the choices not sent yet: the quiz
 * works without network, and nothing answered is lost.
 *
 * A failure here is never reported as "the service is down": a quiz is not worth an alert.
 */
class QuizService(private val store: CredentialsStore) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val t = ApiAccess.token
            chain.proceed(
                if (t != null) chain.request().newBuilder().header("x-mechabetics-access", t).build()
                else chain.request()
            )
        }
        .build()

    /** What this phone knows right now, its own last answers included. */
    @Synchronized
    fun cached(patientId: String): QuizBook {
        val m = QuizCodec.decode(store.quizMemory(keyOf(patientId)))
        return QuizRules.withPending(m.server, m.pending)
    }

    /** The choice made on this phone, kept until the server has it. The first answer is the good one. */
    @Synchronized
    fun answer(patientId: String, week: Int, questionId: String, choice: Int): QuizBook {
        val key = keyOf(patientId)
        val m = QuizCodec.decode(store.quizMemory(key))
        val mine = m.pending[week].orEmpty()
        if (questionId !in mine && m.server.week(week)?.answers?.containsKey(questionId) != true) {
            store.setQuizMemory(key, QuizCodec.encode(m.raw, m.pending + (week to (mine + (questionId to choice)))))
        }
        return cached(patientId)
    }

    /** Sends the answers of this phone, reads the settings and the quizzes. False = not reached. */
    suspend fun sync(patientId: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val sent = pendingOf(patientId)
            val body = JSONObject()
                .put("subject", sha256(patientId))
                .put("tzOffsetMin", TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000)
            if (sent.isNotEmpty()) body.put("answers", QuizCodec.pendingJson(sent))
            val req = Request.Builder()
                .url("$FUNCTIONS_BASE/mechabetics-quiz")
                .addHeader("Authorization", "Bearer $ANON_KEY")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
            val raw = http.newCall(req).execute().use { if (it.isSuccessful) it.body?.string().orEmpty() else "" }
            val o = if (raw.isBlank()) null else JSONObject(raw)
            if (o?.optBoolean("ok") != true) return@withContext false
            keep(patientId, o)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "quiz not read: ${e.javaClass.simpleName}")
            false
        }
    }

    @Synchronized
    private fun pendingOf(patientId: String) = QuizCodec.decode(store.quizMemory(keyOf(patientId))).pending

    /** Re-reads the memory: a question may have been answered while the request was out. */
    @Synchronized
    private fun keep(patientId: String, server: JSONObject) {
        val key = keyOf(patientId)
        val pending = QuizCodec.decode(store.quizMemory(key)).pending
        store.setQuizMemory(key, QuizCodec.encode(server, QuizRules.stillPending(QuizCodec.book(server), pending)))
    }

    private fun keyOf(patientId: String): String = sha256(patientId).take(16)

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    companion object {
        private const val TAG = "Quiz"
        private const val FUNCTIONS_BASE = MealsService.FUNCTIONS_BASE
        private const val ANON_KEY = MealsService.ANON_KEY
    }
}

/** The quiz kept on the phone: the server's last answer as it came, and the choices not sent yet. */
object QuizCodec {
    class Memory(val raw: JSONObject, val server: QuizBook, val pending: Map<Int, Map<String, Int>>)

    fun decode(s: String?): Memory {
        val o = if (s.isNullOrBlank()) JSONObject() else runCatching { JSONObject(s) }.getOrElse { JSONObject() }
        val raw = o.optJSONObject("s") ?: JSONObject()
        return Memory(raw, book(raw), answersByWeek(o.optJSONObject("p")))
    }

    fun encode(server: JSONObject, pending: Map<Int, Map<String, Int>>): String =
        JSONObject().put("s", server).put("p", pendingJson(pending)).toString()

    fun pendingJson(p: Map<Int, Map<String, Int>>): JSONObject = JSONObject().apply {
        for ((w, a) in p) put(w.toString(), JSONObject().apply { for ((q, c) in a) put(q, c) })
    }

    /** {ok, deal: {start, rewards, ref}, weeks: [{week, questions, answers}], green: [the same], courses: [{week,
     *  title, points, lessons, questions, answers}]} — a week, a course or a question that does not read is left out,
     *  never half shown. */
    fun book(o: JSONObject): QuizBook {
        val deal = o.optJSONObject("deal")?.let { d ->
            val start = runCatching { LocalDate.parse(d.optString("start").take(10)) }.getOrNull() ?: return@let null
            val r = d.optJSONObject("rewards") ?: JSONObject()
            ChallengeDeal(
                start = start,
                rewards = ChallengeGrade.PAYING.associateWith { r.optInt(it.label, 0) },
                ref = d.optDouble("ref").takeIf { !it.isNaN() },
            )
        }
        val green = weeks(o.optJSONArray("green")).associateBy { it.week }
        return QuizBook(
            deal, weeks(o.optJSONArray("weeks")).map { it.copy(green = green[QuizRules.GREEN + it.week]) },
            o.optJSONArray("courses").objects().mapNotNull { course(it) },
        )
    }

    /** Only an id of YouTube's own shape ever reaches the player. */
    private val VIDEO = Regex("^[A-Za-z0-9_-]{11}$")
    /** A passage longer than this is not one: the pack is wrong, its whole seconds are used instead. */
    private const val MAX_PASSAGE = 600.0

    private fun course(c: JSONObject): QuizCourse? {
        val week = c.optInt("week", -1)
        if (week < QuizRules.COURSE) return null
        val lessons = c.optJSONArray("lessons").objects().mapNotNull { l ->
            val id = l.optString("id")
            val video = l.optString("video")
            val title = text(l.optJSONObject("title"))
            if (id.isBlank() || !VIDEO.matches(video) || title == null) null
            else {
                val seconds = l.optInt("seconds", 0).coerceAtLeast(0)
                val start = l.optInt("start", 0).coerceAtLeast(0)
                // The exact cut, when given and sound; else the whole seconds.
                val from = l.optDouble("from", Double.NaN)
                val to = l.optDouble("to", Double.NaN)
                val exact = seconds > 0 && from.isFinite() && to.isFinite() && from >= 0 && to - from in 1.0..MAX_PASSAGE
                CourseLesson(
                    id, title, video, seconds, l.optString("channel"), text(l.optJSONObject("about")), start,
                    from = if (exact) from else start.toDouble(),
                    to = if (exact) to else (start + seconds).toDouble(),
                )
            }
        }.distinctBy { it.id }
        if (lessons.isEmpty()) return null
        val ids = lessons.mapTo(HashSet()) { it.id }
        val questions = c.optJSONArray("questions").objects().mapNotNull { question(it) }.filter { it.part in ids }
        val points = c.optDouble("points", 1.0).takeIf { it.isFinite() && it >= 0 } ?: 1.0
        return QuizCourse(
            week, text(c.optJSONObject("title")) ?: QuizText("IA", "IA"), points.coerceAtMost(QuizRules.MAX_BONUS), lessons,
            QuizWeek(week, questions, answers(c.optJSONObject("answers"))),
        )
    }

    private fun weeks(list: JSONArray?): List<QuizWeek> = list.objects().mapNotNull { w ->
        val questions = w.optJSONArray("questions").objects().mapNotNull { question(it) }
        if (questions.isEmpty() || !w.has("week")) null
        else QuizWeek(w.getInt("week"), questions, answers(w.optJSONObject("answers")))
    }

    private fun question(q: JSONObject): QuizQuestion? {
        val first = bare(q, q.optString("id")) ?: return null
        return first.copy(
            tip = text(q.optJSONObject("tip")),
            lesson = text(q.optJSONObject("lesson")),
            again = q.optJSONObject("again")?.let { bare(it, "${first.id}/2", first.cat) },
            part = q.optString("part").ifBlank { null },
        )
    }

    private fun bare(q: JSONObject, id: String, cat: String = q.optString("cat")): QuizQuestion? {
        val text = text(q.optJSONObject("q")) ?: return null
        val choices = q.optJSONArray("choices").objects().mapNotNull { text(it) }
        val ok = q.optInt("ok", -1)
        if (choices.size < 2 || ok !in choices.indices || id.isBlank()) return null
        return QuizQuestion(id, cat, text, choices, ok, text(q.optJSONObject("why")) ?: QuizText("", ""))
    }

    private fun text(o: JSONObject?): QuizText? {
        val fr = o?.optString("fr").orEmpty()
        val es = o?.optString("es").orEmpty()
        return if (fr.isBlank() && es.isBlank()) null else QuizText(fr.ifBlank { es }, es.ifBlank { fr })
    }

    private fun answers(o: JSONObject?): Map<String, Int> = buildMap {
        o?.keys()?.forEach { k -> val c = o.optInt(k, -1); if (c >= 0) put(k, c) }
    }

    private fun answersByWeek(o: JSONObject?): Map<Int, Map<String, Int>> = buildMap {
        o?.keys()?.forEach { k -> k.toIntOrNull()?.let { put(it, answers(o.optJSONObject(k))) } }
    }

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
}
