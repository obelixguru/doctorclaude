package com.drclaude.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.delay
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import androidx.compose.ui.platform.LocalContext
import com.drclaude.data.AlertKind
import com.drclaude.data.ChallengeDeal
import com.drclaude.data.ChallengeState
import com.drclaude.data.QuizBook
import com.drclaude.data.GlucoseAlert
import com.drclaude.data.GlucoseReading
import com.drclaude.data.Trend
import com.drclaude.data.PredictKind
import com.drclaude.data.Prediction
import com.drclaude.data.Silence
import com.drclaude.ai.AnalysisService
import com.drclaude.ai.ServiceHealth
import com.drclaude.NetworkMonitor
import com.drclaude.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DashboardScreen(
    patientName: String,
    current: GlucoseReading?,
    alert: GlucoseAlert = GlucoseAlert(AlertKind.NONE, 0.0, 0),
    history: List<GlucoseReading>,
    events: List<GraphEvent> = emptyList(),
    isLoading: Boolean,
    lastUpdateMs: Long,
    error: String?,
    aiText: String,
    aiAt: Long = 0L,
    aiLoading: Boolean,
    /** The numbers behind the analysis on screen; null for an older server or a spoken answer. */
    decision: AnalysisService.Decision? = null,
    /** A dose was done: units, and when (null = now). */
    onDoseDone: (Double, Long?) -> Unit = { _, _ -> },
    onDoseNotDone: () -> Unit = {},
    onNoRecentInsulin: () -> Unit = {},
    isRecording: Boolean,
    lang: Lang,
    onToggleLang: () -> Unit,
    onRefresh: () -> Unit,
    onLogout: () -> Unit,
    onAnalyze: () -> Unit,
    onMicClick: () -> Unit,
    onOpenHistory: () -> Unit,
    // "VOIR TOUT L'HISTORIQUE" opens the advanced view straight on the HISTORIQUE (list) tab, not
    // Général. Defaults to onOpenHistory so previews/other callers stay valid.
    onSeeAllHistory: () -> Unit = onOpenHistory,
    /** Tapping a marker on the curve: opens THAT meal / dose instead of the whole history. */
    onEventClick: (GraphEvent) -> Unit = {},
    onStopAlarm: () -> Unit = {},
    onStopVoice: () -> Unit = {},
    onReplayVoice: () -> Unit = {},
    isSpeaking: Boolean = false,
    predictive: Prediction? = null,
    mealNudge: Boolean = false,
    onLogMeal: () -> Unit = {},
    // A hypo rescue was eaten in the last ~15 min: the LOW banner then says "let it act, recheck"
    // instead of "take sugar now" (it stays red — the glucose IS low; only the action text changes).
    rescueRecent: Boolean = false,
    serverAvg: Int? = null,
    serverTir: Int? = null,
    serverHigh: Int? = null,
    serverLow: Int? = null,
    // End of the sensor's 14-day life (LibreLinkUp), null when unknown. Past it, the NO SIGNAL card
    // becomes CAPTEUR EXPIRÉ — same red stop-state, but naming the real cause and the real fix.
    sensorEndMs: Long? = null,
    // Why no reading arrives, when the phone can tell (this phone offline, the person's phone gone or online):
    // the NO SIGNAL card then names that cause instead of the sensor. Null: the card keeps its general words.
    silence: Silence? = null,
    // The 2-week challenge (a child's phone only): a low banner under the alerts, never above them.
    challengeDeal: ChallengeDeal? = null,
    challenge: ChallengeState? = null,
    challengeLastPct: Int? = null,
    challengeLoading: Boolean = false,
    challengeLock: com.drclaude.data.ChallengeLock? = null,
    onOpenChallenge: () -> Unit = {},
    challengeQuiz: QuizBook = QuizBook(),
    canPlayQuiz: Boolean = false,
    onOpenQuiz: () -> Unit = onOpenChallenge,
    /** The assistant; null = not open to this person. */
    onOpenChat: (() -> Unit)? = null,
    /** The map of the child's phone; null everywhere but on a parent's phone. */
    onPlace: (() -> Unit)? = null,
) {
    val s = LocalStrings.current
    val bgS = bgStringsFor(lang)
    // A ticking clock so "signal lost" / NO SIGNAL appears on its own as the data ages, even when no
    // new reading arrives to trigger a recomposition (a frozen sensor emits no state change at all).
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(30_000) } }
    // Single source of truth for "the live value is too old to trust" — same 5-min window the alarm
    // uses, so the big number disappears at the exact moment the alarms go quiet.
    val signalStale = lastUpdateMs > 0L && now - lastUpdateMs > GlucoseAlert.FRESHNESS_WINDOW_MS
    // Expired sensor = the EXPLAINED variant of the stale state (it only matters once the data is
    // actually stale — a sensor in its last minutes still streaming stays a normal live screen).
    val sensorExpired = signalStale && sensorEndMs != null && now > sensorEndMs
    // On NO SIGNAL we don't KNOW the status, so the whole home goes NEUTRAL (grey) instead of
    // green/orange/red — only the NO SIGNAL card itself stays red (CurrentReadingCard). A stale
    // "all green" screen used to imply everything was fine while we had no live value at all.
    val liveStatus = statusOf(current?.valueMgDl)
    val bg by animateColorAsState(if (signalStale) LightBg else liveStatus.wash, tween(700), label = "bg")
    val c1 by animateColorAsState(if (signalStale) InkMuted else liveStatus.strong, tween(700), label = "c1")
    val c2 by animateColorAsState(if (signalStale) InkDim else liveStatus.strong2, tween(700), label = "c2")

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(bg)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(vertical = 20.dp)
    ) {
        item {
            AppHeader(
                title = "Dr Claude",
                subtitle = if (patientName.isNotBlank()) patientName else s.sensor,
                lang = lang,
                onToggleLang = onToggleLang,
                onRefresh = onRefresh,
                // Logout moved to the Profile tab only — not on the home header anymore.
                isLoading = isLoading,
                accent = c1,
                showVersion = true, // HOME ONLY — see AppHeader
                onPlace = onPlace,
            )
        }
        // Conditional banners grouped in ONE item, emitted ONLY when at least one would show. A calm
        // in-range screen now has NO big empty gap — previously the 5 collapsed banner items each
        // still added the list's 16dp spacing (~80dp of void above "100% En ligne"). Each banner
        // keeps its own enter/exit animation inside the plain Column.
        // When the signal is lost the predictive/meal nudges are based on a frozen curve — hide them so
        // the screen says one clear thing (NO SIGNAL) instead of also "hyper soon" off stale data.
        // The orange "signal perdu" banner is GONE: the big NO SIGNAL card already carries its own
        // "⚠ signal perdu X min" timing badge, so a second orange banner was redundant noise.
        val showBanners = alert.isUrgent ||
            (predictive?.isActionable == true && !alert.isUrgent && !signalStale) ||
            (mealNudge && !alert.isUrgent && !signalStale) ||
            error != null
        if (showBanners) {
            item {
                Column {
                    RapidAlertBanner(alert, rescueRecent, lang, onStopAlarm)
                    PredictiveBanner(predictive, alert.isUrgent || signalStale)
                    MealNudgeChip(mealNudge && !alert.isUrgent && !signalStale, onLogMeal)
                    ErrorBanner(error)
                }
            }
        }
        // The challenge is a motivation, not a safety signal: it steps aside while an alarm rings, so
        // the low/high banner and the big number keep the top of the screen to themselves.
        if (challengeDeal != null && !alert.isUrgent) {
            item {
                ChallengeBanner(
                    challengeDeal, challenge, challengeLastPct, challengeLoading, challengeLock,
                    quiz = challengeQuiz, canPlay = canPlayQuiz, onQuizClick = onOpenQuiz, onClick = onOpenChallenge,
                )
            }
        }
        if (onOpenChat != null && !alert.isUrgent) item { ChatEntry(lang, onOpenChat) }
        item { DeviceStatusRow(lastUpdateMs, signalStale) }
        item { CurrentReadingCard(current, lastUpdateMs, now, c1, c2, serverAvg, onOpenHistory, sensorExpired, bgS.sensorExpiredTitle, bgS.sensorExpiredSub, bgS, silence, patientName) }
        // "DERNIÈRES 24 H" labels the 24 h graph just above it. Label + chart share ONE item (a
        // Column) so the gap between them is a tight 9 dp via the label's bottom padding — not the
        // list's 16 dp item spacing. The % time-in-range bar moved to History › Général to keep the
        // homepage uncluttered.
        // No signal → hide the curve: a graph implies a live trend, and its last point is the same
        // stale value we're refusing to show. The history list/stats below stay (clearly past data).
        // Graph slot is ALWAYS present (label + card). Fresh → the curve; stale → a same-size
        // "courbe masquée" card instead of the curve VANISHING (a collapsing graph read as "the graph
        // broke / c'est vide"). The big NO SIGNAL card above already explains why the value is hidden.
        item {
            Column {
                Text(
                    s.statsPeriod, color = InkDim, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    letterSpacing = 1.5.sp, modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 9.dp)
                )
                if (signalStale) StaleChartCard()
                else ChartCard(history, c1, onOpenHistory, events, onEventClick)
            }
        }
        // Faint hairline (very transparent black) between the graph and the PARLER/ANALYSE buttons,
        // with ~10dp breathing room each side. Only when the graph is shown.
        if (!signalStale) item {
            HorizontalDivider(thickness = 1.dp, color = Color.Black.copy(alpha = 0.04f), modifier = Modifier.padding(vertical = 10.dp))
        }
        item {
            AnalysisCard(
                patientName = patientName,
                aiText = aiText,
                aiAt = aiAt,
                now = now,
                lang = lang,
                aiLoading = aiLoading,
                decision = decision,
                onDoseDone = onDoseDone,
                onDoseNotDone = onDoseNotDone,
                onNoRecentInsulin = onNoRecentInsulin,
                enabled = history.size >= 3,
                accent = c1,
                isRecording = isRecording,
                onAnalyze = onAnalyze,
                onMicClick = onMicClick,
                onOpenHistory = onOpenHistory,
                onReplayVoice = onReplayVoice,
                onStopVoice = onStopVoice,
                isSpeaking = isSpeaking
            )
        }
        if (history.isNotEmpty()) {
            item {
                Text(
                    s.history,
                    color = InkDim,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp,
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp)
                )
            }
            items(history.reversed().take(10)) { reading ->
                HistoryRow(reading)
            }
            if (history.size > 10) {
                item {
                    Surface(
                        color = CardWhite,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, BorderLight),
                        modifier = Modifier.fillMaxWidth().clickable(onClick = onSeeAllHistory)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.History, contentDescription = null, tint = c1, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "${s.seeAllHistory} (${history.size})",
                                color = c1,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
// Shared app header — used on EVERY tab so the app feels harmonious (same top bar, same buttons).
// Only the title changes per page (home = "Dr Claude"; other tabs = the page name). The accent
// defaults to the brand green; the dashboard passes the live glucose-status colour instead.
fun AppHeader(
    title: String,
    subtitle: String,
    lang: Lang,
    onToggleLang: () -> Unit,
    // Refresh lives only on Home + advanced History; logout only on Profile. A null callback hides
    // that chip — so the header stays harmonious (same FR toggle everywhere) without redundant icons.
    onRefresh: (() -> Unit)? = null,
    onLogout: (() -> Unit)? = null,
    isLoading: Boolean = false,
    accent: Color = AccentGreen,
    /** Show the running build next to the title. HOME ONLY: it exists so a phone can say which APK
     *  it is running (two identical "Dr Claude" icons can coexist), and once is enough — repeated on
     *  every tab it was just noise on top of the screen's own title. */
    showVersion: Boolean = false,
    onPlace: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(title, color = InkPrimary, fontSize = 22.sp, fontWeight = FontWeight.Black, letterSpacing = (-0.5).sp)
                // THE RUNNING BUILD, ON EVERY SCREEN. The debug build installs as `com.drclaude.debug`
                // under the same "Dr Claude" label as any other build, so a phone carrying an older
                // app shows two identical icons — and with no version anywhere, "is this the new build?"
                // is unanswerable. Small and grey: a fact you can check, not a decoration.
                if (showVersion) {
                    Text(
                        "v${com.drclaude.BuildConfig.VERSION_NAME}",
                        color = InkDim, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
            }
            Text(
                subtitle,
                color = accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onPlace != null) IconChip(onClick = onPlace) {
                Icon(Lucide.MapPin, contentDescription = placeStringsFor(lang).parentRow, tint = InkPrimary, modifier = Modifier.size(18.dp))
            }
            // Refresh FIRST, then the language: one control in one place on every screen.
            if (onRefresh != null) IconChip(onClick = onRefresh) {
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = accent, strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = InkPrimary, modifier = Modifier.size(18.dp))
                }
            }
            IconChip(onClick = onToggleLang) {
                Text(lang.code, color = accent, fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
            }
            if (onLogout != null) IconChip(onClick = onLogout) {
                Icon(Icons.Default.Logout, contentDescription = "Logout", tint = InkMuted, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun IconChip(onClick: () -> Unit, content: @Composable () -> Unit) {
    Surface(
        color = CardWhite,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, BorderLight),
        modifier = Modifier.size(40.dp).clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) { content() }
    }
}

/** Big pulsing red banner: hypo/hyper or a genuinely steep curve — the red flag.
 *  When the alarm is ringing it shows an unmistakable STOP button; tapping anywhere also stops it. */
@Composable
private fun RapidAlertBanner(alert: GlucoseAlert, rescueRecent: Boolean, lang: Lang, onStop: () -> Unit) {
    val s = LocalStrings.current
    val bg = bgStringsFor(lang)
    AnimatedVisibility(
        visible = alert.isUrgent,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically()
    ) {
        val infinite = rememberInfiniteTransition(label = "alert")
        val pulse by infinite.animateFloat(
            initialValue = 0.55f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "pulse"
        )
        val title = when (alert.kind) {
            AlertKind.LOW -> s.alertLow
            AlertKind.HIGH -> s.alertHigh
            AlertKind.LOW_WARN -> bg.alertNearLow
            AlertKind.HIGH_WARN -> bg.alertNearHigh
            AlertKind.RAPID_RISE -> s.alertRapidRise
            AlertKind.RAPID_FALL -> s.alertRapidFall
            else -> ""
        }
        // A clear, kind-specific instruction (replaces the old vague "Vérifie tout de suite").
        // If sugar was just eaten, a LOW says "let it act, recheck" instead of "take sugar now" —
        // matching the server dose guard (sugar_recent) so the banner can't contradict the analysis.
        val sub = when (alert.kind) {
            AlertKind.LOW -> if (rescueRecent) s.alertActLowWait else s.alertActLow
            AlertKind.HIGH -> s.alertActHigh
            AlertKind.LOW_WARN -> bg.alertActNearLow
            AlertKind.HIGH_WARN -> bg.alertActNearHigh
            AlertKind.RAPID_RISE -> s.alertActRise
            AlertKind.RAPID_FALL -> s.alertActFall
            else -> ""
        }
        Surface(
            // An amber "nearly there" zone is steady and orange — it never sounds, so it must not
            // look like the red pulsing emergency either.
            color = if (alert.isWarnZone) GlucoseStatus.WARNING.strong
                    else GlucoseStatus.DANGER.strong.copy(alpha = pulse),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().clickable { onStop() }
        ) {
            Column(
                modifier = Modifier.padding(14.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Filled.Warning, contentDescription = null, tint = OnColor, modifier = Modifier.size(26.dp))
                    Column {
                        Text(
                            "$title  ·  ${alert.value} mg/dL",
                            color = OnColor, fontSize = 16.sp, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp
                        )
                        Text(sub, color = OnColor.copy(alpha = 0.9f), fontSize = 11.sp)
                    }
                }
                if (alert.ringsAlarm) {
                    Surface(
                        color = OnColor,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().clickable { onStop() }
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 11.dp).fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(Icons.Outlined.Stop, contentDescription = null, tint = GlucoseStatus.DANGER.strong, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(s.alertStop, color = GlucoseStatus.DANGER.strong, fontWeight = FontWeight.Black, fontSize = 14.sp, letterSpacing = 1.sp)
                        }
                    }
                }
            }
        }
    }
}

/** Calm, non-alarming heads-up that the curve is heading toward a hypo/hyper soon. SUGGESTION
 *  only (sugar before a hypo / get ready to correct) — distinct from the red alarm banner, and
 *  hidden while a real out-of-range alarm is showing. */
@Composable
private fun PredictiveBanner(p: Prediction?, suppressed: Boolean) {
    val s = LocalStrings.current
    AnimatedVisibility(
        visible = p != null && p.isActionable && !suppressed,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically()
    ) {
        val pr = p ?: return@AnimatedVisibility
        val proj = pr.projected ?: 0
        val text = when (pr.kind) {
            PredictKind.HIGH_SOON -> String.format(s.predictHighSoon, proj, pr.minutes)
            PredictKind.WATCH_FALL -> s.predictWatchFall
            PredictKind.WATCH_RISE -> s.predictWatchRise
            else -> ""
        }
        val danger = pr.kind == PredictKind.WATCH_FALL
        val color = if (danger) GlucoseStatus.DANGER.strong else GlucoseStatus.WARNING.strong
        Surface(
            color = color.copy(alpha = 0.12f),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, color),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(12.dp).fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Filled.Warning, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
                Column {
                    Text(s.predictTitle, color = color, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
                    Text(text, color = InkPrimary, fontSize = 13.sp, lineHeight = 18.sp)
                }
            }
        }
    }
}

