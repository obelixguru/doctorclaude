package com.drclaude.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.drclaude.data.ChallengeCalendar
import com.drclaude.data.ChallengeCelebration
import com.drclaude.data.ChallengeDay
import com.drclaude.data.ChallengeDeal
import com.drclaude.data.ChallengeEngine
import com.drclaude.data.ChallengeGrade
import com.drclaude.data.ChallengeLock
import com.drclaude.data.ChallengeMeal
import com.drclaude.data.ChallengeRef
import com.drclaude.data.ChallengeResult
import com.drclaude.data.ChallengeState
import com.drclaude.data.DoseTiming
import com.drclaude.data.QuizBook
import com.drclaude.data.QuizRules
import com.drclaude.ui.theme.*
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

// THE 2-WEEK CHALLENGE, on screen: a low banner at the top of the home, a page behind it, and the
// message at the end. Deliberately light on the home — it is a motivation, not a safety signal, and
// it must never push the glucose, the alarms or the analysis down the screen more than a line.
//
// PICTURES FIRST: figures, bars, steps and badges; no sentence on the page. What a figure means is one tap
// away, in a small window (ChallengeExplain.kt). No emoji but the medals of the steps: the icons are all
// outlines of one family (Lucide.kt). Two safety badges are always there, whatever the score: eat first when low, and too much
// insulin loses points.
//
// What the steps win comes from the challenge settings, on the server: nothing to show without it.

//
// The dial and grade use the score colour. The reward steps keep their green, bronze, silver and gold.
internal val TrackGrey = Color(0xFFEEF2F6)
// The zigzag colours: hyper time, hypo time (×3), the line of before, the goal line.
internal val ZigHyper = FlatOrange
internal val ZigHypo = FlatRed
private val ZigRef = InkMuted
internal val ZigGoal = AccentGreen

fun challengeGradeColor(g: ChallengeGrade?): Color = when (g) {
    ChallengeGrade.A_PLUS, ChallengeGrade.A, ChallengeGrade.B_PLUS, ChallengeGrade.B -> FlatGreen
    ChallengeGrade.C, ChallengeGrade.D -> FlatOrange
    ChallengeGrade.E -> FlatRed
    null -> InkDim
}

/** A step of the staircase. The letters on it are white. */
private fun stepGround(g: ChallengeGrade): Brush = when (g) {
    ChallengeGrade.A_PLUS -> Brush.verticalGradient(listOf(GoldTop, GoldBottom))
    ChallengeGrade.A -> SolidColor(FlatSilver)
    ChallengeGrade.B_PLUS -> SolidColor(FlatBronze)
    else -> SolidColor(FlatGreen)
}

/** The same colour, a little deeper: for words on a pale ground. */
internal fun inkOf(c: Color): Color = lerp(c, Color.Black, 0.15f)

/** The only emoji of these pages. */
private fun medalOf(g: ChallengeGrade?): String = when (g?.podium) { 1 -> "🥇"; 2 -> "🥈"; 3 -> "🥉"; 4 -> "🏅"; else -> "" }

internal fun localeOf(lang: Lang): Locale = if (lang == Lang.ES) Locale.forLanguageTag("es-ES") else Locale.FRANCE

internal fun shortDate(ms: Long, lang: Lang): String = SimpleDateFormat("d MMM", localeOf(lang)).format(Date(ms))

/** End is exclusive. Within one month, only the last day needs its month written out. */
internal fun shortRange(startMs: Long, endMs: Long, lang: Lang): String {
    val first = Calendar.getInstance().apply { timeInMillis = startMs }
    val last = Calendar.getInstance().apply { timeInMillis = endMs - 1 }
    val sameMonth = first.get(Calendar.YEAR) == last.get(Calendar.YEAR) && first.get(Calendar.MONTH) == last.get(Calendar.MONTH)
    val from = if (sameMonth) first.get(Calendar.DAY_OF_MONTH).toString() else shortDate(startMs, lang)
    return "$from – ${shortDate(last.timeInMillis, lang)}"
}

/** "37 %" / "4,6 %": one decimal under 10 %, where a single point still matters (the hypos). */
internal fun pctText(v: Double, lang: Lang): String =
    if (v > 0 && v < 10.0) String.format(localeOf(lang), "%.1f %%", v) else "${v.roundToInt()} %"

/** The change of the zigzags vs before: "−23 %" when they went down, "+5 %" when up. */
internal fun cutText(cut: Double): String {
    val c = (cut * 100).roundToInt()
    return when { c > 0 -> "−$c %"; c < 0 -> "+${-c} %"; else -> "0 %" }
}

/** "12 j 4 h" / "5 h 07" / "12 min". */
internal fun leftText(ms: Long, cs: ChallengeStrings): String {
    val totalMin = max(0L, ms / 60_000L)
    val d = totalMin / 1440
    val h = (totalMin % 1440) / 60
    val m = totalMin % 60
    return when {
        d > 0 && h == 0L -> cs.wholeDaysFmt.format(d)
        d > 0 -> cs.leftDaysFmt.format(d, h)
        h > 0 -> cs.leftHoursFmt.format(h, m)
        else -> cs.leftMinutesFmt.format(m)
    }
}

@Composable
internal fun rememberNow(periodMs: Long = 30_000L): Long {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(periodMs); now = System.currentTimeMillis() } }
    return now
}

@Composable
fun ChallengeGradeBadge(grade: ChallengeGrade?, size: Dp, /** On a card of its own colour. */ onColor: Boolean = false) {
    val c = challengeGradeColor(grade)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (onColor) Color.White else c),
    ) {
        Text(
            grade?.label ?: "?",
            color = if (onColor) c else Color.White,
            fontWeight = FontWeight.Black,
            fontSize = (size.value * 0.42f).sp,
            letterSpacing = (-0.5).sp,
        )
    }
}

/** Remaining score and reward for the next paying grade. At the top there is no next grade. */
private fun nextStepText(pct: Int, deal: ChallengeDeal, cs: ChallengeStrings): String? {
    val next = ChallengeGrade.nextUp(pct) ?: return null
    val gap = next.minPct - pct
    val reward = deal.rewardOf(next)
    return if (gap == 1) cs.onePointToRewardFmt.format(reward) else cs.pointsToRewardFmt.format(gap, reward)
}

