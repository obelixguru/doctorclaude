package com.drclaude.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drclaude.data.ChallengeCalendar
import com.drclaude.data.ChallengeEngine
import com.drclaude.data.ChallengeResult
import com.drclaude.data.QuizCourse
import com.drclaude.data.QuizQuestion
import com.drclaude.data.QuizRules
import com.drclaude.data.QuizWeek
import com.drclaude.ui.theme.*
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import kotlin.math.max

// THE WEEKLY QUIZ, second tab of the challenge page: what it brings, one card per week with a line per
// subject, and one question at a time with its answer right after. A hint for who wants one; a missed
// question gives a short lesson, then one second chance with another question on the same idea. What was
// answered can be read again, never changed. Nothing here can take a point away, and nothing says
// otherwise: no timer, no "lost".

enum class ChallengeTab { CHALLENGE, QUIZ }

internal val QuizColor = FlatViolet
internal val QuizWash = lerp(CardWhite, QuizColor, 0.11f)
internal val QuizInk = lerp(QuizColor, InkPrimary, 0.32f)
/** A second chance waiting. */
private val ChanceColor = FlatOrange

/** Even a single correct answer can earn less than a tenth of a point. */
internal fun quizPointsText(value: Double, lang: Lang): String =
    NumberFormat.getNumberInstance(localeOf(lang)).apply { maximumFractionDigits = 2 }.format(value)

