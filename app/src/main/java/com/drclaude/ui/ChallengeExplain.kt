package com.drclaude.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.drclaude.data.ChallengeDay
import com.drclaude.data.ChallengeEngine
import com.drclaude.data.ChallengeGrade
import com.drclaude.data.ChallengeResult
import com.drclaude.data.DoseTiming
import com.drclaude.data.QuizRules
import com.drclaude.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import kotlin.math.roundToInt

// WHAT A FIGURE OF THE CHALLENGE MEANS: touched, every badge of the score and every day opens the same
// small window — the figure in large, one sentence, then what it is made of.

internal class ExplainLine(
    val label: String,
    val value: String,
    /** Null: a plain figure, neither good nor bad. */
    val color: Color? = null,
    /** What the line opens on, in the same window. */
    val more: Explain? = null,
)

internal class Explain(
    val icon: ImageVector,
    val title: String,
    val figure: String?,
    val color: Color,
    /** One or two short sentences at most. */
    val text: String?,
    val lines: List<ExplainLine> = emptyList(),
)

/** How full a part is: green, amber, red. */
internal fun partColor(frac: Float): Color =
    when { frac >= 0.8f -> FlatGreen; frac >= 0.5f -> FlatOrange; else -> FlatRed }

private fun shareColor(n: Int, of: Int): Color = if (of > 0) partColor(n.toFloat() / of) else InkMuted

private fun missed(label: String, n: Int) = ExplainLine(label, "$n", FlatRed.takeIf { n > 0 })

private fun hypoLine(pct: Double, lang: Lang, cs: ChallengeStrings) = ExplainLine(cs.lineHypo, pctText(pct, lang), if (pct > 0) ZigHypo else FlatGreen)

private fun explainBeforeMeals(r: ChallengeResult, cs: ChallengeStrings): Explain {
    val counts = r.mealChecks.groupingBy { it.timing }.eachCount()
    val rows = listOf(
        Triple(DoseTiming.BEFORE, cs.lineBefore, FlatGreen),
        Triple(DoseTiming.ATE_FIRST, cs.lineAteFirst, FlatGreen),
        Triple(DoseTiming.DURING, cs.lineDuring, FlatOrange),
        Triple(DoseTiming.LATE, cs.lineLate, FlatRed),
        Triple(DoseTiming.NONE, cs.lineNone, FlatRed),
    )
    return Explain(
        Lucide.Syringe, cs.explainBeforeTitle, "${r.mealsBeforeTotal}/${r.mainMealsTotal}", shareColor(r.mealsBeforeTotal, r.mainMealsTotal),
        cs.explainBefore,
        rows.mapNotNull { (timing, label, color) -> counts[timing]?.let { ExplainLine(label, "$it", color) } },
    )
}

private fun explainMorning(r: ChallengeResult, cs: ChallengeStrings) = Explain(
    Lucide.Sunrise, cs.explainMorningTitle, "${r.mornings}/${r.morningsDue}", shareColor(r.mornings, r.morningsDue), cs.explainMorning,
    listOf(ExplainLine(cs.daysNoted, "${r.mornings}", FlatGreen), missed(cs.daysMissed, r.morningsDue - r.mornings)),
)

private fun explainEvening(r: ChallengeResult, cs: ChallengeStrings) = Explain(
    Lucide.Moon, cs.explainEveningTitle, "${r.evenings}/${r.eveningsDue}", shareColor(r.evenings, r.eveningsDue), cs.explainEvening,
    listOf(ExplainLine(cs.eveningsNoted, "${r.evenings}", FlatGreen), missed(cs.eveningsMissed, r.eveningsDue - r.evenings)),
)

private fun points(pts: Double?, weight: Double): String = "${pts?.roundToInt()?.toString() ?: "–"} / ${weight.roundToInt()} pts"

private fun pointsColor(pts: Double?, weight: Double): Color = if (pts == null) InkMuted else partColor((pts / weight).toFloat())

