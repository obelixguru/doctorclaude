package com.drclaude.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.TimeZone
import kotlin.math.sin

/**
 * The weekly quiz: three points at most over the two weeks, on top of the challenge. The one rule that
 * matters: whatever is answered, or not, the score can never be lower than without the quiz.
 */
class QuizRulesTest {

    private val e = ChallengeEngine
    private val deal = ChallengeDeal(
        LocalDate.of(2024, 6, 3),
        mapOf(ChallengeGrade.B to 10, ChallengeGrade.B_PLUS to 20, ChallengeGrade.A to 30, ChallengeGrade.A_PLUS to 40),
        50.0,
    )
    private val cal = ChallengeCalendar(deal, TimeZone.getTimeZone("Europe/Paris"))

    private fun at(day: Int, h: Int): Long = e.dayStartMs(day, cal) + h * 3_600_000L

    private fun week(n: Int, answers: Map<String, Int> = emptyMap()) = QuizWeek(
        n, List(10) { QuizQuestion("w$n-$it", "math", QuizText("q", "q"), List(4) { i -> QuizText("$i", "$i") }, 1, QuizText("", "")) }, answers,
    )

    /** [right] good answers and [wrong] bad ones. */
    private fun answered(n: Int, right: Int, wrong: Int = 0) =
        week(n, (0 until right).associate { "w$n-$it" to 1 } + (right until right + wrong).associate { "w$n-$it" to 0 })

    /** Two meals a day with their insulin, a calm curve, over [days] days. */
    private fun state(days: Int, quiz: QuizScores, now: Long = at(days, 1), mem: ChallengeMemory = ChallengeMemory()) = e.update(
        now, cal,
        ChallengeData(
            e.challengeStartMs(0, cal), 0L,
            (0 until days * 288).map { GlucoseReading(at(0, 0) + it * 300_000L, (150 + 45 * sin(it / 12.0)).toInt()) },
            (0 until days).flatMap { listOf(ChallengeFood(at(it, 13), 60), ChallengeFood(at(it, 20), 60)) },
            (0 until days).flatMap { listOf(ChallengeDose(at(it, 13) - 300_000L, false), ChallengeDose(at(it, 20) - 300_000L, false)) },
            emptyList(), expectsBasal = false,
        ),
        mem, quiz,
    )

    @Test
    fun everythingRight_isThreePoints_howeverManyQuestions() {
        fun of(size: Int, right: Int) = QuizRules.points(
            QuizWeek(0, List(size) { week(0).questions[0].copy(id = "q$it") }, (0 until right).associate { "q$it" to 1 }),
        )
        for (size in listOf(1, 10, 40, 100)) {
            assertEquals(1.5, of(size, size), 1e-9)
            assertEquals(0.0, of(size, 0), 1e-9)
        }
        assertEquals(0.75, of(40, 20), 1e-9)
        assertEquals(0.0, of(0, 0), 1e-9)
        val all = QuizRules.scores(QuizBook(deal, listOf(answered(0, 10), answered(1, 10))))
        assertEquals(3.0, all.pts[0]!!, 1e-9)
        // What is left to win, and what is won, always make the week.
        val some = answered(0, 3, 2)
        assertEquals(0.45, QuizRules.points(some), 1e-9)
        assertEquals(0.75, QuizRules.stillToWin(some), 1e-9)
        assertEquals(0.0, QuizRules.stillToWin(answered(0, 4, 6)), 1e-9)
    }

    @Test
    fun theQuiz_canOnlyAdd() {
        val without = state(4, QuizScores()).first.current.pct!!
        var before = without
        for (right in 0..20) {
            val book = QuizBook(deal, listOf(answered(0, minOf(right, 10)), answered(1, maxOf(0, right - 10))))
            val pct = state(4, QuizRules.scores(book)).first.current.pct!!
            assertTrue("$right right: $pct < $before", pct >= before)
            before = pct
        }
        assertEquals(minOf(100, without + 3), before)
        // Never more than three points, never less than nothing, whatever it is told.
        assertEquals(before, state(4, QuizScores(mapOf(0 to 80.0), setOf(0))).first.current.pct)
        assertEquals(without, state(4, QuizScores(mapOf(0 to -80.0), setOf(0))).first.current.pct)
        // Ten wrong answers: exactly the score of who never opened the quiz.
        val wrong = QuizRules.scores(QuizBook(deal, listOf(answered(0, 0, 10))))
        assertEquals(without, state(4, wrong).first.current.pct)
        assertEquals(0.0, state(4, wrong).first.current.quizPts, 1e-9)
    }

