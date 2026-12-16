package com.drclaude.data

import kotlin.math.min

// ── THE WEEKLY QUIZ ────────────────────────────────────────────────────────────────────────────────
// Questions at the level of a class test, subject by subject, a new set every week, two weeks per
// challenge. Everything right over the two weeks brings five points out of the hundred, however many
// questions there are. A missed question is explained (a short lesson), then asked again ONCE, in other
// words: right, its point is won all the same. Never a third time, and never the same question twice.
// A wrong answer, or no answer at all, costs nothing: the quiz can only ever help. The questions and the
// answers live on the server; nothing about anyone is in here.
//
// A GREEN DAY OPENS MORE. Each finished day that is green in the calendar opens five extra questions the day
// after. They make up for what was missed or left aside, and the five points stay the most there is.
//
// A COURSE, outside the school programme. A challenge can carry one: a few short videos, watched in the app, each
// followed by its own questions, which open only once the video has been watched. Its point (what the course
// says it is worth) comes on top of the quiz's five, and like them it can only be won, never lost.

/** A text in the two languages of the app. */
data class QuizText(val fr: String, val es: String) {
    fun of(spanish: Boolean): String = if (spanish) es else fr
}

data class QuizQuestion(
    val id: String,
    /** The subject key. The labels are in Localization.kt. */
    val cat: String,
    val q: QuizText,
    val choices: List<QuizText>,
    /** Index of the right choice. */
    val ok: Int,
    val why: QuizText,
    /** A nudge, before answering. Free. */
    val tip: QuizText? = null,
    /** A few lines that explain the idea, after a mistake. */
    val lesson: QuizText? = null,
    /** The second question of a missed one: the same idea, other words. Its id is "<id>/2". */
    val again: QuizQuestion? = null,
    /** In a course: the lesson whose video opens this question. */
    val part: String? = null,
)

/** One week of questions, with the answers given so far (question id → choice). */
data class QuizWeek(
    /** Weeks since the first day of the deal: challenge k holds the weeks 2k and 2k+1. */
    val week: Int,
    val questions: List<QuizQuestion>,
    val answers: Map<String, Int> = emptyMap(),
    /** The extra questions of that week, five per day. Its number is [QuizRules.GREEN] + the week's. */
    val green: QuizWeek? = null,
) {
    /** Missed, then right the second time. */
    fun isCaughtUp(q: QuizQuestion): Boolean = missed(q) && q.again?.let { answers[it.id] == it.ok } == true
    fun isRight(q: QuizQuestion): Boolean = answers[q.id] == q.ok || isCaughtUp(q)
    /** Missed, its second question not answered yet. */
    fun hasChance(q: QuizQuestion): Boolean = missed(q) && q.again?.let { it.id !in answers } == true
    private fun missed(q: QuizQuestion): Boolean = answers[q.id].let { it != null && it != q.ok }

    val answered: Int get() = questions.count { it.id in answers }
    val left: Int get() = questions.size - answered
    val chances: Int get() = questions.count { hasChance(it) }
    /** What there is to answer: the new questions and the second chances. */
    val toPlay: Int get() = left + chances
    /** The same with the extra questions. */
    val waiting: Int get() = toPlay + (green?.toPlay ?: 0)
    val done: Boolean get() = toPlay == 0
    val right: Int get() = questions.count { isRight(it) }
    val next: QuizQuestion? get() = questions.firstOrNull { it.id !in answers || hasChance(it) }
    /** Missed for good. */
    val wrong: Int get() = answered - right - chances
    /** The subjects of the week, in the order they come. */
    val cats: List<String> get() = questions.map { it.cat }.distinct()
    /** The same week, one subject only. */
    fun only(cat: String): QuizWeek = copy(questions = questions.filter { it.cat == cat }, green = null)
    val isGreen: Boolean get() = week >= QuizRules.GREEN
}

/** One video of a course, or the passage of it that makes the lesson: from [start], [seconds] long. */
data class CourseLesson(
    val id: String,
    val title: QuizText,
    /** The YouTube id: eleven letters, digits, "-" or "_". */
    val video: String,
    /** How long the lesson lasts. 0: the whole video, as long as the player says. */
    val seconds: Int,
    val channel: String,
    /** What to keep in mind, shown once the video is watched. */
    val about: QuizText? = null,
    /** Where the lesson begins in the video, in seconds. */
    val start: Int = 0,
    /** The same two places to the tenth of a second, when the pack gives them (`from`, `to`): a passage that
     *  begins and stops between two sentences, never in the middle of a word. */
    val from: Double = start.toDouble(),
    val to: Double = (start + seconds).toDouble(),
) {
    /** A passage of the video, not all of it. */
    val isPassage: Boolean get() = seconds > 0
    /** Where the passage stops in the video; 0 for the whole video. */
    val end: Double get() = if (isPassage) to else 0.0
    /** How long the passage lasts, to the tenth of a second; 0 for the whole video. */
    val length: Double get() = if (isPassage) to - from else 0.0
    /** What this phone keeps its watching under: the same video may give two passages. */
    val key: String get() = if (start > 0) "${video}_$start" else video
}

