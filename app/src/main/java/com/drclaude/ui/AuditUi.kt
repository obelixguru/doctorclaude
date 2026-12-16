package com.drclaude.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.drclaude.data.AuditFinding
import com.drclaude.data.AuditIssue
import com.drclaude.data.AuditLever
import com.drclaude.data.AuditMeal
import com.drclaude.data.AuditMove
import com.drclaude.data.AuditSlot
import com.drclaude.data.FortnightAudit
import com.drclaude.ui.theme.*

/**
 * The words of the fortnight audit ([FortnightAudit]), in French and Spanish. Kept out of [Strings]
 * like the other late holders: that class is at its size limit. Plain words, a few per line — the
 * audit is read by a parent at the end of a day, not by a clinician.
 */
internal class AuditText(private val es: Boolean) {
    val header = if (es) "BALANCE 2 SEMANAS" else "BILAN 2 SEMAINES"
    fun windowChallenge(n: Int, since: String) = if (es) "Reto n.º $n · desde el $since" else "Défi n°$n · depuis le $since"
    fun windowRolling(days: Int) = if (es) "Últimos $days días" else "$days derniers jours"
    fun measuredDays(n: Int) = if (es) "$n días medidos" else "$n jours mesurés"
    val notEnough = if (es) "Aún no hay bastantes medidas para un balance: hacen falta 3 días."
        else "Pas encore assez de mesures pour un bilan : il faut 3 jours."
    val allGood = if (es) "Nada destacable en este periodo." else "Rien de marquant sur la période."
    fun stats(inPct: Int, high: Int, low: Int) =
        if (es) "Objetivo $inPct % · alto $high % · bajo $low %" else "Cible $inPct % · haut $high % · bas $low %"
    val target = if (es) "OBJETIVO" else "CIBLE"
    val high = if (es) "ALTO" else "HAUT"
    val low = if (es) "BAJO" else "BAS"
    val sectionIssues = if (es) "LO QUE NO VA BIEN" else "CE QUI NE VA PAS"
    val sectionSlots = if (es) "POR MOMENTO DEL DÍA" else "PAR MOMENT DE LA JOURNÉE"
    val sectionNoted = if (es) "LO APUNTADO" else "CE QUI A ÉTÉ NOTÉ"
    val manyLows = if (es) "Ya hay muchas bajadas: cambiar una sola cosa a la vez, poco a poco."
        else "Déjà beaucoup de bas : ne changer qu'une chose à la fois, par petits pas."
    val disclaimer = if (es)
        "Pistas calculadas con las medidas y lo apuntado. No es una prescripción: antes de cambiar una dosis, hablarlo con el diabetólogo."
    else
        "Pistes calculées sur les mesures et sur ce qui a été noté. Ce n'est pas une prescription : avant de changer une dose, en parler avec le diabétologue."
    fun noted(meals: Int, rapid: Int, basal: Int) =
        if (es) "$meals comidas, $rapid dosis de rápida, $basal de lenta" else "$meals repas, $rapid doses de rapide, $basal de lente"
    fun mealsBare(n: Int) = if (es) "Comidas sin rápida apuntada: $n" else "Repas sans rapide notée : $n"
    val moreIsBetter = if (es) "Cuanto más se apunta, más justo es el balance." else "Plus c'est noté, plus le bilan est juste."

    fun slot(s: AuditSlot) = when (s) {
        AuditSlot.MORNING -> if (es) "Mañana" else "Matin"
        AuditSlot.MIDDAY -> if (es) "Mediodía" else "Midi"
        AuditSlot.AFTERNOON -> if (es) "Tarde" else "Après-midi"
        AuditSlot.EVENING -> if (es) "Noche" else "Soir"
        AuditSlot.NIGHT -> if (es) "Madrugada" else "Nuit"
    }
    fun slotHours(s: AuditSlot) = when (s) {
        AuditSlot.MORNING -> "7–11:30"
        AuditSlot.MIDDAY -> "11:30–16"
        AuditSlot.AFTERNOON -> "16–19:30"
        AuditSlot.EVENING -> "19:30–23"
        AuditSlot.NIGHT -> "23–7"
    }

