package com.drclaude.data

import com.drclaude.BuildConfig

/**
 * What the server announces for one installed build (one JSON per applicationId, next to the APK in
 * public storage): see scripts/publish_update.py, which writes it.
 */
data class UpdateInfo(
    val applicationId: String,
    val versionCode: Int,
    val versionName: String,
    val url: String,
    val sha256: String,
    val size: Long,
    val notesFr: String = "",
    val notesEs: String = "",
)

/** Pure rules of the in-app update (no Android: unit-tested). */
object UpdateRules {
    /** The only place an update may come from: our own public storage. */
    const val STORAGE = BuildConfig.SERVER_URL + "/storage/v1/object/public/apk/"
    const val MAX_SIZE = 200L * 1024 * 1024
    private val SHA256 = Regex("[0-9a-f]{64}")

    fun manifestUrl(applicationId: String) = "${STORAGE}update/$applicationId.json"

    /** An announcement is followed only if it is for THIS build, newer than the one running, served
     *  from our storage, and carries the fingerprint the download is checked against. */
    fun accept(i: UpdateInfo, applicationId: String, currentCode: Int): Boolean =
        i.applicationId == applicationId &&
            i.versionCode > currentCode &&
            i.url.startsWith(STORAGE) && !i.url.contains("..") && !i.url.contains('?') &&
            SHA256.matches(i.sha256) &&
            i.size in 1..MAX_SIZE

    /** Download progress in whole percent, never past 100. */
    fun percent(done: Long, total: Long): Int =
        if (total <= 0) 0 else ((done.coerceAtLeast(0) * 100) / total).toInt().coerceIn(0, 100)
}