/** A small rounded label: the one way this page says something in words. With [onClick] it carries the
 *  "i" of what opens an explanation. */
@Composable
internal fun Pill(
    text: String, color: Color, modifier: Modifier = Modifier, solid: Boolean = false, size: Int = 12,
    icon: ImageVector? = null, onClick: (() -> Unit)? = null,
) {
    val ink = if (solid) Color.White else inkOf(color)
    Row(
        modifier.clip(RoundedCornerShape(50)).background(if (solid) color else color.copy(alpha = 0.12f))
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 9.dp, vertical = if (onClick != null) 6.dp else 3.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = ink, modifier = Modifier.size((size + 2).dp))
        Text(
            text, color = ink, fontSize = size.sp, fontWeight = FontWeight.Black,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
        )
        if (onClick != null) Icon(Lucide.Info, null, tint = ink, modifier = Modifier.size((size + 2).dp))
    }
}

// ── Home banner ────────────────────────────────────────────────────────────────────────────────

@Composable
fun ChallengeBanner(
    deal: ChallengeDeal, state: ChallengeState?, lastPct: Int?, loading: Boolean,
    /** The glucose is not green: the quiz does not open, nor the page on the child's phone. A tap says why. */
    lock: ChallengeLock? = null,
    quiz: QuizBook = QuizBook(),
    /** The child's own phone. */
    canPlay: Boolean = false,
    onQuizClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val pageLock = lock.takeIf { canPlay }
    val showLock = rememberLockDialog(lock)
    val lang = LocalLang.current
    val cs = challengeStringsFor(lang)
    val now = rememberNow()
    // The challenge running NOW — not the one of the last computation, which may be from before
    // midnight when a fortnight just rolled over (the next refresh is up to 10 min away).
    val tz = java.util.TimeZone.getDefault()
    val days = remember(deal, tz) { ChallengeCalendar(deal, tz) }
    val liveIdx = max(0, ChallengeEngine.challengeIndexAt(now, days))
    val cur = state?.current?.takeIf { it.index == liveIdx }
    val startMs = ChallengeEngine.challengeStartMs(liveIdx, days)
    val started = now >= startMs
    val endMs = ChallengeEngine.challengeEndMs(liveIdx, days)
    val pct = if (!started || (state != null && cur == null)) null else cur?.pct ?: lastPct
    val grade = pct?.let { ChallengeGrade.of(it) }
    val tone = challengeGradeColor(grade)
    val qs = quizStringsFor(lang)
    val remaining = leftText((if (started) endMs else startMs) - now, cs)
    val toPlay = if (started && canPlay) quiz.of(liveIdx).sumOf { it.waiting } else 0
    val detail = when {
        pageLock != null -> cs.pause.replaceFirstChar { it.uppercase() }
        !started -> cs.startsOnFmt.format(shortDate(startMs, lang))
        pct == null -> if (cur == null || loading) cs.bannerLoading else cs.noScoreYet
        grade?.onPodium == true -> "$pct % · ${deal.rewardOf(grade)} €"
        else -> "$pct %"
    }
    Surface(
        color = CardWhite, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderLight),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).clickable(role = Role.Button) { if (pageLock != null) showLock(false) else onClick() }
                    .heightIn(min = 52.dp).padding(start = 11.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                    if (grade == null) Icon(Lucide.Trophy, null, tint = InkMuted, modifier = Modifier.size(20.dp))
                    else {
                        ScoreArc(pct, tone, 3.dp, Modifier.matchParentSize())
                        Text(grade.label, color = InkPrimary, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Black)
                    }
                }
                Column {
                    val title = if (started) cs.challengeNFmt.format(liveIdx + 1) else cs.bannerTitleFmt.format(deal.topReward)
                    Text(title, color = InkPrimary, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold)
                    Text(if (started) "$detail  ·  $remaining" else detail, color = InkMuted, fontSize = 12.sp, lineHeight = 16.sp)
                }
            }
            Box(
                Modifier.clickable(role = Role.Button) { if (lock != null) showLock(true) else (onQuizClick ?: onClick)() }.heightIn(min = 52.dp)
                    .padding(start = 4.dp, end = 9.dp), contentAlignment = Alignment.Center,
            ) {
                val ink = if (lock != null) InkMuted else QuizInk
                Row(
                    Modifier.clip(RoundedCornerShape(10.dp)).background(if (lock != null) TrackGrey else QuizWash)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(if (lock != null) Lucide.Lock else Lucide.GraduationCap, null, tint = ink, modifier = Modifier.size(15.dp))
                    Text(qs.tabQuiz, color = ink, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold)
                    if (lock == null && toPlay > 0) QuizCount(toPlay, qs)
                    Icon(Lucide.ChevronRight, null, tint = ink, modifier = Modifier.size(15.dp))
                }
            }
        }
    }
}

/** The window that says why it stays closed, to be opened by a tap: true for the quiz, false for the page. It
 *  closes by itself once the glucose is green again. */
@Composable
internal fun rememberLockDialog(lock: ChallengeLock?): (Boolean) -> Unit {
    var shown by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(lock == null) { if (lock == null) shown = null }
    val quiz = shown
    if (quiz != null && lock != null) ChallengeLockedDialog(lock, quiz) { shown = null }
    return { shown = it }
}

/** Why the challenge, or its quiz, does not open now, and what opens it again. It never points at a dose. */
@Composable
internal fun ChallengeLockedDialog(lock: ChallengeLock, quiz: Boolean = false, onDismiss: () -> Unit) {
    val lang = LocalLang.current
    val cs = challengeStringsFor(lang)
    val s = LocalStrings.current
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(24.dp), color = CardWhite, modifier = Modifier.fillMaxWidth()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
            ) {
                Box(Modifier.size(64.dp).clip(CircleShape).background(TrackGrey), contentAlignment = Alignment.Center) {
                    Icon(Lucide.Lock, null, tint = InkMuted, modifier = Modifier.size(30.dp))
                }
                Text(if (quiz) quizStringsFor(lang).pausedTitle else cs.pausedTitle, color = InkPrimary, fontSize = 22.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
                val why = when (lock) {
                    ChallengeLock.LOW -> cs.legendHypo.uppercase()
                    ChallengeLock.HIGH -> cs.legendHyper.uppercase()
                    ChallengeLock.NEARLY -> null
                    ChallengeLock.NO_SIGNAL -> s.noSignal
                }
                if (why != null) Pill(why, FlatRed, solid = true, size = 14)
                Pill(cs.pausedGoalFmt.format(ChallengeLock.GREEN_FROM, ChallengeLock.GREEN_TO), FlatGreen, size = 14, icon = Lucide.CircleCheck)
                when (lock) {
                    ChallengeLock.LOW -> Pill(cs.pausedLow, FlatOrange, size = 14, icon = Lucide.Apple)
                    ChallengeLock.HIGH, ChallengeLock.NEARLY -> Pill(cs.pausedHigh, FlatOrange, size = 13, icon = Lucide.Stop)
                    ChallengeLock.NO_SIGNAL -> Unit
                }
                Button(
                    onClick = onDismiss, colors = ButtonDefaults.buttonColors(containerColor = FlatGreen),
                    shape = RoundedCornerShape(14.dp), modifier = Modifier.padding(top = 4.dp).fillMaxWidth().height(48.dp),
                ) { Text("OK", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Black) }
            }
        }
    }
}

