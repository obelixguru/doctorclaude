package com.drclaude.data

// ── THE WEEKLY QUIZ ────────────────────────────────────────────────────────────────────────────────
// Questions at the level of a class test, subject by subject, a new set every week, two weeks per
// challenge. Everything right over the two weeks brings five points out of the hundred, however many
// questions there are. A missed question is explained (a short lesson), then asked again ONCE, in other
// words: right, its point is won all the same. Never a third time, and never the same question twice.
// A wrong answer, or no answer at all, costs nothing: the quiz can only ever help. The questions and the
// answers live on the server; nothing about anyone is in here.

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
)

/** One week of questions, with the answers given so far (question id → choice). */
data class QuizWeek(
    /** Weeks since the first day of the deal: challenge k holds the weeks 2k and 2k+1. */
    val week: Int,
    val questions: List<QuizQuestion>,
    val answers: Map<String, Int> = emptyMap(),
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
    val done: Boolean get() = toPlay == 0
    val right: Int get() = questions.count { isRight(it) }
    val next: QuizQuestion? get() = questions.firstOrNull { it.id !in answers || hasChance(it) }
    /** Missed for good. */
    val wrong: Int get() = answered - right - chances
    /** The subjects of the week, in the order they come. */
    val cats: List<String> get() = questions.map { it.cat }.distinct()
    /** The same week, one subject only. */
    fun only(cat: String): QuizWeek = copy(questions = questions.filter { it.cat == cat })
}

/** The deal and the quizzes, as last read from the server — plus what was answered since. */
data class QuizBook(val deal: ChallengeDeal? = null, val weeks: List<QuizWeek> = emptyList()) {
    fun week(n: Int): QuizWeek? = weeks.firstOrNull { it.week == n }
    /** The quizzes of one challenge, the newest first. */
    fun of(challenge: Int): List<QuizWeek> =
        weeks.filter { Math.floorDiv(it.week, QuizRules.WEEKS) == challenge }.sortedByDescending { it.week }
}

/** What the score needs: the points per challenge, and which challenges were read. */
data class QuizScores(val pts: Map<Int, Double> = emptyMap(), val read: Set<Int> = emptySet())

object QuizRules {
    const val WEEKS = 2
    const val DAYS = 7
    /** Everything right, over the two weeks. */
    const val MAX_BONUS = 5.0
    private const val PER_WEEK = MAX_BONUS / WEEKS

    private fun share(n: Int, of: QuizWeek): Double = if (of.questions.isEmpty()) 0.0 else PER_WEEK * n / of.questions.size
    /** What a week has brought so far. */
    fun points(w: QuizWeek): Double = share(w.right, w)
    /** What its unanswered questions and its second chances can still bring. */
    fun stillToWin(w: QuizWeek): Double = share(w.toPlay, w)

    fun scores(book: QuizBook): QuizScores {
        val by = book.weeks.groupBy { Math.floorDiv(it.week, WEEKS) }
        return QuizScores(by.mapValues { (_, w) -> w.sumOf { points(it) } }, by.keys)
    }

    fun weekAt(now: Long, cal: ChallengeCalendar): Int = Math.floorDiv(ChallengeEngine.dayIdxOf(now, cal), DAYS)
    fun weekStartMs(week: Int, cal: ChallengeCalendar): Long = ChallengeEngine.dayStartMs(week * DAYS, cal)

    /** The server's answers first (the first one given is the one that counts), then this phone's
     *  own, not sent yet. */
    fun withPending(book: QuizBook, pending: Map<Int, Map<String, Int>>): QuizBook = book.copy(
        weeks = book.weeks.map { w -> pending[w.week]?.let { w.copy(answers = it + w.answers) } ?: w },
    )

    /** What is still to send: answers to a quiz the server shows, and that it does not have yet. A second
     *  answer to a question it knows as right (another phone was first) has no place there. */
    fun stillPending(server: QuizBook, pending: Map<Int, Map<String, Int>>): Map<Int, Map<String, Int>> =
        pending.mapNotNull { (n, a) ->
            val known = server.week(n) ?: return@mapNotNull null
            val settled = known.questions.mapNotNullTo(HashSet()) { q -> q.again?.id?.takeIf { known.answers[q.id] == q.ok } }
            (n to a.filterKeys { it !in known.answers && it !in settled }).takeIf { it.second.isNotEmpty() }
        }.toMap()
}
