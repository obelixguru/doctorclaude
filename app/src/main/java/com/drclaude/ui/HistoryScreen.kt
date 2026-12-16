package com.drclaude.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import com.drclaude.ai.AnalysisService
import com.drclaude.data.AuditDose
import com.drclaude.data.AuditFood
import com.drclaude.data.FortnightAuditor
import com.drclaude.data.GlucoseAlert
import com.drclaude.data.GlucoseReading
import com.drclaude.data.cleanGlucoseSeries
import com.drclaude.data.isBasalInsulin
import com.drclaude.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The HISTORIQUE list renders this many readings at a time; scrolling to the bottom loads another page. */
private const val HISTORY_PAGE = 100

/** A "day" restarts at 08:00 local (a usual wake time) instead of midnight, so a day's stats
 *  include the night that FOLLOWS it (where the evening dose/basal plays out) — and they match the
 *  coach's "today/yesterday". We bucket a reading by shifting its time back this many ms before
 *  taking the calendar date: 00:00–08:00 then falls onto the PREVIOUS day. Flip to 0 for midnight. */
private const val DAY_START_HOUR = 8
private const val DAY_SHIFT_MS = DAY_START_HOUR * 3_600_000L

/** Full history, split into 3 TABS — GÉNÉRAL (graph + day filters + the 4 stat boxes) | HISTORIQUE
 *  (the readings list) | ANALYSES. Top bar mirrors the dashboard (back · language · refresh). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    history: List<GlucoseReading>,
    patientId: String?,
    ai: AnalysisService,
    lang: Lang,
    // Live-feed freshness from the dashboard's state (= the live reading's time). History must judge
    // "signal lost" from the SAME source as home so the two always agree.
    lastUpdateMs: Long = 0L,
    onToggleLang: () -> Unit,
    onBack: () -> Unit,
    initialTab: Int = 0,
    /** Tapping a marker on the curve opens THAT meal / dose, exactly as on the home graph. */
    onEventClick: (GraphEvent) -> Unit = {},
    /** The running challenge (start, and its number from 1), when this person has one: the
     *  fortnight audit then covers it. Null: the last 14 days. */
    challengeStartMs: Long? = null,
    challengeNumber: Int? = null,
) {
    val s = LocalStrings.current
    val keyFmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()) }
    val chipFmt = remember { SimpleDateFormat("dd/MM", Locale.getDefault()) }

    // KEYED ON patientId — everything fetched here belongs to ONE person and must go when the person
    // does. Home already does this (see MainActivity); this screen did not, and it is the screen
    // that shows a WEEK. Unkeyed, the
    // stored series survived the switch, and `if (isNotEmpty())` below then refused to replace it
    // whenever the new patient's fetch came back empty — so the previous person's readings stayed,
    // merged with the new person's live feed into one curve, and the time-in-range under a name was
    // computed over two people at once. Keyed, the switch empties the screen and the honest "waiting"
    // shows until this patient's own data lands.
    var serverReadings by remember(patientId) { mutableStateOf<List<GlucoseReading>>(emptyList()) }
    var analyses by remember(patientId) { mutableStateOf<List<AnalysisService.PastAnalysis>>(emptyList()) }
    var events by remember(patientId) { mutableStateOf<List<GraphEvent>>(emptyList()) }
    var doses by remember(patientId) { mutableStateOf<List<AnalysisService.InsulinDose>>(emptyList()) }
    var meals by remember(patientId) { mutableStateOf<List<AnalysisService.RecentMeal>>(emptyList()) }
    var refreshKey by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    LaunchedEffect(patientId, refreshKey, lang) {
        loading = true
        val r = ai.history(patientId, 14, lang.code.lowercase(), analyses = true)
        // Still guarded, but now it can only ever hold THIS patient's own earlier answer: a flaky
        // refresh must not blank a good curve, while a patient switch always starts from empty.
        if (r.readings.isNotEmpty()) serverReadings = r.readings
        analyses = r.analyses
        events = buildGraphEvents(r.insulin, r.meals)
        if (!r.failed) { doses = r.insulin; meals = r.meals }
        loading = false
    }
    // MERGE the server's stored history WITH the live in-memory readings, then clean (dedupe to 5 min,
    // drop future/ancient). The server copy spans more days but can lag HOURS behind the live feed —
    // using it alone made the advanced graph stop ~4 h ago while the home (which includes live) was
    // current. Merging makes the advanced view reach the present too. Keep a 14-DAY window here (the
    // home graph keeps the 26 h default) so the day chips/graph show every stored day, not just
    // today + yesterday — the server returns up to 14 days via ai.history(patientId, 14).
    val allData = cleanGlucoseSeries(serverReadings + history, 14L * 24 * 60 * 60 * 1000)

    // THE FORTNIGHT AUDIT (ANALYSES tab): the running challenge once it has five days, else the last
    // 14 days. Computed here from the rows already loaded — no extra request, no model.
    val auditText = remember(lang) { AuditText(lang == Lang.ES) }
    val auditDayFmt = remember { SimpleDateFormat("dd/MM", Locale.getDefault()) }
    val auditWindow = remember(challengeStartMs, challengeNumber, serverReadings, auditText) {
        val nowMs = System.currentTimeMillis()
        val dayMs = 24 * 3_600_000L
        if (challengeStartMs != null && challengeNumber != null && nowMs - challengeStartMs >= 5 * dayMs) {
            Triple(challengeStartMs, nowMs, auditText.windowChallenge(challengeNumber, auditDayFmt.format(Date(challengeStartMs))))
        } else Triple(nowMs - 14 * dayMs, nowMs, auditText.windowRolling(14))
    }
    val audit = remember(serverReadings, doses, meals, auditWindow) {
        if (serverReadings.isEmpty()) null else {
            // The server lists at most 200 doses and 100 meals: a full list may have lost its oldest
            // days, and a meal whose dose fell off the list would read as "no insulin".
            val from = maxOf(
                auditWindow.first,
                if (doses.size >= 200) doses.minOf { it.ts } else Long.MIN_VALUE,
                if (meals.size >= 100) meals.minOf { it.ts } else Long.MIN_VALUE,
            )
            val nowMs = auditWindow.second
            FortnightAuditor.audit(
                readings = cleanGlucoseSeries(serverReadings + history, 15L * 24 * 3_600_000L),
                doses = doses.map { AuditDose(it.ts, it.units, it.kind == "basal" || isBasalInsulin(it.name)) },
                food = meals.filter { !it.planned || it.ts <= nowMs }.filter { it.ts >= from }.map { AuditFood(it.ts, it.carbsG) },
                fromMs = auditWindow.first,
                toMs = nowMs,
            )
        }
    }

    // Signal-loss state must match the HOME screen exactly, so it's driven by the SAME live-feed
    // freshness (lastUpdateMs = the live reading's time), NOT the stored server history — the server
    // history can lag far behind while the live feed is fresh, which made history wrongly show
    // "no signal" while home showed a fresh value. Ticking clock so it flips on its own.
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(30_000) } }
    val signalStale = lastUpdateMs > 0L && now - lastUpdateMs > GlucoseAlert.FRESHNESS_WINDOW_MS
    val staleMin = if (lastUpdateMs > 0L) ((now - lastUpdateMs) / 60000L).toInt() else -1

    // Day key = the calendar date AFTER shifting back to the 08:00 boundary (see DAY_SHIFT_MS).
    val dayKey = { ms: Long -> keyFmt.format(Date(ms - DAY_SHIFT_MS)) }
    val days = remember(allData) {
        allData.map { dayKey(it.timestampMs) }.distinct().sortedDescending()
    }
    var selected by remember { mutableStateOf<String?>(null) } // null = all

    val shown = remember(allData, selected) {
        (if (selected == null) allData else allData.filter { dayKey(it.timestampMs) == selected })
            .sortedByDescending { it.timestampMs }
    }

    var tab by remember { mutableStateOf(initialTab) } // 0 = Général (graph/stats), 1 = Historique (list), 2 = Analyses

    Column(modifier = Modifier.fillMaxSize().background(LightBg)) {
        // Top bar: back · title · language · refresh (mirrors the dashboard).
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HistIconBtn(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = s.back, tint = InkPrimary, modifier = Modifier.size(20.dp))
            }
            Text(
                s.historyScreenTitle, color = InkPrimary, fontSize = 20.sp, fontWeight = FontWeight.Black,
                letterSpacing = 1.sp, modifier = Modifier.weight(1f)
            )
            HistIconBtn(onClick = onToggleLang) {
                Text(lang.code, color = GlucoseStatus.GOOD.strong, fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
            }
            HistIconBtn(onClick = { if (!loading) refreshKey++ }) {
                if (loading) CircularProgressIndicator(modifier = Modifier.size(16.dp), color = GlucoseStatus.GOOD.strong, strokeWidth = 2.dp)
                else Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = InkPrimary, modifier = Modifier.size(18.dp))
            }
        }

        // Tabs: GÉNÉRAL | HISTORIQUE | ANALYSES (injections live on the Insulin page)
        val tabs = listOf(s.generalTab, s.historyScreenTitle, s.pastAnalyses)
        TabRow(selectedTabIndex = tab, containerColor = LightBg, contentColor = GlucoseStatus.GOOD.strong) {
            tabs.forEachIndexed { i, label ->
                Tab(
                    selected = tab == i,
                    onClick = { tab = i },
                    text = { Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp) }
                )
            }
        }

        // Red NO SIGNAL strip across every tab while the live signal is lost.
        if (signalStale) HistorySignalLostBanner(staleMin, s)
        when (tab) {
            // GÉNÉRAL : fixed 24 h stat boxes + TIR bar, plus a graph (last 7 days) carrying its OWN
            // day filter — the chips inside the graph card scope the GRAPH ONLY; the boxes/bar stay
            // on the last 24 h. The HISTORIQUE tab keeps its separate day filter for the list.
            0 -> GeneralTab(allData, keyFmt, chipFmt, s, signalStale, events, now, onEventClick)
            // HISTORIQUE : day filters (same as GÉNÉRAL) + the readings list, WINDOWED to 100 rows at a
            // time. Scrolling near the bottom auto-loads the next 100 older readings, so we never render
            // thousands at once and older data only loads on demand.
            1 -> {
                val listState = rememberLazyListState()
                var visibleCount by remember(shown) { mutableStateOf(HISTORY_PAGE) }
                LaunchedEffect(listState, shown) {
                    snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
                        .collect { last ->
                            if (last >= visibleCount - 5 && visibleCount < shown.size)
                                visibleCount = (visibleCount + HISTORY_PAGE).coerceAtMost(shown.size)
                        }
                }
                Column(Modifier.fillMaxSize()) {
                    DayFilterRow(days, selected, { selected = it }, chipFmt, keyFmt, s)
                    if (shown.isEmpty()) HistEmpty(s.waiting)
                    else LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(vertical = 12.dp)
                    ) {
                        items(shown.take(visibleCount), key = { it.timestampMs }) { r -> HistoryRow(r) }
                        if (visibleCount < shown.size) {
                            item {
                                Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(Modifier.size(20.dp), color = GlucoseStatus.GOOD.strong, strokeWidth = 2.dp)
                                }
                            }
                        }
                    }
                }
            }
            // ANALYSES : past AI reports, split in two. The written reports and the ones Doctor
            // Claude actually READ ALOUD are not the same object — the model writes a "display" text
            // and a separate "voice" text — and mixing them in one list is what made the tab read
            // like it held two kinds of thing. ANALYSES is the default: it is the main content.
            else -> {
                val av = activityStringsFor(lang)
                var sub by remember { mutableStateOf(0) }
                // The day filter is the SAME control as GÉNÉRAL and HISTORIQUE — same component, same
                // 08:00 day boundary — so a day means one thing everywhere in this screen.
                var aDay by remember { mutableStateOf<String?>(null) }
                val writtenAll = remember(analyses) { analyses.filter { !it.spoken } }
                val spokenAll = remember(analyses) { analyses.filter { it.spoken } }
                val currentAll = if (sub == 0) writtenAll else spokenAll
                // Days offered come from the CURRENT sub-tab, unfiltered: a day with nothing spoken
                // must not appear under VOIX, and picking a day must not erase the other days.
                val subDays = remember(currentAll) {
                    currentAll.map { dayKey(it.ts) }.distinct().sortedDescending()
                }
                // Switching sub-tab can land on a day this one has nothing for. Falling back to
                // "Tout" keeps a chip lit: an unhighlighted row with an empty list underneath reads
                // as a broken screen, which is the one thing this app must never look like.
                val effDay = if (aDay != null && subDays.contains(aDay)) aDay else null
                val onDay = { list: List<AnalysisService.PastAnalysis> ->
                    if (effDay == null) list else list.filter { dayKey(it.ts) == effDay }
                }
                val shownList = onDay(currentAll)
                Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        // The counts follow the chosen day, so "ANALYSES · 5" always describes what
                        // the list below is actually about to show.
                        HistSubTab(s.pastAnalyses, onDay(writtenAll).size, sub == 0) { sub = 0 }
                        HistSubTab(av.voiceBadge, onDay(spokenAll).size, sub == 1) { sub = 1 }
                    }
                    DayFilterRow(subDays, effDay, { aDay = it }, chipFmt, keyFmt, s)
                    // The fortnight audit heads the written analyses: the one card to read first.
                    val showAudit = sub == 0 && audit != null
                    if (shownList.isEmpty() && !showAudit) HistEmpty(s.historyEmpty)
                    else LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(vertical = 12.dp)
                    ) {
                        if (showAudit) item(key = "audit") { AuditCard(audit!!, auditWindow.third, auditText) }
                        items(shownList, key = { "a" + it.ts }) { a -> AnalysisHistoryCard(a) }
                    }
                }
            }
        }
    }
}

