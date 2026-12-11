package com.drclaude.ai

import com.drclaude.data.Place
import com.drclaude.data.PlaceBox
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

/** Why a child's phone has no new place to give, in the server's words. */
enum class PlaceStatus(val wire: String) { ON("on"), NO_PERMISSION("no_permission"), GPS_OFF("gps_off") }

/** What the parent's phone reads. Ages are measured on the server's clock: two phones rarely agree on the time. */
data class PlaceSeen(val status: PlaceStatus, val place: Place?, val placeAgeMs: Long, val seenAgeMs: Long, val readAtMs: Long)

/** The `mechabetics-place` function: a child's phone puts, a parent's phone gets. */
class PlaceService(private val api: FamilyApi) {

    /** True when a parent is looking right now; null when it was not delivered. */
    suspend fun put(patientId: String, status: PlaceStatus, place: Place?): Boolean? {
        val body = JSONObject().put("op", "put").put("state", status.wire)
        if (place != null) body.put("box", PlaceBox.seal(place, patientId)).put("at", place.atMs)
        val r = api.post(FUNCTION, patientId, body, 20) ?: return null
        return if (r.ok) r.json?.optBoolean("watched") == true else null
    }

    /** Success with null: no phone has ever shared a place for this person. A failure: not reached. */
    suspend fun get(patientId: String): Result<PlaceSeen?> = try {
        val r = api.post(FUNCTION, patientId, JSONObject().put("op", "get"), 20)
        val json = r?.json
        if (r?.ok != true || json == null) Result.failure(IllegalStateException("place not read"))
        else Result.success(json.optJSONObject("place")?.let { read(it, json.getLong("now"), patientId) })
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    /**
     * How long ago this person's phone last answered the server, measured on the server's clock: no place, and their
     * phone is not told that someone is looking. Success with null: their phone never answered. A failure: not reached.
     */
    suspend fun peek(patientId: String): Result<Long?> = try {
        val r = api.post(FUNCTION, patientId, JSONObject().put("op", "peek"), 15)
        val json = r?.json
        if (r?.ok != true || json == null) Result.failure(IllegalStateException("not read"))
        else Result.success(if (json.isNull("seen")) null else (json.getLong("now") - json.getLong("seen")).coerceAtLeast(0L))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private fun read(o: JSONObject, now: Long, patientId: String) = PlaceSeen(
        status = PlaceStatus.entries.firstOrNull { it.wire == o.optString("state") } ?: PlaceStatus.ON,
        place = if (o.isNull("box")) null else PlaceBox.open(o.getString("box"), patientId),
        placeAgeMs = if (o.isNull("at")) 0L else (now - o.getLong("at")).coerceAtLeast(0L),
        seenAgeMs = (now - o.getLong("seen")).coerceAtLeast(0L),
        readAtMs = System.currentTimeMillis(),
    )

    private companion object { const val FUNCTION = "mechabetics-place" }
}