    private fun afterMeal(m: AuditMeal?) = when (m) {
        AuditMeal.BREAKFAST -> if (es) "después del desayuno" else "après le petit-déjeuner"
        AuditMeal.LUNCH -> if (es) "después de la comida" else "après le déjeuner"
        AuditMeal.SNACK -> if (es) "después de la merienda" else "après le goûter"
        AuditMeal.DINNER -> if (es) "después de la cena" else "après le dîner"
        AuditMeal.LATE_SNACK, null -> if (es) "después del tentempié" else "après la collation"
    }

    fun lever(l: AuditLever) = when (l) {
        AuditLever.BASAL -> if (es) "la lenta" else "la lente"
        AuditLever.BREAKFAST -> if (es) "la rápida del desayuno" else "la rapide du petit-déjeuner"
        AuditLever.LUNCH -> if (es) "la rápida de la comida" else "la rapide du déjeuner"
        AuditLever.SNACK -> if (es) "la rápida de la merienda" else "la rapide du goûter"
        AuditLever.DINNER -> if (es) "la rápida de la cena" else "la rapide du dîner"
        AuditLever.LATE_SNACK -> if (es) "el tentempié de la noche" else "la collation du soir"
        AuditLever.EVENING_RESCUE -> if (es) "el azúcar de rescate de la noche" else "le resucrage du soir"
    }

    fun move(l: AuditLever, m: AuditMove): String {
        val x = lever(l)
        return when (m) {
            AuditMove.UP -> if (es) "A subir: $x" else "À monter : $x"
            AuditMove.DOWN -> if (es) "A bajar: $x" else "À descendre : $x"
            AuditMove.BEFORE_MEAL -> if (es) "Ponerla antes de comer: $x" else "À faire avant de manger : $x"
            AuditMove.COVER_OR_DROP -> if (es) "Cubrir con insulina o quitar: $x" else "À couvrir d'insuline ou à enlever : $x"
            AuditMove.SMALLER -> if (es) "A reducir: $x" else "À réduire : $x"
            AuditMove.ASK_DOCTOR -> if (es) "A ver con el diabetólogo: $x (altos y bajos)" else "À voir avec le diabétologue : $x (des hauts et des bas)"
        }
    }

    fun title(f: AuditFinding) = when (f.issue) {
        AuditIssue.NIGHT_LOWS -> if (es) "Bajadas por la noche" else "Des bas la nuit"
        AuditIssue.MEAL_LOWS -> if (es) "Bajadas ${afterMeal(f.meal)}" else "Des bas ${afterMeal(f.meal)}"
        AuditIssue.NIGHT_EARLY_RISE -> if (es) "Sube en cuanto se acuesta" else "Ça monte dès le coucher"
        AuditIssue.NIGHT_REBOUND -> if (es) "Rebote fuerte tras una bajada de la noche" else "Ça remonte fort après un bas du soir"
        AuditIssue.BED_HIGH -> if (es) "Ya alto al acostarse" else "Déjà haut au coucher"
        AuditIssue.NIGHT_LATE_RISE -> if (es) "Sube al final de la noche" else "Ça monte en fin de nuit"
        AuditIssue.NIGHT_FALL -> if (es) "Baja durante la noche" else "Ça descend la nuit"
        AuditIssue.MEAL_PEAKS -> if (es) "Picos fuertes ${afterMeal(f.meal)}" else "Gros pics ${afterMeal(f.meal)}"
    }

    private fun signed(v: Int?) = when { v == null -> "?"; v > 0 -> "+$v"; v < 0 -> "−${-v}"; else -> "0" }