// ── The challenge page ─────────────────────────────────────────────────────────────────────────

@Composable
fun ChallengeScreen(
    state: ChallengeState?,
    quiz: QuizBook,
    /** Only the child's own phone plays; the parent's reads what was answered. */
    canPlay: Boolean,
    onAnswer: (week: Int, question: String, choice: Int) -> Unit,
    onQuizClosed: () -> Unit,
    loading: Boolean,
    failed: Boolean,
    patientName: String,
    lang: Lang,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    initialTab: ChallengeTab = ChallengeTab.CHALLENGE,
    /** The glucose is not green: the quiz can be finished where it is open, not opened again. */
    lock: ChallengeLock? = null,
) {
    val s = LocalStrings.current
    val cs = challengeStringsFor(lang)
    val now = rememberNow()
    val cur = state?.current
    val initial = patientName.trim().firstOrNull()?.uppercase() ?: "?"
    val deal = quiz.deal ?: return
    val calendar = remember(deal) { ChallengeCalendar(deal, java.util.TimeZone.getDefault()) }
    var tab by rememberSaveable(initialTab) { mutableStateOf(initialTab) }
    var subject by rememberSaveable { mutableStateOf<String?>(null) }
    val closeSubject = { subject = null; onQuizClosed() }
    val showLock = rememberLockDialog(lock)
    fun whenGreen(open: () -> Unit) { if (lock != null) showLock(true) else open() }
    val weeks = quiz.of(max(0, ChallengeEngine.challengeIndexAt(now, calendar)))
    val toPlay = if (canPlay) weeks.sumOf { it.waiting } else 0

    Column(Modifier.fillMaxSize().background(LightBg)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SquareButton(if (tab == ChallengeTab.QUIZ && subject != null) closeSubject else onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = s.back, tint = InkPrimary, modifier = Modifier.size(20.dp))
            }
            Text(
                cs.screenTitle, color = InkPrimary, fontSize = 20.sp, lineHeight = 24.sp, maxLines = 2, fontWeight = FontWeight.Black,
                letterSpacing = 1.sp, modifier = Modifier.weight(1f),
            )
            SquareButton({ if (!loading) onRefresh() }) {
                if (loading) CircularProgressIndicator(modifier = Modifier.size(16.dp), color = AccentGreen, strokeWidth = 2.dp)
                else Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = InkPrimary, modifier = Modifier.size(18.dp))
            }
        }
        ChallengeTabs(tab, toPlay, lock != null, quizStringsFor(lang)) {
            if (it == tab) Unit
            else if (it == ChallengeTab.QUIZ) whenGreen { tab = it }
            else { if (subject != null) closeSubject(); tab = it }
        }
        if (tab == ChallengeTab.QUIZ) {
            QuizTab(calendar, weeks, cur, now, canPlay, lock != null, loading, lang, subject, { whenGreen { subject = it } }, onAnswer, closeSubject)
            return@Column
        }
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (state == null || cur == null) {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    if (failed && !loading) Text(cs.loadError, color = InkMuted, fontSize = 14.sp, textAlign = TextAlign.Center)
                    else CircularProgressIndicator(color = AccentGreen)
                }
            } else {
                val proof = remember(state) { proofOf(state) }
                HeroCard(cur, state.deal, now, lang, cs)
                if (failed && !loading) Text(cs.loadError, color = InkMuted, fontSize = 12.sp)
                StepsCard(cur, state.deal, initial, cs)
                if (cur.started) {
                    ScoreCard(cur, lang, cs)
                    TipsCard(cur, if (canPlay) weeks.sumOf { QuizRules.stillToWin(it) } else 0.0, cs, quizStringsFor(lang)) { whenGreen { tab = ChallengeTab.QUIZ } }
                    ZigzagCard(cur, state.deal, lang, cs)
                    MealsCard(cur.mealChecks, proof, lang, cs)
                    DaysCard(cur, state.deal, now, lang, cs)
                }
                PalmaresCard(state, lang, cs)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SquareButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    Surface(
        color = CardWhite, shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, BorderLight),
        modifier = Modifier.size(40.dp).clickable(onClick = onClick),
    ) { Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) { content() } }
}