    /** The same week, each question with its second one (right choice: 2). */
    private fun withAgain(w: QuizWeek) = w.copy(questions = w.questions.map { it.copy(again = it.copy(id = "${it.id}/2", ok = 2)) })

    @Test
    fun aMissedQuestion_isAskedAgainOnce_andCanBeCaughtUp() {
        val w = withAgain(answered(0, 3, 2))                         // q0..2 right, q3 and q4 missed
        assertEquals(2, w.chances); assertEquals(0, w.wrong); assertEquals(5, w.left); assertEquals(7, w.toPlay)
        assertEquals("w0-3", w.next!!.id)                            // the second chance comes first
        assertEquals(0.45, QuizRules.points(w), 1e-9)
        assertEquals(1.05, QuizRules.stillToWin(w), 1e-9)
        // Right the second time: the whole point.
        val up = w.copy(answers = w.answers + ("w0-3/2" to 2))
        assertTrue(up.isCaughtUp(up.questions[3])); assertTrue(up.isRight(up.questions[3]))
        assertEquals(4, up.right); assertEquals(0.6, QuizRules.points(up), 1e-9)
        // Wrong again: over, nothing lost, never a third time.
        val over = w.copy(answers = w.answers + ("w0-3/2" to 2) + ("w0-4/2" to 1))
        assertFalse(over.hasChance(over.questions[4])); assertEquals(1, over.wrong)
        assertEquals("w0-5", over.next!!.id)
        assertEquals(0.6, QuizRules.points(over), 1e-9)
        // Everything missed, then everything caught up: the week whole, not more.
        val all = withAgain(answered(0, 0, 10)).let { a -> a.copy(answers = a.answers + a.questions.associate { it.again!!.id to 2 }) }
        assertEquals(1.5, QuizRules.points(all), 1e-9); assertTrue(all.done); assertNull(all.next)
        // A second answer to a question that was right is worth nothing.
        val right = withAgain(answered(0, 1)).let { it.copy(answers = it.answers + ("w0-0/2" to 2)) }
        assertEquals(1, right.right); assertFalse(right.isCaughtUp(right.questions[0]))
    }

    @Test
    fun aSecondAnswer_isNotSent_whenTheServerKnowsTheFirstAsRight() {
        val server = QuizBook(deal, listOf(withAgain(week(0, mapOf("w0-0" to 1, "w0-1" to 0)))))
        val pending = mapOf(0 to mapOf("w0-0/2" to 2, "w0-1/2" to 2))
        assertEquals(mapOf(0 to mapOf("w0-1/2" to 2)), QuizRules.stillPending(server, pending))
    }

    @Test
    fun theSubjects_areTheWeek() {
        val w = QuizWeek(
            0, listOf("math", "math", "world", "english", "math").mapIndexed { i, c -> week(0).questions[0].copy(id = "q$i", cat = c) },
            mapOf("q0" to 1, "q1" to 0, "q2" to 1),
        )
        assertEquals(listOf("math", "world", "english"), w.cats)
        assertEquals(listOf("q0", "q1", "q4"), w.only("math").questions.map { it.id })
        assertEquals(1, w.only("math").left); assertEquals(1, w.only("math").right)
        assertTrue(w.only("world").done)
        assertEquals(w.right, w.cats.sumOf { w.only(it).right })
        assertTrue(w.only("nothing").questions.isEmpty())
    }

    @Test
    fun theQuizAlone_givesNoScore() {
        // The first night: nothing to note yet, and a quiz does not make a grade.
        val (st, _) = e.update(at(0, 1), cal, ChallengeData(at(0, 0), 0L, emptyList(), emptyList(), emptyList(), emptyList(), false), ChallengeMemory(), QuizScores(mapOf(0 to 5.0)))
        assertNull(st.current.pct)
    }