/** "You're climbing with no logged meal — log it for a precise dose." A nudge, never a dose.
 *  RED-toned to grab attention (same style as the signal-lost notice) and dismissible with a ✕
 *  (hidden until this rising episode clears and a new one appears). */
@Composable
private fun MealNudgeChip(show: Boolean, onLog: () -> Unit) {
    val s = LocalStrings.current
    var dismissed by remember { mutableStateOf(false) }
    LaunchedEffect(show) { if (!show) dismissed = false } // reset once the rise resolves
    val color = GlucoseStatus.DANGER.strong
    AnimatedVisibility(
        visible = show && !dismissed,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically()
    ) {
        Surface(
            color = color.copy(alpha = 0.12f),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, color),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp).fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Filled.Warning, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
                Text(s.mealNudgeText, color = InkPrimary, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = onLog, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                    Text(s.mealNudgeLog, color = color, fontWeight = FontWeight.Black, fontSize = 11.sp, letterSpacing = 0.5.sp)
                }
                IconButton(onClick = { dismissed = true }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Outlined.Close, contentDescription = "Fermer", tint = color, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun ErrorBanner(error: String?) {
    AnimatedVisibility(
        visible = error != null,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically()
    ) {
        Surface(
            color = GlucoseStatus.DANGER.wash,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, GlucoseStatus.DANGER.strong),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(error.orEmpty(), color = GlucoseStatus.DANGER.strong2, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
        }
    }
}

/** GLOBAL backend-health banner, shown on EVERY tab. If ANY Doctor Claude backend call falls —
 *  history/stats/DB unreachable, or the AI is down / out of credits / rate-limited / bad key — we
 *  say so here instead of failing silently. The glucose feed + alarms are independent (LibreLinkUp-
 *  direct) and keep working, so we reassure that. Clears automatically on the next successful call. */
@Composable
fun ServiceHealthBanner() {
    val s = LocalStrings.current
    val health by ServiceHealth.state.collectAsState()
    val online by NetworkMonitor.online.collectAsState()
    val msg = when {
        // No phone network → the NetworkBanner already explains the root cause (and that glucose is
        // ALSO frozen, unlike the reassurance below). Don't stack a second "service unreachable".
        !online -> null
        !health.reachable -> s.serviceDownReach
        health.ai == ServiceHealth.Ai.OUT_OF_CREDITS -> s.serviceDownCredits
        health.ai == ServiceHealth.Ai.RATE_LIMITED -> s.serviceDownRate
        health.ai == ServiceHealth.Ai.AUTH -> s.serviceDownAuth
        health.ai == ServiceHealth.Ai.DOWN -> s.serviceDownAi
        else -> null
    }
    val severe = !health.reachable // unreachable = red; an AI-only issue (glucose still fine) = amber
    AnimatedVisibility(
        visible = msg != null,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically()
    ) {
        val color = if (severe) GlucoseStatus.DANGER else GlucoseStatus.WARNING
        Surface(
            color = color.wash,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, color.strong),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(Icons.Filled.Warning, contentDescription = null, tint = color.strong, modifier = Modifier.size(18.dp))
                Text(msg.orEmpty(), color = color.strong2, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

/** GLOBAL "audio is playing" bar with a STOP button, shown on EVERY tab while Doctor Claude is
 *  speaking — a spoken answer, a photo-scan comment, an analysis or a replay. Audio can be started
 *  from screens that have no player UI of their own (adding a meal or a dose by voice, scanning a
 *  photo), and the only stop control used to be buried in a dashboard card that is frequently not
 *  displayed, so a reply would play to the end with no way to interrupt it. */
@Composable
fun AudioPlayingBanner(speaking: Boolean, lang: Lang, onStop: () -> Unit) {
    val bg = bgStringsFor(lang)
    AnimatedVisibility(
        visible = speaking,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically()
    ) {
        Surface(
            color = AccentGreen.copy(alpha = 0.10f),
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, AccentGreen),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.AutoMirrored.Outlined.VolumeUp, contentDescription = null, tint = AccentGreen, modifier = Modifier.size(18.dp))
                Text(
                    bg.audioPlaying,
                    color = AccentGreen, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onStop) {
                    Icon(Icons.Filled.Stop, contentDescription = null, tint = AccentGreen, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(bg.audioStop, color = AccentGreen, fontSize = 12.sp, fontWeight = FontWeight.Black)
                }
            }
        }
    }
}

/** GLOBAL "phone is offline" banner, shown on EVERY tab. Doctor Claude is online-only (glucose from
 *  the LibreLinkUp cloud, coach / history / saves from our backend), so with no Wi-Fi or mobile data
 *  we say the app is limited until the connection returns instead of silently freezing on the last
 *  value. Reads the real device connectivity ([NetworkMonitor]); takes priority over the backend
 *  health banner, which suppresses itself while offline (no network is the root cause). */
@Composable
fun NetworkBanner(lang: Lang) {
    val online by NetworkMonitor.online.collectAsState()
    AnimatedVisibility(
        visible = !online,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically()
    ) {
        val color = GlucoseStatus.DANGER
        Surface(
            color = color.wash,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, color.strong),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(Icons.Filled.Warning, contentDescription = null, tint = color.strong, modifier = Modifier.size(18.dp))
                Text(bgStringsFor(lang).networkLost, color = color.strong2, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

/** Compact device status: battery (with charge state) + network. Lets the user know at a glance
 *  whether the PHONE RUNNING the app needs charging / has internet. (The remote sensor phone's
 *  battery isn't available via the LibreLinkUp API; data freshness above is the proxy for that.) */
@Composable
private fun DeviceStatusRow(lastUpdateMs: Long, signalStale: Boolean) {
    val context = LocalContext.current
    val s = LocalStrings.current
    val status = remember(lastUpdateMs) { readDeviceStatus(context) }
    val pct = status.first
    val charging = status.second
    val online = status.third
    val battColor = when {
        pct < 0 -> InkDim
        pct <= 15 -> GlucoseStatus.DANGER.strong
        pct <= 30 -> GlucoseStatus.WARNING.strong
        else -> GlucoseStatus.GOOD.strong
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(8.dp).background(battColor, RoundedCornerShape(4.dp)))
        Text(
            if (pct < 0) "—" else "$pct%" + (if (charging) " · ${s.charging}" else ""),
            color = InkMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.width(8.dp))
        if (signalStale) {
            // No SENSOR signal → the phone-internet "En ligne" dot next to a NO SIGNAL glucose is
            // misleading, so show a red "Pas de signal" instead (the phone may well be online).
            Box(Modifier.size(8.dp).background(GlucoseStatus.DANGER.strong, RoundedCornerShape(4.dp)))
            Text(s.noSignalShort, color = GlucoseStatus.DANGER.strong, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        } else {
            Box(Modifier.size(8.dp).background(if (online) GlucoseStatus.GOOD.strong else GlucoseStatus.DANGER.strong, RoundedCornerShape(4.dp)))
            Text(if (online) s.online else s.offline, color = InkMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
    }
}

private fun readDeviceStatus(context: Context): Triple<Int, Boolean, Boolean> {
    val bm = try { context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) } catch (_: Exception) { null }
    val level = bm?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = bm?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
    val pct = if (level >= 0 && scale > 0) level * 100 / scale else -1
    val st = bm?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
    val charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
    val online = try {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        cm?.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    } catch (_: Exception) { false }
    return Triple(pct, charging, online)
}

@Composable
private fun CurrentReadingCard(reading: GlucoseReading?, lastUpdateMs: Long, now: Long, c1: Color, c2: Color, serverAvg: Int? = null, onClick: () -> Unit = {}, sensorExpired: Boolean = false, expiredTitle: String = "", expiredSub: String = "", bgS: BgStrings = bgStringsFor(Lang.FR), silence: Silence? = null, patientName: String = "") {
    val s = LocalStrings.current
    val ageMs = if (lastUpdateMs > 0) now - lastUpdateMs else -1L
    val staleMin = if (ageMs >= 0) (ageMs / 60000L).toInt() else -1
    // SAME (5-min) freshness window the alarm uses → the number and the alarms agree to the second.
    val stale = ageMs >= 0 && ageMs > GlucoseAlert.FRESHNESS_WINDOW_MS
    // What the stopped card says: an EXPIRED sensor first (the fix is a new sensor), then why nothing arrives when the
    // phone can tell (no internet here, the person's phone gone, or LibreLink quiet on it), else the general words.
    val name = patientName.trim()
    val (stopTitle, stopSub) = when {
        sensorExpired && expiredTitle.isNotBlank() -> expiredTitle to expiredSub.ifBlank { s.noSignalSub }
        silence is Silence.HereOffline -> bgS.offlineTitle to bgS.silenceHereOffline
        silence is Silence.PhoneGone && name.isNotEmpty() ->
            bgS.offlineTitle to bgS.silencePhoneGone.format(name, sinceLabel(silence.sinceMs, now))
        silence is Silence.PhoneOnline && name.isNotEmpty() -> s.noSignal to bgS.silencePhoneOnline.format(name)
        silence is Silence.OwnOnline -> s.noSignal to bgS.silenceOwnOnline
        else -> s.noSignal to s.noSignalSub
    }
    val bigTitle = stopTitle == s.noSignal
    Surface(
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth().clickable { onClick() },
        color = Color.Transparent
    ) {
        Column(
            modifier = Modifier
                .background(
                    // Strong-red gradient when stale so NO SIGNAL reads as a clear danger/stop state
                    // (don't dose — fingerstick); the live status gradient only when it's trustworthy.
                    // NO SIGNAL uses the SAME red as a hyper glucose card (DANGER).
                    if (stale) Brush.verticalGradient(listOf(GlucoseStatus.DANGER.strong, GlucoseStatus.DANGER.strong2))
                    else Brush.verticalGradient(listOf(c1, c2)),
                    RoundedCornerShape(24.dp)
                )
                .padding(28.dp)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (stale) {
                // SIGNAL LOST — never show the (possibly hours-old) number: a stale value read as live
                // can lead to an insulin dose during a real hypo. Show an unmistakable NO SIGNAL and tell
                // the user to confirm with a fingerstick before doing anything.
                Icon(Icons.Filled.Warning, contentDescription = null, tint = OnColor, modifier = Modifier.size(34.dp))
                Spacer(Modifier.height(10.dp))
                Text(
                    stopTitle,
                    color = OnColor,
                    fontSize = if (bigTitle) 40.sp else 30.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.sp,
                    lineHeight = if (bigTitle) 44.sp else 36.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    stopSub,
                    color = OnColor.copy(alpha = 0.95f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 18.sp,
                    textAlign = TextAlign.Center
                )
                if (staleMin >= 0) {
                    Spacer(Modifier.height(14.dp))
                    Surface(color = OnColor.copy(alpha = 0.20f), shape = RoundedCornerShape(8.dp)) {
                        Text(
                            "⚠ ${s.signalLost} $staleMin min",
                            color = OnColor, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            } else {
                Text(s.current, color = OnColor.copy(alpha = 0.85f), fontSize = 11.sp, letterSpacing = 3.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (reading != null) reading.valueMgDl.toString() else "--",
                        color = OnColor,
                        fontSize = 80.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = (-3).sp
                    )
                    if (reading != null) {
                        Text(
                            reading.trend.arrow,
                            color = OnColor,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(bottom = 20.dp)
                        )
                    }
                }
                Text("mg/dL", color = OnColor.copy(alpha = 0.9f), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                if (serverAvg != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${s.average} 24 H · $serverAvg mg/dL",
                        color = OnColor.copy(alpha = 0.85f), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp
                    )
                }
                if (reading != null) {
                    Spacer(Modifier.height(12.dp))
                    Surface(color = OnColor.copy(alpha = 0.18f), shape = RoundedCornerShape(20.dp)) {
                        Text(
                            statusTrendLabel(reading.valueMgDl, reading.trend, s, bgS),
                            color = OnColor,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }
                if (lastUpdateMs > 0) {
                    Spacer(Modifier.height(10.dp))
                    val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(lastUpdateMs))
                    Text("${s.updated} $time", color = OnColor.copy(alpha = 0.75f), fontSize = 9.sp, letterSpacing = 1.5.sp)
                }
            }
        }
    }
}

/** Hours and minutes the same day; with the day and month before that. */
private fun sinceLabel(atMs: Long, now: Long): String {
    val day = SimpleDateFormat("yyyyMMdd", Locale.getDefault())
    val sameDay = day.format(Date(atMs)) == day.format(Date(now))
    return SimpleDateFormat(if (sameDay) "HH:mm" else "dd/MM HH:mm", Locale.getDefault()).format(Date(atMs))
}

/** Same-size stand-in shown in the graph's place during signal loss, so the curve doesn't just
 *  vanish (which collapsed the layout and read as "the graph is broken / empty"). */
@Composable
private fun StaleChartCard() {
    val s = LocalStrings.current
    Surface(
        color = SignalLostTop.copy(alpha = 0.08f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, SignalLostTop.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth().height(210.dp)
    ) {
        Column(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = SignalLostTop, modifier = Modifier.size(28.dp))
            Spacer(Modifier.height(8.dp))
            Text(s.graphHidden, color = InkMuted, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp))
        }
    }
}

@Composable
private fun ChartCard(
    history: List<GlucoseReading>,
    line: Color,
    onClick: () -> Unit = {},
    events: List<GraphEvent> = emptyList(),
    onEventClick: (GraphEvent) -> Unit = {},
) {
    val s = LocalStrings.current
    Surface(
        color = CardWhite,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, BorderLight),
        // No card-wide clickable: it swallowed taps aimed at a marker. The graph itself decides —
        // a marker opens its record, anywhere else opens the history.
        modifier = Modifier.fillMaxWidth().height(210.dp)
    ) {
        Box(modifier = Modifier.fillMaxSize().padding(10.dp)) {
            if (history.size < 2) {
                Box(Modifier.fillMaxSize().clickable { onClick() }, contentAlignment = Alignment.Center) {
                    Text(s.waiting, color = InkDim, fontSize = 12.sp)
                }
            } else {
                GlucoseGraph(
                    history, Modifier.fillMaxSize(), line, events,
                    onBackgroundClick = onClick, onEventClick = onEventClick,
                )
            }
        }
    }
}

// (The compact GlucoseChart was replaced by the shared axed GlucoseGraph in ui/GlucoseGraph.kt.)

/** Time-in-range bar: one horizontal bar split into 3 proportional segments summing to 100% —
 *  % BAS (red) | CIBLE (green) | % HAUT (red), left to right. Both out-of-range bands are red
 *  (matching the value-colour zones: >180 reads red, not orange). Replaces the 4 stat boxes. */
// % time-in-range bar (low | target | high) + legend. NO title here, so it can sit under any chart.
// Shared by the dashboard's former homepage bar AND the History › Général tab (under its chart).
@Composable
internal fun TimeInRangeBar(low: Int?, target: Int?, high: Int?) {
    val s = LocalStrings.current
    val red = GlucoseStatus.DANGER.strong
    val green = GlucoseStatus.GOOD.strong
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (target == null) {
            // Server 24h stats still loading.
            Box(
                Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp)).background(BorderLight),
                contentAlignment = Alignment.Center
            ) { Text("…", color = InkDim, fontSize = 13.sp) }
        } else {
            val lo = (low ?: 0).coerceAtLeast(0)
            val hi = (high ?: 0).coerceAtLeast(0)
            val tg = target.coerceAtLeast(0)
            Row(modifier = Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp))) {
                if (lo > 0) Box(Modifier.weight(lo.toFloat()).fillMaxHeight().background(red))
                if (tg > 0) Box(Modifier.weight(tg.toFloat()).fillMaxHeight().background(green))
                if (hi > 0) Box(Modifier.weight(hi.toFloat()).fillMaxHeight().background(red))
                if (lo + tg + hi == 0) Box(Modifier.weight(1f).fillMaxHeight().background(BorderLight))
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TirLegend(s.statLow, lo, red)
                TirLegend(s.target, tg, green)
                TirLegend(s.statHigh, hi, red)
            }
        }
    }
}

@Composable
private fun TirLegend(label: String, pct: Int, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(color))
            Text(label, color = InkDim, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
        }
        Text("$pct%", color = color, fontSize = 16.sp, fontWeight = FontWeight.Black)
    }
}

/**
 * What the analysis expects next, and the one-tap answers that keep the insulin record true. A dose
 * computed with nothing logged is a guess: the record only stays right if answering costs a single
 * tap, at the moment the dose is on screen.
 */
@Composable
private fun DecisionBlock(
    d: AnalysisService.Decision,
    lang: Lang,
    accent: Color,
    onDoseDone: (Double, Long?) -> Unit,
    onDoseNotDone: () -> Unit,
    onNoRecentInsulin: () -> Unit,
) {
    val es = lang == Lang.ES
    var otherDose by remember(d) { mutableStateOf(false) }
    // One tap, one record: a second tap while the network answers would log the dose twice. It frees
    // itself so a failed write can be tried again.
    var tapped by remember(d) { mutableStateOf(false) }
    LaunchedEffect(tapped) {
        if (tapped) { delay(8000); tapped = false }
    }
    fun once(action: () -> Unit): () -> Unit = { if (!tapped) { tapped = true; action() } }
    d.anticipation?.let {
        Spacer(Modifier.height(8.dp))
        Text(
            (if (es) "A prever : " else "À prévoir : ") + it,
            color = InkPrimary, fontSize = 13.sp, lineHeight = 18.sp,
        )
    }
    if (d.forecast.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            d.forecast.forEach { p ->
                Surface(
                    color = accent.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                        Text(
                            when {
                                p.minutes >= 60 && es -> "EN 1 H"
                                p.minutes >= 60 -> "DANS 1 H"
                                es -> "EN ${p.minutes} MIN"
                                else -> "DANS ${p.minutes} MIN"
                            },
                            color = InkDim, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                        )
                        Text("~${p.mgdl}", color = InkPrimary, fontSize = 16.sp, fontWeight = FontWeight.Black)
                        Text("${p.low} – ${p.high}", color = InkMuted, fontSize = 11.sp)
                    }
                }
            }
        }
        d.forecastNote?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, color = InkMuted, fontSize = 11.sp, lineHeight = 15.sp)
        }
    }
    val pendingUnits = d.pendingUnits
    val pendingAt = d.pendingAtMs
    // The earlier dose comes first: until it is answered, the insulin on board is a guess. Not during a
    // low or a lost signal, and not while the dose on screen is still that same dose.
    val asking = pendingUnits != null && pendingAt != null && d.kind in listOf("ask_done", "hold", "fine", "dose_later")
    if (asking && d.kind != "ask_done") {
        Spacer(Modifier.height(8.dp))
        val at = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(pendingAt!!))
        val u = pendingUnits.toString().removeSuffix(".0").replace(".", ",")
        Text(
            if (es) "Las $u u propuestas a las $at: ¿se pusieron?" else "Les $u u proposées à $at : faites ?",
            color = InkPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold,
        )
    }
    when {
        // In two parts, what was done is a part: it asks how much instead of recording the whole.
        asking && d.pendingSplit -> AnswerRow(
            first = (if (es) "HECHA UNA PARTE" else "FAIT EN PARTIE") to { otherDose = true },
            second = (if (es) "NO" else "PAS FAIT") to once(onDoseNotDone),
            third = null,
            accent = accent,
        )
        asking -> AnswerRow(
            first = (if (es) "HECHO" else "FAIT") to once { onDoseDone(pendingUnits!!, pendingAt) },
            second = (if (es) "NO" else "PAS FAIT") to once(onDoseNotDone),
            third = (if (es) "OTRA DOSIS" else "AUTRE DOSE") to { otherDose = true },
            accent = accent,
        )
        // In two parts: what was done is a part, so it asks how much instead of recording the whole.
        d.kind == "dose" && d.split -> AnswerRow(
            first = (if (es) "HECHA UNA PARTE" else "FAIT EN PARTIE") to { otherDose = true },
            second = (if (es) "NO" else "PAS FAIT") to once(onDoseNotDone),
            third = null,
            accent = accent,
        )
        d.kind == "dose" -> AnswerRow(
            first = (if (es) "HECHO" else "FAIT") to once { onDoseDone(d.units, null) },
            second = (if (es) "NO" else "PAS FAIT") to once(onDoseNotDone),
            third = (if (es) "OTRA DOSIS" else "AUTRE DOSE") to { otherDose = true },
            accent = accent,
        )
        d.kind == "dose_if" -> AnswerRow(
            first = (if (es) "NADA EN 3 H" else "RIEN DEPUIS 3 H") to once(onNoRecentInsulin),
            second = (if (es) "YA PUESTA" else "DÉJÀ FAITE") to { otherDose = true },
            third = null,
            accent = accent,
        )
    }
    if (otherDose) {
        OtherDoseDialog(
            lang = lang,
            // In two parts, what was done is a part: nothing prefilled to confirm by mistake.
            start = if (d.split || d.pendingSplit) 0.0 else pendingUnits ?: d.units,
            accent = accent,
            onDismiss = { otherDose = false },
            onSave = { units, ts -> otherDose = false; once { onDoseDone(units, ts) }() },
        )
    }
}

