package com.drclaude.ui

import android.annotation.SuppressLint
import android.content.Context
import android.util.Base64
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.drclaude.data.QuizCourse
import com.drclaude.data.QuizRules
import com.drclaude.data.WatchTracker
import com.drclaude.ui.theme.*
import java.util.BitSet

// THE COURSE, in the quiz tab, outside the school programme: a card with its videos in order, then a page per
// video with the player, and the video's questions once it has been watched. The phone counts the seconds
// really played (jumping ahead counts nothing) and says "watched" past 85 %; only then do the questions open,
// and the next video once they are answered. On a parent's phone the videos play too, nothing is counted, and
// the questions open on their solutions. The questions are played by the quiz's own player (QuizUi.kt).

/** Where the course is opened: "course/<lesson>", and "course/<lesson>/quiz" for its questions. */
internal const val COURSE_PART = "course"

private val SeenColor = FlatGreen

/** "30 s" for a passage, "4 min" for a whole video. */
private fun length(seconds: Int, cs: CourseStrings): String? = when {
    seconds <= 0 -> null
    seconds < 60 -> cs.secFmt.format(seconds)
    else -> cs.minFmt.format((seconds + 30) / 60)
}

private fun clock(seconds: Int): String = "%d:%02d".format(seconds / 60, seconds % 60)

/** "1 pt", "2 pts". */
private fun ptsText(of: Double, lang: Lang): String = "${quizPointsText(of, lang)} ${if (of <= 1.0) "pt" else "pts"}"

/** "+0,4 / 1 pt". */
internal fun coursePointsText(won: Double, of: Double, lang: Lang): String = "+${quizPointsText(won, lang)} / ${ptsText(of, lang)}"

internal fun explainCourse(c: QuizCourse, lang: Lang): Explain {
    val cs = courseStringsFor(lang)
    val w = c.quiz
    return Explain(
        Lucide.Bot, c.title.of(lang == Lang.ES), coursePointsText(QuizRules.points(c), c.points, lang), QuizInk,
        cs.ruleFmt.format(ptsText(c.points, lang)),
        listOf(
            ExplainLine(cs.videos, "${c.seenCount} / ${c.lessons.size}"),
            ExplainLine(cs.rightAnswers, "${w.right} / ${w.questions.size}"),
        ),
    )
}

// ── The card ───────────────────────────────────────────────────────────────────────────────────

@Composable
internal fun CourseCard(
    course: QuizCourse, canPlay: Boolean, locked: Boolean, lang: Lang, qs: QuizStrings, onOpen: (String) -> Unit,
) {
    val cs = courseStringsFor(lang)
    val es = lang == Lang.ES
    var expanded by rememberSaveable(course.week) { mutableStateOf(!canPlay || !course.done) }
    var rule by remember { mutableStateOf(false) }
    if (rule) ExplainDialog(explainCourse(course, lang)) { rule = false }
    Surface(color = CardWhite, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderLight), modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = if (expanded) qs.collapse else qs.expand) { expanded = !expanded }
                    .heightIn(min = 58.dp).padding(start = 15.dp, end = 9.dp, top = 9.dp, bottom = 9.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(Modifier.size(36.dp).background(QuizWash, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                    Icon(Lucide.Bot, null, tint = QuizInk, modifier = Modifier.size(20.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(course.title.of(es), color = InkPrimary, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold)
                    Text(cs.seenFmt.format(course.seenCount, course.lessons.size), color = InkMuted, fontSize = 12.sp, lineHeight = 16.sp)
                }
                if (!expanded && canPlay && course.toPlay > 0) QuizCount(course.toPlay, qs)
                Text(
                    coursePointsText(QuizRules.points(course), course.points, lang), color = QuizInk, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { rule = true }.padding(horizontal = 4.dp, vertical = 6.dp),
                )
                Icon(Lucide.Info, null, tint = InkMuted, modifier = Modifier.clip(CircleShape).clickable(role = Role.Button) { rule = true }.padding(4.dp).size(16.dp))
                Icon(if (expanded) Lucide.ChevronUp else Lucide.ChevronDown, null, tint = InkMuted, modifier = Modifier.size(18.dp))
            }
            if (expanded) {
                HorizontalDivider(color = BorderLight)
                if (!canPlay) Column(Modifier.padding(start = 15.dp, end = 15.dp, top = 9.dp, bottom = 3.dp)) {
                    val w = course.quiz
                    Text(
                        if (w.answered == 0 && course.seenCount == 0) qs.notYet else qs.doneFmt.format(w.answered, w.questions.size),
                        color = InkPrimary, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold,
                    )
                    Text(cs.touchForSolutions, color = InkMuted, fontSize = 12.sp, lineHeight = 17.sp)
                }
                for (i in course.lessons.indices) {
                    if (i > 0) HorizontalDivider(modifier = Modifier.padding(start = 60.dp, end = 15.dp), color = BorderLight)
                    LessonRow(course, i, canPlay, locked, lang, cs, qs) { onOpen("$COURSE_PART/${course.lessons[i].id}") }
                }
            }
        }
    }
}