    fun evidence(f: AuditFinding): String {
        val c = f.count; val n = f.outOf; val v = signed(f.mgdl)
        return when (f.issue) {
            AuditIssue.NIGHT_LOWS -> if (es) "Bajo 70: $c noches de $n" else "Sous 70 : $c nuits sur $n"
            AuditIssue.MEAL_LOWS -> if (es) "Bajo 70 en las 4 h: $c veces de $n" else "Sous 70 dans les 4 h : $c fois sur $n"
            AuditIssue.NIGHT_EARLY_RISE, AuditIssue.NIGHT_REBOUND ->
                if (es) "$v entre las 23 h y las 2 h, normalmente ($c noches de $n)"
                else "$v entre 23 h et 2 h, en général ($c nuits sur $n)"
            AuditIssue.BED_HIGH -> if (es) "${f.mgdl} mg/dL a las 23 h, normalmente ($n noches)" else "${f.mgdl} mg/dL à 23 h, en général ($n soirs)"
            AuditIssue.NIGHT_LATE_RISE -> if (es) "$v entre las 3 h y las 7 h, normalmente ($c noches de $n)" else "$v entre 3 h et 7 h, en général ($c nuits sur $n)"
            AuditIssue.NIGHT_FALL -> if (es) "$v en la noche, normalmente ($c noches de $n)" else "$v sur la nuit, en général ($c nuits sur $n)"
            // The count over 250 only when there is one: « 0 fois » is noise.
            AuditIssue.MEAL_PEAKS -> if (es) "$v después de comer, normalmente ($n comidas)" + (if (c > 0) "; más de 250: $c veces" else "")
                else "$v après le repas, en général ($n repas)" + (if (c > 0) " ; plus de 250 : $c fois" else "")
        }
    }

    /** Why this move: the meals or snacks that show it. Empty when the numbers above say it all. */
    fun because(f: AuditFinding): String = when (f.move) {
        // Not « late »: an insulin made during the meal counts here too, it is simply not before.
        AuditMove.BEFORE_MEAL -> if (es) "Insulina no puesta antes de comer: ${f.because} veces" else "Insuline pas faite avant de manger : ${f.because} fois"
        AuditMove.COVER_OR_DROP -> if (es) "${f.because} tentempiés sin insulina" else "${f.because} collations sans insuline"
        AuditMove.SMALLER -> if (es) "${f.because} noches tras una bajada" else "${f.because} soirs après un bas"
        else -> ""
    }
}

/** Short colour of a finding: red for a low, orange for a high. Flat tones only. */
private fun findingColor(f: AuditFinding): Color = if (f.safety) FlatRed else FlatOrange

/**
 * The audit in three lines at the top of the ANALYSES tab: the biggest problem, what to change, and
 * the time in range. Everything else is behind a tap.
 */
