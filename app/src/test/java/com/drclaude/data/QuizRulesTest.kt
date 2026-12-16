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

    // ── The green days ──

    private fun green(n: Int, answers: Map<String, Int> = emptyMap()) =
        QuizWeek(QuizRules.GREEN + n, List(35) { week(n).questions[0].copy(id = "g$n-$it") }, answers)

    @Test
    fun aGreenDay_opensFiveQuestionsTheDayAfter() {
        val book = QuizBook(deal, listOf(week(0).copy(green = green(0)), week(1).copy(green = green(1))))
        fun open(vararg days: Int) = book.opened { it in days }.weeks.map { w -> w.green!!.questions.map { it.id.substringAfter('-').toInt() } }
        assertEquals(listOf(emptyList<Int>(), emptyList()), open())
        assertEquals(listOf((5..9).toList(), emptyList()), open(0))
        // The last day of a week opens the first five of the next one.
        assertEquals(listOf(emptyList(), (0..4).toList()), open(6))
        assertEquals(listOf((0..9).toList(), emptyList()), open(-1, 0))
        // What was answered stays, whatever becomes of the day.
        val played = QuizBook(deal, listOf(week(0).copy(green = green(0, mapOf("g0-7" to 1)))))
        assertEquals(listOf("g0-7"), played.opened { false }.weeks[0].green!!.questions.map { it.id })
    }

    @Test
    fun theExtraQuestions_makeUpForTheOthers_andNeverPassTheMost() {
        fun extra(right: Int) = (0 until right).associate { "g0-$it" to 1 }
        val some = answered(0, 3, 7)
        assertEquals(0.75, QuizRules.points(some), 1e-9)
        assertEquals(1.25, QuizRules.points(some.copy(green = green(0, extra(2)))), 1e-9)
        assertEquals(2.5, QuizRules.points(some.copy(green = green(0, extra(35)))), 1e-9)
        assertEquals(2.5, QuizRules.points(answered(0, 10).copy(green = green(0, extra(35)))), 1e-9)
        assertEquals(0.0, QuizRules.stillToWin(answered(0, 10).copy(green = green(0))), 1e-9)
        assertEquals(1.75, QuizRules.stillToWin(some.copy(green = green(0))), 1e-9)
    }

    @Test
    fun theExtraAnswers_areKeptApart() {
        val server = QuizBook(deal, listOf(week(0).copy(green = green(0, mapOf("g0-0" to 2)))))
        val pending = mapOf(0 to mapOf("w0-1" to 1), QuizRules.GREEN to mapOf("g0-0" to 1, "g0-1" to 1))
        val mine = QuizRules.withPending(server, pending).weeks[0]
        assertEquals(mapOf("w0-1" to 1), mine.answers)
        assertEquals(mapOf("g0-0" to 2, "g0-1" to 1), mine.green!!.answers)
        assertEquals(mapOf(0 to mapOf("w0-1" to 1), QuizRules.GREEN to mapOf("g0-1" to 1)), QuizRules.stillPending(server, pending))
    }

    @Test
    fun aGreenDay_isAFinishedDayInTheGreen() {
        val (calm, _) = state(4, QuizScores())
        val day = calm.current.days[1]!!
        val green = day.dayScore(calm.current.ref)!! >= 0.695
        assertEquals(green, day.isGreen(calm.current.ref))
        assertEquals(green, calm.isGreenDay(1))
        val perfect = day.copy(mealScore = 1.0, insulinScore = 1.0, hyperPct = 0.0, hypoPct = 0.0, severePct = 0.0)
        assertTrue(perfect.isGreen(calm.current.ref))
        assertFalse("not before it is over", perfect.copy(complete = false).isGreen(calm.current.ref))
        assertFalse(day.copy(mealScore = 0.0, insulinScore = 0.0).isGreen(calm.current.ref))
        assertFalse("a day to come", calm.isGreenDay(9))
        assertFalse("another challenge", calm.isGreenDay(40))
    }

    @Test
    fun everythingRight_isFivePoints_howeverManyQuestions() {
        fun of(size: Int, right: Int) = QuizRules.points(
            QuizWeek(0, List(size) { week(0).questions[0].copy(id = "q$it") }, (0 until right).associate { "q$it" to 1 }),
        )
        for (size in listOf(1, 10, 40, 100)) {
            assertEquals(2.5, of(size, size), 1e-9)
            assertEquals(0.0, of(size, 0), 1e-9)
        }
        assertEquals(1.25, of(40, 20), 1e-9)
        assertEquals(0.0, of(0, 0), 1e-9)
        val all = QuizRules.scores(QuizBook(deal, listOf(answered(0, 10), answered(1, 10))))
        assertEquals(5.0, all.pts[0]!!, 1e-9)
        // What is left to win, and what is won, always make the week.
        val some = answered(0, 3, 2)
        assertEquals(0.75, QuizRules.points(some), 1e-9)
        assertEquals(1.25, QuizRules.stillToWin(some), 1e-9)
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
        assertEquals(minOf(100, without + 5), before)
        // Never more than five points, never less than nothing, whatever it is told.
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
        assertEquals(0.75, QuizRules.points(w), 1e-9)
        assertEquals(1.75, QuizRules.stillToWin(w), 1e-9)
        // Right the second time: the whole point.
        val up = w.copy(answers = w.answers + ("w0-3/2" to 2))
        assertTrue(up.isCaughtUp(up.questions[3])); assertTrue(up.isRight(up.questions[3]))
        assertEquals(4, up.right); assertEquals(1.0, QuizRules.points(up), 1e-9)
        // Wrong again: over, nothing lost, never a third time.
        val over = w.copy(answers = w.answers + ("w0-3/2" to 2) + ("w0-4/2" to 1))
        assertFalse(over.hasChance(over.questions[4])); assertEquals(1, over.wrong)
        assertEquals("w0-5", over.next!!.id)
        assertEquals(1.0, QuizRules.points(over), 1e-9)
        // Everything missed, then everything caught up: the week whole, not more.
        val all = withAgain(answered(0, 0, 10)).let { a -> a.copy(answers = a.answers + a.questions.associate { it.again!!.id to 2 }) }
        assertEquals(2.5, QuizRules.points(all), 1e-9); assertTrue(all.done); assertNull(all.next)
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
        assertEquals(2.75, sc.pts[0]!!, 1e-9)
        assertEquals(0.75, sc.pts[1]!!, 1e-9)
        assertEquals(listOf(1, 0), book.of(0).map { it.week })
        assertEquals(listOf(3, 2), book.of(1).map { it.week })
        assertTrue(book.of(7).isEmpty())
        assertEquals(0, QuizRules.weekAt(at(6, 23), cal))
        assertEquals(1, QuizRules.weekAt(at(7, 0), cal))
        assertEquals(2, QuizRules.weekAt(at(14, 0), cal))
        assertEquals(at(7, 0), QuizRules.weekStartMs(1, cal))
        // The points of one challenge never leak into the next.
        val (st, _) = state(16, QuizRules.scores(book))
        assertEquals(0.75, st.current.quizPts, 1e-9)
        assertEquals(2.75, st.finished.single().quizPts, 1e-9)
    }

    @Test
    fun whatWasAnsweredWithoutNetwork_isCounted_thenSentOnce() {
        val server = QuizBook(deal, listOf(week(0, mapOf("w0-0" to 1)), week(1)))
        val pending = mapOf(0 to mapOf("w0-0" to 0, "w0-1" to 1), 1 to mapOf("w1-0" to 1), 9 to mapOf("w9-0" to 1))
        val seen = QuizRules.withPending(server, pending)
        assertEquals(mapOf("w0-0" to 1, "w0-1" to 1), seen.week(0)!!.answers) // the server's answer is the first one given
        assertEquals(0.75, QuizRules.scores(seen).pts[0]!!, 1e-9)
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

    // ── A course ──

    private val l1 = CourseLesson("l1", QuizText("a", "a"), "abcdefghijk", 200, "c")
    private val l2 = CourseLesson("l2", QuizText("b", "b"), "ABCDEFGHIJ_", 100, "c")

    /** Two videos, two questions each (right choice: 1), worth one point, in challenge [k]. */
    private fun course(k: Int = 0, answers: Map<String, Int> = emptyMap()): QuizCourse {
        val week = QuizRules.COURSE + k
        val qs = listOf("l1", "l1", "l2", "l2").mapIndexed { i, part -> week(0).questions[0].copy(id = "c$i", cat = "ai", part = part) }
        return QuizCourse(week, QuizText("IA", "IA"), 1.0, listOf(l1, l2), QuizWeek(week, qs, answers))
    }

    @Test
    fun aCourse_opensVideoAfterVideo() {
        val seen1 = mapOf(QuizRules.seenId("l1") to 1)
        assertTrue(course().opens(0))
        assertFalse(course().opens(1))
        // Watched but not answered: the next one waits.
        assertFalse(course(answers = seen1).opens(1))
        assertTrue(course(answers = seen1 + mapOf("c0" to 1, "c1" to 0)).opens(1))
        assertEquals(1, course(answers = seen1).seenCount)
        assertEquals(listOf("c0", "c1"), course().quizOf(l1).questions.map { it.id })
        assertFalse(course(answers = seen1 + mapOf("c0" to 1, "c1" to 1, "c2" to 1, "c3" to 1)).done)
    }

    @Test
    fun aCourse_addsItsOwnPoint_onTopOfTheQuiz() {
        val full = mapOf(QuizRules.seenId("l1") to 1, QuizRules.seenId("l2") to 1, "c0" to 1, "c1" to 1, "c2" to 1, "c3" to 0)
        assertEquals(0.75, QuizRules.points(course(answers = full)), 1e-9)
        assertEquals(0.0, QuizRules.stillToWin(course(answers = full)), 1e-9)
        assertEquals(1.0, QuizRules.stillToWin(course()), 1e-9)
        // Its point goes to its challenge, apart from the quiz's.
        val book = QuizBook(deal, listOf(answered(0, 10), answered(1, 10)), listOf(course(0, full)))
        val scores = QuizRules.scores(book)
        assertEquals(5.0, scores.pts[0]!!, 1e-9)
        assertEquals(0.75, scores.course[0]!!, 1e-9)
        assertEquals(1.0, scores.courseMax[0]!!, 1e-9)
        assertEquals(book.courseOf(0), book.courses[0])
        assertNull(book.courseOf(1))
        // On the score: five for the quiz, and the course above them, never more than it is worth.
        val without = state(4, QuizScores()).first.current
        val with = state(4, scores).first.current
        assertTrue("${with.pct}", with.pct!! in without.pct!! + 5..without.pct!! + 6) // 5 + 0.75, rounded
        assertEquals(0.75, with.coursePts, 1e-9)
        assertEquals(1.0, with.courseMax, 1e-9)
        val told = state(4, QuizScores(course = mapOf(0 to 9.0), courseMax = mapOf(0 to 1.0))).first.current
        assertEquals(1.0, told.coursePts, 1e-9)
        assertEquals(without.pct!! + 1, told.pct)
        // Nothing watched, nothing answered: exactly the score without it.
        assertEquals(without.pct, state(4, QuizRules.scores(QuizBook(deal, courses = listOf(course())))).first.current.pct)
    }

    @Test
    fun aCourse_answeredWithoutNetwork_isCounted_thenSent() {
        val server = QuizBook(deal, courses = listOf(course()))
        val week = QuizRules.COURSE
        val pending = mapOf(week to mapOf(QuizRules.seenId("l1") to 1, "c0" to 1))
        val seen = QuizRules.withPending(server, pending)
        assertTrue(seen.courses[0].seen(l1))
        assertEquals(1, seen.courses[0].quiz.right)
        assertEquals(3, seen.waitingIn(0))
        assertEquals(pending, QuizRules.stillPending(server, pending))
        assertTrue(QuizRules.stillPending(QuizBook(deal, courses = listOf(course(answers = pending[week]!!))), pending).isEmpty())
    }

    @Test
    fun watchingCounts_onlyTheSecondsReallyPlayed() {
        val t = WatchTracker()
        assertFalse(t.tick(true, 0.2)) // the first look only says where it is
        for (s in 1..60) t.tick(true, s + 0.2)
        assertEquals(60, t.seconds)
        // A jump ahead marks nothing; the playing goes on from there.
        assertFalse(t.tick(true, 150.0))
        t.tick(true, 151.0)
        assertEquals(61, t.seconds)
        // Back to a part already seen: counted once.
        t.tick(true, 10.0)
        for (s in 11..30) t.tick(true, s.toDouble())
        assertEquals(61, t.seconds)
        // Paused: nothing, even if the clock moves.
        t.tick(false, 40.0)
        assertFalse(t.tick(false, 41.0))
        assertEquals(61, t.seconds)
        // Twice as fast still counts.
        t.tick(true, 60.0)
        assertTrue(t.tick(true, 62.0))
        assertEquals(63, t.seconds)
        assertEquals(170, WatchTracker.needed(200.0))
        assertEquals(1, WatchTracker.needed(0.0))
    }

    @Test
    fun aPassage_countsOnlyItsOwnSeconds() {
        val l = CourseLesson("ia1", QuizText("A", "A"), "abcdefghijk", 30, "", start = 33)
        assertTrue(l.isPassage)
        assertEquals(63.0, l.end, 0.0)
        assertEquals("abcdefghijk_33", l.key)
        val t = WatchTracker(from = l.from, length = l.seconds)
        // Before the passage: nothing.
        for (s in 20..32) t.tick(true, s.toDouble())
        assertEquals(0, t.seconds)
        // The whole passage, and a little after: thirty seconds at most.
        for (s in 33..70) t.tick(true, s + 0.1)
        assertEquals(30, t.seconds)
        assertTrue(t.seconds >= WatchTracker.needed(l.seconds.toDouble()))
        // A whole video is not a passage.
        assertFalse(l.copy(seconds = 0).isPassage)
        assertEquals("abcdefghijk", l.copy(start = 0).key)
    }

    @Test
    fun anExactPassage_countsFromItsTenthOfASecond() {
        // Cut between two sentences: from 32.8 s to 70.7 s, 38 whole seconds shown.
        val l = CourseLesson("ia1", QuizText("A", "A"), "abcdefghijk", 38, "", start = 33, from = 32.8, to = 70.7)
        assertEquals(70.7, l.end, 1e-9)
        assertEquals(37.9, l.length, 1e-9)
        assertEquals("abcdefghijk_33", l.key)
        val t = WatchTracker(from = l.from, length = kotlin.math.ceil(l.length).toInt())
        // Played from its first tenth to its last: every second of it.
        var at = 32.8
        while (at <= 70.7) { t.tick(true, at); at += 0.2 }
        assertEquals(38, t.seconds)
        assertTrue(t.seconds >= WatchTracker.needed(l.length))
        // Before it: nothing.
        val before = WatchTracker(from = l.from, length = 38)
        for (s in 20..32) before.tick(true, s.toDouble())
        assertEquals(0, before.seconds)
    }
}
