package com.drclaude

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.drclaude.ai.AnalysisService
import com.drclaude.ai.VoiceInput
import com.drclaude.data.AlarmEngine
import com.drclaude.data.AlarmPolicy
import com.drclaude.data.AlertKind
import com.drclaude.data.CredentialsStore
import com.drclaude.data.GlucoseAlert
import com.drclaude.data.Silence
import com.drclaude.data.GlucoseReading
import com.drclaude.data.GlucoseRepository
import com.drclaude.data.HealthConnectManager
import com.drclaude.data.LibreLinkUpClient
import com.drclaude.data.PlaceSharer
import com.drclaude.data.MealReminderReceiver
import com.drclaude.data.Predictor
import com.drclaude.data.Trend
import com.drclaude.data.cleanGlucoseSeries
import com.drclaude.data.glucoseRisingNow
import com.drclaude.data.doseUnitsLeft
import com.drclaude.data.local.LocalHistoryDb
import com.drclaude.ui.AppHeader
import com.drclaude.ui.ConsentScreen
import com.drclaude.ui.DeviceRoleScreen
import com.drclaude.ui.ChatScreen
import com.drclaude.ui.PlaceAskDialog
import com.drclaude.ui.PlaceScreen
import com.drclaude.ui.RolePatient
import com.drclaude.ui.DashboardScreen
import com.drclaude.ui.AudioPlayingBanner
import com.drclaude.ui.NetworkBanner
import com.drclaude.ui.ServiceHealthBanner
import com.drclaude.ui.colorFor
import com.drclaude.ui.theme.AccentGreen
import com.drclaude.ui.theme.GlucoseStatus
import com.drclaude.ui.theme.statusOf
import com.drclaude.ui.Safety
import com.drclaude.ui.SafetyModal
import com.drclaude.ui.BatteryExemptionDialog
import com.drclaude.ui.ActivityScreen
import com.drclaude.ui.activityStringsFor
import com.drclaude.ui.HistoryScreen
import com.drclaude.ui.NotificationSettingsScreen
import com.drclaude.ui.Lang
import com.drclaude.ui.LocalLang
import com.drclaude.ui.LocalStrings
import com.drclaude.ui.LoginScreen
import com.drclaude.ui.langFromCode
import com.drclaude.ui.stringsFor
import com.drclaude.ui.theme.DoctorClaudeTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Scaffold
import com.drclaude.ai.MealsService
import com.drclaude.ai.ApiAccess
import com.drclaude.ai.FamilyApi
import com.drclaude.ai.ChallengeService
import com.drclaude.data.AppUpdater
import com.drclaude.ui.UpdateBanner
import com.drclaude.data.ChallengeLock
import com.drclaude.data.ChallengeState
import com.drclaude.data.QuizBook
import com.drclaude.ai.QuizService
import com.drclaude.ui.ChallengeCelebrationDialog
import com.drclaude.ui.ChallengeScreen
import com.drclaude.ui.ChallengeTab
import androidx.activity.compose.BackHandler
import androidx.lifecycle.Lifecycle
import com.drclaude.ai.ProfileService
import com.drclaude.ui.DoctorClaudeBottomBar
import com.drclaude.ui.FoodScreen
import com.drclaude.ui.InsulinScreen
import com.drclaude.ui.PatientChoice
import com.drclaude.ui.ProfileItem
import com.drclaude.ui.ProfileScreen
import com.drclaude.ui.Tab

class MainActivity : ComponentActivity() {

    private lateinit var store: CredentialsStore
    private lateinit var client: LibreLinkUpClient
    private lateinit var repo: GlucoseRepository
    private lateinit var ai: AnalysisService
    private lateinit var voice: VoiceInput
    private lateinit var health: HealthConnectManager
    private lateinit var localDb: LocalHistoryDb
    private val profile = ProfileService()
    private val meals = MealsService()
    private val app by lazy { application as MechabeticsApp }
    private lateinit var challenge: ChallengeService
    private val micPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        store = app.store
        client = app.client
        localDb = app.localDb
        repo = app.repo // app-scoped, shared with MonitorService; bootstrap() ran in its lazy init
        ai = AnalysisService(this)
        ai.speakEnabled = store.voiceEnabled
        challenge = ChallengeService(ai, meals, QuizService(store), store)
        // A new version already announced shows its banner at once, even offline.
        AppUpdater.restore(this)
        watchForUpdates()
        applyAiSettings()
        health = HealthConnectManager(this)
        voice = VoiceInput(this)
        // Restore the capability token for the current patient so the very first edge-function calls
        // already carry it (per-user auth, Phase B).
        ApiAccess.token = store.patientId?.let { store.accessTokenOf(it) }

        // Needed so the hypo/hyper alarm notification + full-screen alert can show (API 33+).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        // Meal-time reminders (08/12/16/20h) — only if the user kept them on in Profile.
        if (store.mealRemindersEnabled) MealReminderReceiver.schedule(this)

        // Track real phone connectivity so the global "réseau perdu" banner can warn that the app is
        // limited (online-only: glucose, coach + saves all need the network) until it comes back.
        NetworkMonitor.start(this)

        // Start always-on monitoring so polling + hypo/hyper alarms keep running when the app is
        // backgrounded / the screen is off (the MonitorService is the sole poller now).
        if (store.token != null) MonitorService.start(this)