internal fun explainInsulin(r: ChallengeResult, cs: ChallengeStrings) = Explain(
    Lucide.Syringe, cs.partInsulin, points(r.insulinPts, r.rules.insulin), pointsColor(r.insulinPts, r.rules.insulin),
    cs.ruleInsulin,
    listOfNotNull(
        explainBeforeMeals(r, cs).takeIf { r.mainMealsTotal > 0 },
        explainMorning(r, cs).takeIf { r.morningsDue > 0 },
        explainEvening(r, cs).takeIf { r.eveningsDue > 0 },
    ).map { ExplainLine(it.title, it.figure.orEmpty(), it.color, more = it) },
)

internal fun explainZigzag(r: ChallengeResult, lang: Lang, cs: ChallengeStrings): Explain {
    val cut = r.zigzag?.let { r.ref.cut(it) }
    return Explain(
        Lucide.Activity, cs.partZigzag, points(r.zigzagPts, r.rules.zigzag), pointsColor(r.zigzagPts, r.rules.zigzag), cs.ruleZigzag,
        listOfNotNull(
            r.hyperPct?.let { ExplainLine(cs.lineHyper, pctText(it, lang), ZigHyper) },
            r.hypoPct?.let { hypoLine(it, lang, cs) },
            cut?.let { ExplainLine(cs.lineCut, cutText(it), if (it > 0) ZigGoal else ZigHypo) },
            ExplainLine(cs.lineGoal, cutText(r.ref.cut(r.ref.target))),
        ),
    )
}

internal fun explainMeals(r: ChallengeResult, lang: Lang, cs: ChallengeStrings) = Explain(
    Lucide.Utensils, cs.partMeals, points(r.mealsPts, r.rules.meals), pointsColor(r.mealsPts, r.rules.meals),
    cs.ruleMeals,
    listOfNotNull(
        r.foodPerDay?.let { ExplainLine(cs.linePerDay, String.format(localeOf(lang), "%.1f", it)) },
        ExplainLine(cs.lineGoal, "${ChallengeEngine.MEALS_PER_DAY}"),
    ),
)

internal fun explainSport(r: ChallengeResult, cs: ChallengeStrings) = Explain(
    Lucide.Dumbbell, cs.partSport, points(r.sportPts, r.rules.sport), pointsColor(r.sportPts, r.rules.sport), cs.ruleSportFmt.format(r.sportPerWeek),
    listOf(ExplainLine(cs.daysNoted, "${r.sportDays}"), ExplainLine(cs.lineGoal, "${r.sportTarget}")),
)

internal fun explainQuiz(r: ChallengeResult, lang: Lang, qs: QuizStrings): Explain {
    val most = QuizRules.MAX_BONUS + r.courseMax
    val cs = courseStringsFor(lang)
    return Explain(
        Lucide.GraduationCap, qs.part, "${quizPointsText(r.quizPts + r.coursePts, lang)} / ${quizPointsText(most, lang)} pts", QuizInk, qs.rule,
        // With a course, what each brought.
        if (r.courseMax <= 0.0) emptyList() else listOf(
            ExplainLine(cs.scoreSchool, "${quizPointsText(r.quizPts, lang)} / ${QuizRules.MAX_BONUS.toInt()}"),
            ExplainLine(cs.title, "${quizPointsText(r.coursePts, lang)} / ${quizPointsText(r.courseMax, lang)}"),
        ),
    )
}

/** "+5 questions", what a green day opens. */
internal fun greenGain(qs: QuizStrings): String = "+" + qs.questionsFmt.format(QuizRules.PER_GREEN_DAY)

internal fun explainGreenDay(r: ChallengeResult?, qs: QuizStrings) = Explain(
    Lucide.CalendarCheck, qs.greenDay, greenGain(qs), FlatGreen, qs.greenRule,
    listOfNotNull(r?.let { ExplainLine(qs.greenDays, "${it.greenDays}", FlatGreen.takeIf { _ -> r.greenDays > 0 }) }),
)