@Composable
internal fun Section(title: String, trailing: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Surface(color = CardWhite, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderLight), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = InkDim, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, modifier = Modifier.weight(1f))
                trailing?.invoke()
            }
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun HeroCard(cur: ChallengeResult, deal: ChallengeDeal, now: Long, lang: Lang, cs: ChallengeStrings) {
    val pct = cur.pct.takeIf { cur.started }
    val grade = cur.grade.takeIf { cur.started }
    val tone = challengeGradeColor(grade)
    val time = when {
        cur.finished -> cs.finished
        !cur.started -> cs.startsOnFmt.format(shortDate(cur.startMs, lang))
        else -> cs.endsInFmt.format(leftText(cur.endMs - now, cs))
    }
    Surface(
        color = CardWhite, border = BorderStroke(1.dp, BorderLight), shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 17.dp, vertical = 15.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(cs.challengeNFmt.format(cur.index + 1), color = InkPrimary, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold)
                    Text(shortRange(cur.startMs, cur.endMs, lang), color = InkMuted, fontSize = 12.sp, lineHeight = 17.sp)
                }
                Icon(Lucide.Clock, null, tint = InkMuted, modifier = Modifier.size(14.dp))
                Text(time, color = InkMuted, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
            }
            if (cur.started) {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(19.dp)) {
                    val dialSize = 94.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.45f)
                    Box(
                        Modifier.size(dialSize).clearAndSetSemantics {
                            if (grade != null) contentDescription = cs.gradeFmt.format(grade.label)
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        ScoreArc(pct, tone, 7.dp, Modifier.matchParentSize())
                        Text(
                            grade?.label ?: "–", color = tone, fontWeight = FontWeight.Black,
                            fontSize = if ((grade?.label?.length ?: 0) > 1) 39.sp else 46.sp,
                            lineHeight = 50.sp, letterSpacing = (-1).sp, maxLines = 1,
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(cs.scoreLabel, color = InkMuted, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
                        Text(
                            buildAnnotatedString {
                                append(pct?.toString() ?: "–")
                                if (pct != null) withStyle(SpanStyle(fontSize = 23.sp, letterSpacing = 0.sp)) { append(" %") }
                            },
                            color = InkPrimary, fontSize = 34.sp, lineHeight = 39.sp,
                            letterSpacing = (-1).sp, fontWeight = FontWeight.Black,
                        )
                        if (!cur.finished && grade?.onPodium == true) {
                            Text(cs.rewardInSightFmt.format(deal.rewardOf(grade)), color = InkMuted, fontSize = 13.sp, lineHeight = 18.sp)
                        }
                        val hint = when {
                            cur.finished -> cs.finalRewardFmt.format(cur.rewardEur)
                            pct == null -> cs.noScoreYet
                            else -> nextStepText(pct, deal, cs)
                        }
                        if (hint != null) Text(hint, color = InkMuted, fontSize = 13.sp, lineHeight = 18.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun ScoreArc(pct: Int?, tone: Color, width: Dp, modifier: Modifier) {
    Canvas(modifier) {
        val stroke = width.toPx()
        val radius = (size.minDimension - stroke) / 2f
        drawCircle(lerp(CardWhite, tone, 0.15f), radius, style = Stroke(stroke))
        val progress = (pct ?: 0).coerceIn(0, 100)
        if (progress > 0) {
            drawArc(
                tone, -90f, 360f * progress / 100f, useCenter = false,
                topLeft = Offset(center.x - radius, center.y - radius), size = Size(radius * 2, radius * 2),
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
    }
}

/** The four steps that pay, as a staircase, with the child standing on their own — or at its foot. */
@Composable
private fun StepsCard(cur: ChallengeResult, deal: ChallengeDeal, initial: String, cs: ChallengeStrings) {
    val grade = if (cur.started) cur.grade else null
    Section(cs.stepsTitle) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            if (grade?.onPodium != true) {
                Box(Modifier.weight(0.75f).padding(bottom = 6.dp), contentAlignment = Alignment.BottomCenter) { YouMarker(initial, grade, cs) }
            }
            for ((i, g) in ChallengeGrade.PAYING.withIndex()) {
                Step(g, deal.rewardOf(g), (58 + 20 * i).dp, g == grade, initial, cs)
            }
        }
        Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(InkPrimary.copy(alpha = 0.12f)))
    }
}

@Composable
private fun RowScope.Step(
    g: ChallengeGrade, reward: Int, height: Dp, here: Boolean, initial: String, cs: ChallengeStrings,
) {
    Column(Modifier.weight(1f).padding(horizontal = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (here) { YouMarker(initial, g, cs); Spacer(Modifier.height(2.dp)) }
        Text(medalOf(g), fontSize = 20.sp)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxWidth().height(height)
                .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
                .background(stepGround(g)),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$reward €", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Black, maxLines = 1)
                Text("${g.label} · ${g.minPct} %", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

@Composable
private fun YouMarker(initial: String, grade: ChallengeGrade?, cs: ChallengeStrings) {
    val bob by rememberInfiniteTransition(label = "bob").animateFloat(
        initialValue = 0f, targetValue = -4f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "bobY",
    )
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.offset(y = bob.dp)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(30.dp).clip(CircleShape).background(challengeGradeColor(grade)).border(2.dp, Color.White, CircleShape),
        ) { Text(initial, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Black) }
        Text(cs.you, color = InkPrimary, fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
    }
}

/** The five parts of the score, the quiz last: a name, its figure, a bar, the points. Every part and
 *  every badge opens on what it means. */
@Composable
private fun ScoreCard(cur: ChallengeResult, lang: Lang, cs: ChallengeStrings) {
    var open by remember { mutableStateOf<Explain?>(null) }
    open?.let { ExplainDialog(it) { open = null } }
    val r = cur.rules
    val qs = quizStringsFor(lang)
    Section(cs.scoreTitle) {
        val food = cur.foodPerDay?.let { String.format(localeOf(lang), "%.1f", it) }
        PartRow(Lucide.Activity, cs.partZigzag, cur.zigzag?.let { cutText(cur.ref.cut(it)) }, cur.zigzagPts, r.zigzag, { open = explainZigzag(cur, lang, cs) })
        PartRow(
            Lucide.Syringe, cs.partInsulin, null, cur.insulinPts, r.insulin, { open = explainInsulin(cur, cs) },
            details = insulinDetails(cur, cs).map { (short, e) -> PartDetail("$short ${e.figure}", e.color) { open = e } },
        )
        PartRow(Lucide.Utensils, cs.partMeals, food?.let { cs.perDayFmt.format(it) }, cur.mealsPts, r.meals, { open = explainMeals(cur, lang, cs) })
        PartRow(Lucide.Dumbbell, cs.partSport, cs.sportFmt.format(cur.sportDays), cur.sportPts, r.sport, { open = explainSport(cur, cs) })
        PartRow(Lucide.GraduationCap, qs.part, qs.bonus, cur.quizPts, QuizRules.MAX_BONUS, { open = explainQuiz(cur, lang, qs) }, last = true, bonus = true)
    }
}

private class PartDetail(val text: String, val color: Color, val onClick: () -> Unit)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PartRow(
    icon: ImageVector, title: String, figure: String?, pts: Double?, weight: Double, onExplain: () -> Unit, last: Boolean = false, bonus: Boolean = false,
    /** What the part is made of, one badge each. */
    details: List<PartDetail> = emptyList(),
) {
    val frac = ((pts ?: 0.0) / weight).toFloat().coerceIn(0f, 1f)
    val color = when { pts == null || (bonus && frac == 0f) -> InkDim; bonus -> QuizColor; else -> partColor(frac) }
    Column(Modifier.fillMaxWidth().padding(bottom = if (last) 0.dp else 14.dp)) {
        Row(
            Modifier.clip(RoundedCornerShape(6.dp)).clickable(role = Role.Button, onClick = onExplain).heightIn(min = 28.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, tint = InkMuted, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(9.dp))
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = InkPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Icon(Lucide.Info, null, tint = InkDim, modifier = Modifier.padding(start = 5.dp).size(14.dp))
                if (figure != null) {
                    Spacer(Modifier.width(8.dp))
                    Pill(figure, InkMuted, size = 11)
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                (if (bonus) quizPointsText(pts ?: 0.0, LocalLang.current) else pts?.roundToInt()?.toString() ?: "–") + " / ${weight.roundToInt()}",
                color = color, fontSize = 14.sp, fontWeight = FontWeight.Black, maxLines = 1,
            )
        }
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)).background(TrackGrey)) {
            if (frac > 0f) Box(Modifier.fillMaxWidth(frac).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(color))
        }
        if (details.isNotEmpty()) FlowRow(
            Modifier.padding(top = 7.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(5.dp),
        ) { for (d in details) Pill(d.text, d.color, onClick = d.onClick) }
    }
}

// ── The tips, as badges ────────────────────────────────────────────────────────────────────────

private class Tip(val icon: ImageVector, val label: String, val gain: Int, val color: Color = AccentGreen, val onClick: (() -> Unit)? = null)

/** What would bring points, the biggest gain first, five at most. Only what is really missing is listed. */
private fun tipsOf(cur: ChallengeResult, quizToWin: Double, cs: ChallengeStrings, qs: QuizStrings, onQuiz: () -> Unit): List<Tip> = buildList {
    val r = cur.rules
    cur.insulinAvg?.let { avg ->
        // What is missing, shared between the meals, the mornings and the evenings by what each weighs.
        val routine = (1 - r.insulinBefore) / 2
        val before = cur.beforeAvg?.let { r.insulinBefore * (1 - it) } ?: 0.0
        val morning = if (cur.morningsDue > 0) routine * (1 - cur.mornings.toDouble() / cur.morningsDue) else 0.0
        val evening = if (cur.eveningsDue > 0) routine * (1 - cur.evenings.toDouble() / cur.eveningsDue) else 0.0
        val sum = before + morning + evening
        val per = if (sum > 0) r.insulin * (1 - avg) / sum else 0.0
        add(Tip(Lucide.Syringe, cs.tipInsulinBefore, (before * per).roundToInt()))
        add(Tip(Lucide.Sunrise, cs.tipMorning, (morning * per).roundToInt()))
        add(Tip(Lucide.Moon, cs.tipEvening, (evening * per).roundToInt()))
    }
    cur.zigzagScore?.let { score ->
        // Shared between the hypers and the hypos (×3) by what each one weighs.
        val total = r.zigzag * (1 - score)
        val hyper = cur.hyperPct ?: 0.0
        val hypo = ChallengeEngine.HYPO_WEIGHT * (cur.hypoPct ?: 0.0) + ChallengeEngine.SEVERE_EXTRA * (cur.severePct ?: 0.0)
        val hypoShare = if (hyper + hypo > 0) hypo / (hyper + hypo) else 0.0
        add(Tip(Lucide.TrendingUp, cs.tipHyper, (total * (1 - hypoShare)).roundToInt()))
        add(Tip(Lucide.Candy, cs.tipHypo, (total * hypoShare).roundToInt()))
    }
    if (quizToWin > 0) add(Tip(Lucide.GraduationCap, qs.tip, max(1, quizToWin.roundToInt()), QuizColor, onQuiz))
    cur.mealsAvg?.let { add(Tip(Lucide.Utensils, cs.tipMeals, (r.meals * (1 - it)).roundToInt())) }
    add(Tip(Lucide.Dumbbell, cs.tipSportFmt.format(max(1, ChallengeEngine.SPORT_TARGET - cur.sportDays)), (r.sport * (1 - cur.sportScore)).roundToInt()))
}.filter { it.gain >= 1 }.sortedByDescending { it.gain }.take(5)

@Composable
private fun TipsCard(cur: ChallengeResult, quizToWin: Double, cs: ChallengeStrings, qs: QuizStrings, onQuiz: () -> Unit) {
    val tips = tipsOf(cur, quizToWin, cs, qs, onQuiz)
    var green by remember { mutableStateOf(false) }
    if (green) ExplainDialog(explainGreenDay(cur, qs)) { green = false }
    Section(cs.tipsTitle) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (tips.isEmpty()) Pill(cs.tipAllGood, AccentGreen, size = 13, icon = Lucide.Star)
            // Last, and always there: a green day opens more quiz.
            for (pair in (tips + null).chunked(2)) BadgeRow {
                for (t in pair) {
                    if (t == null) TipBadge(Lucide.CalendarCheck, qs.greenDay, "+${QuizRules.PER_GREEN_DAY} ${qs.tabQuiz.lowercase()}", QuizColor) { green = true }
                    else TipBadge(t.icon, t.label, cs.tipGainFmt.format(t.gain).let { if (t.gain == 1) it.removeSuffix("s") else it }, t.color, t.onClick)
                }
            }
            // Always there, whatever the score: the points must never push towards a dose.
            BadgeRow {
                TipBadge(Lucide.Apple, cs.safeEatFirst, null, ZigHyper)
                TipBadge(Lucide.Stop, cs.safeTooMuch, null, ZigHypo)
            }
        }
    }
}

@Composable
private fun BadgeRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
private fun RowScope.TipBadge(icon: ImageVector, label: String, gain: String?, color: Color, onClick: (() -> Unit)? = null) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(14.dp)).background(color.copy(alpha = 0.08f))
            .border(1.dp, color.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(8.dp),
    ) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(CardWhite), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = InkMuted, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(label, color = InkPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold, lineHeight = 15.sp)
            if (gain != null) Text(gain, color = inkOf(color), fontSize = 13.sp, fontWeight = FontWeight.Black)
        }
        if (onClick != null) Icon(Lucide.ChevronRight, null, tint = inkOf(color), modifier = Modifier.size(16.dp))
    }
}

