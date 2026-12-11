package com.drclaude.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.drclaude.BuildConfig
import com.drclaude.ui.theme.FlatBlue
import okhttp3.Cache
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.tan

// A MAP, drawn from the tiles of OpenStreetMap: no map library, no key, no account. The tile server is a gift with a few
// rules (https://operations.osmfoundation.org/policies/tiles/): a name in the User-Agent, what was received is kept,
// nothing is loaded in advance, and "© OpenStreetMap contributors" stays on screen (PlaceScreen).

/** What the map shows. The whole world is a square of side 1 (Web Mercator). */
class MapView(lat: Double, lon: Double, zoom: Double) {
    var x by mutableDoubleStateOf(xOf(lon))
    var y by mutableDoubleStateOf(yOf(lat))
    var zoom by mutableDoubleStateOf(zoom)
    /** The hand has moved the map: it stops following the phone until asked again. */
    var moved by mutableStateOf(false)

    fun goTo(lat: Double, lon: Double) { x = xOf(lon); y = yOf(lat); moved = false }
    fun zoomBy(d: Double) { zoom = (zoom + d).coerceIn(MIN_ZOOM, MAX_ZOOM) }

    companion object {
        const val MIN_ZOOM = 3.0
        const val MAX_ZOOM = 19.0
        fun xOf(lon: Double) = (lon + 180.0) / 360.0
        fun yOf(lat: Double): Double = (1.0 - asinh(tan(lat.coerceIn(-85.0, 85.0) * PI / 180.0)) / PI) / 2.0
        /** Metres across the whole world at this latitude. */
        fun worldMetres(lat: Double) = 40_075_016.686 * cos(lat * PI / 180.0)
    }
}

@Composable
fun OsmMap(view: MapView, lat: Double, lon: Double, precisionM: Int, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val tiles = remember { Tiles.of(context) }
    // Drawn larger on a dense screen, or the street names could not be read.
    val base = 256f * (LocalDensity.current.density / 1.4f).coerceAtLeast(1f)
    Canvas(
        modifier.clipToBounds()
            .pointerInput(view) {
                detectTransformGestures { centroid, pan, pinch, _ ->
                    val fromX = centroid.x - size.width / 2f
                    val fromY = centroid.y - size.height / 2f
                    // The point under the fingers stays under the fingers.
                    val before = base * 2.0.pow(view.zoom)
                    val px = view.x + fromX / before
                    val py = view.y + fromY / before
                    view.zoomBy(log2(pinch.toDouble()))
                    val after = base * 2.0.pow(view.zoom)
                    view.x = px - (fromX + pan.x) / after
                    view.y = (py - (fromY + pan.y) / after).coerceIn(0.0, 1.0)
                    view.moved = true
                }
            }
            .pointerInput(view) { detectTapGestures(onDoubleTap = { view.zoomBy(1.0) }) },
    ) {
        tiles.version.intValue // read here: a tile that arrives draws the map again
        val z = floor(view.zoom + 0.35).toInt().coerceIn(0, 19)
        val n = 1 shl z
        val world = base * 2.0.pow(view.zoom)
        val side = world / n
        val left = view.x * world - size.width / 2.0
        val top = view.y * world - size.height / 2.0
        for (ty in floor(top / side).toInt()..floor((top + size.height) / side).toInt()) {
            if (ty !in 0 until n) continue
            for (tx in floor(left / side).toInt()..floor((left + size.width) / side).toInt()) {
                val x0 = floor(tx * side - left).toInt()
                val y0 = floor(ty * side - top).toInt()
                val w = floor((tx + 1) * side - left).toInt() - x0
                val h = floor((ty + 1) * side - top).toInt() - y0
                tile(tiles, z, Math.floorMod(tx, n), ty, IntOffset(x0, y0), IntSize(w, h))
            }
        }
        val at = Offset((MapView.xOf(lon) * world - left).toFloat(), (MapView.yOf(lat) * world - top).toFloat())
        val ring = (precisionM / MapView.worldMetres(lat) * world).toFloat()
        val dot = 9.dp.toPx()
        if (ring > dot) {
            drawCircle(FlatBlue.copy(alpha = 0.14f), ring, at)
            drawCircle(FlatBlue.copy(alpha = 0.5f), ring, at, style = Stroke(1.dp.toPx()))
        }
        drawCircle(Color.White, dot + 3.dp.toPx(), at)
        drawCircle(FlatBlue, dot, at)
    }
}

/** The tile, or the part of a wider one already there while it comes. */
private fun DrawScope.tile(tiles: Tiles, z: Int, x: Int, y: Int, at: IntOffset, size: IntSize) {
    val exact = tiles.get(z, x, y)
    if (exact != null) {
        drawImage(exact, dstOffset = at, dstSize = size, filterQuality = FilterQuality.Medium)
        return
    }
    for (up in 1..4) {
        if (z - up < 0) return
        val wide = tiles.kept(z - up, x shr up, y shr up) ?: continue
        val part = wide.width shr up
        if (part < 1) return
        val from = IntOffset((x and ((1 shl up) - 1)) * part, (y and ((1 shl up) - 1)) * part)
        drawImage(wide, from, IntSize(part, part), at, size, filterQuality = FilterQuality.Medium)
        return
    }
}

/** The tiles in memory, on disk, and on their way. */
private class Tiles(context: Context) {
    val version = mutableIntStateOf(0)
    private val memory = LruCache<String, ImageBitmap>(90)
    private val asked = ConcurrentHashMap<String, Long>()
    private val main = Handler(Looper.getMainLooper())
    private val http = OkHttpClient.Builder()
        .cache(Cache(File(context.cacheDir, "map"), 40L * 1024 * 1024))
        .dispatcher(Dispatcher().apply { maxRequestsPerHost = 2 })
        .build()

    fun kept(z: Int, x: Int, y: Int): ImageBitmap? = memory.get("$z/$x/$y")

    fun get(z: Int, x: Int, y: Int): ImageBitmap? {
        val key = "$z/$x/$y"
        memory.get(key)?.let { return it }
        val now = System.currentTimeMillis()
        // One that failed is asked again, but not at every frame.
        if (asked[key]?.let { now - it < 15_000L } == true) return null
        asked[key] = now
        val req = Request.Builder().url("https://tile.openstreetmap.org/$key.png")
            .header("User-Agent", "DoctorClaude-Android/${BuildConfig.VERSION_NAME}").build()
        http.newCall(req).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = Unit
            override fun onResponse(call: Call, response: Response) {
                val bytes = response.use { r -> if (r.isSuccessful) runCatching { r.body?.bytes() }.getOrNull() else null } ?: return
                val image = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return
                memory.put(key, image.asImageBitmap())
                asked.remove(key)
                main.post { version.intValue++ }
            }
        })
        return null
    }

    companion object {
        private var one: Tiles? = null
        fun of(context: Context): Tiles = one ?: Tiles(context.applicationContext).also { one = it }
    }
}