@Composable
private fun LessonRow(
    course: QuizCourse, i: Int, canPlay: Boolean, locked: Boolean, lang: Lang, cs: CourseStrings, qs: QuizStrings, onOpen: () -> Unit,
) {
    val l = course.lessons[i]
    val w = course.quizOf(l)
    val seen = course.seen(l)
    // On the child's phone the videos come in order.
    val closed = canPlay && !course.opens(i)
    val finished = seen && w.done
    Row(
        Modifier.fillMaxWidth().clickable(enabled = !closed, role = Role.Button, onClickLabel = if (!canPlay || finished) qs.review else qs.play, onClick = onOpen)
            .heightIn(min = 56.dp).padding(horizontal = 15.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier.size(33.dp).background(if (seen) lerp(CardWhite, SeenColor, 0.16f) else LightBg, RoundedCornerShape(9.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (seen) Icon(Lucide.Check, null, tint = inkOf(SeenColor), modifier = Modifier.size(17.dp))
            else Text("${i + 1}", color = if (closed) InkDim else InkMuted, fontSize = 14.sp, fontWeight = FontWeight.Black)
        }
        Column(Modifier.weight(1f)) {
            Text(
                l.title.of(lang == Lang.ES), color = if (closed) InkMuted else InkPrimary, fontSize = 15.sp, lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            val sub = when {
                closed -> cs.lockedLesson
                !canPlay && !seen -> listOfNotNull(length(l.seconds, cs), cs.notSeen).joinToString(" · ")
                else -> listOfNotNull(length(l.seconds, cs), l.channel.takeIf { it.isNotBlank() }).joinToString(" · ")
            }
            if (sub.isNotBlank()) Text(sub, color = InkMuted, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (canPlay && w.chances > 0) {
            Icon(Lucide.Again, qs.again, tint = inkOf(FlatOrange), modifier = Modifier.size(14.dp))
            Text("${w.chances}", color = inkOf(FlatOrange), fontSize = 12.sp)
        }
        if (w.answered > 0) Text("${w.right}/${w.questions.size}", color = QuizInk, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        else if (canPlay && seen && w.toPlay > 0) QuizCount(w.toPlay, qs)
        Icon(
            when { locked || closed -> Lucide.Lock; finished -> Lucide.Check; else -> Lucide.ChevronRight }, null,
            tint = when { locked || closed -> InkDim; finished -> AccentGreen; else -> InkMuted }, modifier = Modifier.size(17.dp),
        )
    }
}

// ── One video ──────────────────────────────────────────────────────────────────────────────────

/** Where the player is, as its page tells it. */
private enum class Phase { LOADING, READY, PLAYING, BUFFERING, PAUSED, DONE }

/** YouTube's states (-1 unstarted, 0 ended, 1 playing, 2 paused, 3 buffering, 5 cued); the page says 0 at the
 *  passage's end too. */
private fun phaseOf(state: Int, started: Boolean): Phase = when (state) {
    1 -> Phase.PLAYING
    3 -> Phase.BUFFERING
    0 -> Phase.DONE
    2 -> if (started) Phase.PAUSED else Phase.READY
    else -> Phase.READY
}

@Composable
internal fun CourseLessonPage(
    course: QuizCourse, index: Int, canPlay: Boolean, lang: Lang, qs: QuizStrings,
    onAnswer: (Int, String, Int) -> Unit, onQuiz: () -> Unit,
) {
    val cs = courseStringsFor(lang)
    val es = lang == Lang.ES
    val l = course.lessons[index]
    val ctx = LocalContext.current
    val watch = remember { CourseWatch(ctx) }
    val seen = course.seen(l)
    val counting = canPlay && !seen
    // A passage counts its own seconds only; the whole video goes by what the player says it lasts.
    val tracker = remember(l.key) { WatchTracker(watch.bits(l.key), l.from, kotlin.math.ceil(l.length).toInt()) }
    var watched by remember(l.key) { mutableIntStateOf(tracker.seconds) }
    var duration by remember(l.key) { mutableDoubleStateOf(l.length) }
    var failed by remember(l.key) { mutableStateOf(false) }
    // Back where it stopped, inside the passage; from its beginning once it has been watched.
    val start = remember(l.key) {
        val at = if (seen) l.from else maxOf(l.from, watch.position(l.key).toDouble())
        if (l.isPassage && at >= l.end - 3) l.from else at
    }
    var position by remember(l.key) { mutableDoubleStateOf(start) }
    var phase by remember(l.key) { mutableStateOf(Phase.LOADING) }
    var started by remember(l.key) { mutableStateOf(false) }
    var reload by remember(l.key) { mutableIntStateOf(0) }
    val player = remember(l.key) { PlayerHandle() }
    val need = WatchTracker.needed(duration)
    val markSeen by rememberUpdatedState { onAnswer(course.week, QuizRules.seenId(l.id), 1) }

    DisposableEffect(l.key) {
        onDispose { watch.keep(l.key, tracker.bits, position.toInt()) }
    }
    LaunchedEffect(watched, need, counting) { if (counting && watched >= need) markSeen() }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column {
            Text(cs.lessonFmt.format(index + 1, course.lessons.size), color = InkMuted, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold)
            Text(l.title.of(es), color = InkPrimary, fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = (-0.3).sp, fontWeight = FontWeight.Black)
            val meta = listOfNotNull(l.channel.takeIf { it.isNotBlank() }, length(l.seconds, cs)).joinToString(" · ")
            if (meta.isNotBlank()) Text(meta, color = InkMuted, fontSize = 13.sp, lineHeight = 18.sp)
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp)).background(Color.Black)) {
                key(reload) {
                    VideoPlayer(
                        l.video, start, l.from, l.end, player,
                        onTick = { state, at, total ->
                            if (!l.isPassage && total > 0) duration = total
                            position = at
                            if (state == 1) started = true
                            phase = phaseOf(state, started)
                            if (counting && tracker.tick(state == 1, at)) {
                                watched = tracker.seconds
                                if (watched % 10 == 0) watch.keep(l.key, tracker.bits, at.toInt())
                            }
                        },
                        onError = { failed = true },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                VideoCover(phase, failed, onPlay = { player.play() }, onPause = { player.pause() })
            }
            // The passage, from its first second to its last: touched or dragged, the video goes there.
            val span = if (l.isPassage) l.length else duration
            SeekBar(
                at = (position - l.from).coerceIn(0.0, maxOf(span, 0.0)), length = span, enabled = !failed && phase != Phase.LOADING,
                onSeek = { t ->
                    position = l.from + t
                    player.seek(l.from + t)
                },
            )
        }
        if (canPlay) {
            if (seen) Pill(cs.seen, SeenColor, solid = true, icon = Lucide.CircleCheck)
            else Text(cs.watchedFmt.format(clock(minOf(watched, need)), clock(need)), color = InkMuted, fontSize = 12.sp, lineHeight = 16.sp)
        }
        if (failed) {
            Text(cs.playerError, color = InkPrimary, fontSize = 14.sp, lineHeight = 19.sp)
            OutlinedButton(
                onClick = { failed = false; phase = Phase.LOADING; started = false; reload++ },
                shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, BorderLight), modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
                Icon(Lucide.Again, null, tint = InkPrimary, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(8.dp))
                Text(cs.retry, color = InkPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }
        // What to keep in mind: once it is watched, as a reminder before the questions.
        val about = l.about?.of(es)
        if (!about.isNullOrBlank() && (seen || !canPlay)) Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(QuizColor.copy(alpha = 0.08f)).padding(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Icon(Lucide.Lightbulb, null, tint = QuizInk, modifier = Modifier.size(18.dp))
                Text(cs.recap, color = QuizInk, fontSize = 14.sp, fontWeight = FontWeight.Black)
            }
            Spacer(Modifier.height(6.dp))
            Text(about, color = InkPrimary, fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
        }
        val w = course.quizOf(l)
        if (w.questions.isNotEmpty()) when {
            !canPlay -> BigButton(qs.solutions, QuizColor, Lucide.Lesson, onQuiz)
            !seen -> Button(
                onClick = {}, enabled = false, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().height(50.dp),
                colors = ButtonDefaults.buttonColors(disabledContainerColor = TrackGrey, disabledContentColor = InkMuted),
            ) {
                Icon(Lucide.Lock, null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(8.dp))
                Text(cs.watchFirst, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            w.done -> BigButton(cs.review, QuizColor, Lucide.Lesson, onQuiz)
            else -> BigButton(
                cs.quizFmt.format(if (w.toPlay == 1) qs.oneQuestion else qs.questionsFmt.format(w.toPlay)), QuizColor, Lucide.GraduationCap, onQuiz,
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

/**
 * Over the video, always: every touch lands here and never reaches YouTube's player, so nothing in it can be
 * opened (no channel, no other video, no YouTube). A touch plays or pauses; our own button says which.
 */
@Composable
private fun VideoCover(phase: Phase, failed: Boolean, onPlay: () -> Unit, onPause: () -> Unit) {
    val ready = !failed && phase != Phase.LOADING
    Box(
        Modifier.fillMaxSize().pointerInput(phase, failed) {
            detectTapGestures {
                if (!ready) return@detectTapGestures
                if (phase == Phase.PLAYING || phase == Phase.BUFFERING) onPause() else onPlay()
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        when {
            failed -> Unit
            phase == Phase.LOADING || phase == Phase.BUFFERING ->
                CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(40.dp))
            phase != Phase.PLAYING -> Box(
                Modifier.size(64.dp).background(Color.Black.copy(alpha = 0.6f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (phase == Phase.DONE) Lucide.Replay else Lucide.Play, null, tint = Color.White, modifier = Modifier.size(28.dp))
            }
        }
    }
}

/** The purple bar under the video: where it is in the passage, and the place to touch or drag to move in it. */
@Composable
private fun SeekBar(at: Double, length: Double, enabled: Boolean, onSeek: (Double) -> Unit) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val frac = drag ?: if (length > 0) (at / length).toFloat().coerceIn(0f, 1f) else 0f
    val seekNow by rememberUpdatedState(onSeek)
    val len by rememberUpdatedState(length)
    Column {
        Box(
            Modifier.fillMaxWidth().height(30.dp).pointerInput(enabled) {
                if (!enabled) return@pointerInput
                fun at(x: Float) = (x / size.width).coerceIn(0f, 1f)
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    drag = at(down.position.x)
                    do {
                        val e = awaitPointerEvent()
                        val c = e.changes.firstOrNull { it.id == down.id } ?: break
                        if (c.pressed) { drag = at(c.position.x); c.consume() }
                    } while (c.pressed)
                    drag?.let { if (len > 0) seekNow(it * len) }
                    drag = null
                }
            },
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(TrackGrey)) {
                if (frac > 0f) Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(QuizColor))
            }
            // The knob, centred on the place.
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val knob = if (drag != null) 18.dp else 14.dp
                Box(
                    Modifier.offset(x = (maxWidth - knob) * frac).size(knob)
                        .background(if (enabled) QuizColor else TrackGrey, CircleShape),
                )
            }
        }
        Row(Modifier.fillMaxWidth()) {
            // Rounded, as the lesson's own "38 s": a passage of 37.9 s reads 0:38 at both ends of the bar.
            Text(clock(kotlin.math.round(frac * length).toInt()), color = InkMuted, fontSize = 12.sp, lineHeight = 16.sp)
            Spacer(Modifier.weight(1f))
            if (length > 0) Text(clock(kotlin.math.round(length).toInt()), color = InkMuted, fontSize = 12.sp, lineHeight = 16.sp)
        }
    }
}

// ── The player ─────────────────────────────────────────────────────────────────────────────────

/** What the app asks of the page: play, pause, go to a second of the video. */
private class PlayerHandle {
    var view: WebView? = null
    fun play() = run("play()")
    fun pause() = run("pause()")
    fun seek(to: Double) = run("seek(${"%.2f".format(java.util.Locale.US, to)})")
    private fun run(js: String) { view?.evaluateJavascript(js, null) }
}

/**
 * YouTube's own embedded player, in a WebView, without its controls: the app draws its own (VideoCover, SeekBar)
 * and drives the player through its API. The page tells the app, five times a second, what it does and where.
 * [from] and [end] are to the tenth of a second: the page looks twenty times a second, and stops the video
 * within a twentieth of a second of [end].
 * No touch ever reaches it (VideoCover is above it, and the view itself drops them), and a link that would leave
 * the page goes nowhere. The page is given the app's address as origin, which YouTube asks of players in apps.
 * With a passage ([from] to [end]) the page stops the video on its last second, and moves it back inside if it
 * ever finds it outside.
 */
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
private fun VideoPlayer(
    video: String, start: Double, from: Double, end: Double, handle: PlayerHandle,
    onTick: (state: Int, at: Double, total: Double) -> Unit, onError: () -> Unit, modifier: Modifier,
) {
    val tick by rememberUpdatedState(onTick)
    val error by rememberUpdatedState(onError)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var view by remember { mutableStateOf<WebView?>(null) }
    // Nothing heard from the player for a while: it will not come.
    var heard by remember(video) { mutableStateOf(false) }
    LaunchedEffect(video) {
        kotlinx.coroutines.delay(20_000)
        if (!heard) error()
    }
    DisposableEffect(lifecycle, view) {
        val observer = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_PAUSE -> { view?.evaluateJavascript("pause()", null); view?.onPause() }
                Lifecycle.Event.ON_RESUME -> view?.onResume()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    AndroidView(
        factory = { c ->
            WebView(c).apply {
                // Compose would add it as WRAP_CONTENT, and a WebView of that height lays its page out 0 px
                // high: YouTube's player, at height 100 %, was there but invisible, a black box.
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                setBackgroundColor(android.graphics.Color.BLACK)
                isFocusable = false
                isFocusableInTouchMode = false
                isLongClickable = false
                setOnTouchListener { _, _ -> true }
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.setSupportMultipleWindows(false)
                settings.javaScriptCanOpenWindowsAutomatically = false
                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean = request.isForMainFrame
                }
                addJavascriptInterface(PlayerBridge(this, { state, at, total -> heard = true; tick(state, at, total) }, { heard = true; error() }), "Player")
                val origin = "https://${c.packageName}"
                loadDataWithBaseURL(origin, playerPage(video, start, from, end, origin), "text/html", "utf-8", null)
                view = this
                handle.view = this
            }
        },
        onRelease = { if (handle.view === it) handle.view = null; it.stopLoading(); it.destroy() },
        modifier = modifier,
    )
}

/** Called from the page, off the main thread: numbers only, handed over on the main thread. */
private class PlayerBridge(
    private val view: WebView,
    private val onTick: (Int, Double, Double) -> Unit,
    private val onError: () -> Unit,
) {
    @JavascriptInterface
    fun tick(state: Int, at: Double, total: Double) {
        if (at.isFinite() && total.isFinite()) view.post { onTick(state, at, total) }
    }

    @JavascriptInterface
    fun error(code: Int) {
        view.post { onError() }
    }
}

/** [video] is checked against YouTube's id shape when the course is read (QuizCodec), never trusted raw.
 *  [end] 0: the whole video. Until the video first plays, and once the passage is over, the page shows the
 *  video's picture rather than the player, which would show YouTube's title, links and suggestions. */
private fun playerPage(video: String, start: Double, from: Double, end: Double, origin: String): String {
    val s = from.coerceAtLeast(0.0)
    val e = if (end > s) end else 0.0
    return """
<!DOCTYPE html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
<style>html,body{margin:0;height:100%;background:#000;overflow:hidden}
#p,#c{position:absolute;top:0;left:0;width:100%;height:100%;border:0;pointer-events:none}
#c{background:#000 url(https://i.ytimg.com/vi/$video/hqdefault.jpg) center/cover no-repeat}
#c.off{display:none}</style>
</head><body><div id="p"></div><div id="c"></div><script>
var p=null,S=$s,E=$e,done=false,n=0,c=document.getElementById('c');
function state(){return p&&p.getPlayerState?p.getPlayerState():-1}
function now(){return p&&p.getCurrentTime?(p.getCurrentTime()||0):0}
function tell(){
  var st=state();
  if(st===1)c.className='off';else if(done)c.className='';
  Player.tick(done?0:st,done&&E>0?E:now(),p&&p.getDuration?(p.getDuration()||0):0);
}
function onYouTubeIframeAPIReady(){
  p=new YT.Player('p',{width:'100%',height:'100%',videoId:'$video',
    playerVars:{controls:0,disablekb:1,playsinline:1,rel:0,fs:0,iv_load_policy:3,start:${start.coerceAtLeast(0.0).toInt()},origin:'$origin'},
    events:{onReady:tell,onError:function(e){Player.error(e.data||0)},onStateChange:function(e){if(e.data===0)done=true;tell()}}});
  setInterval(function(){
    if(!p||!p.getPlayerState)return;
    var st=state(),t=now();
    if(st===1&&E>0&&t>=E-0.05){p.pauseVideo();done=true;tell();return}
    if(st===1&&(t<S-0.3||(E>0&&t>E+0.5))){p.seekTo(S,true);return}
    if(++n%4===0)tell();
  },50);
}
function play(){
  if(!p||!p.playVideo)return;
  if(done||(E>0&&now()>=E-0.3)){done=false;p.seekTo(S,true)}
  p.playVideo();
}
function pause(){if(p&&p.pauseVideo)p.pauseVideo()}
function seek(x){if(!p||!p.seekTo)return;done=false;p.seekTo(x,true);tell()}
</script><script src="https://www.youtube.com/iframe_api"></script></body></html>
""".trimIndent()
}

// ── What this phone remembers of the videos ───────────────────────────────────────────────────────

/** The seconds played of each video and where it stopped. Only video ids and numbers: nothing about anyone. */
private class CourseWatch(ctx: Context) {
    private val prefs = ctx.applicationContext.getSharedPreferences("course_watch", Context.MODE_PRIVATE)

    fun bits(video: String): BitSet =
        prefs.getString("b_$video", null)?.let { runCatching { BitSet.valueOf(Base64.decode(it, Base64.NO_WRAP)) }.getOrNull() } ?: BitSet()

    fun position(video: String): Int = prefs.getInt("p_$video", 0)

    fun keep(video: String, bits: BitSet, position: Int) {
        prefs.edit()
            .putString("b_$video", Base64.encodeToString(bits.toByteArray(), Base64.NO_WRAP))
            .putInt("p_$video", maxOf(0, position - 3))
            .apply()
    }
}