// ── The zigzags, day by day ────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ZigzagCard(r: ChallengeResult, deal: ChallengeDeal, lang: Lang, cs: ChallengeStrings) {
    val hyper = r.hyperPct
    val hypo = r.hypoPct
    if (hyper == null || hypo == null || r.days.none { it?.zigzag != null }) return
    Section(cs.zigzagCardTitle, trailing = { r.zigzag?.let { z -> val c = r.ref.cut(z); Pill(cutText(c), if (c > 0) ZigGoal else ZigHypo) } }) {
        ZigzagBars(r, deal)
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            LegendSwatch(ZigHyper, "${cs.legendHyper} ${pctText(hyper, lang)}")
            LegendSwatch(ZigHypo, "${cs.legendHypo} ${pctText(hypo, lang)}")
            LegendLine(ZigRef, cs.legendBefore)
            LegendLine(ZigGoal, cs.legendGoal)
        }
    }
}

@Composable
private fun LegendSwatch(c: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).clip(RoundedCornerShape(2.dp)).background(c))
        Spacer(Modifier.width(4.dp))
        Text(label, color = InkMuted, fontSize = 11.sp)
    }
}

@Composable
private fun LegendLine(c: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(12.dp).height(2.dp).background(c))
        Spacer(Modifier.width(4.dp))
        Text(label, color = InkMuted, fontSize = 11.sp)
    }
}