@Composable
private fun AnswerRow(
    first: Pair<String, () -> Unit>,
    second: Pair<String, () -> Unit>,
    third: Pair<String, () -> Unit>?,
    accent: Color,
) {
    Spacer(Modifier.height(10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Button(
            onClick = first.second,
            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = OnColor),
            shape = RoundedCornerShape(10.dp),
            contentPadding = PaddingValues(horizontal = 6.dp),
            modifier = Modifier.weight(1f).height(40.dp),
        ) { Text(first.first, fontSize = 11.sp, fontWeight = FontWeight.Black, maxLines = 1) }
        listOfNotNull(second, third).forEach { (label, action) ->
            OutlinedButton(
                onClick = action,
                border = BorderStroke(1.dp, accent),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 6.dp),
                modifier = Modifier.weight(1f).height(40.dp),
            ) { Text(label, color = accent, fontSize = 11.sp, fontWeight = FontWeight.Black, maxLines = 1) }
        }
    }
}

/** The dose really done, and when. Prefilled with the figure on screen, because that is usually it. */
@Composable
private fun OtherDoseDialog(
    lang: Lang,
    start: Double,
    accent: Color,
    onDismiss: () -> Unit,
    onSave: (Double, Long?) -> Unit,
) {
    val es = lang == Lang.ES
    var text by remember { mutableStateOf(if (start > 0) start.toString().removeSuffix(".0") else "") }
    var minutesAgo by remember { mutableStateOf(0) }
    val units = text.replace(",", ".").toDoubleOrNull()
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(18.dp), color = CardWhite) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    if (es) "DOSIS PUESTA" else "DOSE FAITE",
                    color = accent, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp,
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(5) },
                    label = { Text(if (es) "Unidades" else "Unités") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal,
                    ),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(0, 30, 60, 120, 180).forEach { m ->
                        val on = minutesAgo == m
                        Surface(
                            color = if (on) accent else Color.Transparent,
                            border = BorderStroke(1.dp, accent),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(1f).clickable { minutesAgo = m },
                        ) {
                            Text(
                                when {
                                    m == 0 -> if (es) "Ahora" else "Là"
                                    m < 60 -> "-$m'"
                                    else -> "-${m / 60} h"
                                },
                                color = if (on) OnColor else accent, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = onDismiss) { Text(if (es) "ANULAR" else "ANNULER", color = InkMuted) }
                    Button(
                        enabled = units != null && units > 0 && units <= 50,
                        onClick = {
                            val u = units ?: return@Button
                            onSave(u, if (minutesAgo == 0) null else System.currentTimeMillis() - minutesAgo * 60_000L)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = OnColor),
                    ) { Text(if (es) "GUARDAR" else "ENREGISTRER", fontWeight = FontWeight.Black) }
                }
            }
        }
    }
}

