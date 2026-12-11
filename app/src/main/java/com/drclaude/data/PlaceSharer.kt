package com.drclaude.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import android.os.BatteryManager
import android.os.Build
import android.os.CancellationSignal
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.drclaude.ai.PlaceService
import com.drclaude.ai.PlaceStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executor
import kotlin.coroutines.resume

/**
 * Tells the parent's phone where THE CHILD'S phone is. Runs inside the monitoring service, every two minutes, and more
 * often while a parent is looking. On a phone set up as a parent's it does nothing: a parent's place is never read,
 * never sent, so a child has nothing to follow.
 *
 * It never touches the monitoring itself: no permission, no signal or no network only means no place.
 */
class PlaceSharer(private val context: Context, private val store: CredentialsStore, private val service: PlaceService) {

    private val _status = MutableStateFlow<PlaceStatus?>(null)
    /** For the card on the child's own phone, which says what is shared. Null on any other phone. */
    val status: StateFlow<PlaceStatus?> = _status.asStateFlow()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var watched = false
    private var lastSentAt = 0L
    private var lastPreciseAt = 0L

    /** A permission has just been given, or the app is back on screen: no need to wait for the next turn. */
    fun refresh() {
        val now = if (store.isChildDevice) statusNow() else null
        val changed = now != _status.value
        _status.value = now
        if (changed) wake.trySend(Unit)
    }

    suspend fun run() {
        while (true) {
            val wait = try {
                turn()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "place not sent: ${e.javaClass.simpleName}")
                EVERY_MS
            }
            withTimeoutOrNull(wait) { wake.receive() }
        }
    }

    private suspend fun turn(): Long {
        val person = store.lockedPatientId
        if (!store.isChildDevice || person == null || store.token == null) { _status.value = null; return EVERY_MS }
        val status = statusNow()
        _status.value = status
        val now = System.currentTimeMillis()
        val precise = watched || (now - lastSentAt > SEARCH_MS && now - lastPreciseAt > SEARCH_MS)
        if (precise) lastPreciseAt = now
        val here = if (status == PlaceStatus.ON) locate(precise) else null
        val fresh = here?.takeIf { it.atMs > lastSentAt }
        val answer = service.put(person, status, fresh) ?: return EVERY_MS
        if (fresh != null) lastSentAt = fresh.atMs
        watched = answer
        return if (watched) WATCHED_MS else EVERY_MS
    }

    private fun statusNow(): PlaceStatus = when {
        !allowed(context) -> PlaceStatus.NO_PERMISSION
        !LocationManagerCompat.isLocationEnabled(manager) -> PlaceStatus.GPS_OFF
        else -> PlaceStatus.ON
    }

    private val manager: LocationManager get() = context.getSystemService(LocationManager::class.java)

    private suspend fun locate(precise: Boolean): Place? {
        val found = withTimeoutOrNull(FIX_MS) { current(precise) } ?: lastKnown() ?: return null
        val battery = context.getSystemService(BatteryManager::class.java)
            ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 } ?: -1
        return Place(
            found.latitude, found.longitude, if (found.hasAccuracy()) found.accuracy.toInt().coerceAtLeast(1) else 0, battery,
            found.time.coerceAtMost(System.currentTimeMillis()),
        )
    }

    /** Wifi and cell towers are enough to know where someone is, and cost little. The satellites when a parent looks, or
     *  when those have said nothing for a while. */
    @SuppressLint("MissingPermission") // asked in statusNow
    private suspend fun current(precise: Boolean): Location? {
        val on = manager.getProviders(true)
        val fused = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) LocationManager.FUSED_PROVIDER else null
        val order = if (precise) listOf(fused, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        else listOf(fused, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
        val provider = order.firstOrNull { it != null && it in on } ?: return null
        return suspendCancellableCoroutine { waiting ->
            val stop = CancellationSignal()
            waiting.invokeOnCancellation { stop.cancel() }
            val take = { l: Location? -> if (waiting.isActive) waiting.resume(l) }
            val direct = Executor { it.run() }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val ask = LocationRequest.Builder(0L).setDurationMillis(FIX_MS)
                    .setQuality(if (precise) LocationRequest.QUALITY_HIGH_ACCURACY else LocationRequest.QUALITY_BALANCED_POWER_ACCURACY)
                    .build()
                manager.getCurrentLocation(provider, ask, stop, direct) { take(it) }
            } else {
                LocationManagerCompat.getCurrentLocation(manager, provider, stop, direct) { take(it) }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun lastKnown(): Location? = manager.getProviders(true)
        .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }

    companion object {
        private const val TAG = "Place"
        private const val EVERY_MS = 2 * 60_000L
        private const val WATCHED_MS = 20_000L
        private const val FIX_MS = 25_000L
        private const val SEARCH_MS = 10 * 60_000L

        private fun has(context: Context, p: String) =
            ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

        /** "Allow all the time": with less, Android gives nothing once the screen is off. */
        fun allowed(context: Context): Boolean = whileOpen(context) &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || has(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION))

        fun whileOpen(context: Context): Boolean =
            has(context, Manifest.permission.ACCESS_FINE_LOCATION) || has(context, Manifest.permission.ACCESS_COARSE_LOCATION)
    }
}