        setContent {
            DoctorClaudeTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    AppRoot()
                }
            }
        }

        // Auto-login if we have stored credentials but token is gone (e.g. session expired)
        if (store.hasCredentials && store.token == null) {
            lifecycleScope.launch {
                store.email?.let { e -> store.password?.let { p -> repo.login(e, p) } }
            }
        }
    }

    /** Push the current AI/voice prefs into the service (call after any settings change). */
    private fun applyAiSettings() {
        ai.byokKey = store.geminiApiKey
        ai.premiumVoice = store.premiumVoice
        ai.useNativeVoice = store.useNativeVoice
        ai.hostedMode = store.hostedMode
    }

    @Composable
    private fun AppRoot() {
        val state by repo.state.collectAsStateWithLifecycle()
        val isSpeaking by ai.speaking.collectAsStateWithLifecycle()
        // Sensor past its 14-day life (LibreLinkUp activation + 14 d). Drives the home CAPTEUR
        // EXPIRÉ card (via sensorEndMs below) and is flagged to every AI call so a lost signal is
        // explained by its real cause (replace the sensor — not "re-scan"). Recomputed on every
        // state emission (each 60 s poll flips isLoading, so this stays fresh even with no reading).
        val sensorExpired = state.sensorEndMs?.let { System.currentTimeMillis() > it } == true
        LaunchedEffect(sensorExpired) { ai.sensorExpired = sensorExpired }
        // Pre-fill the last saved analysis (per patient) so the homepage report is shown immediately
        // and never "disappears" — it persists across restarts and stays visible with its timestamp.
        var aiText by remember { mutableStateOf(if (store.lastReportPatient == store.patientId) store.lastReportText.orEmpty() else "") }
        var aiAt by remember { mutableStateOf(if (store.lastReportPatient == store.patientId) store.lastReportAt else 0L) }
        // The language the on-screen analysis was written in. A report in a language other than the
        // current UI language must NOT be shown (or reused) — we regenerate it in the new language.
        var aiLang by remember { mutableStateOf(if (store.lastReportPatient == store.patientId) store.lastReportLang.orEmpty() else "") }
        // True when the on-screen text is a full ANALYSIS report (coach), false for a Q&A answer (ask).
        // Only reports get pre-translated to the other language for instant language switching.
        var aiIsReport by remember { mutableStateOf(store.lastReportPatient == store.patientId && !store.lastReportText.isNullOrEmpty()) }
        var aiLoading by remember { mutableStateOf(false) }
        // What the server decided, as numbers: what the buttons on the card act on. Only ever beside a
        // report written in the same language, never parsed out of the prose.
        var aiDecision by remember { mutableStateOf<AnalysisService.Decision?>(null) }
        val decisions = remember { mutableMapOf<String, AnalysisService.Decision?>() }
        // Bumped when something went on record after the analysis on screen was written. "Fais 2 u" left
        // up once the 2 u are logged is how the same dose gets done twice. See the effect by analyzeNow.
        var analysisStale by remember { mutableStateOf(0) }
        // Every analysis in flight was asked about one moment. Once a dose, a meal or another person has
        // changed that moment it must not land: its FAIT button would name what is already counted.
        var analysisGen by remember { mutableStateOf(0) }
        // The silent greeting at launch runs with no spinner: it is on its way all the same.
        var greeting by remember { mutableStateOf(false) }
        // The patient's usual rapid insulin, for a dose logged with no name: the server counts those on
        // this curve, and the screen has to say the same.
        var rapidFallback by remember { mutableStateOf<String?>(null) }
        var isRecording by remember { mutableStateOf(false) }
        var lang by remember { mutableStateOf(langFromCode(store.language)) }
        var tab by remember { mutableStateOf(Tab.GLUCOSE) }
        var showAllHistory by remember { mutableStateOf(false) }
        // Full notifications-&-alarms management page, opened from a card in Profile.
        var showNotifSettings by remember { mutableStateOf(false) }
        // Which tab the advanced history opens on: 0 = Général, 1 = Historique (list), 2 = Analyses.
        var historyInitialTab by remember { mutableStateOf(0) }
        // Record the meals / insulin tab should open its editor on, set by tapping that record's
        // marker on the glucose curve. Cleared by the screen once it has opened the dialog.
        var openMealId by remember { mutableStateOf<Long?>(null) }
        var openDoseId by remember { mutableStateOf<Long?>(null) }
        // Bilingual analysis cache for the current data window: when a report is shown we also fetch
        // the OTHER language (silent, text-only) so flipping FR<->ES is instant, never a reload.
        val reports = remember { mutableStateMapOf<String, String>() } // lang code -> report text
        var reportsPatient by remember { mutableStateOf<String?>(null) }
        var reportsAt by remember { mutableStateOf(0L) }
        var stat24Avg by remember { mutableStateOf<Int?>(null) }
        var stat24Tir by remember { mutableStateOf<Int?>(null) }
        var stat24High by remember { mutableStateOf<Int?>(null) }
        var stat24Low by remember { mutableStateOf<Int?>(null) }
        var addingAccount by remember { mutableStateOf(false) }
        var consented by remember { mutableStateOf(store.consentVersion >= Safety.CONSENT_VERSION) }
        // Whose phone this is (parent / child). Null re-opens the one-time picker — that is also how
        // "Changer" in Profile works, rather than a separate editing screen.
        var deviceRole by remember { mutableStateOf(store.deviceRole) }
        // A pinned device is held on its person, permanently. Login, a relaunch or a refresh can all
        // re-point the active patient at the account's default — on a pinned phone that would
        // silently open someone else's record, which is what the pin exists to prevent.
        LaunchedEffect(state.patientId, state.connections, deviceRole) {
            val locked = store.lockedPatientId
            if (store.isChildDevice && locked != null && state.patientId != null && state.patientId != locked) {
                val nm = state.connections.firstOrNull { it.patientId == locked }
                    ?.let { "${it.firstName} ${it.lastName}".trim() }.orEmpty()
                repo.switchPatient(locked, nm)
            }
        }
        var showSafety by remember { mutableStateOf(false) }
        // One-time prompt to whitelist the app from battery optimization so monitoring keeps polling
        // with the screen off (Doze). Shown once per install when logged in and not yet exempt.
        var showBatteryPrompt by remember { mutableStateOf(false) }
        var mealNudge by remember { mutableStateOf(false) }
        // Insulin-on-board from recent rapid doses — silences the HIGH alarm/banner when a
        // correction is already working (so it stops nagging after you've taken insulin).
        var recentInsulinIob by remember { mutableStateOf(0.0) }
        // Meal/insulin markers for the home chart, and a bump-counter so adding a dose/meal re-reads
        // IOB immediately (otherwise the HIGH alarm keeps ringing until the next glucose reading).
        var homeEvents by remember { mutableStateOf<List<com.drclaude.ui.GraphEvent>>(emptyList()) }
        var dataVersion by remember { mutableStateOf(0) }
        // True once the first history fetch has computed IOB. The HIGH alarm depends on IOB, so until
        // it's known we must NOT fire a HIGH off the initial IOB=0 (the relaunch race: the alarm rang
        // for a high that the insulin-on-board was actually already covering).
        var iobReady by remember { mutableStateOf(false) }
        // True when a non-planned meal (hypo rescue / eaten carbs) was logged within the last 15 min
        // — the client-side mirror of the server's minutesSinceLastRescue. When low, the red banner
        // then says "you already took sugar, let it act" instead of "take sugar now" (the banner
        // stays red — the glucose IS low; only the action subtext changes).
        var rescueRecent by remember { mutableStateOf(false) }
        // Live proactive prediction (client-side mirror of the server's predictiveAdvice) —
        // computed on the recent LIVE window so the slope reflects right now.
        val prediction = remember(state.history) { Predictor.of(state.history) }

        // Voice capture extracted so the mic-permission launcher can start it DIRECTLY after the user
        // grants permission — no more "tap PARLER, grant, then tap PARLER again".
        // ONE QUESTION, ONE ANSWER. No open-mic conversation: Android's recogniser has to be
        // restarted after every pause, each restart plays its start tone, and pressing stop could land
        // in the middle of a restart — two beeps that sound exactly like "cancelled", and an answer
        // still travelling would have its meal thrown away. A single utterance, written as soon as it
        // comes back, is the behaviour that works.
        fun startVoiceCapture() {
            ai.stopSpeaking()
            val code = lang.code.lowercase()
            isRecording = true
            voice.start(
                lang = code,
                onText = { q ->
                    isRecording = false
                    // A spoken Q&A answer is SPOKEN ONLY — it must NOT overwrite the written analysis
                    // report. The user can ask anything (even off-topic, like a companion) without
                    // losing the bilan. ai.ask() speaks the answer itself and the server logs any meal
                    // or dose it heard, immediately.
                    lifecycleScope.launch {
                        try {
                            val r = ai.ask(q, state.history, state.patientId, code)
                            if (r.logFailed && r.text.isNotBlank()) {
                                // A write that did NOT happen must be said: a dictated dose missing
                                // from the table silently corrupts every later IOB calculation.
                                aiText = r.text; aiAt = System.currentTimeMillis(); aiLang = code; aiIsReport = false
                                aiDecision = null // no buttons under an answer that is not the analysis
                                analysisGen++; aiLoading = false // nothing running may land over it
                            }
                            // Anything dictated may have changed the meals/doses → re-analyse and let
                            // the REPAS / INSULINE / SPORT tabs pick it up. Not after a write that
                            // failed: the warning has to stay, and the analysis would name again the
                            // dose that was given but could not be recorded.
                            dataVersion++
                            if (r.logged && !r.logFailed) { aiDecision = null; decisions.clear(); analysisGen++; analysisStale++ }
                        } catch (e: Exception) {
                            android.util.Log.e("Dashboard", "voice ask failed", e)
                        }
                    }
                },
                onError = { isRecording = false },
            )
        }

        /** STOP: close the mic and let the transcript come back through onText above. */
        fun stopVoiceCapture() {
            isRecording = false
            voice.stopListening()
        }

        val micPermLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted -> if (granted) startVoiceCapture() }

        // The homepage is a 24h view: pull the last 24h of readings from the server (the CGM cloud
        // only serves a short live window) and merge with the live points for the graph + list.
        var history24 by remember { mutableStateOf<List<GlucoseReading>>(emptyList()) }
        // Re-fetch the 24h server history whenever a new live reading lands (not only at login), so
        // the homepage curve stays as fresh as the history screen instead of freezing at login time.
        // WHOSE 24 h ARE CURRENTLY ON SCREEN. Everything below was only ever assigned when the new
        // answer was non-empty, so switching to a patient with no server history left the PREVIOUS
        // person's curve, average and time-in-range sitting under the new person's name.
        // Clearing on the change of patient makes
        // an empty screen the honest answer while the data loads.
        var statsPatient by remember { mutableStateOf<String?>(null) }
        // On its own: inside the effect below, a new reading cancelled this load and nothing tried again,
        // which left nameless doses on the slower curve for the whole session. Tried until it succeeds.
        var rapidLoadedFor by remember { mutableStateOf<String?>(null) }
        // Read from the same profile: the age (the 2-week challenge is for a child) and whether a slow
        // insulin is part of the treatment (then noting it counts in the challenge's insulin points).
        var profileAge by remember { mutableStateOf<Int?>(null) }
        var profileExpectsBasal by remember { mutableStateOf<Boolean?>(null) }
        LaunchedEffect(state.isLoggedIn, state.patientId, state.current?.timestampMs) {
            val pid = state.patientId
            if (!state.isLoggedIn || pid == null || rapidLoadedFor == pid) return@LaunchedEffect
            rapidFallback = null
            profileAge = null; profileExpectsBasal = null
            val p = profile.load(pid) ?: return@LaunchedEffect
            rapidFallback = if (p.isNull("rapid_insulin")) null else p.optString("rapid_insulin").ifBlank { null }
            profileAge = if (p.isNull("age")) null else p.optInt("age").takeIf { it > 0 }
            profileExpectsBasal = (!p.isNull("basal_insulin") && p.optString("basal_insulin").isNotBlank()) ||
                (!p.isNull("basal_units_per_day") && p.optDouble("basal_units_per_day", 0.0) > 0.0)
            rapidLoadedFor = pid
        }
        LaunchedEffect(state.isLoggedIn, state.patientId, state.current?.timestampMs, dataVersion) {
            if (state.isLoggedIn && state.patientId != null) {
                if (statsPatient != state.patientId) {
                    history24 = emptyList(); homeEvents = emptyList()
                    stat24Avg = null; stat24Tir = null; stat24High = null; stat24Low = null
                    // ...and the ANALYSIS with it. A report carries a dose line — "Action : 2 u de
                    // Fiasp maintenant" — computed for whoever it was written about. The manual
                    // switcher already cleared it; the paths that change patient WITHOUT being asked
                    // (the silent self-heal adoption, the pinned-device switch) must too, or one
                    // person's action line could sit under another's record.
                    if (statsPatient != null) {
                        aiText = ""; aiAt = 0L; aiIsReport = false
                        reportsPatient = null
                        // ...and its buttons: FAIT would log the other person's dose on this record.
                        aiDecision = null; decisions.clear()
                        analysisGen++; aiLoading = false // ...and what was on its way for that person
                    }
                    statsPatient = state.patientId
                }
                val h = ai.history(state.patientId, 1)
                if (h.readings.isNotEmpty()) history24 = h.readings
                homeEvents = com.drclaude.ui.buildGraphEvents(h.insulin, h.meals)
                // Stats come from the (ungated) history endpoint so the average + TIR bar show even
                // when the AI is gated (no Hosted mode / no Gemini key).
                h.avg24h?.let { stat24Avg = it }
                h.tir24h?.let { stat24Tir = it }
                h.pctHigh24h?.let { stat24High = it }
                h.pctLow24h?.let { stat24Low = it }
                // Insulin-on-board (recent RAPID doses, each on its own curve). BASAL (slow/background,
                // e.g. a long-acting insulin) is NOT correction IOB and must be EXCLUDED — mirrors the server's
                // activeIob (which skips kind=="basal"). Otherwise a basal dose both inflated the IOB
                // and SILENCED the HIGH alarm for hours (recentInsulinIob gates the HIGH alarm/banner).
                val iNow = System.currentTimeMillis()
                val rapidDoses = h.insulin.filter { it.kind != "basal" }
                recentInsulinIob = rapidDoses.sumOf { d ->
                    doseUnitsLeft(d.units, d.name, d.ts, iNow, rapidFallback)
                }.coerceAtLeast(0.0)
                iobReady = true // IOB now known → the HIGH alarm may evaluate (see the alert effect)
                // Share the RAPID doses (name kept for type-aware decay) with the repo so the
                // background MonitorService computes the same IOB for its HIGH-alarm suppression while
                // the app is closed. Basal is filtered out HERE (the Triple carries no kind, so the
                // monitor could not exclude it itself) — it must never silence the HIGH alarm.
                repo.setInsulinDoses(rapidDoses.map { Triple(it.ts, it.units, it.name ?: rapidFallback) })
                // Last EATEN (non-planned) meal, in minutes, mirroring the server's
                // minutesSinceLastRescue (drop planned, ignore >1 min future, round to minutes) so the
                // LOW banner agrees with the spoken analysis.
                val lastRescueMs = h.meals.filter { !it.planned && it.ts <= iNow + 60_000L }.maxOfOrNull { it.ts }
                val minSinceRescue = lastRescueMs?.let { Math.round((iNow - it) / 60000.0) }
                rescueRecent = minSinceRescue != null && minSinceRescue in 0..RESCUE_WINDOW_MIN
                // Share it with the repo so the BACKGROUND MonitorService's LOW alarm is rescue-aware too.
                repo.setLastRescueMs(lastRescueMs ?: 0L)
                // Meal nudge ("ça monte sans repas enregistré") — computed LIVE here, every reading,
                // instead of trusting the server's sticky flag. Two bugs came from the old flag:
                //  (1) it was set on a rising trend and NEVER cleared when the rise ended, so it
                //      lingered on the home screen for hours (stale); (2) its 90-min window was shorter
                //      than how long a meal keeps glucose up (~2–3 h), so it nagged "log a meal" long
                //      after breakfast WAS logged. Now the nudge shows ONLY while glucose is actually
                //      rising, > 140, signal fresh, not at night, AND no meal logged in the last 3 h —
                //      re-evaluated on every reading, so it appears/disappears with the real situation
                //      and can never go stale. (Server still computes its own mealNudge for the AI's
                //      WORDING; the banner no longer depends on it.)
                val lastMealMs = h.meals.maxOfOrNull { it.ts }
                val mealLoggedRecently = lastMealMs != null && iNow - lastMealMs <= 180 * 60_000L
                val localHour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
                val isNight = localHour < 7 || localHour >= 23
                val liveFresh = state.current?.let { iNow - it.timestampMs <= GlucoseAlert.FRESHNESS_WINDOW_MS } ?: false
                val curVal = state.current?.valueMgDl
                mealNudge = !isNight && liveFresh && !mealLoggedRecently &&
                    curVal != null && curVal > 140 && glucoseRisingNow(state.history)
            }
        }
        val graph24 = remember(history24, state.history, state.current) {
            val cutoff = System.currentTimeMillis() - 24L * 60 * 60 * 1000
            // Include the LIVE `current` so the curve always reaches the latest value — the cloud grid
            // and the server-stored history can lag a few minutes behind the live measurement, which
            // is why the home graph could stop short of the big number.
            // dedupe to 5-min buckets + drop noisy-source up-spikes (same filter as the server).
            cleanGlucoseSeries((history24 + state.history + listOfNotNull(state.current)).filter { it.timestampMs >= cutoff })
        }

        fun profileItems(): List<ProfileItem> = store.accounts().map {
            ProfileItem(
                email = it.email,
                label = it.patientName?.takeIf { n -> n.isNotBlank() } ?: it.email,
                active = it.email.equals(store.email, ignoreCase = true)
            )
        }
        var profiles by remember { mutableStateOf(profileItems()) }
        LaunchedEffect(state.patientId, state.isLoggedIn, state.patientName) { profiles = profileItems() }

        // The MonitorService is the sole poller now (it keeps polling when the app is backgrounded),
        // so the UI no longer launches its own poll loop — it just ensures the service is running.
        LaunchedEffect(state.isLoggedIn) {
            if (state.isLoggedIn) MonitorService.start(this@MainActivity)
        }

        // Per-user auth: once the patient is known, use (then refresh) a capability token that proves
        // LibreLinkUp ownership; the OkHttp interceptors attach it to every call. A server can
        // REQUIRE it (MECHABETICS_REQUIRE_TOKEN); glucose polling + alarms do not depend on it.
        LaunchedEffect(state.patientId, state.isLoggedIn) {
            val pid = state.patientId
            if (state.isLoggedIn && pid != null) {
                // Immediately use the stored token for THIS patient (so the first calls already carry it)…
                ApiAccess.token = store.accessTokenOf(pid)
                // …then (re)claim a fresh token, even if a stored one exists. Claims rotate per (patient,
                // account), so a device whose token was rotated away by another install would be stranded
                // on a stale token forever now that the server requires a valid one. Re-claiming on each
                // cold open makes it self-heal. Best-effort: on failure the stored token (applied above)
                // is kept, never wiped, so a transient LLU outage can't lock the user out.
                app.keys.renew(pid)
            }
        }

        // The coach speaks first at launch, as soon as the data is ready.
        var autoGreeted by remember { mutableStateOf(false) }
        LaunchedEffect(state.history.size, state.patientId, state.isLoggedIn) {
            if (!autoGreeted && state.isLoggedIn && state.patientId != null && state.history.size >= 3) {
                autoGreeted = true
                // Don't burn an AI call if a recent report is already on screen — but reuse it ONLY when
                // it's the same patient, the SAME LANGUAGE, and < 10 min old. Otherwise regenerate
                // (keeping the old one visible meanwhile for everything except a language mismatch).
                val haveFresh = store.lastReportPatient == state.patientId &&
                    aiText.isNotEmpty() && aiLang == lang.code.lowercase() &&
                    System.currentTimeMillis() - aiAt < 10 * 60_000L
                if (!haveFresh) {
                    if (!store.aiReady) {
                        // No Hosted mode and no Gemini key → only show the "enable AI" hint if there's
                        // no saved report to keep showing.
                        if (aiText.isEmpty()) { aiText = stringsFor(lang).aiNeedsKey; aiLang = lang.code.lowercase() }
                    } else {
                        // SILENT launch greeting — runs in the background and must NOT spin the ANALYSE
                        // button (that spinner is reserved for an explicit ANALYSE tap). The previously
                        // saved report stays on screen until this one lands. Wrapped in try/catch: a new
                        // reading arriving mid-call cancels this effect, and a slow/failed call must never
                        // leave the UI wedged — here we simply keep the old report.
                        try {
                            greeting = true
                            val gen = analysisGen
                            val r = ai.coach(state.history, state.patientId, lang.code.lowercase(), playVoice = false)
                            if (gen == analysisGen && !r.isError && r.text.isNotEmpty()) {
                                aiText = r.text; aiAt = System.currentTimeMillis(); aiLang = lang.code.lowercase(); aiIsReport = true
                                aiDecision = r.decision; decisions[lang.code.lowercase()] = r.decision
                                store.lastReportText = r.text; store.lastReportAt = aiAt; store.lastReportPatient = state.patientId
                                store.lastReportLang = lang.code.lowercase()
                                r.avg24h?.let { stat24Avg = it }
                                r.tir24h?.let { stat24Tir = it }
                                r.pctHigh24h?.let { stat24High = it }
                                r.pctLow24h?.let { stat24Low = it }
                            }
                        } catch (e: Exception) {
                            android.util.Log.e("Dashboard", "auto-greet analyze failed", e)
                        } finally {
                            greeting = false
                        }
                    }
                }
            }
        }

        // Changing the UI language must not leave a report on screen in the PREVIOUS language. The
        // other language is normally PRE-GENERATED (see the prefetch effect below), so flipping just
        // swaps to the cached text INSTANTLY — no AI call, no spinner, no reload. Only when nothing is
        // cached yet (e.g. flipped within the first seconds) do we fall back to regenerating.
        LaunchedEffect(lang) {
            val code = lang.code.lowercase()
            if (aiLang.lowercase() == code) return@LaunchedEffect // already in this language
            // Language changed → drop the cached replay audio so tapping ANALYSE/▷ never reads the
            // new-language text aloud in the OLD language's voice (FR text spoken with the ES voice).
            ai.clearVoiceCache()
            // 1) INSTANT path: the report was already translated for this same data window.
            val cached = reports[code]
            val fresh = reportsPatient == state.patientId && (System.currentTimeMillis() - reportsAt) < 10 * 60_000L
            if (aiIsReport && !cached.isNullOrEmpty() && fresh) {
                ai.stopSpeaking()
                aiText = cached; aiAt = reportsAt; aiLang = code
                aiDecision = decisions[code]
                store.lastReportText = cached; store.lastReportAt = reportsAt
                store.lastReportPatient = state.patientId; store.lastReportLang = code
                return@LaunchedEffect
            }
            // 2) Fallback: regenerate in the new language (only if a report/hint was on screen).
            if (aiText.isNotEmpty() && aiLang.isNotEmpty() && aiLang != code) {
                ai.stopSpeaking()
                if (!store.aiReady) {
                    aiText = stringsFor(lang).aiNeedsKey; aiAt = 0L; aiLang = code; aiIsReport = false
                } else {
                    aiText = ""; aiAt = 0L
                    if (state.isLoggedIn && state.patientId != null && state.history.size >= 3) {
                        aiLoading = true
                        val gen = ++analysisGen
                        try {
                            val r = ai.coach(state.history, state.patientId, code, playVoice = false)
                            if (gen != analysisGen) return@LaunchedEffect
                            aiText = r.text; aiAt = System.currentTimeMillis(); aiLang = code; aiIsReport = true
                            aiDecision = r.decision; decisions[code] = r.decision
                            if (!r.isError && r.text.isNotEmpty()) {
                                store.lastReportText = r.text; store.lastReportAt = aiAt
                                store.lastReportPatient = state.patientId; store.lastReportLang = code
                            }
                            r.avg24h?.let { stat24Avg = it }
                            r.tir24h?.let { stat24Tir = it }
                            r.pctHigh24h?.let { stat24High = it }
                            r.pctLow24h?.let { stat24Low = it }
                        } catch (e: Exception) {
                            android.util.Log.e("Dashboard", "lang-change analyze failed", e)
                            if (aiText.isBlank()) { aiText = stringsFor(lang).aiError; aiLang = code }
                        } finally {
                            if (gen == analysisGen) aiLoading = false
                        }
                    } else {
                        aiLang = "" // nothing to regenerate yet — cleared so the stale language never shows
                    }
                }
            }
        }

        // Keep BOTH languages of the current analysis ready, so a language switch is instant. Whenever
        // a REPORT is shown (in aiLang), record it and silently fetch the OTHER language's text in the
        // background (text-only, no voice → cheap; BYOK Gemini = free to us). Skips Q&A answers
        // (aiIsReport=false) and the no-AI case. Runs once per new report (cached afterwards).
        LaunchedEffect(aiText, aiLang, aiIsReport, state.patientId) {
            val code = aiLang.lowercase()
            if (!aiIsReport || aiText.isEmpty() || code.isEmpty() || state.patientId == null) return@LaunchedEffect
            if (!store.aiReady || state.history.size < 3) return@LaunchedEffect
            val isNew = reports[code] != aiText || reportsPatient != state.patientId
            reports[code] = aiText
            reportsPatient = state.patientId
            reportsAt = if (aiAt > 0) aiAt else System.currentTimeMillis()
            val other = if (code == "fr") "es" else "fr"
            if (isNew) reports.remove(other) // the report changed → the other-language copy is now stale
            if (!reports[other].isNullOrEmpty()) return@LaunchedEffect // already pre-generated
            try {
                val gen = analysisGen
                val r = ai.coach(state.history, state.patientId, other, playVoice = false)
                if (gen == analysisGen && !r.isError && r.text.isNotEmpty()) { reports[other] = r.text; decisions[other] = r.decision }
            } catch (e: Exception) {
                android.util.Log.e("Dashboard", "prefetch other-language report failed", e)
            }
        }

        /** A fresh analysis, on the button or after an answer on the card. The server's own 10-min cache
         *  is bypassed: the user expects a new one each time. */
        fun analyzeNow(speak: Boolean) {
            if (!store.aiReady) {
                aiText = stringsFor(lang).aiNeedsKey; aiLang = lang.code.lowercase(); aiIsReport = false
                return
            }
            aiLoading = true
            aiText = ""
            aiDecision = null
            val gen = ++analysisGen
            lifecycleScope.launch {
                // try/finally guarantees the spinner ALWAYS clears, even if a call throws or is cut by
                // the 80 s callTimeout, so "Analyse…" can never hang forever. Only this run's spinner:
                // a newer run has its own, and clears it when it lands.
                try {
                    val r = ai.coach(state.history, state.patientId, lang.code.lowercase(), playVoice = speak, force = true, stillWanted = { gen == analysisGen })
                    if (gen != analysisGen) return@launch
                    aiText = r.text; aiAt = System.currentTimeMillis(); aiLang = lang.code.lowercase(); aiIsReport = true
                    aiDecision = r.decision; decisions[lang.code.lowercase()] = r.decision
                    if (!r.isError && r.text.isNotEmpty()) {
                        store.lastReportText = r.text; store.lastReportAt = aiAt; store.lastReportPatient = state.patientId
                        store.lastReportLang = lang.code.lowercase()
                    }
                    r.avg24h?.let { stat24Avg = it }
                    r.tir24h?.let { stat24Tir = it }
                    r.pctHigh24h?.let { stat24High = it }
                    r.pctLow24h?.let { stat24Low = it }
                    val h = ai.history(state.patientId, 1)
                    if (h.readings.isNotEmpty()) history24 = h.readings
                    h.avg24h?.let { stat24Avg = it }
                    h.tir24h?.let { stat24Tir = it }
                    h.pctHigh24h?.let { stat24High = it }
                    h.pctLow24h?.let { stat24Low = it }
                } catch (e: Exception) {
                    android.util.Log.e("Dashboard", "analyze failed", e)
                    // Fresh timestamp so the error is shown as current, not instantly aged out into the
                    // "refaire une analyse" prompt by the 20-min freshness rule.
                    if (gen == analysisGen && aiText.isBlank()) { aiText = stringsFor(lang).aiError; aiAt = System.currentTimeMillis(); aiLang = lang.code.lowercase() }
                } finally {
                    if (gen == analysisGen) aiLoading = false
                }
            }
        }

        // A dose, a meal or a session went on record after this analysis was written: its action no
        // longer describes the moment, so it goes, and one still on its way is asked again. The wait
        // gathers several quick edits into one call. An answer is not a report: the sugar to take, or
        // the warning that a dose was not recorded, stays where it is while the card still shows it.
        // Its buttons went with the data.
        fun answerOnScreen() = aiText.isNotEmpty() && !aiIsReport && System.currentTimeMillis() - aiAt < 20 * 60_000L
        LaunchedEffect(analysisStale) {
            if (analysisStale == 0) return@LaunchedEffect
            if (aiText.isEmpty() && !aiLoading && !greeting) return@LaunchedEffect
            if (answerOnScreen()) return@LaunchedEffect
            delay(1500)
            if (answerOnScreen()) return@LaunchedEffect
            analyzeNow(false)
        }
        fun dataChanged() {
            dataVersion++
            aiDecision = null
            decisions.clear()
            analysisGen++
            analysisStale++
        }

        // ── THE 2-WEEK CHALLENGE ── Shown for a child: on the phone pinned to them, or on a parent's
        // phone for a profile under 18 — and only once a deal is set on the server. Scored on
        // the phone; nothing here touches a dose, an alarm or the analysis.
        val childDevice = store.isChildDevice && state.patientId == store.lockedPatientId
        val challengeEligible = state.isLoggedIn && state.patientId != null && (
            childDevice ||
                (profileAge?.let { it < 18 } == true)
            )
        var challengeState by remember { mutableStateOf<ChallengeState?>(null) }
        var quizBook by remember { mutableStateOf(QuizBook()) }
        var challengeLastPct by remember { mutableStateOf<Int?>(null) }
        var challengeLoading by remember { mutableStateOf(false) }
        var challengeFailed by remember { mutableStateOf(false) }
        var challengeFor by remember { mutableStateOf<String?>(null) }
        var challengeTick by remember { mutableStateOf(0) }
        var challengeEntry by remember { mutableStateOf<ChallengeTab?>(null) }
        // The challenge and its quiz open while the glucose is green, on every phone. Looked at again with each
        // reading, when the app comes back, and every few seconds: a signal can get lost. What is already open
        // stays open; leaving the app for a while closes it, or it would still be there the next morning,
        // whatever the glucose.
        var challengeLock by remember { mutableStateOf(ChallengeLock.of(state.current, System.currentTimeMillis())) }
        LaunchedEffect(state.patientId, state.current?.timestampMs, state.current?.valueMgDl) {
            this@MainActivity.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    challengeLock = ChallengeLock.of(state.current, System.currentTimeMillis())
                    delay(10_000L)
                }
            }
        }
        LaunchedEffect(longAway.intValue) { if (longAway.intValue > 0) challengeEntry = null }
        // ── THE ASSISTANT AND THE CHILD'S PLACE ── Both close when the app moves to somebody else's record.
        val chatState by app.chat.state.collectAsStateWithLifecycle()
        var chatAllowed by remember { mutableStateOf(false) }
        var chatOpen by remember { mutableStateOf(false) }
        var placeOpen by remember { mutableStateOf(false) }
        LaunchedEffect(state.patientId, state.isLoggedIn) {
            chatOpen = false; placeOpen = false; chatAllowed = false
            val pid = state.patientId
            if (state.isLoggedIn && pid != null) {
                app.chat.open(pid)
                chatAllowed = store.chatAllowed(FamilyApi.memoryKey(pid))
                chatAllowed = app.chat.allowed(pid)
            }
        }
        // The map is for a parent's phone. A child's phone has nothing to open, and no parent's place exists anywhere.
        val openPlace: (() -> Unit)? = if (deviceRole == CredentialsStore.ROLE_PARENT) ({ placeOpen = true }) else null

        // ── WHY NO READING ARRIVES ── Only while the readings are late, at most once a minute: does the internet answer
        // on this phone, and, on a phone that is not the person's own, when did their phone last answer the server (a
        // look that does not count as a parent looking). The NO SIGNAL card then names the cause; nothing here touches
        // an alarm.
        var silence by remember { mutableStateOf<Silence?>(null) }
        LaunchedEffect(state.patientId, childDevice) {
            silence = null
            val pid = state.patientId ?: return@LaunchedEffect
            var askedAt = 0L
            this@MainActivity.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    val now = System.currentTimeMillis()
                    val last = state.lastUpdateMs
                    if (last <= 0L || now - last <= GlucoseAlert.FRESHNESS_WINDOW_MS) {
                        silence = null; askedAt = 0L
                    } else if (now - askedAt >= 60_000L) {
                        askedAt = now
                        val here = NetworkMonitor.workingNow(this@MainActivity)
                        val seenAge = if (here && !childDevice) app.places.peek(pid).getOrNull() else null
                        silence = Silence.of(here, childDevice, seenAge, System.currentTimeMillis())
                    }
                    delay(15_000L)
                }
            }
        }

        // Celebrations closed in this session (a refresh already in flight may still carry one).
        val challengeSeen = remember { mutableStateListOf<String>() }
        LaunchedEffect(state.patientId, challengeEligible, dataVersion, challengeTick, profileExpectsBasal) {
            val pid = state.patientId
            if (challengeFor != pid) {
                // Never one person's score under another's name.
                challengeState = null; challengeFailed = false; challengeFor = pid
                quizBook = pid?.let { challenge.book(it) } ?: QuizBook()
                challengeLastPct = pid?.let { challenge.lastPct(it) }
            }
            if (!challengeEligible || pid == null) { challengeEntry = null; return@LaunchedEffect }
            challengeLoading = true
            try {
                val st = try {
                    challenge.refresh(pid, state.history, profileExpectsBasal)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.e("Challenge", "refresh failed", e); null
                }
                quizBook = challenge.book(pid)
                if (quizBook.deal == null) { challengeState = null; challengeEntry = null }
                // A memory-only answer (offline) never replaces a fresh one already on screen.
                if (st != null && (st.fresh || challengeState?.fresh != true)) challengeState = st
                if (st?.fresh == true) challengeLastPct = st.current.pct ?: challengeLastPct
                challengeFailed = st?.fresh != true
            } finally {
                challengeLoading = false
            }
        }
        // The extra questions: only those a green day has opened.
        val openQuiz = remember(quizBook, challengeState) { quizBook.opened { challengeState?.isGreenDay(it) == true } }
        // Readings arrive every minute — far too often for a two-week score: every 10 min, app in view.
        val challengeDeal = quizBook.deal?.takeIf { challengeEligible }
        LaunchedEffect(challengeEligible) {
            while (challengeEligible) {
                delay(10 * 60_000L)
                if (this@MainActivity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) challengeTick++
            }
        }

        // Hypo/hyper + fast-curve watchdog. We remember (persisted) which alert we've already
        // alarmed for and which the user dismissed, so the alarm does NOT re-ring on every app
        // launch while still out of range, and the red banner stays hidden after STOP until the
        // glucose recovers. On recovery (NONE) we re-arm for the next episode.
        var currentAlert by remember { mutableStateOf(GlucoseAlert(AlertKind.NONE, 0.0, 0)) }
        var firedAlert by remember { mutableStateOf(store.firedAlert) }
        var ackAlert by remember { mutableStateOf(store.ackAlert) }
        LaunchedEffect(state.current?.timestampMs, state.current?.valueMgDl, recentInsulinIob, iobReady) {
            val raw = GlucoseAlert.of(state.current, state.history)
            // A HIGH only rings when there's actually something to DO (mirrors the dose guard's
            // "aucune insuline" cases), so the alarm never contradicts the analysis:
            //   - IOB not loaded yet (relaunch) -> wait, don't fire off a momentary IOB=0;
            //   - insulin on board and not still climbing -> it's being handled;
            //   - already coming down (falling) -> no correction needed, it self-resolves.
            // A high that keeps RISING despite insulin still alarms. Lows / fast-falls always alert.
            val highHandled = raw.kind == AlertKind.HIGH && (
                !iobReady ||
                (recentInsulinIob >= 0.5 && raw.slope < HIGH_RISING_SLOPE) ||
                raw.slope <= -0.5
            )
            val alert = if (highHandled) GlucoseAlert(AlertKind.NONE, raw.slope, raw.value) else raw
            currentAlert = alert
            val nowA = System.currentTimeMillis()
            // ONE decision function, shared with the background MonitorService — the UI used to carry
            // its own copy of these rules, and the copy had drifted: it re-rang on a timer, so simply
            // opening the app while high was enough to set it off. The bookkeeping is read FRESH from
            // the store (never from a remembered snapshot), because the service rewrites it while the
            // UI is not composing.
            val decision = AlarmEngine.decide(
                alert,
                AlarmEngine.Bookkeeping(
                    store.firedAlert, store.lastAlarmMs, store.lastAlarmValue, store.lastJudgedReadingMs
                ),
                nowA,
                readingMs = state.current?.timestampMs ?: 0L,
            )
            store.firedAlert = decision.book.firedKind
            store.lastAlarmMs = decision.book.lastAlarmMs
            store.lastAlarmValue = decision.book.lastAlarmValue
            store.lastJudgedReadingMs = decision.book.lastJudgedMs
            firedAlert = decision.book.firedKind
            if (decision.recovered) {
                if (ackAlert != null) { ackAlert = null; store.ackAlert = null }
                AlarmService.stop(this@MainActivity)
                return@LaunchedEffect
            }
            if (!decision.ring) return@LaunchedEffect
            ackAlert = null; store.ackAlert = null
            // The local ring is resolved against the user's notification settings (per-type on/off,
            // volume, vibrate, quiet hours). The red banner and the auto-spoken hypo analysis below
            // stay regardless of how the phone alarm is configured.
            val eff = AlarmPolicy.effect(alert.kind, store.alarmSettings(), minuteOfDay(nowA))
            if (eff.ring) {
                val (title, body) = alarmTitleBody(alert, lang, rescueRecent)
                AlarmService.start(this@MainActivity, title, body, eff.volumePct, eff.vibrate)
            }
            // Auto-run the spoken analysis ONLY for a real hypo (LOW) — safety-critical, worth the
            // interruption. For a HIGH the alarm + banner are enough; we don't auto-replace the
            // report (a new analysis reloading by itself is unwelcome).
            if (alert.kind == AlertKind.LOW && store.voiceEnabled && state.patientId != null && store.aiReady) {
                aiLoading = true
                aiText = ""
                val code = lang.code.lowercase()
                val q = urgentQuestion(alert, lang, rescueRecent)
                val gen = ++analysisGen // whatever was on its way must not land over this
                lifecycleScope.launch {
                    try {
                        val r = ai.ask(q, state.history, state.patientId, code, auto = true)
                        if (gen != analysisGen) return@launch
                        aiText = r.text; aiAt = System.currentTimeMillis(); aiLang = code; aiIsReport = false
                        aiDecision = r.decision
                    } catch (e: Exception) {
                        android.util.Log.e("Dashboard", "hypo auto-analyze failed", e)
                        // Fresh timestamp so the error is shown as current, not instantly aged out
                        // into the "refaire une analyse" prompt by the 20-min freshness rule.
                        if (gen == analysisGen && aiText.isBlank()) { aiText = stringsFor(lang).aiError; aiAt = System.currentTimeMillis(); aiLang = code }
                    } finally {
                        if (gen == analysisGen) aiLoading = false
                    }
                }
            }
        }

        // Periodic safety reminder: nudge the user not to follow the AI blindly.
        LaunchedEffect(state.isLoggedIn, consented) {
            // The weekly "Dr Claude can be wrong" reminder is off by default: the full disclaimer is accepted
            // once on the consent screen, and every analysis carries DoseDisclaimer under it, so the
            // warning is present where a dose is actually read, not as a recurring interruption.
            // Flip it back on by restoring the condition below.
            if (false && consented && state.isLoggedIn &&
                System.currentTimeMillis() - store.lastSafetyPromptMs > Safety.SAFETY_PROMPT_INTERVAL_MS
            ) showSafety = true
        }

        // One-time "let the app run in the background" prompt — the keystone for monitoring to keep
        // scanning in standby (esp. Samsung One UI). Offered once; thereafter it's in Notifications.
        LaunchedEffect(state.isLoggedIn, consented) {
            if (consented && state.isLoggedIn && !store.batteryPromptShown &&
                !PowerExemption.isExempt(this@MainActivity)
            ) showBatteryPrompt = true
        }
        // Then, on a child's phone and once, its place for the parents. Never over an alarm.
        var showPlaceAsk by remember { mutableStateOf(false) }
        LaunchedEffect(state.isLoggedIn, consented, deviceRole, showBatteryPrompt, currentAlert.isUrgent) {
            showPlaceAsk = consented && state.isLoggedIn && deviceRole == CredentialsStore.ROLE_CHILD && !store.placeAsked &&
                (store.batteryPromptShown || PowerExemption.isExempt(this@MainActivity)) && !currentAlert.isUrgent &&
                !PlaceSharer.allowed(this@MainActivity)
        }

        CompositionLocalProvider(LocalStrings provides stringsFor(lang), LocalLang provides lang) {
        if (!consented) {
            ConsentScreen(onAccept = {
                store.consentVersion = Safety.CONSENT_VERSION
                store.lastSafetyPromptMs = System.currentTimeMillis()
                consented = true
            })
        } else if (state.isLoggedIn && !addingAccount && deviceRole == null) {
            // Asked ONCE, after the account is connected (we need the followed people to name the one
            // a child device gets pinned to). Never defaulted: guessing wrong is the very error this
            // prevents: an entry logged on someone else's record.
            DeviceRoleScreen(
                lang = lang,
                patients = state.connections.map {
                    RolePatient(it.patientId, "${it.firstName} ${it.lastName}".trim().ifBlank { it.patientId })
                }.sortedBy { it.label.lowercase() },
                onPickParent = {
                    store.deviceRole = CredentialsStore.ROLE_PARENT
                    store.lockedPatientId = null
                    deviceRole = store.deviceRole
                },
                onPickChild = { p ->
                    // Pin to the person the user NAMED, and move the app onto that record right away:
                    // the pin must not default to whoever is active (the account's first person).
                    store.deviceRole = CredentialsStore.ROLE_CHILD
                    store.lockedPatientId = p.patientId
                    deviceRole = store.deviceRole
                    if (p.patientId != state.patientId) {
                        lifecycleScope.launch {
                            ai.stopSpeaking()
                            AlarmService.stop(this@MainActivity)
                            aiText = ""; aiLang = ""; autoGreeted = false
                            repo.switchPatient(p.patientId, p.label)
                            MonitorService.start(this@MainActivity)
                        }
                    }
                }
            )
        } else {
        if (state.isLoggedIn && !addingAccount) {
            Scaffold(bottomBar = {
                // Bottom nav is ALWAYS visible. Profil's ENREGISTRER lifts above the keyboard on its
                // own via Modifier.imePadding() (it clears the keyboard; the nav bar just sits behind
                // it). Do NOT gate the bar on WindowInsets.isImeVisible — that experimental inset
                // misreports as "visible" on some OEM builds (Samsung One UI), which made
                // the whole footer vanish permanently.
                // The Glucose tab's icon + pill follow the live glucose colour. On NO SIGNAL it turns
                // RED (same danger colour as the NO SIGNAL banner) — not knowing the glucose is itself a
                // safety state, so it must stand out from any tab, not sit as a calm neutral green.
                val navStale = state.lastUpdateMs > 0L &&
                    System.currentTimeMillis() - state.lastUpdateMs > GlucoseAlert.FRESHNESS_WINDOW_MS
                val navGlucoseColor = when {
                    navStale -> GlucoseStatus.DANGER.strong
                    else -> state.current?.let { colorFor(it.valueMgDl) } ?: AccentGreen
                }
                // Light the Glucose tab up (coloured even when inactive) on NO SIGNAL, or for a live
                // WARNING/DANGER value; a calm in-range glucose keeps it a normal grey/green tab.
                val navGlucoseAlert = navStale ||
                    (state.current?.let { statusOf(it.valueMgDl) != GlucoseStatus.GOOD } ?: false)
                // Writing a question needs the room, and the page has its own way back.
                if (!chatOpen) DoctorClaudeBottomBar(tab, navGlucoseColor, navGlucoseAlert) {
                    tab = it; showAllHistory = false; showNotifSettings = false; challengeEntry = null; placeOpen = false
                }
            }) { pad ->
                Box(Modifier.padding(pad)) {
                  Column(Modifier.fillMaxSize()) {
                    // GLOBAL "phone offline" banner — visible on EVERY tab. Shown FIRST because no
                    // network is the root cause; the backend-health banner stays hidden while offline.
                    NetworkBanner(lang)
                    // GLOBAL "something fell" banner — visible on EVERY tab. Any backend call that
                    // fails (history/stats/DB/AI/credits) raises it; a later success clears it.
                    ServiceHealthBanner()
                    // GLOBAL "audio is playing" bar with its STOP button — visible on EVERY tab, for
                    // EVERY source (spoken answer, photo scan, analysis, replay). The only stop
                    // control used to live inside a dashboard card that is often not on screen at
                    // all — a spoken answer never fills it, and the meals/insulin tabs, which START
                    // audio themselves, had no way to stop it.
                    AudioPlayingBanner(isSpeaking, lang) { ai.stopSpeaking() }
                    // GLOBAL "new version" banner with its one button (download + install, in the app).
                    // Last of the banners: an update never outranks the glucose.
                    UpdateBanner(lang)
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                    // End of a challenge: "DÉFI RÉUSSI !" and what it won (or "terminé"), once per phone — never
                    // over a ringing alarm, whose banner must stay visible. Like the page, it waits for a green
                    // glucose to open.
                    val cel = challengeState?.celebration
                    val celId = cel?.let { "${state.patientId}:${it.result.index}:${it.rewardEur}" }?.takeIf { it !in challengeSeen }
                    var celOpen by remember(celId) { mutableStateOf(false) }
                    LaunchedEffect(celId, challengeLock == null) { if (challengeLock == null) celOpen = true }
                    if (cel != null && celId != null && celOpen && challengeDeal != null && !currentAlert.isUrgent) {
                        ChallengeCelebrationDialog(cel) {
                            val pid = state.patientId
                            challengeSeen.add(celId)
                            if (pid != null) lifecycleScope.launch {
                                challenge.markCelebrated(pid, cel.result.index, cel.result.pct ?: 0)
                                challengeTick++
                            }
                        }
                    }
                    val entry = challengeEntry
                    if (chatOpen) {
                        BackHandler { chatOpen = false }
                        ChatScreen(
                            state = chatState, lang = lang,
                            onAsk = { app.chat.ask(it, lang.code.lowercase()) },
                            onAgain = { think -> app.chat.again(lang.code.lowercase(), think) },
                            onClear = { app.chat.clear() },
                            onBack = { chatOpen = false },
                            modifier = Modifier.consumeWindowInsets(pad),
                        )
                    } else if (placeOpen) {
                        BackHandler { placeOpen = false }
                        PlaceScreen(
                            people = state.connections.map {
                                RolePatient(it.patientId, "${it.firstName} ${it.lastName}".trim().ifBlank { it.patientId })
                            }.sortedBy { it.label.lowercase() },
                            lang = lang,
                            onBack = { placeOpen = false },
                        )
                    } else if (entry != null && challengeDeal != null) {
                        BackHandler { challengeEntry = null }
                        ChallengeScreen(
                            state = challengeState,
                            quiz = openQuiz,
                            lock = challengeLock,
                            initialTab = entry,
                            canPlay = childDevice,
                            onAnswer = { week, question, choice ->
                                state.patientId?.let { quizBook = challenge.answer(it, week, question, choice) }
                            },
                            onQuizClosed = { challengeTick++ },
                            loading = challengeLoading,
                            failed = challengeFailed,
                            patientName = state.patientName,
                            lang = lang,
                            onBack = { challengeEntry = null },
                            onRefresh = { challengeTick++; lookForUpdate() },
                        )
                    } else if (showNotifSettings) {
                        NotificationSettingsScreen(
                            store = store,
                            lang = lang,
                            onBack = { showNotifSettings = false }
                        )
                    } else if (showAllHistory) {
                        HistoryScreen(
                            history = state.history,
                            patientId = state.patientId,
                            ai = ai,
                            lang = lang,
                            lastUpdateMs = state.lastUpdateMs,
                            onToggleLang = {
                                lang = if (lang == Lang.FR) Lang.ES else Lang.FR
                                store.language = lang.code.lowercase()
                            },
                            onBack = { showAllHistory = false },
                            initialTab = historyInitialTab,
                            challengeStartMs = challengeState?.current?.takeIf { it.started }?.startMs,
                            challengeNumber = challengeState?.current?.takeIf { it.started }?.let { it.index + 1 },
                            onEventClick = { e ->
                                showAllHistory = false
                                if (e.insulin) { openDoseId = e.id; tab = Tab.INSULIN }
                                else { openMealId = e.id; tab = Tab.MEALS }
                            },
                        )
                    } else {
                    // The SAME header as the home, on every tab — only the title changes (the page
                    // name). Keeps the app harmonious. Defined here so it shares the home's callbacks.
                    val tabHeaderSubtitle = if (state.patientName.isNotBlank()) state.patientName else stringsFor(lang).sensor
                    // One counter per tab-visit: bumping it re-runs the screen's loader. The control
                    // lives in the HEADER, left of the language chip, like the home page's — instead
                    // of a second refresh widget of its own under each title.
                    var tabRefresh by remember { mutableStateOf(0) }
                    val tabHeader: @Composable (String, Boolean, Boolean) -> Unit = { title, showLogout, canRefresh ->
                        AppHeader(
                            title = title,
                            subtitle = tabHeaderSubtitle,
                            lang = lang,
                            onToggleLang = {
                                lang = if (lang == Lang.FR) Lang.ES else Lang.FR
                                store.language = lang.code.lowercase()
                            },
                            // Home and advanced History have their own; REPAS / INSULINE / SPORT get
                            // theirs here. Profile auto-saves and has nothing to re-fetch.
                            onRefresh = if (canRefresh) ({ tabRefresh++; lookForUpdate() }) else null,
                            onLogout = if (showLogout) {
                                {
                                    MonitorService.stop(this@MainActivity)
                                    ai.stopSpeaking()
                                    AlarmService.stop(this@MainActivity)
                                    aiText = ""; aiLang = ""
                                    addingAccount = false
                                    repo.logout()
                                }
                            } else null
                        )
                    }
                    when (tab) {
                        Tab.GLUCOSE -> DashboardScreen(
                patientName = state.patientName,
                current = state.current,
                alert = if (currentAlert.isUrgent && currentAlert.kind.name != ackAlert) currentAlert
                        else GlucoseAlert(AlertKind.NONE, 0.0, 0),
                history = graph24,
                events = homeEvents,
                serverAvg = stat24Avg,
                serverTir = stat24Tir,
                serverHigh = stat24High,
                serverLow = stat24Low,
                isLoading = state.isLoading,
                lastUpdateMs = state.lastUpdateMs,
                sensorEndMs = state.sensorEndMs,
                silence = silence,
                challengeDeal = challengeDeal,
                challenge = challengeState,
                challengeLastPct = challengeLastPct,
                challengeLoading = challengeLoading,
                challengeLock = challengeLock,
                challengeQuiz = openQuiz,
                canPlayQuiz = childDevice,
                onOpenChallenge = { challengeEntry = ChallengeTab.CHALLENGE; challengeTick++ },
                onOpenQuiz = { challengeEntry = ChallengeTab.QUIZ; challengeTick++ },
                onOpenChat = if (chatAllowed) ({ chatOpen = true }) else null,
                onPlace = openPlace,
                error = state.error,
                aiText = aiText,
                aiAt = aiAt,
                aiLoading = aiLoading,
                isRecording = isRecording,
                lang = lang,
                onToggleLang = {
                    // Flip the UI language. The LaunchedEffect(lang) above then drops any on-screen
                    // analysis written in the previous language and regenerates it in the new one, so
                    // we never show a French report while the app is in Spanish (or vice-versa).
                    lang = if (lang == Lang.FR) Lang.ES else Lang.FR
                    store.language = lang.code.lowercase()
                },
                // refreshManual, not refresh: the automatic path skips a call that lands too soon
                // after the last one (that spacing is what stops the launch burst earning a 429), and
                // a button that silently does nothing is worse than a wasted request.
                onRefresh = { lifecycleScope.launch { repo.refreshManual() }; lookForUpdate() },
                onLogout = {
                    MonitorService.stop(this@MainActivity)
                    ai.stopSpeaking()
                    AlarmService.stop(this@MainActivity)
                    aiText = ""; aiLang = ""
                    addingAccount = false
                    repo.logout()
                },
                decision = aiDecision,
                onDoseDone = { units, tsMs ->
                    val pid = state.patientId
                    if (pid != null) lifecycleScope.launch {
                        val ok = meals.addInsulin(pid, units, aiDecision?.insulinName, "rapid", tsMs, answersQuestion = true)
                        if (ok) {
                            dataVersion++
                            analyzeNow(false)
                        } else {
                            // A dose that did not reach the table is the one thing that must be said.
                            android.widget.Toast.makeText(
                                this@MainActivity,
                                if (lang == Lang.ES) "Dosis NO registrada. Anótala en la pestaña Insulina." else "Dose NON enregistrée. Note-la dans l'onglet Insuline.",
                                android.widget.Toast.LENGTH_LONG,
                            ).show()
                        }
                    }
                },
                onDoseNotDone = {
                    val pid = state.patientId
                    if (pid != null) lifecycleScope.launch {
                        meals.doseNotDone(pid)
                        analyzeNow(false)
                    }
                },
                onNoRecentInsulin = {
                    val pid = state.patientId
                    if (pid != null) lifecycleScope.launch {
                        meals.confirmNoInsulin(pid)
                        analyzeNow(false)
                    }
                },
                onAnalyze = { analyzeNow(true) },
                onMicClick = {
                    // Tapping PARLER cuts off whatever Doctor Claude is reading aloud right now, so the
                    // mic doesn't record over the AI's own voice (and it's what the user expects).
                    ai.stopSpeaking()
                    when {
                        !store.aiReady -> { aiText = stringsFor(lang).aiNeedsKey; aiLang = lang.code.lowercase() }
                        ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ->
                            // On grant, the launcher starts recording itself — no second tap needed.
                            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        !isRecording -> startVoiceCapture()
                        else -> stopVoiceCapture()
                    }
                },
                onOpenHistory = { historyInitialTab = 0; showAllHistory = true },
                // A tap on a marker opens THAT record's editor on its own tab; a tap anywhere else
                // on the curve still opens the full history (onOpenHistory above).
                onEventClick = { e ->
                    showAllHistory = false
                    if (e.insulin) { openDoseId = e.id; tab = Tab.INSULIN }
                    else { openMealId = e.id; tab = Tab.MEALS }
                },
                // "VOIR TOUT L'HISTORIQUE" lands straight on the HISTORIQUE (readings list) tab.
                onSeeAllHistory = { historyInitialTab = 1; showAllHistory = true },
                onStopAlarm = {
                    AlarmService.stop(this@MainActivity)
                    ai.stopSpeaking()
                    val k = currentAlert.kind.name
                    ackAlert = k; store.ackAlert = k
                },
                onStopVoice = { ai.stopSpeaking() },
                // Read the report aloud: reuse the cached audio if we have it, otherwise speak the
                // text with the on-device voice — so the speaker button still works (and flips to
                // STOP) even after a restart, when the audio is no longer cached in memory.
                onReplayVoice = { if (ai.hasVoice()) ai.replay() else ai.speakText(aiText, lang.code.lowercase()) },
                isSpeaking = isSpeaking,
                predictive = prediction,
                mealNudge = mealNudge,
                onLogMeal = { tab = Tab.MEALS; mealNudge = false },
                rescueRecent = rescueRecent,
                        )
                        Tab.MEALS -> FoodScreen(
                            state.patientId, meals, ai, lang, state.history,
                            header = { tabHeader(stringsFor(lang).tabMeals, false, true) },
                            refreshKey = tabRefresh,
                            onDataChanged = { dataChanged() },
                            openEditId = openMealId, onOpenEditConsumed = { openMealId = null },
                        )
                        Tab.INSULIN -> InsulinScreen(
                            state.patientId, meals, ai, profile, lang, store,
                            currentMgdl = state.current?.valueMgDl,
                            header = { tabHeader(stringsFor(lang).tabInsulin, false, true) },
                            refreshKey = tabRefresh,
                            onDataChanged = { dataChanged() },
                            openEditId = openDoseId, onOpenEditConsumed = { openDoseId = null },
                        )
                        // Sport changes the NEXT dose, so a new session bumps dataVersion like a meal
                        // or an injection does — the dashboard re-analyses instead of standing on an
                        // answer computed before the session was known.
                        Tab.ACTIVITY -> ActivityScreen(
                            patientId = state.patientId,
                            meals = meals,
                            header = { tabHeader(activityStringsFor(lang).tabActivity, false, true) },
                            refreshKey = tabRefresh,
                            onDataChanged = { dataChanged() },
                        )
                        Tab.PROFILE -> ProfileScreen(
                            patientId = state.patientId,
                            service = profile,
                            lang = lang,
                            store = store,
                            profiles = profiles,
                            onSwitchProfile = { em ->
                                lifecycleScope.launch {
                                    ai.stopSpeaking()
                                    AlarmService.stop(this@MainActivity)
                                    aiText = ""; aiLang = ""; autoGreeted = false
                                    repo.switchProfile(em)
                                    profiles = profileItems()
                                    tab = Tab.GLUCOSE
                                }
                            },
                            onAddProfile = { repo.clearError(); addingAccount = true },
                            health = health,
                            onAiSettingsChange = { applyAiSettings() },
                            onVoiceChange = { ai.speakEnabled = it },
                            onRemoveProfile = { em ->
                                lifecycleScope.launch {
                                    repo.removeProfile(em)
                                    profiles = profileItems()
                                }
                            },
                            onClearLocalData = { repo.clearLocalData() },
                            onOpenNotifications = { showNotifSettings = true },
                            // Sorted by NAME, not left in the order Abbott happened to return: that
                            // order changes between two refreshes of the same account, so the rows
                            // swap places under the finger. Tapping a switcher row is what decides
                            // whose record the app is on — a list that reorders itself is a tap on
                            // the wrong person.
                            patients = state.connections.map { c ->
                                PatientChoice(
                                    patientId = c.patientId,
                                    label = "${c.firstName} ${c.lastName}".trim().ifBlank { c.patientId },
                                    active = c.patientId == state.patientId,
                                    // Already in the connections payload — a pinned device can show
                                    // a parent's glucose without switching to (or fetching) anything.
                                    glucose = c.current?.valueMgDl,
                                    readingMs = c.current?.timestampMs ?: 0L,
                                )
                            }.sortedBy { it.label.lowercase() },
                            isChildDevice = store.isChildDevice,
                            onChangeRole = { if (!store.isChildDevice) deviceRole = null },
                            onPlace = openPlace,
                            onSwitchPatient = { pid ->
                                // Belt to the UI's brace: a child device must never switch patient,
                                // whatever path reaches this callback. This is what the role
                                // exists to prevent: a dose logged on the wrong record.
                                if (!store.isChildDevice) {
                                    val nm = state.connections.firstOrNull { it.patientId == pid }
                                        ?.let { "${it.firstName} ${it.lastName}".trim() }
                                        .orEmpty()
                                    lifecycleScope.launch {
                                        ai.stopSpeaking()
                                        AlarmService.stop(this@MainActivity)
                                        aiText = ""; aiLang = ""; autoGreeted = false
                                        repo.switchPatient(pid, nm)
                                        MonitorService.start(this@MainActivity)
                                        tab = Tab.GLUCOSE
                                    }
                                }
                            },
                            onRefreshPatients = {
                                lifecycleScope.launch { if (state.isLoggedIn) repo.refreshConnections() }
                            },
                            header = { tabHeader(stringsFor(lang).tabProfile, true, false) }
                        )
                    }
                    }
                    }
                  }
                }
            }
        } else if (addingAccount) {
            LoginScreen(
                isLoading = state.isLoading,
                error = state.error,
                addMode = true,
                onBack = { repo.clearError(); addingAccount = false },
                onLogin = { email, password ->
                    lifecycleScope.launch {
                        val ok = repo.addAccount(email, password)
                        if (ok) {
                            addingAccount = false
                            aiText = ""; aiLang = ""
                            autoGreeted = false
                            tab = Tab.GLUCOSE
                        }
                        profiles = profileItems()
                    }
                }
            )
        } else {
          // Logged out, a phone can still take a new version (the banner is otherwise in the
          // logged-in scaffold only).
          val pendingUpdate by AppUpdater.state.collectAsStateWithLifecycle()
          Column(Modifier.fillMaxSize()) {
            if (pendingUpdate !is AppUpdater.State.None) Box(Modifier.statusBarsPadding()) { UpdateBanner(lang) }
            Box(Modifier.weight(1f).fillMaxWidth()) {
            LoginScreen(
                isLoading = state.isLoading,
                error = state.error,
                savedProfiles = profiles,
                onPickProfile = { em ->
                    lifecycleScope.launch {
                        aiText = ""; aiLang = ""
                        autoGreeted = false
                        repo.switchProfile(em)
                        profiles = profileItems()
                    }
                },
                onLogin = { email, password ->
                    lifecycleScope.launch {
                        repo.login(email, password)
                        profiles = profileItems()
                    }
                }
            )
            }
          }
        }
        if (showSafety) {
            SafetyModal(onDismiss = {
                store.lastSafetyPromptMs = System.currentTimeMillis()
                showSafety = false
            })
        }
        if (showBatteryPrompt) {
            BatteryExemptionDialog(
                lang = lang,
                onAllow = {
                    // Mark BEFORE launching the system dialog (it bounces us through onStop/onResume,
                    // which would otherwise re-trigger the prompt).
                    store.batteryPromptShown = true
                    showBatteryPrompt = false
                    PowerExemption.request(this@MainActivity)
                },
                onLater = {
                    store.batteryPromptShown = true
                    showBatteryPrompt = false
                }
            )
        }
        if (showPlaceAsk) PlaceAskDialog(lang) { store.placeAsked = true; showPlaceAsk = false }
        }
        }
    }

    /** Counts the returns to the app after more than [LONG_AWAY_MS]. */
    private val longAway = mutableIntStateOf(0)
    private var leftAtMs = 0L

    override fun onStart() {
        super.onStart()
        if (leftAtMs > 0L && SystemClock.elapsedRealtime() - leftAtMs > LONG_AWAY_MS) longAway.intValue++
        // App is in the foreground → the on-screen logic owns the alarm; keep monitoring running.
        MonitorService.appForeground = true
        if (store.token != null) MonitorService.start(this)
    }

    override fun onResume() {
        super.onResume()
        // Opening the app — including tapping the alarm notification — silences the alarm.
        AlarmService.stop(this)
        // Refresh immediately on every foreground so the data is current the instant the user looks,
        // instead of waiting up to a poll cycle: covers opening the app just after the signal
        // came back.
        if (store.token != null) lifecycleScope.launch { repo.refresh() }
        // Back from Android's "allow to install apps" setting, the update carries on by itself.
        AppUpdater.onAppResumed(this)
        // Back from Android's settings: what is shared may have changed.
        app.placeSharer.refresh()
    }

    /** While the app is on screen: a new version on the server? On every opening, then every 5 min, so that
     *  the banner is there without anyone looking for it. */
    private fun watchForUpdates() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    AppUpdater.check(this@MainActivity, AppUpdater.FOREGROUND_EVERY_MS)
                    delay(5 * 60_000L)
                }
            }
        }
    }

    /** Every refresh button also asks for a new version of the app. */
    private fun lookForUpdate() {
        lifecycleScope.launch { AppUpdater.check(this@MainActivity, 0L) }
    }

    override fun onStop() {
        // App going to the background → hand the hypo/hyper alarm over to the MonitorService.
        MonitorService.appForeground = false
        leftAtMs = SystemClock.elapsedRealtime()
        super.onStop()
    }

    override fun onDestroy() {
        super.onDestroy()
        // Deliberately do NOT stop MonitorService here — monitoring must outlive the UI; it stops
        // only on explicit logout.
        ai.release()
        voice.stop()
    }
}