/** A course: its videos in order, and all their questions in one set, each question tied to its video. */
data class QuizCourse(
    /** Kept, and answered, as week [QuizRules.COURSE] + the index of its challenge. */
    val week: Int,
    val title: QuizText,
    /** Everything right. */
    val points: Double,
    val lessons: List<CourseLesson>,
    /** Every question; the answers also say which videos were watched ([QuizRules.seenId]). */
    val quiz: QuizWeek,
) {
    val challenge: Int get() = week - QuizRules.COURSE
    fun seen(l: CourseLesson): Boolean = quiz.answers[QuizRules.seenId(l.id)] == 1
    /** The questions of one video. */
    fun quizOf(l: CourseLesson): QuizWeek = quiz.copy(questions = quiz.questions.filter { it.part == l.id }, green = null)
    /** A video opens once the one before it is watched and its questions answered (a second chance can wait). */
    fun opens(i: Int): Boolean = i <= 0 || lessons.getOrNull(i - 1)?.let { seen(it) && quizOf(it).left == 0 } == true
    val seenCount: Int get() = lessons.count { seen(it) }
    /** The questions still to answer, second chances included. */
    val toPlay: Int get() = quiz.toPlay
    val done: Boolean get() = seenCount == lessons.size && quiz.done
}

/** The deal and the quizzes, as last read from the server — plus what was answered since. */
data class QuizBook(
    val deal: ChallengeDeal? = null,
    val weeks: List<QuizWeek> = emptyList(),
    val courses: List<QuizCourse> = emptyList(),
) {
    fun week(n: Int): QuizWeek? = (weeks + weeks.mapNotNull { it.green } + courses.map { it.quiz }).firstOrNull { it.week == n }
    fun courseOf(challenge: Int): QuizCourse? = courses.firstOrNull { it.challenge == challenge }
    /** Everything still to answer in one challenge: its weeks, their extra questions, and its course. */
    fun waitingIn(challenge: Int): Int = of(challenge).sumOf { it.waiting } + (courseOf(challenge)?.toPlay ?: 0)
    /** The same book with only the extra questions that are open: the ones of the day after a green day, and
     *  the ones already answered. [isGreen] takes a day counted from the first one of the deal. */
    fun opened(isGreen: (Int) -> Boolean): QuizBook = copy(
        weeks = weeks.map { w ->
            w.copy(green = w.green?.let { g ->
                g.copy(questions = g.questions.filterIndexed { i, q ->
                    q.id in g.answers || isGreen(w.week * QuizRules.DAYS + i / QuizRules.PER_GREEN_DAY - 1)
                })
            })
        },
    )
    /** The quizzes of one challenge, the newest first. */
    fun of(challenge: Int): List<QuizWeek> =
        weeks.filter { Math.floorDiv(it.week, QuizRules.WEEKS) == challenge }.sortedByDescending { it.week }
}

/** What the score needs: the points per challenge, and which challenges were read. A course's points, and the
 *  most it can bring, are apart: they come on top of the quiz's. */
data class QuizScores(
    val pts: Map<Int, Double> = emptyMap(),
    val read: Set<Int> = emptySet(),
    val course: Map<Int, Double> = emptyMap(),
    val courseMax: Map<Int, Double> = emptyMap(),
)

/**
 * The seconds of a video really played, one bit per second. Only playing time counts, at up to twice the normal
 * speed: jumping ahead marks nothing, and a part seen twice counts once. With a passage ([from], [length] seconds)
 * only the seconds inside it count, bit 0 being its first second. Pure, so that it can be tested.
 */
class WatchTracker(val bits: java.util.BitSet = java.util.BitSet(), private val from: Double = 0.0, private val length: Int = 0) {
    private var last = -1.0

