package com.drclaude.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.drclaude.MechabeticsApp
import com.drclaude.ai.PlaceSeen
import com.drclaude.ai.PlaceStatus
import com.drclaude.data.PlaceSharer
import com.drclaude.ui.theme.*
import kotlinx.coroutines.delay
import java.util.Locale

// THE CHILD'S PLACE. On the parent's phone, a map. On the child's phone, a card that says in plain words that the
// parents see it, and whether they do right now. Nothing here shows a parent's place: no phone ever sends one.

/** After this long without a word, the phone is off, or has no network. */
private const val SILENT_MS = 15 * 60_000L
private const val READ_EVERY_MS = 15_000L

/** The parent's phone only. Shows whoever among [people] has a phone that shares its place. */
@Composable
fun PlaceScreen(people: List<RolePatient>, lang: Lang, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val places = (LocalContext.current.applicationContext as MechabeticsApp).places
    val owner = LocalLifecycleOwner.current
    var seen by remember { mutableStateOf<Map<String, PlaceSeen>>(emptyMap()) }
    var asked by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(people.map { it.patientId }) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                // Everyone until somebody shares; then only those who do.
                val results = people.filter { seen.isEmpty() || it.patientId in seen }.associate { it.patientId to places.get(it.patientId) }
                seen = seen + results.mapNotNull { (id, r) -> r.getOrNull()?.let { id to it } }
                failed = results.values.any { it.isFailure }
                asked = true
                delay(READ_EVERY_MS)
            }
        }
    }
    val sharing = people.filter { it.patientId in seen }
    val person = sharing.firstOrNull { it.patientId == chosen } ?: sharing.firstOrNull()
    PlaceView(
        name = person?.label, seen = person?.let { seen[it.patientId] }, loading = !asked, failed = failed, lang = lang,
        others = sharing.filter { it != person }, onChoose = { chosen = it.patientId }, onBack = onBack, modifier = modifier,
    )
}