/** One bar per day: the hyper time (amber) with the hypo time ×3 on top (red), against the line of
 *  before and the goal line (half). Today's bar is pale: the day is not over. */
@Composable
private fun ZigzagBars(r: ChallengeResult, deal: ChallengeDeal) {
    val tz = java.util.TimeZone.getDefault()
    val calendar = ChallengeCalendar(deal, tz)
    val ref = r.ref
    val dayNums = remember(r.index) {
        List(r.days.size) { i ->
            Calendar.getInstance(tz).apply { timeInMillis = ChallengeEngine.dayStartMs(r.index * ChallengeEngine.LENGTH_DAYS + i, calendar) }
                .get(Calendar.DAY_OF_MONTH).toString()
        }
    }
    val top = maxOf(ref.baseline * 1.25, (r.days.mapNotNull { it?.zigzag }.maxOrNull() ?: 0.0) * 1.08, 30.0)
    val dimArgb = InkDim.toArgb()
    val refArgb = ZigRef.toArgb()
    val goalArgb = ZigGoal.toArgb()
    Canvas(Modifier.fillMaxWidth().height(150.dp)) {
        val bottom = size.height - 14.dp.toPx()
        val n = r.days.size
        val slot = size.width / n
        val barW = slot * 0.62f
        fun y(v: Double): Float = bottom - (v / top * bottom).toFloat()
        val small = android.graphics.Paint().apply {
            textSize = 9.sp.toPx(); isAntiAlias = true; textAlign = android.graphics.Paint.Align.CENTER; color = dimArgb
        }
        for (i in 0 until n) {
            val d = r.days[i]
            val x0 = i * slot + (slot - barW) / 2f
            val hy = d?.hyperPct
            val ho = d?.hypoPct
            if (d != null && hy != null && ho != null) {
                val a = if (d.complete) 1f else 0.5f
                val hyperH = (hy / top * bottom).toFloat()
                val hypoH = ((ChallengeEngine.HYPO_WEIGHT * ho + ChallengeEngine.SEVERE_EXTRA * (d.severePct ?: 0.0)) / top * bottom).toFloat()
                if (hyperH > 0f) drawRect(ZigHyper.copy(alpha = a), topLeft = Offset(x0, bottom - hyperH), size = Size(barW, hyperH))
                if (hypoH > 0f) drawRect(ZigHypo.copy(alpha = a), topLeft = Offset(x0, bottom - hyperH - hypoH), size = Size(barW, hypoH))
            } else {
                drawRect(TrackGrey, topLeft = Offset(x0, bottom - 2.dp.toPx()), size = Size(barW, 2.dp.toPx()))
            }
            drawContext.canvas.nativeCanvas.drawText(dayNums[i], x0 + barW / 2f, size.height - 2.dp.toPx(), small)
        }
        val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
        val label = android.graphics.Paint().apply {
            textSize = 10.sp.toPx(); isAntiAlias = true; textAlign = android.graphics.Paint.Align.RIGHT; isFakeBoldText = true
        }
        val yRef = y(ref.baseline)
        drawLine(ZigRef, Offset(0f, yRef), Offset(size.width, yRef), strokeWidth = 1.5.dp.toPx(), pathEffect = dash)
        drawContext.canvas.nativeCanvas.drawText(ref.baseline.roundToInt().toString(), size.width, yRef - 3.dp.toPx(), label.apply { color = refArgb })
        val yGoal = y(ref.target)
        drawLine(ZigGoal, Offset(0f, yGoal), Offset(size.width, yGoal), strokeWidth = 2.dp.toPx(), pathEffect = dash)
        drawContext.canvas.nativeCanvas.drawText(ref.target.roundToInt().toString(), size.width, yGoal - 3.dp.toPx(), label.apply { color = goalArgb })
    }
}

// ── The meals: was the insulin BEFORE? ─────────────────────────────────────────────────────────

/** From their own meals: how much the glucose rose after a meal with the insulin BEFORE, and after one
 *  with the insulin during / after / forgotten. Only shown when it clearly says something (3 meals at
 *  least on each side, 20 mg/dL apart at least) — never a made-up argument. */
private fun proofOf(state: ChallengeState): Pair<Int, Int>? {
    val all = (state.current.mealChecks + state.finished.flatMap { it.mealChecks } + (state.baseline?.mealChecks ?: emptyList()))
        .distinctBy { it.ts }
    fun rise(m: ChallengeMeal): Int? {
        val a = m.startMgDl ?: return null
        val b = m.peakMgDl ?: return null
        return b - a
    }
    val before = all.filter { it.timing == DoseTiming.BEFORE }.mapNotNull { rise(it) }
    val after = all.filter { it.timing == DoseTiming.DURING || it.timing == DoseTiming.LATE || it.timing == DoseTiming.NONE }.mapNotNull { rise(it) }
    if (before.size < 3 || after.size < 3) return null
    val b = before.average().roundToInt()
    val a = after.average().roundToInt()
    return if (a - b >= 20) b to a else null
}