@Composable
private fun HistIconBtn(onClick: () -> Unit, content: @Composable () -> Unit) {
    Surface(
        color = CardWhite, shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, BorderLight),
        modifier = Modifier.size(40.dp).clickable(onClick = onClick)
    ) { Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) { content() } }
}

@Composable
private fun HistEmpty(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = InkDim, fontSize = 13.sp)
    }
}

/** Red NO SIGNAL strip shown across every history tab while the live signal is lost, so the past
 *  data here is never mistaken for a current reading. */
@Composable
private fun HistorySignalLostBanner(staleMin: Int, s: Strings) {
    Surface(
        color = SignalLostTop, shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.padding(14.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = OnColor, modifier = Modifier.size(26.dp))
            Column(Modifier.weight(1f)) {
                Text(s.noSignal, color = OnColor, fontSize = 18.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                Spacer(Modifier.height(2.dp))
                Text(s.noSignalSub, color = OnColor.copy(alpha = 0.95f), fontSize = 12.sp, lineHeight = 16.sp)
                if (staleMin >= 0) {
                    Spacer(Modifier.height(4.dp))
                    Text("${s.signalLost} $staleMin min", color = OnColor.copy(alpha = 0.9f), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/** Horizontal day-filter chips (Tout + one per day, newest first), GREEN when selected (brand,
 *  not the M3 default purple). Left/right chevrons appear when the row overflows (7-14 days) so
 *  every day stays reachable. Shared by the GÉNÉRAL and HISTORIQUE tabs. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayFilterRow(
    days: List<String>,
    selected: String?,
    onSelect: (String?) -> Unit,
    chipFmt: SimpleDateFormat,
    keyFmt: SimpleDateFormat,
    s: Strings
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val green = GlucoseStatus.GOOD.strong
    val chipColors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = green,
        selectedLabelColor = OnColor
    )
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (listState.canScrollBackward) {
            IconButton(
                onClick = { scope.launch { listState.animateScrollToItem((listState.firstVisibleItemIndex - 3).coerceAtLeast(0)) } },
                modifier = Modifier.size(32.dp)
            ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = s.back, tint = green, modifier = Modifier.size(24.dp)) }
        }
        LazyRow(
            state = listState,
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                FilterChip(selected = selected == null, onClick = { onSelect(null) },
                    label = { Text(s.filterAll, fontSize = 12.sp) }, colors = chipColors)
            }
            items(days) { d ->
                val label = chipFmt.format(keyFmt.parse(d) ?: Date())
                FilterChip(selected = selected == d, onClick = { onSelect(d) },
                    label = { Text(label, fontSize = 12.sp) }, colors = chipColors)
            }
        }
        if (listState.canScrollForward) {
            IconButton(
                onClick = { scope.launch { listState.animateScrollToItem(listState.firstVisibleItemIndex + 3) } },
                modifier = Modifier.size(32.dp)
            ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = green, modifier = Modifier.size(24.dp)) }
        }
    }
}

/** GÉNÉRAL tab: a stats snapshot (3 boxes + TIR bar) and a trend graph, BOTH driven by ONE shared
 *  day filter at the top of the stats card. The chips pick "Tout" (the whole 7-day window, labelled
 *  "N DERNIERS JOURS") or a single day ("LE jj/MM"); that selection scopes the boxes, the TIR bar AND
 *  the graph together — nothing is locked to a rolling 24 h anymore. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GeneralTab(
    allData: List<GlucoseReading>,
    keyFmt: SimpleDateFormat,
    chipFmt: SimpleDateFormat,
    s: Strings,
    signalStale: Boolean,
    events: List<GraphEvent>,
    now: Long,
    onEventClick: (GraphEvent) -> Unit = {},
) {
    // ONE day filter drives the whole tab. It covers up to the last 7 distinct days (bucketed at the
    // 08:00 boundary); "Tout" = the whole span, a chip = that single day. The SAME filtered set
    // (periodData) feeds the stat boxes, the TIR bar AND the graph, so they always describe the same
    // period — the boxes/TIR are no longer pinned to the last 24 h.
    val dayKeyOf = { ms: Long -> keyFmt.format(Date(ms - DAY_SHIFT_MS)) }
    val days7 = remember(allData) { allData.map { dayKeyOf(it.timestampMs) }.distinct().sortedDescending().take(7) }
    val last7days = remember(allData, days7) { val set = days7.toSet(); allData.filter { dayKeyOf(it.timestampMs) in set } }
    var graphDay by remember { mutableStateOf<String?>(null) } // null = "Tout" (whole 7-day span)
    // Drop a stale selection if that day scrolled out of the 7-day window.
    LaunchedEffect(days7) { val g = graphDay; if (g != null && g !in days7) graphDay = null }
    val gd = graphDay // capture once (a delegated var doesn't smart-cast) for the reads below
    val periodData = remember(last7days, gd) {
        if (gd == null) last7days else last7days.filter { dayKeyOf(it.timestampMs) == gd }
    }
    val periodLabel = when {
        gd != null -> s.periodOnDay.format(chipFmt.format(runCatching { keyFmt.parse(gd) }.getOrNull() ?: Date()))
        days7.size >= 2 -> s.periodOverDays.format(days7.size)
        else -> s.periodLast24h
    }
    // Hide the curve during signal loss only when it would reach "now" (Tout or today); a past day's
    // graph is genuinely historical, so keep it. The filter/stats stay visible either way.
    val graphHidden = signalStale && (gd == null || gd == dayKeyOf(now))

    // Scrollable, with even 14 dp breathing room between the 2 cards (stats · graph) and a shared
    // 16 dp side margin so nothing floats loose on the background.
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // STATS CARD — the shared filter sits at its top (chips + period label) and drives BOTH the
        // boxes/TIR here and the graph below. Always rendered so the chips stay reachable even when the
        // picked day has too little data for stats. The target/low/high split lives ONLY in the TIR bar
        // (the 3 boxes that duplicated it were removed), so this is 3 boxes, not 6.
        Surface(
            color = CardWhite, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, BorderLight),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(vertical = 8.dp)) {
                DayFilterRow(days7, graphDay, { graphDay = it }, chipFmt, keyFmt, s)
                Column(
                    Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(periodLabel, color = InkDim, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    if (periodData.size >= 2) {
                        val (pctLow, tir, pctHigh) = tirSplit(periodData)
                        DayStats(periodData)
                        HorizontalDivider(color = BorderLight)
                        TimeInRangeBar(pctLow, tir, pctHigh)
                    } else {
                        Text(s.waiting, color = InkDim, fontSize = 13.sp)
                    }
                }
            }
        }

        // GRAPH CARD — the curve for the SAME selected period (the filter + label live in the stats
        // card above, so this card is just the chart).
        Surface(
            color = CardWhite, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, BorderLight),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(vertical = 10.dp)) {
                if (graphHidden) {
                    Box(Modifier.fillMaxWidth().height(210.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Filled.Warning, contentDescription = null, tint = SignalLostTop, modifier = Modifier.size(28.dp))
                            Spacer(Modifier.height(8.dp))
                            Text(s.noSignal, color = SignalLostTop, fontSize = 20.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                            Spacer(Modifier.height(4.dp))
                            Text(s.graphHidden, color = InkMuted, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp))
                        }
                    }
                } else if (periodData.size >= 2) {
                    GlucoseGraph(
                        periodData, Modifier.fillMaxWidth().height(220.dp).padding(10.dp),
                        events = events, onEventClick = onEventClick,
                    )
                } else {
                    Box(Modifier.fillMaxWidth().height(210.dp), contentAlignment = Alignment.Center) {
                        Text(s.waiting, color = InkDim, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

/** Time-weighted low / target / high % for the shown day — same method as the server + DayStats. */
private fun tirSplit(readings: List<GlucoseReading>): Triple<Int, Int, Int> {
    if (readings.size < 2) return Triple(0, 0, 0)
    val sorted = readings.sortedBy { it.timestampMs }
    var inRange = 0.0; var low = 0.0; var high = 0.0; var total = 0.0
    for (k in 0 until sorted.size - 1) {
        val w = ((sorted[k + 1].timestampMs - sorted[k].timestampMs) / 60000.0).coerceIn(0.0, 30.0)
        total += w
        val v = sorted[k].valueMgDl
        when { v < 70 -> low += w; v > 180 -> high += w; else -> inRange += w }
    }
    if (total <= 0) return Triple(0, 0, 0)
    fun pct(x: Double) = Math.round(x / total * 100).toInt()
    return Triple(pct(low), pct(inRange), pct(high))
}

/** The 3 value boxes — moyenne / min / max — for the window. The time-in-range split (target / low /
 *  high %) is NOT here: it's the TIR bar above, so the 3 boxes that duplicated it were removed. */
@Composable
private fun DayStats(readings: List<GlucoseReading>) {
    if (readings.size < 2) return
    val s = LocalStrings.current
    val values = readings.map { it.valueMgDl }
    val avg = values.average().toInt()
    val mn = values.min()
    val mx = values.max()
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        MiniStat("MIN", "$mn", colorFor(mn), Modifier.weight(1f))
        MiniStat(s.average, "$avg", InkPrimary, Modifier.weight(1f))
        MiniStat("MAX", "$mx", colorFor(mx), Modifier.weight(1f))
    }
}

/** What a past analysis card shows: the line to act on, and one line of context. */
internal data class AnalysisDigest(val headline: String, val detail: String)

/**
 * The two lines of a past analysis, taken from its text with the same anchors as the home card: the
 * « Action : » paragraph is written by the server's code (never by the model), the « Aujourd'hui ( »
 * paragraph is the day's figures. A spoken answer starts with the question in « ». Without an action,
 * the first paragraph that is not the figures.
 */
internal fun digestOf(text: String, spoken: Boolean): AnalysisDigest {
    val paras = text.split("\n\n").map { it.trim() }.filter { it.isNotEmpty() }
    val question = paras.firstOrNull()?.takeIf { spoken && it.startsWith("«") }
    val rest = if (question != null) paras.drop(1) else paras
    val actionPara = rest.firstOrNull { it.startsWith("Action :") || it.startsWith("Acción :") }
    val action = actionPara?.substringAfter(":")?.trim().orEmpty()
    val statsLead = rest.firstOrNull()?.let { it.startsWith("Aujourd'hui (") || it.startsWith("Hoy (") } == true
    val summary = (if (statsLead) rest.getOrNull(1) else rest.firstOrNull())?.takeIf { it != actionPara }.orEmpty()
    val headline = action.ifBlank { summary }.ifBlank { rest.firstOrNull() ?: text }
    val detail = question ?: if (headline == action) summary else ""
    fun flat(x: String) = x.replace(Regex("\\s*\\n+\\s*"), " ").trim()
    return AnalysisDigest(flat(headline), flat(detail))
}

/**
 * A past analysis in at most three lines — the action in bold, one grey line of context — the way the
 * home card shows the latest one. The whole report opens on a tap: the list used to print every
 * report in full, which made a day of them a wall of text nobody read.
 */
@Composable
private fun AnalysisHistoryCard(a: AnalysisService.PastAnalysis) {
    val fmt = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }
    val lang = LocalLang.current
    val av = activityStringsFor(lang)
    val digest = remember(a.message, a.spoken) { digestOf(a.message, a.spoken) }
    var open by remember { mutableStateOf(false) }
    Surface(
        color = CardWhite, shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, BorderLight), modifier = Modifier.fillMaxWidth().clickable { open = true }
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(fmt.format(Date(a.ts)), color = InkMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        // The AI READ THIS ONE ALOUD. The app also writes analyses nobody ever heard (the
                        // other language's prefetch, the auto-greet) and on screen they look identical —
                        // which is what made the list read like it held two kinds of report.
                        if (a.spoken) VoiceBadge(av.voiceBadge)
                    }
                    if (a.glucose != null) Text("${a.glucose} mg/dL", color = colorFor(a.glucose), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    digest.headline, color = InkPrimary, fontSize = 14.sp, lineHeight = 19.sp,
                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (digest.detail.isNotBlank()) {
                    Text(
                        digest.detail, color = InkMuted, fontSize = 12.sp, lineHeight = 17.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
            Icon(Lucide.ChevronRight, contentDescription = null, tint = InkDim, modifier = Modifier.size(16.dp))
        }
    }
    if (open) {
        Dialog(onDismissRequest = { open = false }) {
            Surface(shape = RoundedCornerShape(18.dp), color = CardWhite) {
                Column(Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (lang == Lang.ES) "ANÁLISIS COMPLETO" else "ANALYSE COMPLÈTE",
                            color = AccentGreen, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(fmt.format(Date(a.ts)), color = InkDim, fontSize = 10.sp)
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { open = false }, modifier = Modifier.size(28.dp)) {
                            Icon(Lucide.Close, contentDescription = null, tint = InkMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                        Text(a.message, color = InkPrimary, fontSize = 14.sp, lineHeight = 21.sp)
                    }
                    Spacer(Modifier.height(10.dp))
                    DoseDisclaimer()
                }
            }
        }
    }
}

/** Small pill marking an analysis the AI delivered BY VOICE. Speaker glyph + label so it reads as
 *  "this one was spoken", not as a severity tag — hence the brand emerald, never the alert colours. */
@Composable
private fun VoiceBadge(label: String) {
    Row(
        modifier = Modifier
            .background(AccentEmerald.copy(alpha = 0.12f), RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.AutoMirrored.Outlined.VolumeUp, contentDescription = null,
            tint = AccentGreen, modifier = Modifier.size(11.dp),
        )
        Text(label, color = AccentGreen, fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp)
    }
}

/** One borderless stat (label over value), centred. Borderless on purpose — these sit INSIDE the
 *  24 h card, so a bordered box here would read as a card-in-a-card and clutter the page. */
@Composable
private fun MiniStat(label: String, value: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = InkDim, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        Spacer(Modifier.height(3.dp))
        Text(value, color = color, fontSize = 22.sp, fontWeight = FontWeight.Black)
    }
}

/** One of the two sub-tabs inside ANALYSES, with how many reports it holds. The count is the point:
 *  an empty VOIX tab then reads as "nothing was read aloud", not as a screen that failed to load. */
@Composable
private fun HistSubTab(label: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    Surface(
        color = if (selected) AccentGreen.copy(alpha = 0.12f) else CardWhite,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (selected) AccentGreen else BorderLight),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Text(
            "$label · $count",
            color = if (selected) AccentGreen else InkMuted,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Black else FontWeight.Bold,
            letterSpacing = 1.sp,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}
