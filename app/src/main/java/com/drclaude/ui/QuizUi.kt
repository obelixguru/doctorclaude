package com.drclaude.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drclaude.data.ChallengeCalendar
import com.drclaude.data.ChallengeEngine
import com.drclaude.data.QuizQuestion
import com.drclaude.data.QuizRules
import com.drclaude.data.QuizWeek
import com.drclaude.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import kotlin.math.max

// THE WEEKLY QUIZ, second tab of the challenge page: what it brings, one card per week with a line per
// subject, and one question at a time with its answer right after. A hint for who wants one; a missed
// question gives a short lesson, then one second chance with another question on the same idea. What was
// answered can be read again, never changed. Nothing here can take a point away, and nothing says
// otherwise: no timer, no "lost".

internal val QuizColor = FlatViolet
/** A second chance waiting. */
private val ChanceColor = FlatOrange

/** "3,5" / "4". */
internal fun halfText(v: Double): String =
    String.format(java.util.Locale.FRANCE, "%.1f", v).removeSuffix(",0")

@Composable
internal fun ChallengeTabs(tab: Int, toPlay: Int, cs: QuizStrings, onTab: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp).clip(RoundedCornerShape(14.dp))
            .background(TrackGrey).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for ((i, label) in listOf("🏆 ${cs.tabChallenge}", "🧠 ${cs.tabQuiz}").withIndex()) {
            val on = tab == i
            Row(
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(11.dp)).background(if (on) CardWhite else Color.Transparent)
                    .clickable { onTab(i) }.padding(vertical = 10.dp),
            ) {
                Text(label, color = if (on) InkPrimary else InkMuted, fontSize = 14.sp, fontWeight = FontWeight.Black, maxLines = 1)
                if (i == 1 && toPlay > 0) {
                    Spacer(Modifier.width(6.dp))
                    Pill("$toPlay", QuizColor, solid = true, size = 11)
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
    now: Long,
    canPlay: Boolean,
    loading: Boolean,
    lang: Lang,
    onAnswer: (Int, String, Int) -> Unit,
    onClosed: () -> Unit,
) {
    val qs = quizStringsFor(lang)
    // One subject of one week, "3/math".
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val subject = open?.let { o -> weeks.firstOrNull { it.week.toString() == o.substringBefore('/') }?.only(o.substringAfter('/')) }
    if (subject != null && subject.questions.isNotEmpty()) {
        val close = { open = null; onClosed() }
        BackHandler(onBack = close)
        key(open) { QuizSubject(subject, canPlay, lang, qs, onAnswer, close) }
        return
    }
    val index = max(0, ChallengeEngine.challengeIndexAt(now, cal))
    val current = QuizRules.weekAt(now, cal)
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Nothing left to do: when the next quiz comes is the first thing to read.
        val nextMs = QuizRules.weekStartMs(current + 1, cal)
        val left = leftText(nextMs - now, challengeStringsFor(lang))
        val allDone = weeks.any { it.week == current } && weeks.all { it.done }
        if (allDone) NextQuizCard(left, SimpleDateFormat("EEEE d MMM", localeOf(lang)).format(Date(nextMs)), qs)
        BonusCard(weeks.sumOf { QuizRules.points(it) }, if (allDone) null else left, qs)
        if (weeks.none { it.week == current }) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                if (loading) CircularProgressIndicator(color = QuizColor)
                else Text(challengeStringsFor(lang).loadError, color = InkMuted, fontSize = 14.sp, modifier = Modifier.clickable(onClick = onClosed).padding(8.dp))
            }
        }
        for (w in weeks) {
            WeekCard(w, w.week - index * QuizRules.WEEKS + 1, cal, canPlay, lang, qs) { open = "${w.week}/$it" }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** Everything is answered: the time left before the new quiz, and its day. */
@Composable
private fun NextQuizCard(left: String, day: String, qs: QuizStrings) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(FlatGreen).padding(18.dp),
    ) {
        Text("⏳", fontSize = 40.sp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(qs.nextIn, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Black)
            Text(left, color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Black, maxLines = 1)
            Pill(day, Color.White.copy(alpha = 0.22f), solid = true)
        }
    }
}

/** What the quiz brings, and the time left before the next one ([left], null when it has its own card). */
@Composable
private fun BonusCard(pts: Double, left: String?, qs: QuizStrings) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(QuizColor).padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("🧠", fontSize = 30.sp)
            Spacer(Modifier.width(10.dp))
            Text(
                buildAnnotatedString {
                    append("+${halfText(pts)}")
                    withStyle(SpanStyle(fontSize = 15.sp)) { append(" / ${QuizRules.MAX_BONUS.toInt()} pts") }
                },
                color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black, maxLines = 1,
            )
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { Pill(qs.onlyPlus, Color.White.copy(alpha = 0.2f), solid = true, size = 13) }
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = 0.22f))) {
            val frac = (pts / QuizRules.MAX_BONUS).toFloat()
            if (frac > 0f) Box(Modifier.fillMaxWidth(frac).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(Color.White))
        }
        if (left != null) {
            Spacer(Modifier.height(12.dp))
            Pill("⏳ ${qs.nextIn} $left", Color.White.copy(alpha = 0.2f), solid = true, size = 13)
        }
    }
}