@Composable
internal fun PlaceView(
    name: String?, seen: PlaceSeen?, loading: Boolean, failed: Boolean, lang: Lang,
    others: List<RolePatient> = emptyList(), onChoose: (RolePatient) -> Unit = {}, onBack: () -> Unit, modifier: Modifier = Modifier,
) {
    val ps = placeStringsFor(lang)
    Column(modifier.fillMaxSize().background(LightBg)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BackButton(onBack)
            Text(name ?: ps.title, color = InkPrimary, fontSize = 18.sp, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
            for (o in others) TextButton(onClick = { onChoose(o) }) {
                Text(o.label, color = AccentGreen, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }
        val place = seen?.place
        if (seen == null || place == null) NoPlace(
            when {
                loading -> ps.waiting
                seen?.status == PlaceStatus.NO_PERMISSION -> ps.noPermission
                seen?.status == PlaceStatus.GPS_OFF -> ps.gpsOff
                failed -> ps.notRead
                else -> ps.none
            },
            Modifier.weight(1f),
        ) else PlaceOnMap(name, seen, place, failed, ps, Modifier.weight(1f))
    }
}

@Composable
private fun NoPlace(why: String, modifier: Modifier) {
    Box(modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(Lucide.MapPin, null, tint = InkDim, modifier = Modifier.size(34.dp))
            Text(why, color = InkMuted, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun PlaceOnMap(name: String?, seen: PlaceSeen, place: com.drclaude.data.Place, failed: Boolean, ps: PlaceStrings, modifier: Modifier) {
    val context = LocalContext.current
    val since = (rememberNow(10_000L) - seen.readAtMs).coerceAtLeast(0L)
    val map = remember(name) { MapView(place.lat, place.lon, 16.0) }
    LaunchedEffect(place.lat, place.lon) { if (!map.moved) map.goTo(place.lat, place.lon) }
    Column(modifier) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            OsmMap(map, place.lat, place.lon, place.precisionM, Modifier.fillMaxSize())
            Text(
                "© OpenStreetMap contributors", color = InkPrimary, fontSize = 10.sp,
                modifier = Modifier.align(Alignment.BottomEnd).background(Color.White.copy(alpha = 0.8f))
                    .clickable { show(context, "https://www.openstreetmap.org/copyright") }.padding(horizontal = 6.dp, vertical = 3.dp),
            )
            Column(Modifier.align(Alignment.TopEnd).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MapButton(Lucide.Plus) { map.zoomBy(1.0) }
                MapButton(Lucide.Minus) { map.zoomBy(-1.0) }
                if (map.moved) MapButton(Lucide.Locate) { map.goTo(place.lat, place.lon) }
            }
        }
        val silent = seen.seenAgeMs + since
        val warning = when {
            seen.status == PlaceStatus.NO_PERMISSION -> ps.noPermission
            seen.status == PlaceStatus.GPS_OFF -> ps.gpsOff
            failed && since > 60_000L -> ps.notRead
            silent > SILENT_MS -> ps.silentFmt.format(agoText(silent, ps))
            else -> null
        }
        if (warning != null) Text(
            warning, color = Color.White, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.fillMaxWidth().background(FlatOrange).padding(horizontal = 16.dp, vertical = 10.dp),
        )
        Row(
            Modifier.fillMaxWidth().background(CardWhite).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    agoText(seen.placeAgeMs + since, ps).replaceFirstChar { it.uppercase() },
                    color = InkPrimary, fontSize = 16.sp, fontWeight = FontWeight.Black,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (place.precisionM > 0) Text(ps.precisionFmt.format(place.precisionM), color = InkMuted, fontSize = 12.sp)
                    if (place.battery >= 0) {
                        val tint = if (place.battery <= 15) FlatRed else InkMuted
                        Icon(Lucide.Battery, null, tint = tint, modifier = Modifier.size(15.dp))
                        Text("${place.battery} %", color = tint, fontSize = 12.sp)
                    }
                }
            }
            Button(
                onClick = {
                    val at = String.format(Locale.US, "%.6f,%.6f", place.lat, place.lon)
                    show(context, "geo:$at?q=$at")
                },
                colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = Color.White), shape = RoundedCornerShape(50),
            ) {
                Icon(Lucide.Route, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(7.dp))
                Text(ps.route, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun MapButton(icon: ImageVector, onClick: () -> Unit) {
    Surface(
        color = CardWhite, shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, BorderLight),
        modifier = Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick),
    ) { Box(contentAlignment = Alignment.Center) { Icon(icon, null, tint = InkPrimary, modifier = Modifier.size(20.dp)) } }
}

private fun show(context: Context, address: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** The way to the map, in the parent's profile. */
@Composable
fun PlaceRow(lang: Lang, onClick: () -> Unit) {
    val ps = placeStringsFor(lang)
    PlaceCard(ps.parentRow, ps.parentRowSub, AccentGreen, Modifier.clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick)) {
        Icon(Lucide.ChevronRight, null, tint = InkMuted, modifier = Modifier.size(18.dp))
    }
}

/** On the child's own phone: what the parents see, said plainly. */
@Composable
fun PlaceShareCard(lang: Lang) {
    val context = LocalContext.current
    val sharer = (context.applicationContext as MechabeticsApp).placeSharer
    val status by sharer.status.collectAsStateWithLifecycle()
    val ps = placeStringsFor(lang)
    val ask = rememberPlacePermission { sharer.refresh() }
    LaunchedEffect(Unit) { sharer.refresh() }
    val says = when (status) {
        PlaceStatus.NO_PERMISSION -> ps.childOff
        PlaceStatus.GPS_OFF -> ps.childGpsOff
        else -> ps.childOn
    }
    PlaceCard(ps.childTitle, says, if (status == PlaceStatus.ON) AccentGreen else InkMuted) {
        when (status) {
            PlaceStatus.NO_PERMISSION -> TextButton(onClick = ask) { Text(ps.childAllow, color = AccentGreen, fontWeight = FontWeight.Bold) }
            PlaceStatus.GPS_OFF -> TextButton(onClick = {
                runCatching { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }) { Text(ps.childTurnOn, color = AccentGreen, fontWeight = FontWeight.Bold) }
            else -> Unit
        }
    }
}

@Composable
private fun PlaceCard(title: String, says: String, tint: Color, modifier: Modifier = Modifier, end: @Composable () -> Unit) {
    Surface(color = CardWhite, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, BorderLight), modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Lucide.MapPin, null, tint = tint, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(title, color = InkPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text(says, color = InkMuted, fontSize = 11.sp, lineHeight = 15.sp)
            }
            end()
        }
    }
}

/** Asked once on the child's phone; the card in Profile stays. */
@Composable
fun PlaceAskDialog(lang: Lang, onDone: () -> Unit) {
    val ps = placeStringsFor(lang)
    val sharer = (LocalContext.current.applicationContext as MechabeticsApp).placeSharer
    val ask = rememberPlacePermission { sharer.refresh(); onDone() }
    AlertDialog(
        onDismissRequest = onDone,
        icon = { Icon(Lucide.MapPin, null, tint = AccentGreen, modifier = Modifier.size(26.dp)) },
        title = { Text(ps.askTitle, color = InkPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold) },
        text = { Text(richText(ps.askText), color = InkMuted, fontSize = 14.sp, lineHeight = 20.sp) },
        confirmButton = { TextButton(onClick = ask) { Text(ps.askOk, color = AccentGreen, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDone) { Text(ps.later, color = InkMuted) } },
        containerColor = CardWhite,
    )
}

/**
 * Android asks in two steps: while the app is open, then all the time. A question Android no longer shows (refused twice)
 * comes back at once without a word: the app's own settings page is then the only way, so it opens.
 */
@Composable
private fun rememberPlacePermission(onDone: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val done by rememberUpdatedState(onDone)
    var askedAt by remember { mutableLongStateOf(0L) }
    fun settle() {
        if (!PlaceSharer.allowed(context) && SystemClock.elapsedRealtime() - askedAt < 400L) runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        done()
    }
    val always = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { settle() }
    fun askAlways() {
        askedAt = SystemClock.elapsedRealtime()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !PlaceSharer.allowed(context)) always.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        else done()
    }
    val first = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (PlaceSharer.whileOpen(context)) askAlways() else settle()
    }
    return {
        askedAt = SystemClock.elapsedRealtime()
        if (PlaceSharer.whileOpen(context)) askAlways()
        else first.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }
}