// Une analyse n'est lue à voix haute et affichée que tant qu'elle reflète la glycémie récente.
// Passé ce délai, la glycémie a bougé : on retire le bilan périmé et on invite à en refaire un.
private const val ANALYSIS_TTL_MS = 20 * 60_000L

@Composable
private fun AnalysisCard(
    patientName: String = "",
    aiText: String,
    aiAt: Long = 0L,
    now: Long = 0L,
    lang: Lang = Lang.FR,
    aiLoading: Boolean,
    decision: AnalysisService.Decision? = null,
    onDoseDone: (Double, Long?) -> Unit = { _, _ -> },
    onDoseNotDone: () -> Unit = {},
    onNoRecentInsulin: () -> Unit = {},
    enabled: Boolean,
    accent: Color,
    isRecording: Boolean,
    onAnalyze: () -> Unit,
    onMicClick: () -> Unit,
    onOpenHistory: () -> Unit = {},
    onReplayVoice: () -> Unit = {},
    onStopVoice: () -> Unit = {},
    isSpeaking: Boolean = false
) {
    val s = LocalStrings.current
    // L'analyse est-elle trop vieille (>20 min) pour rester à l'écran ? `now` tique toutes les 30 s,
    // donc la carte bascule toute seule vers l'invite « refaire une analyse » sans nouvelle lecture.
    val expired = aiAt > 0L && now > 0L && now - aiAt > ANALYSIS_TTL_MS
    // v3.6 — CARTE COMPACTE : l'ACTION + UNE phrase, c'est tout ; le rapport entier (chiffres,
    // « pris en compte », notes sport/météo) vit derrière « Voir plus », dans un modal. Dérivé du
    // texte plutôt que de champs séparés pour marcher aussi avec l'analyse en cache au démarrage,
    // la langue préchargée et les anciens serveurs — le libellé « Action : » est écrit par le code
    // serveur (jamais par le modèle), c'est un ancrage sûr. Sans action détectée (vieux format,
    // message d'erreur), la carte retombe sur le texte entier.
    val paras = remember(aiText) { aiText.split("\n\n").map { it.trim() }.filter { it.isNotEmpty() } }
    val actionPara = paras.firstOrNull { it.startsWith("Action :") || it.startsWith("Acción :") }
    val actionText = actionPara?.substringAfter(":")?.trim().orEmpty()
    val statsLead = paras.firstOrNull()?.let { it.startsWith("Aujourd'hui (") || it.startsWith("Hoy (") } == true
    val summaryText = (if (statsLead) paras.getOrNull(1) else paras.firstOrNull())
        ?.takeIf { it != actionPara }.orEmpty()
    val compact = actionText.isNotBlank()
    // A warning never hides behind "Voir plus": a dose that could not be recorded has to be read.
    val warnings = remember(aiText) { paras.filter { it.startsWith("⚠️") } }
    var showFull by remember(aiText) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // PARLER (voix/micro) + ANALYSE côte à côte sur une seule ligne.
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = onMicClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isRecording) GlucoseStatus.DANGER.strong else accent,
                    contentColor = OnColor
                ),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 10.dp),
                modifier = Modifier.weight(1f).height(54.dp)
            ) {
                Icon(
                    if (isRecording) Icons.Outlined.Stop else Icons.Outlined.Mic,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(if (isRecording) s.listening else s.talkButton, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp, maxLines = 1)
            }
            Button(
                onClick = onAnalyze,
                enabled = enabled && !aiLoading,
                // Outlined, NO fill — just a status-coloured border + text (red when high/low, green in
                // range, orange near the edges; it follows the glucose), keeping that colour while
                // analysing too. The interior stays empty/transparent.
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.Transparent,
                    contentColor = accent,
                    disabledContainerColor = Color.Transparent,
                    disabledContentColor = accent
                ),
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                border = BorderStroke(1.dp, accent),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 10.dp),
                modifier = Modifier.weight(1f).height(54.dp)
            ) {
                if (aiLoading) CircularProgressIndicator(modifier = Modifier.size(18.dp), color = accent, strokeWidth = 2.dp)
                else Text(s.analyze, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp, maxLines = 1)
            }
        }
        if (aiText.isNotEmpty() && !expired) {
            Surface(
                color = CardWhite,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
                // Tap the report to open the full history; the speaker icon reads it aloud (tap again to stop).
                modifier = Modifier.fillMaxWidth().clickable { onOpenHistory() }
            ) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // NAME the person this analysis is about. One account can follow several
                        // people, and a spoken hypo analysis that reaches the wrong person — or is read
                        // while the other person's record is open — invites acting on the wrong body.
                        // The title carries the name whenever there is one to carry.
                        Text(
                            if (patientName.isNotBlank()) "${s.assistantTitle} · ${patientName.uppercase()}" else s.assistantTitle,
                            color = accent, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp
                        )
                        if (aiAt > 0L) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(aiAt)),
                                color = InkDim, fontSize = 10.sp
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        // Replay this analysis out loud — reuses the cached audio, no recompute.
                        IconButton(onClick = { if (isSpeaking) onStopVoice() else onReplayVoice() }, modifier = Modifier.size(30.dp)) {
                            Icon(
                                if (isSpeaking) Icons.Filled.Stop else Icons.AutoMirrored.Outlined.VolumeUp,
                                contentDescription = if (isSpeaking) s.stopVoice else s.replayVoice,
                                tint = accent, modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    if (compact) {
                        // L'action d'abord, en gras — c'est LA chose à lire.
                        Text(actionText, color = InkPrimary, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold)
                        if (decision != null) DecisionBlock(decision, lang, accent, onDoseDone, onDoseNotDone, onNoRecentInsulin)
                        warnings.forEach { w ->
                            Spacer(Modifier.height(6.dp))
                            Text(w, color = GlucoseStatus.DANGER.strong, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold)
                        }
                        if (summaryText.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(summaryText, color = InkMuted, fontSize = 13.sp, lineHeight = 18.sp)
                        }
                        TextButton(
                            onClick = { showFull = true },
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Text(
                                if (lang == Lang.ES) "VER MÁS" else "VOIR PLUS",
                                color = accent, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp
                            )
                        }
                    } else {
                        Text(aiText, color = InkPrimary, fontSize = 15.sp, lineHeight = 22.sp)
                        Spacer(Modifier.height(10.dp))
                    }
                    DoseDisclaimer()
                }
            }
            // Le modal « Voir plus » : l'analyse complète, scrollable, avec l'heure du bilan.
            if (showFull) {
                Dialog(onDismissRequest = { showFull = false }) {
                    Surface(shape = RoundedCornerShape(18.dp), color = CardWhite) {
                        Column(Modifier.padding(18.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    if (lang == Lang.ES) "ANÁLISIS COMPLETO" else "ANALYSE COMPLÈTE",
                                    color = accent, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp
                                )
                                if (aiAt > 0L) {
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(aiAt)),
                                        color = InkDim, fontSize = 10.sp
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                                IconButton(onClick = { showFull = false }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Outlined.Close, contentDescription = null, tint = InkMuted, modifier = Modifier.size(18.dp))
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                                Text(aiText, color = InkPrimary, fontSize = 14.sp, lineHeight = 21.sp)
                            }
                            Spacer(Modifier.height(10.dp))
                            DoseDisclaimer()
                        }
                    }
                }
            }
        } else if (expired) {
            // Analyse périmée (>20 min) : la glycémie a bougé, on ne montre plus le vieux bilan mais une
            // invite visuelle, claire et tappable — toute la carte relance une analyse fraîche.
            val bg = bgStringsFor(lang)
            val staleTime = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(aiAt))
            Surface(
                color = accent.copy(alpha = 0.07f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth().clickable(enabled = enabled && !aiLoading) { onAnalyze() }
            ) {
                Row(
                    modifier = Modifier.padding(16.dp).fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier.size(42.dp).clip(CircleShape).background(accent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (aiLoading) CircularProgressIndicator(modifier = Modifier.size(22.dp), color = accent, strokeWidth = 2.dp)
                        else Icon(Icons.Outlined.Autorenew, contentDescription = null, tint = accent, modifier = Modifier.size(24.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(bg.analysisStaleTitle, color = accent, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
                        Spacer(Modifier.height(4.dp))
                        Text(String.format(bg.analysisStaleBody, staleTime), color = InkMuted, fontSize = 13.sp, lineHeight = 18.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun HistoryRow(reading: GlucoseReading) {
    val time = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(reading.timestampMs))
    val color = colorFor(reading.valueMgDl)
    Surface(
        color = CardWhite,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, BorderLight),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(time, color = InkMuted, fontSize = 13.sp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(reading.trend.arrow, color = InkMuted, fontSize = 14.sp)
                Text(reading.valueMgDl.toString(), color = color, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text("mg/dL", color = InkDim, fontSize = 10.sp)
            }
        }
    }
}

/** Étiquette de plage : BAS / DANS LA CIBLE / ÉLEVÉ. */
private fun rangeLabelOf(value: Int, s: Strings, bg: BgStrings): String = when {
    // The SAME five zones as the alarm and the colours (ALARM_* in data/GlucoseAlert.kt). Reading
    // "DANS LA CIBLE" on an orange screen under a "PRESQUE HAUT" banner is the kind of small
    // contradiction that makes the whole reading untrustworthy.
    value > GlucoseAlert.ALARM_HIGH -> s.statusHigh
    value > GlucoseAlert.ALARM_HIGH_WARN -> bg.alertNearHigh
    value < GlucoseAlert.ALARM_LOW -> s.statusLow
    value < GlucoseAlert.ALARM_LOW_WARN -> bg.alertNearLow
    else -> s.statusInRange
}

/** Status + trend for the live pill. A FLAT trend while OUT of range is "stuck high / stuck low",
 *  NOT a reassuring "Stable": a high that isn't moving is high AND not coming down. "Stable" is kept
 *  only when actually in range; an unknown trend (no arrow) shows no word at all. */
private fun statusTrendLabel(value: Int, trend: Trend, s: Strings, bg: BgStrings): String {
    val range = rangeLabelOf(value, s, bg)
    val word = when (trend) {
        Trend.UNKNOWN -> ""
        Trend.STABLE -> when {
            value > GlucoseAlert.ALARM_HIGH -> s.trendStuckHigh
            value < GlucoseAlert.ALARM_LOW -> s.trendStuckLow
            else -> s.trendStable
        }
        else -> s.trend(trend)
    }
    return if (word.isBlank()) range else "$range  ·  $word"
}

// Same five zones as statusOf() — delegate so the two never drift apart.
fun colorFor(value: Int): Color = when (statusOf(value)) {
    GlucoseStatus.DANGER -> GlucoseStatus.DANGER.strong2
    GlucoseStatus.WARNING -> GlucoseStatus.WARNING.strong
    GlucoseStatus.GOOD -> GlucoseStatus.GOOD.strong
}