    @Test
    fun theWeeks_belongToTheirChallenge() {
        val book = QuizBook(deal, listOf(answered(0, 4, 6), answered(1, 7), answered(2, 2), answered(3, 1)))
        val sc = QuizRules.scores(book)
        assertEquals(setOf(0, 1), sc.read)
        assertEquals(1.65, sc.pts[0]!!, 1e-9)
        assertEquals(0.45, sc.pts[1]!!, 1e-9)
        assertEquals(listOf(1, 0), book.of(0).map { it.week })
        assertEquals(listOf(3, 2), book.of(1).map { it.week })
        assertTrue(book.of(7).isEmpty())
        assertEquals(0, QuizRules.weekAt(at(6, 23), cal))
        assertEquals(1, QuizRules.weekAt(at(7, 0), cal))
        assertEquals(2, QuizRules.weekAt(at(14, 0), cal))
        assertEquals(at(7, 0), QuizRules.weekStartMs(1, cal))
        // The points of one challenge never leak into the next.
        val (st, _) = state(16, QuizRules.scores(book))
        assertEquals(0.45, st.current.quizPts, 1e-9)
        assertEquals(1.65, st.finished.single().quizPts, 1e-9)
    }

    @Test
    fun whatWasAnsweredWithoutNetwork_isCounted_thenSentOnce() {
        val server = QuizBook(deal, listOf(week(0, mapOf("w0-0" to 1)), week(1)))
        val pending = mapOf(0 to mapOf("w0-0" to 0, "w0-1" to 1), 1 to mapOf("w1-0" to 1), 9 to mapOf("w9-0" to 1))
        val seen = QuizRules.withPending(server, pending)
        assertEquals(mapOf("w0-0" to 1, "w0-1" to 1), seen.week(0)!!.answers) // the server's answer is the first one given
        assertEquals(0.45, QuizRules.scores(seen).pts[0]!!, 1e-9)
        // Still to send: what the server does not have, for the quizzes it still shows.
        assertEquals(mapOf(0 to mapOf("w0-1" to 1), 1 to mapOf("w1-0" to 1)), QuizRules.stillPending(server, pending))
        val later = QuizBook(deal, listOf(week(0, mapOf("w0-0" to 1, "w0-1" to 1)), week(1, mapOf("w1-0" to 1))))
        assertTrue(QuizRules.stillPending(later, pending).isEmpty())
    }

    @Test
    fun aWeek_knowsWhereItStands() {
        val w = answered(0, 3, 2)
        assertEquals(5, w.answered); assertEquals(5, w.left); assertEquals(3, w.right); assertEquals(2, w.wrong)
        assertEquals("w0-5", w.next!!.id)
        assertFalse(w.done)
        assertTrue(answered(0, 9, 1).done)
        assertNull(answered(0, 9, 1).next)
    }

    @Test
    fun aResult_waitsForTheQuiz_beforeItIsFrozen() {
        val end = e.challengeEndMs(0, cal)
        val past = end + e.GRACE_MS + 60_000L
        // The quiz could not be read: nothing is frozen without its points...
        assertNull(state(15, QuizScores(), past).second.finals[0])
        // ...read, it is frozen with them...
        val (st, mem) = state(15, QuizScores(mapOf(0 to 5.0), setOf(0)), past)
        assertEquals(st.finished.single().pct, mem.finals[0]!!.pct)
        assertTrue(mem.finals[0]!!.pct >= state(15, QuizScores(), past).first.finished.single().pct!! )
        // ...and after a week it is frozen anyway.
        assertTrue(state(22, QuizScores(), end + e.QUIZ_WAIT_MS + 60_000L).second.finals[0] != null)
    }

    @Test
    fun anotherFirstDay_startsAnotherMemory() {
        val (_, mem) = state(4, QuizScores())
        assertEquals("2024-06-03", mem.start)
        assertEquals(mem, e.memoryFor(cal, mem))
        val moved = ChallengeCalendar(deal.copy(start = LocalDate.of(2024, 6, 10)), cal.tz)
        assertEquals(ChallengeMemory(), e.memoryFor(moved, mem))
        // An older memory does not say: it is the same deal, its days are kept.
        assertEquals(4, e.memoryFor(cal, mem.copy(start = null)).days.size)
    }
}