@Composable
internal fun QuizCount(count: Int, qs: QuizStrings) {
    val quantity = if (count == 1) qs.oneQuestion else qs.questionsFmt.format(count)
    val spoken = qs.remainingFmt.format(quantity)
    Text(
        "$count", color = QuizInk, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.clearAndSetSemantics { contentDescription = spoken }
            .background(lerp(CardWhite, QuizColor, 0.19f), RoundedCornerShape(6.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

@Composable
internal fun ChallengeTabs(tab: ChallengeTab, toPlay: Int, locked: Boolean, cs: QuizStrings, onTab: (ChallengeTab) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp).selectableGroup()
            .clip(RoundedCornerShape(14.dp)).background(TrackGrey).padding(3.dp),
    ) {
        for (item in ChallengeTab.entries) {
            val quiz = item == ChallengeTab.QUIZ
            val selected = item == tab
            val ink = if (selected) AccentGreen else InkMuted
            Row(
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(11.dp)).background(if (selected) CardWhite else Color.Transparent)
                    .selectable(selected, role = Role.Tab) { onTab(item) }.heightIn(min = 45.dp),
            ) {
                val closed = quiz && locked && !selected
                Icon(if (closed) Lucide.Lock else if (quiz) Lucide.GraduationCap else Lucide.Trophy, null, tint = ink, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (quiz) cs.tabQuiz else cs.tabChallenge, color = if (selected) InkPrimary else InkMuted, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                if (quiz && !closed && toPlay > 0) {
                    Spacer(Modifier.width(6.dp))
                    QuizCount(toPlay, cs)
                }
            }
        }
    }
}

@Composable
internal fun QuizTab(
    cal: ChallengeCalendar,
    /** The quizzes of the challenge running now, the newest first. */
    weeks: List<QuizWeek>,
    /** Its course, if it has one (CourseUi.kt). */
    course: QuizCourse?,
    /** Their challenge, for its green days. */
    challenge: ChallengeResult?,
    now: Long,
    canPlay: Boolean,
    /** The glucose is not green: no subject opens. */
    locked: Boolean,
    loading: Boolean,
    lang: Lang,
    open: String?,
    onOpen: (String) -> Unit,
    onAnswer: (Int, String, Int) -> Unit,
    onClosed: () -> Unit,
) {
    val qs = quizStringsFor(lang)
    val newest = weeks.firstOrNull()?.week
    var expanded by rememberSaveable(newest) { mutableStateOf(newest) }
    val listScroll = rememberScrollState()
    // One subject of one week, "3/math".
    val subject = open?.let { o ->
        val (n, cat) = o.split('/')
        weeks.firstOrNull { it.week.toString() == n }?.let { if (cat == GREEN_PART) it.green else it.only(cat) }
    }
    var greenRule by remember { mutableStateOf(false) }
    if (greenRule) ExplainDialog(explainGreenDay(challenge, qs)) { greenRule = false }
    // A video of the course, "course/<lesson>", or its questions, "course/<lesson>/quiz".
    if (course != null && open != null && open.startsWith("$COURSE_PART/")) {
        val parts = open.split('/')
        val i = course.lessons.indexOfFirst { it.id == parts.getOrNull(1) }
        if (i >= 0) {
            BackHandler(onBack = onClosed)
            val lesson = course.lessons[i]
            val questions = course.quizOf(lesson)
            key(open) {
                if (parts.getOrNull(2) == "quiz" && questions.questions.isNotEmpty()) QuizSubject(questions, canPlay, lang, qs, onAnswer, onClosed)
                else CourseLessonPage(course, i, canPlay, lang, qs, onAnswer) { onOpen("$COURSE_PART/${lesson.id}/quiz") }
            }
            return
        }
    }
    if (subject != null && subject.questions.isNotEmpty()) {
        BackHandler(onBack = onClosed)
        key(open) { QuizSubject(subject, canPlay, lang, qs, onAnswer, onClosed) }
        return
    }
    val index = max(0, ChallengeEngine.challengeIndexAt(now, cal))
    val current = QuizRules.weekAt(now, cal)
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(listScroll).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Once both weeks are complete the same card leads with the next quiz date.
        val nextMs = QuizRules.weekStartMs(current + 1, cal)
        val left = leftText(nextMs - now, challengeStringsFor(lang))
        val allDone = weeks.any { it.week == current } && weeks.all { it.waiting == 0 }
        val nextDay = if (allDone) SimpleDateFormat("EEEE d MMM", localeOf(lang)).format(Date(nextMs)) else null
        if (weeks.isNotEmpty()) BonusCard(weeks.sumOf { QuizRules.points(it) }, left, nextDay, lang, qs)
        // Outside the school programme, and with points of its own.
        if (course != null) CourseCard(course, canPlay, locked, lang, qs, onOpen)
        if (weeks.none { it.week == current }) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                if (loading) CircularProgressIndicator(color = QuizColor)
                else Text(challengeStringsFor(lang).loadError, color = InkMuted, fontSize = 14.sp, modifier = Modifier.clickable(onClick = onClosed).padding(8.dp))
            }
        }
        for (w in weeks) {
            WeekCard(
                w, w.week - index * QuizRules.WEEKS + 1, cal, canPlay, locked, lang, qs, expanded == w.week,
                onToggle = { expanded = if (expanded == w.week) null else w.week },
                onOpen = { onOpen("${w.week}/$it") },
                onGreenRule = { greenRule = true }.takeIf { w.week == current },
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun BonusCard(pts: Double, left: String, nextDay: String?, lang: Lang, qs: QuizStrings) {
    val score = remember(pts, lang) { quizPointsText(pts, lang) }
    val maxPoints = QuizRules.MAX_BONUS.toInt()
    Surface(color = CardWhite, shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, BorderLight), modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 17.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(if (nextDay == null) qs.bonusTitle else qs.nextIn, color = InkPrimary, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold)
                    Text(
                        buildAnnotatedString {
                            if (nextDay == null) {
                                append("+$score")
                                withStyle(SpanStyle(color = InkMuted, fontSize = 15.sp, letterSpacing = 0.sp, fontWeight = FontWeight.Medium)) {
                                    append("  / $maxPoints pts")
                                }
                            } else append(left)
                        },
                        color = QuizInk, fontSize = 35.sp, lineHeight = 41.sp, letterSpacing = (-1.6).sp, fontWeight = FontWeight.Black,
                    )
                    Spacer(Modifier.height(5.dp))
                    if (nextDay != null) Text(nextDay, color = InkMuted, fontSize = 13.sp, lineHeight = 17.sp)
                    else Row(Modifier.width(116.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        repeat(maxPoints) { i ->
                            val fill = (pts - i).toFloat().coerceIn(0f, 1f)
                            Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(lerp(CardWhite, QuizColor, 0.20f))) {
                                if (fill > 0f) Box(Modifier.fillMaxWidth(fill).fillMaxHeight().background(QuizColor))
                            }
                        }
                    }
                }
                BonusCardsArt()
            }
            HorizontalDivider(color = BorderLight)
            Row(
                Modifier.fillMaxWidth().background(LightBg).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Icon(if (nextDay == null) Lucide.Clock else Lucide.GraduationCap, null, tint = InkMuted, modifier = Modifier.size(15.dp))
                Text(
                    buildAnnotatedString {
                        append(if (nextDay == null) qs.nextIn else qs.bonusTitle)
                        append(" ")
                        withStyle(SpanStyle(color = InkPrimary, fontWeight = FontWeight.Bold)) {
                            append(if (nextDay == null) left else "+$score / $maxPoints pts")
                        }
                    },
                    color = InkMuted, fontSize = 12.sp, lineHeight = 17.sp,
                )
            }
        }
    }
}