@Composable
private fun WeekCard(w: QuizWeek, number: Int, cal: ChallengeCalendar, canPlay: Boolean, lang: Lang, qs: QuizStrings, onOpen: (String) -> Unit) {
    val from = QuizRules.weekStartMs(w.week, cal)
    val to = QuizRules.weekStartMs(w.week + 1, cal) - 12 * 3_600_000L
    Section(qs.weekFmt.format(number).uppercase(), trailing = { Pill("${shortDate(from, lang)} → ${shortDate(to, lang)}", InkMuted, size = 11) }) {
        if (!canPlay && w.answered == 0) { Pill("⏳ ${qs.notYet}", InkMuted); Spacer(Modifier.height(8.dp)) }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (cat in w.cats) SubjectRow(qs.cats[cat] ?: "🧠", w.only(cat), canPlay, qs) { onOpen(cat) }
        }
    }
}

/** A subject: its right answers, what is done in green and red, and the way in. */
@Composable
private fun SubjectRow(name: String, w: QuizWeek, canPlay: Boolean, qs: QuizStrings, onOpen: () -> Unit) {
    val play = canPlay && !w.done
    val retry = play && w.left == 0
    val accent = if (retry) ChanceColor else QuizColor
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onOpen).padding(vertical = 6.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, color = InkPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f))
                if (w.chances > 0) { Pill("🔁 ${w.chances}", ChanceColor, size = 11); Spacer(Modifier.width(8.dp)) }
                Text("${w.right}/${w.questions.size}", color = if (w.answered > 0) QuizColor else InkDim, fontSize = 14.sp, fontWeight = FontWeight.Black)
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)).background(TrackGrey)) {
                for ((n, color) in listOf(w.right to FlatGreen, w.chances to ChanceColor, w.wrong to ZigHypo, w.left to Color.Transparent)) {
                    if (n > 0) Box(Modifier.weight(n.toFloat()).fillMaxHeight().background(color))
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier.size(38.dp).clip(CircleShape).background(if (play) accent else QuizColor.copy(alpha = 0.1f)), contentAlignment = Alignment.Center,
        ) {
            Icon(
                when { retry -> Icons.Filled.Refresh; play -> Icons.Filled.PlayArrow; else -> Icons.Filled.Check },
                contentDescription = when { retry -> qs.again; play -> qs.play; else -> qs.review },
                tint = if (play) Color.White else QuizColor, modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** One dot per question: green, orange (a second chance waits), red, or still to come. */
@Composable
private fun Dots(w: QuizWeek, modifier: Modifier = Modifier, currentId: String? = null, max: Int = 16) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(5.dp, if (max > 16) Alignment.CenterHorizontally else Alignment.Start)) {
        for (q in w.questions) {
            val c = when { q.id !in w.answers -> TrackGrey; w.isRight(q) -> FlatGreen; w.hasChance(q) -> ChanceColor; else -> ZigHypo }
            Box(
                Modifier.weight(1f, fill = false).widthIn(max = max.dp).fillMaxWidth().aspectRatio(1f).clip(CircleShape).background(c)
                    .then(if (q.id == currentId) Modifier.border(2.dp, QuizColor, CircleShape) else Modifier),
            )
        }
    }
}

@Composable
private fun BigButton(text: String, color: Color, onClick: () -> Unit) {
    Button(
        onClick = onClick, colors = ButtonDefaults.buttonColors(containerColor = color), shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().height(50.dp),
    ) { Text(text, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Black) }
}

// ── Playing ────────────────────────────────────────────────────────────────────────────────────

@Composable
private fun QuizSubject(week: QuizWeek, canPlay: Boolean, lang: Lang, qs: QuizStrings, onAnswer: (Int, String, Int) -> Unit, onEnd: () -> Unit) {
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
        Dots(week, Modifier.fillMaxWidth(), first.id, max = 26)
        Surface(color = CardWhite, shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, BorderLight), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill(qs.cats[q.cat] ?: "🧠", QuizColor)
                    if (second) Pill("🔁 ${qs.again}", ChanceColor)
                }
                Spacer(Modifier.height(10.dp))
                // A problem is longer than a calculation: smaller letters, the choices stay on screen.
                val text = q.q.of(es)
                val size = if (text.length > 70) 17 else 20
                Text(text, color = InkPrimary, fontSize = size.sp, lineHeight = (size * 1.35f).sp, fontWeight = FontWeight.Black)
            }
        }
        for ((i, c) in q.choices.withIndex()) {
            Choice(c.of(es), i, picked, q.ok) { if (picked == null) { shown = first.id; onAnswer(week.week, q.id, i) } }
        }
        when {
            // Before answering: a hint, or the lesson again on a second chance.
            picked == null -> {
                val help = if (second) first.lesson ?: first.why else first.tip
                val label = if (second) "📘 ${qs.lesson}" else "💡 ${qs.hint}"
                if (help != null && help.of(es).isNotBlank()) key(q.id) { Foldable(label, help.of(es)) }
            }
            week.hasChance(first) -> {
                Lesson(first, es, qs)
                BigButton("🔁 ${qs.again}", ChanceColor) { shown = first.id; second = true }
            }
            else -> {
                if (second && picked == q.ok) Pill("🎉 ${qs.caughtUp}", ZigGoal, solid = true)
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
        modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp).clip(RoundedCornerShape(14.dp))
            .background(if (strong) color.copy(alpha = 0.12f) else CardWhite)
            .border(if (strong) 2.dp else 1.dp, if (strong) color else BorderLight, RoundedCornerShape(14.dp))
            .clickable(enabled = picked == null, onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(if (strong) color else TrackGrey), contentAlignment = Alignment.Center) {
            Text(
                when { !strong -> "ABCD".getOrNull(i)?.toString() ?: "•"; i == ok -> "✓"; else -> "✕" },
                color = if (strong) Color.White else InkMuted, fontSize = 13.sp, fontWeight = FontWeight.Black,
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(text, color = color, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold)
    }
}

/** One line that opens on its text. */
@Composable
private fun Foldable(label: String, text: String) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(QuizColor.copy(alpha = 0.08f))
            .clickable { open = !open }.padding(12.dp),
    ) {
        Text(label, color = QuizColor, fontSize = 15.sp, fontWeight = FontWeight.Black)
        if (open) Text(text, color = InkPrimary, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 6.dp))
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
        Text("📘 ${qs.lesson}", color = QuizColor, fontSize = 14.sp, fontWeight = FontWeight.Black)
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
        Text(if (right) "🎉" else "💡", fontSize = 18.sp)
        Spacer(Modifier.width(10.dp))
        Text(why, color = InkPrimary, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun QuizEnd(week: QuizWeek, qs: QuizStrings, onEnd: () -> Unit) {
    val share = week.right.toFloat() / week.questions.size
    Surface(color = CardWhite, shape = RoundedCornerShape(20.dp), border = BorderStroke(1.dp, BorderLight), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(when { share >= 1f -> "🏆"; share >= 0.7f -> "🌟"; else -> "💪" }, fontSize = 56.sp)
            Spacer(Modifier.height(6.dp))
            Text(
                when { share >= 1f -> qs.perfect; share >= 0.7f -> qs.great; else -> qs.keepGoing },
                color = InkPrimary, fontSize = 22.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            Text("${week.right}/${week.questions.size}", color = QuizColor, fontSize = 44.sp, fontWeight = FontWeight.Black)
            week.questions.firstOrNull()?.let { Pill(qs.cats[it.cat] ?: "🧠", QuizColor) }
            Spacer(Modifier.height(18.dp))
            Dots(week, Modifier.fillMaxWidth(), max = 22)
            Spacer(Modifier.height(18.dp))
            BigButton(qs.endBtn, QuizColor, onEnd)
        }
    }
}

// ── Reading again ──────────────────────────────────────────────────────────────────────────────

@Composable
private fun QuizReview(week: QuizWeek, lang: Lang, qs: QuizStrings, onEnd: () -> Unit) {
    val es = lang == Lang.ES
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        for (q in week.questions) {
            val picked = week.answers[q.id]
            Surface(color = CardWhite, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderLight), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text(q.q.of(es), color = InkPrimary, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.height(6.dp))
                    if (picked != null && picked != q.ok) q.choices.getOrNull(picked)?.let {
                        Text("✕  ${it.of(es)}", color = ZigHypo, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    Text("✓  ${q.choices[q.ok].of(es)}", color = if (picked != null) ZigGoal else InkMuted, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    if (q.why.of(es).isNotBlank()) Text(q.why.of(es), color = InkMuted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 4.dp))
                    if (picked != null && picked != q.ok) q.lesson?.let { Spacer(Modifier.height(8.dp)); Foldable("📘 ${qs.lesson}", it.of(es)) }
                    if (week.hasChance(q)) { Spacer(Modifier.height(8.dp)); Pill("🔁 ${qs.again}", ChanceColor, size = 11) }
                    else if (week.isCaughtUp(q)) { Spacer(Modifier.height(8.dp)); Pill("🎉 ${qs.caughtUp}", ZigGoal, size = 11) }
                }
            }
        }
        BigButton(qs.endBtn, QuizColor, onEnd)
        Spacer(Modifier.height(24.dp))
    }
}
