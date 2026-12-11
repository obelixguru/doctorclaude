package com.drclaude.ai

import android.os.SystemClock
import com.drclaude.data.CredentialsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * The access tokens of this phone, one per person followed. One instance for the screens and the background
 * service, and one claim at a time: two claims for the same person would cancel each other's token.
 */
class AccessKeys(private val store: CredentialsStore, private val claims: ClaimService = ClaimService()) {
    private val turn = Mutex()
    private val failedAt = ConcurrentHashMap<String, Long>()

    /** The token kept for this person, or a new one. */
    suspend fun of(patientId: String): String? =
        store.accessTokenOf(patientId) ?: turn.withLock { store.accessTokenOf(patientId) ?: claim(patientId, false) }

    /** A new token, whatever is kept. With [refused], only if nobody has replaced that one meanwhile. */
    suspend fun renew(patientId: String, refused: String? = null): String? = turn.withLock {
        store.accessTokenOf(patientId)?.takeIf { refused != null && it != refused } ?: claim(patientId, refused == null)
    }

    /** The proof is asked to the CGM cloud, which counts the calls: after a failure, the background waits. */
    private suspend fun claim(patientId: String, now: Boolean): String? {
        val last = failedAt[patientId]
        if (!now && last != null && SystemClock.elapsedRealtime() - last < RETRY_MS) return null
        val session = store.token ?: return null
        val token = claims.claim(patientId, session, store.region, store.accountIdHash, store.installId)
        if (token == null) { failedAt[patientId] = SystemClock.elapsedRealtime(); return null }
        failedAt.remove(patientId)
        store.setAccessTokenOf(patientId, token)
        if (store.patientId == patientId) ApiAccess.token = token
        return token
    }

    private companion object { const val RETRY_MS = 10 * 60_000L }
}

/** A call to a function that answers only to a proven token: a refused one is replaced once, then asked again. */
class FamilyApi(private val keys: AccessKeys) {

    class Reply(val code: Int, val json: JSONObject?) {
        val ok: Boolean get() = json?.optBoolean("ok") == true
        val error: String get() = json?.optString("error").orEmpty()
    }

    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).build()

    /** Null when this phone has no token for that person. Throws on a network failure. */
    suspend fun post(function: String, patientId: String, body: JSONObject, seconds: Long): Reply? = withContext(Dispatchers.IO) {
        val token = keys.of(patientId) ?: return@withContext null
        body.put("subject", sha256(patientId))
        val first = send(function, token, body, seconds)
        if (first.error != "forbidden_subject") return@withContext first
        val next = keys.renew(patientId, refused = token) ?: return@withContext first
        send(function, next, body, seconds)
    }

    private fun send(function: String, token: String, body: JSONObject, seconds: Long): Reply {
        val req = Request.Builder()
            .url("${MealsService.FUNCTIONS_BASE}/$function")
            .addHeader("Authorization", "Bearer ${MealsService.ANON_KEY}")
            .addHeader("x-mechabetics-access", token)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val client = http.newBuilder().readTimeout(seconds, TimeUnit.SECONDS).callTimeout(seconds, TimeUnit.SECONDS).build()
        return client.newCall(req).execute().use { r ->
            Reply(r.code, runCatching { JSONObject(r.body?.string().orEmpty()) }.getOrNull())
        }
    }

    companion object {
        fun sha256(s: String): String =
            MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

        /** What names a person in this phone's memory: never the id itself. */
        fun memoryKey(patientId: String): String = sha256(patientId).take(16)
    }
}