@Composable
internal fun AuditCard(audit: FortnightAudit, window: String, t: AuditText) {
    var open by remember { mutableStateOf(false) }
    val top = audit.findings.firstOrNull()
    Surface(
        color = CardWhite, shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, AccentGreen.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth().clickable { open = true },
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Lucide.CalendarCheck, contentDescription = null, tint = InkMuted, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text(t.header, color = AccentGreen, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
                Spacer(Modifier.width(8.dp))
                Text(window, color = InkDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Icon(Lucide.ChevronRight, contentDescription = null, tint = InkMuted, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.height(8.dp))
            when {
                !audit.enough -> Text(t.notEnough, color = InkMuted, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2)
                top == null -> {
                    Text(t.allGood, color = InkPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Spacer(Modifier.height(4.dp))
                    Text(t.stats(audit.inPct, audit.highPct, audit.lowPct), color = InkDim, fontSize = 12.sp, maxLines = 1)
                }
                else -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(findingColor(top)))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            t.title(top), color = InkPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    // What to change for that problem. Two changes side by side did not fit in two lines;
                    // the others are in the full audit, one tap away.
                    Text(
                        t.move(top.lever, top.move),
                        color = AccentGreen, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(t.stats(audit.inPct, audit.highPct, audit.lowPct), color = InkDim, fontSize = 12.sp, maxLines = 1)
                }
            }
        }
    }
    if (open) AuditDialog(audit, window, t) { open = false }
}

@Composable
private fun AuditDialog(audit: FortnightAudit, window: String, t: AuditText, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose) {
        Surface(shape = RoundedCornerShape(18.dp), color = CardWhite) {
            Column(Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t.header, color = AccentGreen, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
                        Text("$window · ${t.measuredDays(audit.daysWithData)}", color = InkDim, fontSize = 11.sp)
                    }
                    IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                        Icon(Lucide.Close, contentDescription = null, tint = InkMuted, modifier = Modifier.size(18.dp))
                    }
                }
                Spacer(Modifier.height(10.dp))
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    // Time in range over the whole window, green where the usual targets are met
                    // (in range 70 % or more, high 25 % or less, low under 4 %).
                    Row(Modifier.fillMaxWidth()) {
                        AuditStat(t.target, audit.inPct, if (audit.inPct >= 70) FlatGreen else FlatOrange, Modifier.weight(1f))
                        AuditStat(t.high, audit.highPct, if (audit.highPct > 25) FlatRed else FlatGreen, Modifier.weight(1f))
                        AuditStat(t.low, audit.lowPct, if (audit.lowPct >= 4) FlatRed else FlatGreen, Modifier.weight(1f))
                    }

                    if (!audit.enough) {
                        Spacer(Modifier.height(14.dp))
                        Text(t.notEnough, color = InkMuted, fontSize = 13.sp, lineHeight = 18.sp)
                    } else {
                        AuditSection(t.sectionIssues)
                        if (audit.findings.isEmpty()) Text(t.allGood, color = InkPrimary, fontSize = 14.sp)
                        audit.findings.forEach { f -> FindingRow(f, t) }
                        if (audit.manyLows) {
                            Spacer(Modifier.height(6.dp))
                            Text(t.manyLows, color = FlatOrange, fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold)
                        }

                        AuditSection(t.sectionSlots)
                        audit.slots.filter { it.hours > 0 }.forEach { s -> SlotRow(s.slot, s.lowPct, s.inPct, s.highPct, t) }
                    }

                    AuditSection(t.sectionNoted)
                    Text(t.noted(audit.mealsNoted, audit.rapidDoses, audit.basalDoses), color = InkMuted, fontSize = 12.sp, lineHeight = 17.sp)
                    if (audit.mealsWithoutRapid > 0) {
                        Text(t.mealsBare(audit.mealsWithoutRapid), color = InkMuted, fontSize = 12.sp, lineHeight = 17.sp)
                        Text(t.moreIsBetter, color = InkDim, fontSize = 11.sp, lineHeight = 16.sp)
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(t.disclaimer, color = InkDim, fontSize = 11.sp, lineHeight = 15.sp)
                }
            }
        }
    }
}

@Composable
private fun AuditSection(label: String) {
    Spacer(Modifier.height(16.dp))
    Text(label, color = InkMuted, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun AuditStat(label: String, pct: Int, color: Color, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = InkDim, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        Text("$pct %", color = color, fontSize = 22.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun FindingRow(f: AuditFinding, t: AuditText) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 6.dp).size(8.dp).clip(CircleShape).background(findingColor(f)))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(t.title(f), color = InkPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold, lineHeight = 19.sp)
            Text(t.evidence(f), color = InkMuted, fontSize = 12.sp, lineHeight = 17.sp)
            t.because(f).takeIf { it.isNotBlank() }?.let { Text(it, color = InkMuted, fontSize = 12.sp, lineHeight = 17.sp) }
            Text(t.move(f.lever, f.move), color = AccentGreen, fontSize = 13.sp, fontWeight = FontWeight.Bold, lineHeight = 18.sp)
        }
    }
}

/** One part of the day: its name and hours, a bar low | in range | high, and the % high and low. */
@Composable
private fun SlotRow(slot: AuditSlot, low: Int, inPct: Int, high: Int, t: AuditText) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(84.dp)) {
            Text(t.slot(slot), color = InkPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(t.slotHours(slot), color = InkDim, fontSize = 10.sp)
        }
        Row(
            Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(BorderLight),
        ) {
            if (low > 0) Box(Modifier.weight(low.toFloat()).height(10.dp).background(GlucoseStatus.DANGER.strong))
            if (inPct > 0) Box(Modifier.weight(inPct.toFloat()).height(10.dp).background(GlucoseStatus.GOOD.strong))
            if (high > 0) Box(Modifier.weight(high.toFloat()).height(10.dp).background(GlucoseStatus.WARNING.strong))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.width(64.dp), horizontalAlignment = Alignment.End) {
            Text("${t.high.lowercase()} $high %", color = if (high > 25) FlatOrange else InkMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text("${t.low.lowercase()} $low %", color = if (low >= 4) FlatRed else InkMuted, fontSize = 11.sp)
        }
    }
}
