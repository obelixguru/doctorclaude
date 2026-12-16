package com.drclaude.ui

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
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
    val tracker = remember(l.key) { WatchTracker(watch.bits(l.key), l.start, l.seconds) }
    var watched by remember(l.key) { mutableIntStateOf(tracker.seconds) }
    var duration by remember(l.key) { mutableDoubleStateOf(l.seconds.toDouble()) }
    var failed by remember(l.key) { mutableStateOf(false) }
    var position by remember(l.key) { mutableDoubleStateOf(l.start.toDouble()) }
    val need = WatchTracker.needed(duration)
    val markSeen by rememberUpdatedState { onAnswer(course.week, QuizRules.seenId(l.id), 1) }

    // Back from YouTube, when the player could not show the video here: the time away stands for the watching.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, l.key, counting) {
        fun back() {
            val from = watch.away(l.key) ?: return
            watch.setAway(l.key, null)
            if (counting && System.currentTimeMillis() - from >= need * 1000L) markSeen()
        }
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) back() }
        lifecycle.addObserver(observer)
        back()
        onDispose {
            lifecycle.removeObserver(observer)
            watch.keep(l.key, tracker.bits, position.toInt())
        }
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
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp)).background(Color.Black)) {
            // Back where it stopped, inside the passage; from its beginning once it has been watched.
            val start = remember(l.key) {
                val at = if (seen) l.start else maxOf(l.start, watch.position(l.key))
                if (l.isPassage && at >= l.end - 3) l.start else at
            }
            VideoPlayer(
                l.video, start, l.start, l.end,
                onTick = { playing, at, total ->
                    if (!l.isPassage && total > 0) duration = total
                    position = at
                    if (counting && tracker.tick(playing, at)) {
                        watched = tracker.seconds
                        if (watched % 10 == 0) watch.keep(l.key, tracker.bits, at.toInt())
                    }
                },
                onError = { failed = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (canPlay) {
            if (seen) Pill(cs.seen, SeenColor, solid = true, icon = Lucide.CircleCheck)
            else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(TrackGrey)) {
                    val frac = (watched.toFloat() / need).coerceIn(0f, 1f)
                    if (frac > 0f) Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(QuizColor))
                }
                Text(cs.watchedFmt.format(clock(minOf(watched, need)), clock(need)), color = InkMuted, fontSize = 12.sp, lineHeight = 16.sp)
            }
        }
        if (failed) {
            Text(cs.playerError, color = InkPrimary, fontSize = 14.sp, lineHeight = 19.sp)
            OutlinedButton(
                onClick = {
                    watch.setAway(l.key, System.currentTimeMillis())
                    openOnYoutube(ctx, l.video, l.start)
                },
                shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, BorderLight), modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
                Icon(Lucide.ExternalLink, null, tint = InkPrimary, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(8.dp))
                Text(cs.openYoutube, color = InkPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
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

private fun openOnYoutube(ctx: Context, video: String, start: Int) {
    val url = "https://www.youtube.com/watch?v=$video" + if (start > 0) "&t=${start}s" else ""
    try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
    }
}

// ── The player ─────────────────────────────────────────────────────────────────────────────────

/**
 * YouTube's own embedded player, in a WebView: the page around it only tells the app, every second, whether it
 * plays and where. The page is given the app's address as origin, which YouTube asks of players in apps. Nothing
 * else is reachable from it: a link that would leave the page goes nowhere. With a passage ([from] to [end]) the
 * player stops at its end, starts again from its beginning, and is brought back into it when moved outside.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun VideoPlayer(
    video: String, start: Int, from: Int, end: Int,
    onTick: (playing: Boolean, at: Double, total: Double) -> Unit, onError: () -> Unit, modifier: Modifier,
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
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean = request.isForMainFrame
                }
                addJavascriptInterface(PlayerBridge(this, { playing, at, total -> heard = true; tick(playing, at, total) }, { heard = true; error() }), "Player")
                val origin = "https://${c.packageName}"
                loadDataWithBaseURL(origin, playerPage(video, start, from, end, origin), "text/html", "utf-8", null)
                view = this
            }
        },
        onRelease = { it.stopLoading(); it.destroy() },
        modifier = modifier,
    )
}

/** Called from the page, off the main thread: numbers only, handed over on the main thread. */
private class PlayerBridge(
    private val view: WebView,
    private val onTick: (Boolean, Double, Double) -> Unit,
    private val onError: () -> Unit,
) {
    @JavascriptInterface
    fun tick(state: Int, at: Double, total: Double) {
        if (at.isFinite() && total.isFinite()) view.post { onTick(state == 1, at, total) }
    }

    @JavascriptInterface
    fun error(code: Int) {
        view.post { onError() }
    }
}

/** [video] is checked against YouTube's id shape when the course is read (QuizCodec), never trusted raw.
 *  [end] 0: the whole video. */
private fun playerPage(video: String, start: Int, from: Int, end: Int, origin: String): String {
    val s = from.coerceAtLeast(0)
    val e = if (end > s) end else 0
    val passage = if (e > 0) ",end:$e" else ""
    return """
<!DOCTYPE html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
<style>html,body{margin:0;height:100%;background:#000;overflow:hidden}#p{position:absolute;top:0;left:0;width:100%;height:100%}</style>
</head><body><div id="p"></div><script>
var p=null,S=$s,E=$e;
function again(){if(p&&p.cueVideoById)p.cueVideoById(E>0?{videoId:'$video',startSeconds:S,endSeconds:E}:{videoId:'$video',startSeconds:S})}
function onYouTubeIframeAPIReady(){
  p=new YT.Player('p',{width:'100%',height:'100%',videoId:'$video',
    playerVars:{playsinline:1,rel:0,fs:0,iv_load_policy:3,start:${start.coerceAtLeast(0)}$passage,origin:'$origin'},
    events:{onError:function(e){Player.error(e.data||0)},onStateChange:function(e){if(e.data===0)again()}}});
  setInterval(function(){
    if(!p||!p.getPlayerState)return;
    var st=p.getPlayerState(),t=p.getCurrentTime()||0;
    if(st===1&&(t<S-1||(E>0&&t>E+1))){p.seekTo(S,true);return}
    Player.tick(st,t,p.getDuration()||0);
  },1000);
}
function pause(){if(p&&p.pauseVideo)p.pauseVideo()}
</script><script src="https://www.youtube.com/iframe_api"></script></body></html>
""".trimIndent()
}

// ── What this phone remembers of the videos ───────────────────────────────────────────────────────

/** The seconds played of each video, where it stopped, and when it was opened in YouTube instead. Only video ids
 *  and numbers: nothing about anyone. */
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

    fun away(video: String): Long? = prefs.getLong("a_$video", 0L).takeIf { it > 0 }

    fun setAway(video: String, at: Long?) {
        prefs.edit().apply { if (at == null) remove("a_$video") else putLong("a_$video", at) }.apply()
    }
}