// Alarm ring-policy values are CANONICAL in GlucoseAlert (shared with MonitorService); aliased here
// so the on-screen alarm effect keeps reading the same single source of truth.
private const val SEVERE_LOW = GlucoseAlert.SEVERE_LOW
private const val HIGH_RISING_SLOPE = GlucoseAlert.HIGH_RISING_SLOPE
/** Out of the app for longer than this, the child finds the home back, not the challenge page. */
private const val LONG_AWAY_MS = 5 * 60_000L

/** Carbs eaten within this many minutes are still being absorbed (the clinical "rule of 15"): a LOW
 *  after a recent rescue tells the user to let it act, not to take more. Same value AND same
 *  round-to-minutes rule as RESCUE_WINDOW_MIN / minutesSinceLastRescue in _shared/doseGuard.ts, so
 *  the banner can never contradict the server's spoken analysis. */
private val RESCUE_WINDOW_MIN = GlucoseAlert.RESCUE_WINDOW_MIN.toLong()

/** The urgent, auto-spoken question sent to Doctor Claude (ask) when an alert fires. When sugar was
 *  JUST taken, the question asks whether to wait or re-treat (the server's guard then answers
 *  "let it act" — unless it's a severe low), so the spoken reply matches the on-screen banner. */
private fun urgentQuestion(a: GlucoseAlert, lang: Lang, rescueRecent: Boolean = false): String {
    val es = lang == Lang.ES
    val v = a.value
    val rate = String.format(java.util.Locale.US, "%.1f", kotlin.math.abs(a.slope))
    return when (a.kind) {
        AlertKind.LOW ->
            if (rescueRecent)
                (if (es) "Mi glucosa está en $v mg/dL, pero acabo de tomar azúcar hace unos minutos. ¿Espero a que actúe o tomo más?"
                 else "Ma glycémie est à $v mg/dL, mais je viens de prendre du sucre il y a quelques minutes. Je laisse agir ou j'en reprends ?")
            else if (es) "Urgencia: mi glucosa está en $v mg/dL (hipo). ¿Qué hago AHORA y cuántos terrones de azúcar?"
            else "Urgence : ma glycémie est à $v mg/dL (hypo). Que dois-je faire MAINTENANT et combien de morceaux de sucre ?"
        AlertKind.HIGH ->
            if (es) "Mi glucosa está en $v mg/dL, por encima de 180. ¿Qué hago ahora? ¿Insulina y cuánta?"
            else "Ma glycémie est à $v mg/dL, au-dessus de 180. Que dois-je faire maintenant ? Insuline et combien ?"
        AlertKind.RAPID_FALL ->
            if (es) "Mi glucosa está en $v mg/dL (aún en rango) pero baja rápido (~$rate mg/dL por minuto). No estoy en hipo. ¿Debo preocuparme y qué vigilo?"
            else "Ma glycémie est à $v mg/dL (encore dans la cible) mais descend vite (~$rate mg/dL par minute). Je ne suis pas en hypo. Dois-je m'inquiéter et que dois-je surveiller ?"
        AlertKind.RAPID_RISE ->
            if (es) "Mi glucosa sube rápido (~$rate mg/dL por minuto), ahora $v mg/dL. ¿Qué hago?"
            else "Ma glycémie monte vite (~$rate mg/dL par minute), actuellement $v mg/dL. Que faire ?"
        // The amber zones never auto-ask: they are a heads-up, not an emergency.
        AlertKind.LOW_WARN, AlertKind.HIGH_WARN, AlertKind.NONE -> ""
    }
}