/** A small pair of flashcards, in the same violet as the points and the home shortcut. */
@Composable
private fun BonusCardsArt() {
    val shape = RoundedCornerShape(7.dp)
    Box(Modifier.size(width = 84.dp, height = 68.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.offset(x = (-7).dp, y = (-3).dp).rotate(-15f).size(39.dp, 49.dp)
            .background(QuizWash, shape).border(1.5.dp, lerp(CardWhite, QuizColor, 0.62f), shape))
        Box(Modifier.offset(x = 7.dp, y = 2.dp).rotate(10f).size(39.dp, 49.dp)
            .background(QuizColor, shape), contentAlignment = Alignment.Center) {
            Icon(Lucide.Sparkles, null, tint = CardWhite, modifier = Modifier.size(23.dp))
        }
    }
}

@Composable
private fun WeekCard(
    w: QuizWeek, number: Int, cal: ChallengeCalendar, canPlay: Boolean, locked: Boolean, lang: Lang, qs: QuizStrings,
    expanded: Boolean, onToggle: () -> Unit, onOpen: (String) -> Unit,
    /** How to open the extra questions, while the week can still bring some. */
    onGreenRule: (() -> Unit)?,
) {
    val dates = shortRange(QuizRules.weekStartMs(w.week, cal), QuizRules.weekStartMs(w.week + 1, cal), lang)
    Surface(color = CardWhite, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderLight), modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = if (expanded) qs.collapse else qs.expand, onClick = onToggle).heightIn(min = 53.dp).padding(horizontal = 15.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(qs.weekFmt.format(number), color = InkPrimary, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                // Folded, the week still says what waits inside.
                if (!expanded && canPlay && w.waiting > 0) QuizCount(w.waiting, qs)
                Text(dates, color = InkMuted, fontSize = 12.sp, lineHeight = 16.sp)
                Icon(if (expanded) Lucide.ChevronUp else Lucide.ChevronDown, null, tint = InkMuted, modifier = Modifier.size(18.dp))
            }
            if (expanded) {
                HorizontalDivider(color = BorderLight)
                // A parent's phone does not play: it says how far the child is, and what a subject opens on.
                if (!canPlay) Column(Modifier.padding(start = 15.dp, end = 15.dp, top = 9.dp, bottom = 3.dp)) {
                    Text(progressText(w, qs), color = InkPrimary, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold)
                    Text(qs.touchForSolutions, color = InkMuted, fontSize = 12.sp, lineHeight = 17.sp)
                }
                for ((i, cat) in w.cats.withIndex()) {
                    if (i > 0) HorizontalDivider(modifier = Modifier.padding(start = 60.dp, end = 15.dp), color = BorderLight)
                    SubjectRow(cat, w.only(cat), canPlay, locked, qs) { onOpen(cat) }
                }
                val green = w.green
                val opened = green != null && green.questions.isNotEmpty()
                if (opened || (green != null && onGreenRule != null)) {
                    HorizontalDivider(modifier = Modifier.padding(start = 60.dp, end = 15.dp), color = BorderLight)
                    if (opened) SubjectRow(GREEN_PART, green!!, canPlay, locked, qs) { onOpen(GREEN_PART) }
                    else GreenRuleRow(qs, onGreenRule!!)
                }
            }
        }
    }
}