private const val MEAL_ROWS = 6

@Composable
private fun MealsCard(meals: List<ChallengeMeal>, proof: Pair<Int, Int>?, lang: Lang, cs: ChallengeStrings) {
    if (meals.isEmpty() && proof == null) return
    Section(cs.mealsCardTitle) {
        if (proof != null) {
            // Their own meals: the average rise with the insulin before, and after / forgotten.
            BadgeRow {
                ProofBadge(cs.timingBefore, proof.first, ZigGoal)
                ProofBadge(cs.timingLate, proof.second, ZigHypo)
            }
            Spacer(Modifier.height(8.dp))
        }
        val fmt = remember(lang) { SimpleDateFormat("EEE d · HH:mm", localeOf(lang)) }
        meals.take(MEAL_ROWS).forEach { MealRow(it, fmt, cs) }
    }
}

@Composable
private fun RowScope.ProofBadge(label: String, rise: Int, color: Color) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(color.copy(alpha = 0.08f)).padding(vertical = 8.dp),
    ) {
        IconText(Lucide.Syringe, label, color, 12)
        IconText(Lucide.TrendingUp, "+$rise", color, 20)
    }
}

@Composable
private fun IconText(icon: ImageVector, text: String, color: Color, size: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Icon(icon, null, tint = color, modifier = Modifier.size((size + 2).dp))
        Text(text, color = color, fontSize = size.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun MealRow(m: ChallengeMeal, fmt: SimpleDateFormat, cs: ChallengeStrings) {
    val (label, color) = when (m.timing) {
        DoseTiming.BEFORE -> cs.timingBefore to ZigGoal
        DoseTiming.ATE_FIRST -> cs.timingAteFirst to ZigGoal
        DoseTiming.DURING -> cs.timingDuring to FlatOrange
        DoseTiming.LATE -> cs.timingLate to ZigHypo
        DoseTiming.NONE -> cs.timingNone to ZigHypo
        DoseTiming.PENDING -> cs.timingPending to InkMuted
    }
    val icon = when (m.timing) { DoseTiming.ATE_FIRST -> Lucide.Apple; DoseTiming.PENDING -> Lucide.Hourglass; else -> Lucide.Syringe }
    val peak = m.peakMgDl
    val peakColor = when {
        peak == null -> InkDim
        peak > 250 -> ZigHypo
        peak > ChallengeEngine.HIGH -> GlucoseStatus.WARNING.strong2
        else -> ZigGoal
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(fmt.format(Date(m.ts)), color = InkMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.width(104.dp))
        Box(Modifier.weight(1f)) { Pill(label, color, size = 11, icon = icon) }
        Text("${m.startMgDl ?: "–"} → ", color = InkMuted, fontSize = 12.sp)
        Text(peak?.toString() ?: "–", color = peakColor, fontSize = 14.sp, fontWeight = FontWeight.Black)
    }
}

// ── The 14 days ────────────────────────────────────────────────────────────────────────────────

@Composable
private fun DaysCard(cur: ChallengeResult, deal: ChallengeDeal, now: Long, lang: Lang, cs: ChallengeStrings) {
    var open by remember { mutableStateOf<ChallengeDay?>(null) }
    open?.let { d -> ExplainDialog(explainDay(d, cur, lang, cs)) { open = null } }
    val calendar = ChallengeCalendar(deal, java.util.TimeZone.getDefault())
    val todayIdx = ChallengeEngine.dayIdxOf(now, calendar)
    Section(cs.daysTitle, trailing = { Text(cs.touchDay, color = InkMuted, fontSize = 11.sp) }) {
        for (week in 0 until 2) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (i in 0 until 7) {
                    val slot = week * 7 + i
                    val dayIdx = cur.index * ChallengeEngine.LENGTH_DAYS + slot
                    DayTile(cur.days.getOrNull(slot), cur.ref, ChallengeEngine.dayStartMs(dayIdx, calendar), dayIdx > todayIdx, dayIdx == todayIdx, cs) { open = it }
                }
            }
            if (week == 0) Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun RowScope.DayTile(d: ChallengeDay?, ref: ChallengeRef, startMs: Long, future: Boolean, today: Boolean, cs: ChallengeStrings, onOpen: (ChallengeDay) -> Unit) {
    val cal = Calendar.getInstance().apply { timeInMillis = startMs }
    val wd = cs.weekdays.getOrNull((cal.get(Calendar.DAY_OF_WEEK) + 5) % 7)?.toString() ?: ""
    val score = d?.dayScore(ref)
    val bg = when {
        future -> Color(0xFFF8FAFC)
        score == null -> Color(0xFFF1F5F9)
        else -> challengeGradeColor(ChallengeGrade.of((score * 100).roundToInt())).copy(alpha = 0.18f)
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.weight(1f).height(78.dp).clip(RoundedCornerShape(9.dp)).background(bg)
            .then(if (today) Modifier.border(2.dp, AccentGreen, RoundedCornerShape(9.dp)) else Modifier.border(1.dp, BorderLight, RoundedCornerShape(9.dp)))
            .then(if (d != null && !future) Modifier.clickable(role = Role.Button) { onOpen(d) } else Modifier)
            .padding(vertical = 4.dp),
    ) {
        Text(wd, color = InkDim, fontSize = 9.sp, fontWeight = FontWeight.Bold)
        Text(cal.get(Calendar.DAY_OF_MONTH).toString(), color = if (future) InkDim else InkPrimary, fontSize = 13.sp, fontWeight = FontWeight.Black)
        if (d != null && !future) {
            DayFact(Lucide.Utensils, "${d.foodMoments}")
            val evaluated = d.evaluatedMeals
            if (evaluated > 0) DayFact(Lucide.Syringe, "${d.mealsBefore}/$evaluated")
            else if (d.rapidDoses > 0 || d.morning == true) DayFact(Lucide.Syringe, null)
            if (d.sport) DayFact(Lucide.Dumbbell, null)
        }
    }
}

@Composable
private fun DayFact(icon: ImageVector, figure: String?) {
    Row(Modifier.padding(top = 1.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        Icon(icon, null, tint = InkMuted, modifier = Modifier.size(10.dp))
        if (figure != null) Text(figure, fontSize = 9.sp, lineHeight = 11.sp, color = InkPrimary, maxLines = 1)
    }
}

// ── Palmarès ───────────────────────────────────────────────────────────────────────────────────

@Composable
private fun PalmaresCard(state: ChallengeState, lang: Lang, cs: ChallengeStrings) {
    Section(cs.palmaresTitle, trailing = { Pill("${state.totalWonEur} €", if (state.totalWonEur > 0) ZigGoal else InkMuted, size = 14) }) {
        val cur = state.current
        PalmaresRow(
            cs.challengeNFmt.format(cur.index + 1), dates(cur, lang) + zigzagSuffix(cur, cs),
            if (cur.started) cur.grade else null, if (cur.started) cur.pct else null, if (cur.started) cs.inProgress else "", null,
        )
        for (r in state.finished) {
            PalmaresRow(
                cs.challengeNFmt.format(r.index + 1), dates(r, lang) + zigzagSuffix(r, cs) + (if (r.partial) " " + cs.partial else ""),
                r.grade, r.pct, if (r.pct == null) "—" else "${r.rewardEur} €", r.won,
            )
        }
        state.baseline?.let { b ->
            PalmaresRow(cs.baselineLabel, dates(b, lang) + (if (b.partial) " " + cs.partial else ""), b.grade, b.pct, "", null)
        }
    }
}

private fun zigzagSuffix(r: ChallengeResult, cs: ChallengeStrings): String =
    if (!r.started) "" else r.zigzag?.let { " · ${cs.partZigzag.lowercase()} ${cutText(r.ref.cut(it))}" } ?: ""

private fun dates(r: ChallengeResult, lang: Lang): String =
    "${shortDate(r.startMs, lang)} → ${shortDate(r.endMs - 12 * 3_600_000L, lang)}"

@Composable
private fun PalmaresRow(title: String, sub: String, grade: ChallengeGrade?, pct: Int?, status: String, won: Boolean?) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        ChallengeGradeBadge(grade, 34.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title + (pct?.let { " · $it %" } ?: ""), color = InkPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(sub, color = InkMuted, fontSize = 11.sp)
        }
        if (status.isNotEmpty()) Text(
            status,
            color = when (won) { true -> AccentGreen; false -> InkMuted; null -> AccentGreen },
            fontSize = 12.sp, fontWeight = FontWeight.Black,
        )
    }
}

// ── End of a challenge ─────────────────────────────────────────────────────────────────────────

@Composable
fun ChallengeCelebrationDialog(c: ChallengeCelebration, onDismiss: () -> Unit) {
    val cs = challengeStringsFor(LocalLang.current)
    val r = c.result
    val pct = r.pct ?: 0
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {}),
        ) {
            if (c.won) Confetti(Modifier.fillMaxSize())
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = CardWhite,
                modifier = Modifier.padding(24.dp).fillMaxWidth(),
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 26.dp),
                ) {
                    Box(Modifier.size(84.dp).clip(CircleShape).background(TrackGrey), contentAlignment = Alignment.Center) {
                        Icon(if (c.won) Lucide.Trophy else Lucide.Clock, null, tint = InkMuted, modifier = Modifier.size(42.dp))
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (c.won) cs.wonTitle else cs.lostTitle,
                        color = InkPrimary, fontSize = 26.sp, fontWeight = FontWeight.Black,
                        textAlign = TextAlign.Center, letterSpacing = 0.5.sp,
                    )
                    Spacer(Modifier.height(14.dp))
                    ChallengeGradeBadge(r.grade, 72.dp)
                    Spacer(Modifier.height(10.dp))
                    Text("$pct %", color = InkPrimary, fontSize = 24.sp, fontWeight = FontWeight.Black)
                    if (c.won) Text("+${c.rewardEur} €", color = FlatGreen, fontSize = 40.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.height(8.dp))
                    r.zigzag?.let { z ->
                        val cut = r.ref.cut(z)
                        Pill("${cs.partZigzag} ${cutText(cut)}", if (cut > 0) ZigGoal else InkMuted, size = 13, icon = Lucide.Activity)
                        Spacer(Modifier.height(6.dp))
                    }
                    if (c.totalWonEur > c.rewardEur) {
                        Pill(cs.totalFmt.format(c.totalWonEur), ZigGoal, size = 13)
                        Spacer(Modifier.height(6.dp))
                    }
                    Text(
                        cs.nextFmt.format(c.nextIndex + 1, c.topReward),
                        color = InkMuted, fontSize = 13.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(18.dp))
                    Button(
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(containerColor = FlatGreen),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                    ) { Text(if (c.won) cs.wonBtn else cs.lostBtn, fontSize = 16.sp, fontWeight = FontWeight.Black) }
                }
            }
        }
    }
}