/** Notification title + body for the looping alarm (FR/ES). Used by the UI and the MonitorService.
 *  The LOW body is rescue-aware so it never contradicts the analysis: if sugar was JUST taken (and
 *  it's not a SEVERE low) it says "let it act / recheck" instead of "take sugar now"; a severe low
 *  (< SEVERE_LOW) always says take sugar — a deep hypo must never wait on the AI. */
internal fun alarmTitleBody(a: GlucoseAlert, lang: Lang, rescueRecent: Boolean = false): Pair<String, String> {
    val es = lang == Lang.ES
    return when (a.kind) {
        AlertKind.LOW -> {
            val title = if (es) "⚠ Glucosa BAJA : ${a.value} mg/dL" else "⚠ Glycémie BASSE : ${a.value} mg/dL"
            val severe = a.value in 1 until SEVERE_LOW
            val body = when {
                severe -> if (es) "Hipo. Toma azúcar rápido ya. Toca para el análisis."
                          else "Hypo. Prends du sucre rapide tout de suite. Touche pour l'analyse."
                rescueRecent -> if (es) "Ya tomaste azúcar — deja que actúe y vuelve a medir. Toca para el análisis."
                                else "Tu as déjà pris du sucre — laisse-le agir et recontrôle. Touche pour l'analyse."
                else -> if (es) "Hipo. Toma azúcar rápido. Toca para el análisis."
                        else "Hypo. Prends du sucre rapide. Touche pour l'analyse."
            }
            title to body
        }
        AlertKind.HIGH ->
            (if (es) "⚠ Glucosa ALTA : ${a.value} mg/dL" else "⚠ Glycémie HAUTE : ${a.value} mg/dL") to
                (if (es) "Glucosa alta. Toca para ver si hay que corregir." else "Glycémie haute. Touche pour voir s'il faut corriger.")
        AlertKind.RAPID_FALL ->
            (if (es) "⚠ BAJADA RÁPIDA : ${a.value} mg/dL" else "⚠ CHUTE RAPIDE : ${a.value} mg/dL") to
                (if (es) "Baja rápido. Ten azúcar a mano y vigila. Toca para saber más." else "Ça descend vite. Garde du sucre à portée et surveille. Touche pour en savoir plus.")
        else -> "Dr Claude" to ""
    }
}

/** Local wall-clock minute of day (0..1439) for the alarm's quiet-hours check. Shared by the UI and
 *  the MonitorService so both resolve the same window. */
internal fun minuteOfDay(nowMs: Long): Int {
    val c = java.util.Calendar.getInstance()
    c.timeInMillis = nowMs
    return c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE)
}