/** The extra questions of the green days, next to the subjects. */
private const val GREEN_PART = "green"

private fun partName(cat: String, qs: QuizStrings): String = if (cat == GREEN_PART) qs.greenDays else qs.cats[cat] ?: cat

/** What a set of questions is listed under. */
private fun partOf(w: QuizWeek): String = if (w.isGreen) GREEN_PART else w.questions.first().cat

@Composable
private fun GreenRuleRow(qs: QuizStrings, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 49.dp).padding(horizontal = 15.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(33.dp).background(LightBg, RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
            Icon(subjectIcon(GREEN_PART), null, tint = InkMuted, modifier = Modifier.size(18.dp))
        }
        Text(qs.greenDay, color = InkPrimary, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Text(greenGain(qs), color = QuizInk, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Icon(Lucide.Info, null, tint = InkMuted, modifier = Modifier.size(17.dp))
    }
}

private fun progressText(w: QuizWeek, qs: QuizStrings): String =
    if (w.answered == 0) qs.notYet else qs.doneFmt.format(w.answered, w.questions.size)

/** One outline per subject, all of the same family. The orange stands for Valencia. */
private fun subjectIcon(cat: String): ImageVector = when (cat) {
    "math" -> Lucide.Calculator
    "science" -> Lucide.Microscope
    "world" -> Lucide.Landmark
    "spanish" -> Lucide.BookOpen
    "english" -> Lucide.Languages
    "valencian" -> Lucide.Citrus
    "catalan" -> Lucide.Flower
    "galician" -> Lucide.Shell
    "basque" -> Lucide.Mountain
    GREEN_PART -> Lucide.CalendarCheck
    "ai" -> Lucide.Bot
    else -> Lucide.GraduationCap
}

@Composable
private fun SubjectRow(cat: String, w: QuizWeek, canPlay: Boolean, locked: Boolean, qs: QuizStrings, onOpen: () -> Unit) {
    val retry = canPlay && w.chances > 0 && w.left == 0
    val hasAnswers = w.answered > 0
    val readOnly = !canPlay || w.done
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = if (readOnly) qs.review else qs.play, onClick = onOpen)
            .heightIn(min = 49.dp).padding(horizontal = 15.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(33.dp).background(LightBg, RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
            Icon(subjectIcon(cat), null, tint = InkMuted, modifier = Modifier.size(18.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(partName(cat, qs), color = InkPrimary, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
            if (hasAnswers) {
                Spacer(Modifier.height(4.dp))
                Row(Modifier.width(76.dp).height(3.dp).clip(CircleShape).background(TrackGrey)) {
                    for ((n, color) in listOf(w.right to FlatGreen, w.chances to ChanceColor, w.wrong to ZigHypo, w.left to Color.Transparent)) {
                        if (n > 0) Spacer(Modifier.weight(n.toFloat()).fillMaxHeight().background(color))
                    }
                }
            }
        }
        if (canPlay && w.chances > 0) {
            Icon(Lucide.Again, qs.again, tint = inkOf(ChanceColor), modifier = Modifier.size(14.dp))
            Text("${w.chances}", color = inkOf(ChanceColor), fontSize = 12.sp)
        }
        val count = w.questions.size
        val score = qs.answeredFmt.format(w.right, count)
        val quantity = if (count == 1) qs.oneQuestion else qs.questionsFmt.format(count)
        Text(
            if (hasAnswers) "${w.right}/$count" else quantity, color = if (hasAnswers) QuizInk else InkMuted,
            fontSize = 12.sp, fontWeight = if (hasAnswers) FontWeight.Bold else FontWeight.Normal,
            modifier = if (hasAnswers) Modifier.clearAndSetSemantics { contentDescription = score } else Modifier,
        )
        Icon(
            if (locked) Lucide.Lock else if (w.done) Lucide.Check else Lucide.ChevronRight, null,
            tint = when { locked -> InkDim; retry -> inkOf(ChanceColor); w.done -> AccentGreen; else -> InkMuted }, modifier = Modifier.size(17.dp),
        )
    }
}

/** One segment per question, using the same result colours as the list. */
@Composable
private fun QuestionTrack(w: QuizWeek, currentId: String? = null) {
    Row(Modifier.fillMaxWidth().height(4.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        for (q in w.questions) {
            val color = when {
                w.isRight(q) -> FlatGreen
                w.hasChance(q) -> ChanceColor
                q.id in w.answers -> ZigHypo
                q.id == currentId -> QuizColor
                else -> TrackGrey
            }
            Spacer(Modifier.weight(1f).fillMaxHeight().background(color, CircleShape))
        }
    }
}

@Composable
internal fun BigButton(text: String, color: Color, icon: ImageVector? = null, onClick: () -> Unit) {
    Button(
        onClick = onClick, colors = ButtonDefaults.buttonColors(containerColor = color), shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().height(50.dp),
    ) {
        if (icon != null) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Black)
    }
}

// ── Playing ────────────────────────────────────────────────────────────────────────────────────

@Composable
internal fun QuizSubject(week: QuizWeek, canPlay: Boolean, lang: Lang, qs: QuizStrings, onAnswer: (Int, String, Int) -> Unit, onEnd: () -> Unit) {
    // A subject already finished when it is opened is read again; one being played ends on its score.
    val reading = rememberSaveable { !canPlay || week.done }
    if (reading) QuizReview(week, lang, qs, onEnd) else QuizPlayer(week, lang, qs, onAnswer, onEnd)
}

@Composable
private fun QuizPlayer(
    week: QuizWeek, lang: Lang, qs: QuizStrings, onAnswer: (Int, String, Int) -> Unit, onEnd: () -> Unit,
) {
    // The question just answered stays on screen, with its answer, until "next".
    var shown by rememberSaveable { mutableStateOf<String?>(null) }
    // Its lesson was read: the second question is on screen.
    var second by rememberSaveable { mutableStateOf(false) }
    val first = week.questions.firstOrNull { it.id == shown } ?: week.next
    val q = first?.let { if (second) it.again ?: it else it }
    val es = lang == Lang.ES
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (first == null || q == null) { QuizEnd(week, qs, onEnd); return@Column }
        val picked = week.answers[q.id]
        Surface(color = CardWhite, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderLight), modifier = Modifier.fillMaxWidth()) {
            Column {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(subjectIcon(q.cat), null, tint = InkMuted, modifier = Modifier.size(18.dp))
                        Text(qs.cats[q.cat] ?: q.cat, color = InkPrimary, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(qs.positionFmt.format(week.questions.indexOf(first) + 1, week.questions.size), color = InkMuted, fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(9.dp))
                    QuestionTrack(week, first.id)
                    Spacer(Modifier.height(17.dp))
                    if (second) { Pill(qs.again, ChanceColor, icon = Lucide.Again); Spacer(Modifier.height(7.dp)) }
                    val text = q.q.of(es)
                    val size = if (text.length > 100) 18 else 21
                    Text(text, color = InkPrimary, fontSize = size.sp, lineHeight = (size * 1.32f).sp, letterSpacing = (-0.3).sp, fontWeight = FontWeight.Bold)
                }
                for ((i, c) in q.choices.withIndex()) {
                    HorizontalDivider(color = BorderLight)
                    Choice(c.of(es), i, picked, q.ok) {
                        if (picked == null) { shown = first.id; onAnswer(week.week, q.id, i) }
                    }
                }
            }
        }
        when {
            // Before answering: a hint, or the lesson again on a second chance.
            picked == null -> {
                val help = if (second) first.lesson ?: first.why else first.tip
                if (help != null && help.of(es).isNotBlank()) key(q.id) {
                    if (second) Foldable(Lucide.Lesson, qs.lesson, help.of(es)) else Foldable(Lucide.Lightbulb, qs.hint, help.of(es))
                }
            }
            week.hasChance(first) -> {
                Lesson(first, es, qs)
                BigButton(qs.again, ChanceColor, Lucide.Again) { shown = first.id; second = true }
            }
            else -> {
                if (second && picked == q.ok) Pill(qs.caughtUp, ZigGoal, solid = true, icon = Lucide.CircleCheck)
                if (!second && picked != q.ok) Lesson(first, es, qs) else Why(q, picked == q.ok, lang)
                BigButton(qs.nextBtn, QuizColor) { shown = null; second = false }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Choice(text: String, i: Int, picked: Int?, ok: Int, onClick: () -> Unit) {
    val color = when { picked == null -> InkPrimary; i == ok -> ZigGoal; i == picked -> ZigHypo; else -> InkDim }
    val strong = picked != null && (i == ok || i == picked)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .background(if (strong) color.copy(alpha = 0.10f) else CardWhite)
            .clickable(enabled = picked == null, role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(if (strong) color else TrackGrey), contentAlignment = Alignment.Center) {
            if (strong) Icon(if (i == ok) Lucide.Check else Lucide.Close, null, tint = Color.White, modifier = Modifier.size(16.dp))
            else Text("ABCD".getOrNull(i)?.toString() ?: "•", color = InkMuted, fontSize = 13.sp, fontWeight = FontWeight.Black)
        }
        Spacer(Modifier.width(12.dp))
        Text(text, color = if (strong) inkOf(color) else color, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** One line that opens on its text. */
@Composable
private fun Foldable(icon: ImageVector, label: String, text: String) {
    var open by rememberSaveable { mutableStateOf(false) }
    Surface(color = CardWhite, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, BorderLight), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.clickable(role = Role.Button) { open = !open }.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(icon, null, tint = QuizInk, modifier = Modifier.size(18.dp))
                Text(label, color = QuizInk, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Icon(if (open) Lucide.ChevronUp else Lucide.ChevronDown, null, tint = InkMuted, modifier = Modifier.size(18.dp))
            }
            if (open) Text(text, color = InkPrimary, fontSize = 15.sp, lineHeight = 21.sp, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

/** The short lesson after a mistake; without one, why the answer is what it is. */
@Composable
private fun Lesson(q: QuizQuestion, es: Boolean, qs: QuizStrings) {
    val text = (q.lesson ?: q.why).of(es)
    if (text.isBlank()) return
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(QuizColor.copy(alpha = 0.08f)).padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Icon(Lucide.Lesson, null, tint = QuizInk, modifier = Modifier.size(18.dp))
            Text(qs.lesson, color = QuizInk, fontSize = 14.sp, fontWeight = FontWeight.Black)
        }
        Spacer(Modifier.height(6.dp))
        Text(text, color = InkPrimary, fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun Why(q: QuizQuestion, right: Boolean, lang: Lang) {
    val why = q.why.of(lang == Lang.ES)
    if (why.isBlank()) return
    val c = if (right) ZigGoal else QuizColor
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.copy(alpha = 0.08f)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (right) Lucide.CircleCheck else Lucide.Lightbulb, null, tint = inkOf(c), modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(why, color = InkPrimary, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun QuizEnd(week: QuizWeek, qs: QuizStrings, onEnd: () -> Unit) {
    val share = week.right.toFloat() / week.questions.size
    Surface(color = CardWhite, shape = RoundedCornerShape(20.dp), border = BorderStroke(1.dp, BorderLight), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(76.dp).clip(CircleShape).background(QuizWash), contentAlignment = Alignment.Center) {
                val icon = when { share >= 1f -> Lucide.Trophy; share >= 0.7f -> Lucide.Star; else -> Lucide.ThumbsUp }
                Icon(icon, null, tint = QuizInk, modifier = Modifier.size(36.dp))
            }
            Spacer(Modifier.height(10.dp))
            Text(
                when { share >= 1f -> qs.perfect; share >= 0.7f -> qs.great; else -> qs.keepGoing },
                color = InkPrimary, fontSize = 22.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            Text("${week.right}/${week.questions.size}", color = QuizColor, fontSize = 44.sp, fontWeight = FontWeight.Black)
            partOf(week).let { Pill(partName(it, qs), QuizColor, icon = subjectIcon(it)) }
            Spacer(Modifier.height(18.dp))
            QuestionTrack(week)
            Spacer(Modifier.height(18.dp))
            BigButton(qs.endBtn, QuizColor, onClick = onEnd)
        }
    }
}

// ── Reading again ──────────────────────────────────────────────────────────────────────────────

@Composable
private fun AnswerLine(icon: ImageVector, label: String, text: String, color: Color) {
    Row(Modifier.padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Icon(icon, null, tint = color, modifier = Modifier.padding(top = 1.dp).size(16.dp))
        Column {
            Text(label, color = InkMuted, fontSize = 11.sp, lineHeight = 15.sp)
            Text(text, color = color, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** What this page is: the solutions, and whether the questions were answered at all. */
@Composable
private fun ReviewHeader(week: QuizWeek, qs: QuizStrings) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp), modifier = Modifier.padding(vertical = 2.dp)) {
        val cat = partOf(week)
        Box(Modifier.size(38.dp).background(QuizWash, RoundedCornerShape(11.dp)), contentAlignment = Alignment.Center) {
            Icon(subjectIcon(cat), null, tint = QuizInk, modifier = Modifier.size(20.dp))
        }
        Column {
            Text("${qs.solutions} · ${partName(cat, qs)}", color = InkPrimary, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Black)
            Text(
                if (week.left == 0) qs.answeredFmt.format(week.right, week.questions.size) else progressText(week, qs),
                color = InkMuted, fontSize = 13.sp, lineHeight = 18.sp,
            )
        }
    }
}

@Composable
private fun QuizReview(week: QuizWeek, lang: Lang, qs: QuizStrings, onEnd: () -> Unit) {
    val es = lang == Lang.ES
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ReviewHeader(week, qs)
        for (q in week.questions) {
            val picked = week.answers[q.id]
            Surface(color = CardWhite, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderLight), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text(q.q.of(es), color = InkPrimary, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.height(6.dp))
                    if (picked != null && picked != q.ok) q.choices.getOrNull(picked)?.let {
                        AnswerLine(Lucide.Close, qs.given, it.of(es), ZigHypo)
                    }
                    AnswerLine(
                        Lucide.Check, if (picked == q.ok) qs.givenRight else qs.solution, q.choices[q.ok].of(es),
                        if (picked != null) ZigGoal else InkMuted,
                    )
                    if (q.why.of(es).isNotBlank()) Text(q.why.of(es), color = InkMuted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 4.dp))
                    if (picked != null && picked != q.ok) q.lesson?.let { Spacer(Modifier.height(8.dp)); Foldable(Lucide.Lesson, qs.lesson, it.of(es)) }
                    if (week.hasChance(q)) { Spacer(Modifier.height(8.dp)); Pill(qs.again, ChanceColor, size = 11, icon = Lucide.Again) }
                    else if (week.isCaughtUp(q)) { Spacer(Modifier.height(8.dp)); Pill(qs.caughtUp, ZigGoal, size = 11, icon = Lucide.CircleCheck) }
                }
            }
        }
        BigButton(qs.endBtn, QuizColor, onClick = onEnd)
        Spacer(Modifier.height(24.dp))
    }
}