private class ConfettiBit(val x: Float, val phase: Float, val loops: Int, val w: Float, val color: Color, val spin: Float, val drift: Float)

/** Falling confetti. Each piece loops a whole number of times per cycle, so the animation restarts
 *  without a jump. Pure drawing — no library, no image. */
@Composable
private fun Confetti(modifier: Modifier) {
    val bits = remember {
        val palette = listOf(FlatGold, FlatGreen, FlatBlue, FlatRed, FlatViolet, FlatOrange)
        List(70) {
            ConfettiBit(
                x = Random.nextFloat(), phase = Random.nextFloat(), loops = 1 + Random.nextInt(3),
                w = 7f + Random.nextFloat() * 9f, color = palette[Random.nextInt(palette.size)],
                spin = Random.nextFloat() * 360f, drift = (Random.nextFloat() - 0.5f) * 0.08f,
            )
        }
    }
    val t by rememberInfiniteTransition(label = "confetti").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(6000, easing = LinearEasing)), label = "t",
    )
    Canvas(modifier) {
        for (b in bits) {
            val p = (b.phase + t * b.loops) % 1f
            val y = p * (size.height + 60f) - 30f
            val x = (b.x + sin((p * 2f * PI).toFloat() + b.phase * 6f) * b.drift) * size.width
            val w = b.w * density / 2f
            rotate(b.spin + p * 720f, pivot = Offset(x, y)) {
                drawRect(b.color, topLeft = Offset(x - w / 2f, y - w / 4f), size = Size(w, w / 2f))
            }
        }
    }
}