    /** One look at the player, about every second; [at] is where the video is. True when a second was added. */
    fun tick(playing: Boolean, at: Double): Boolean {
        val t = at - from
        val inside = t >= 0 && (length <= 0 || t <= length + 1)
        val before = last
        last = if (playing && inside) t else -1.0
        if (!playing || !inside || before < 0 || t <= before || t - before > MAX_STEP) return false
        val first = before.toInt()
        val until = maxOf(first + 1, t.toInt()).let { if (length > 0) minOf(it, length) else it }
        if (until <= first) return false
        val had = bits.cardinality()
        bits.set(first, until)
        return bits.cardinality() != had
    }

    val seconds: Int get() = bits.cardinality()

    companion object {
        /** Between two looks a second apart; more is a jump. */
        const val MAX_STEP = 3.0
        /** What must be played of a video of [seconds]. */
        fun needed(seconds: Double): Int = maxOf(1, (seconds * QuizRules.WATCHED).toInt())
    }
}

object QuizRules {
    const val WEEKS = 2
    const val DAYS = 7
    /** Everything right, over the two weeks. */
    const val MAX_BONUS = 5.0
    private const val PER_WEEK = MAX_BONUS / WEEKS
    /** What one green day opens. Same figure as GREEN_PER_DAY in supabase/functions/_shared/quiz.ts. */
    const val PER_GREEN_DAY = 5
    /** The extra questions of week n are kept, and answered, as week GREEN + n. Same figure on the server. */
    const val GREEN = 1000
    /** The course of challenge k is kept, and answered, as week COURSE + k. Same figure on the server. */
    const val COURSE = 2000
    /** A watched video is answered as this "question", with 1. Same key on the server. */
    fun seenId(lesson: String): String = "seen/$lesson"
    /** The share of a video to watch before its questions open. */
    const val WATCHED = 0.85

    private fun share(n: Int, of: QuizWeek): Double = if (of.questions.isEmpty()) 0.0 else PER_WEEK * n / of.questions.size
    /** What a week has brought so far. An extra question is worth as much as another, up to the week's most. */
    fun points(w: QuizWeek): Double = min(PER_WEEK, share(w.right + (w.green?.right ?: 0), w))
    /** What its unanswered questions and its second chances can still bring. */
    fun stillToWin(w: QuizWeek): Double = min(PER_WEEK - points(w), share(w.waiting, w))

    /** What a course has brought so far: its points shared out between its questions. */
    fun points(c: QuizCourse): Double =
        if (c.quiz.questions.isEmpty()) 0.0 else min(c.points, c.points * c.quiz.right / c.quiz.questions.size)
    fun stillToWin(c: QuizCourse): Double =
        if (c.quiz.questions.isEmpty()) 0.0 else min(c.points - points(c), c.points * c.toPlay / c.quiz.questions.size)

    fun scores(book: QuizBook): QuizScores {
        val by = book.weeks.groupBy { Math.floorDiv(it.week, WEEKS) }
        return QuizScores(
            by.mapValues { (_, w) -> w.sumOf { points(it) } }, by.keys,
            book.courses.associate { it.challenge to points(it) }, book.courses.associate { it.challenge to it.points },
        )
    }

    fun weekAt(now: Long, cal: ChallengeCalendar): Int = Math.floorDiv(ChallengeEngine.dayIdxOf(now, cal), DAYS)
    fun weekStartMs(week: Int, cal: ChallengeCalendar): Long = ChallengeEngine.dayStartMs(week * DAYS, cal)

    /** The server's answers first (the first one given is the one that counts), then this phone's
     *  own, not sent yet. */
    fun withPending(book: QuizBook, pending: Map<Int, Map<String, Int>>): QuizBook {
        fun QuizWeek.mine() = pending[week]?.let { copy(answers = it + answers) } ?: this
        return book.copy(
            weeks = book.weeks.map { w -> w.mine().let { it.copy(green = it.green?.mine()) } },
            courses = book.courses.map { it.copy(quiz = it.quiz.mine()) },
        )
    }

    /** What is still to send: answers to a quiz the server shows, and that it does not have yet. A second
     *  answer to a question it knows as right (another phone was first) has no place there. */
    fun stillPending(server: QuizBook, pending: Map<Int, Map<String, Int>>): Map<Int, Map<String, Int>> =
        pending.mapNotNull { (n, a) ->
            val known = server.week(n) ?: return@mapNotNull null
            val settled = known.questions.mapNotNullTo(HashSet()) { q -> q.again?.id?.takeIf { known.answers[q.id] == q.ok } }
            (n to a.filterKeys { it !in known.answers && it !in settled }).takeIf { it.second.isNotEmpty() }
        }.toMap()
}