internal fun explainDay(d: ChallengeDay, r: ChallengeResult, lang: Lang, cs: ChallengeStrings): Explain {
    val score = d.dayScore(r.ref)?.let { (it * 100).roundToInt() }
    fun dose(title: String, noted: Boolean) = ExplainLine(title, if (noted) cs.noted else cs.lineNone, if (noted) FlatGreen else FlatRed)
    return Explain(
        Lucide.Calendar,
        // In French the first of the month is "1er".
        SimpleDateFormat("EEEE d MMMM", localeOf(lang)).format(Date(d.startMs)).replaceFirstChar { it.uppercase() }
            .let { if (lang == Lang.FR) it.replace(" 1 ", " 1er ") else it },
        score?.let { "$it %" }, score?.let { challengeGradeColor(ChallengeGrade.of(it)) } ?: InkMuted, null,
        listOfNotNull(
            ExplainLine(cs.partMeals, "${d.foodMoments}"),
            d.evaluatedMeals.takeIf { it > 0 }?.let { ExplainLine(cs.explainBeforeTitle, "${d.mealsBefore}/$it", shareColor(d.mealsBefore, it)) },
            d.morning?.let { dose(cs.explainMorningTitle, it) },
            d.evening?.let { dose(cs.explainEveningTitle, it) },
            d.hyperPct?.let { ExplainLine(cs.lineHyper, pctText(it, lang), ZigHyper) },
            d.hypoPct?.let { hypoLine(it, lang, cs) },
            ExplainLine(cs.partSport, cs.yes, FlatGreen).takeIf { d.sport },
            quizStringsFor(lang).let { ExplainLine(it.part, greenGain(it), FlatGreen) }.takeIf { d.isGreen(r.ref) },
        ),
    )
}

/** A line with more to say opens it in the same window; OK or back then returns to the first one. */
@Composable
internal fun ExplainDialog(first: Explain, onDismiss: () -> Unit) {
    var more by remember(first) { mutableStateOf<Explain?>(null) }
    val e = more ?: first
    val close = { if (more != null) more = null else onDismiss() }
    Dialog(onDismissRequest = close) {
        Surface(shape = RoundedCornerShape(24.dp), color = CardWhite, modifier = Modifier.fillMaxWidth()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 22.dp),
            ) {
                Box(Modifier.size(52.dp).clip(CircleShape).background(TrackGrey), contentAlignment = Alignment.Center) {
                    Icon(e.icon, null, tint = InkMuted, modifier = Modifier.size(26.dp))
                }
                Spacer(Modifier.height(10.dp))
                Text(e.title, color = InkPrimary, fontSize = 18.sp, lineHeight = 23.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
                if (e.figure != null) Text(e.figure, color = e.color, fontSize = 38.sp, lineHeight = 46.sp, fontWeight = FontWeight.Black, maxLines = 1)
                if (e.text != null) Text(
                    e.text, color = InkMuted, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 2.dp),
                )
                Spacer(Modifier.height(12.dp))
                for ((i, l) in e.lines.withIndex()) {
                    if (i > 0) HorizontalDivider(color = BorderLight)
                    Row(
                        Modifier.fillMaxWidth()
                            .then(l.more?.let { m -> Modifier.clickable(role = Role.Button) { more = m } } ?: Modifier)
                            .padding(vertical = if (l.more != null) 11.dp else 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                    ) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(l.color ?: InkDim))
                        Text(l.label.replaceFirstChar { it.uppercase() }, color = InkPrimary, fontSize = 14.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f))
                        if (l.more != null) {
                            Pill(l.value, l.color ?: InkMuted, size = 13)
                            Icon(Lucide.ChevronRight, null, tint = InkDim, modifier = Modifier.size(16.dp))
                        } else Text(l.value, color = l.color?.let { inkOf(it) } ?: InkPrimary, fontSize = 14.sp, fontWeight = FontWeight.Black)
                    }
                }
                Button(
                    onClick = close, colors = ButtonDefaults.buttonColors(containerColor = FlatGreen),
                    shape = RoundedCornerShape(14.dp), modifier = Modifier.padding(top = 12.dp).fillMaxWidth().height(48.dp),
                ) { Text("OK", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Black) }
            }
        }
    }
}
