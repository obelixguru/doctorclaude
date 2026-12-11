package com.drclaude.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.IntentCompat
import androidx.core.content.pm.PackageInfoCompat
import com.drclaude.BuildConfig
import com.drclaude.MainActivity
import com.drclaude.MonitorService
import com.drclaude.UpdateInstallReceiver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * In-app update, without the Play Store and without a cable.
 * The server announces the new build in a small JSON next to the APK, in public
 * storage; the app reads it when it opens and, in the background, from the monitoring service
 * (then a notification, once per version). The button downloads the APK, checks its size and SHA-256
 * against the announcement, checks it is THIS app signed with the SAME key, and hands it to Android's
 * PackageInstaller. The first time, Android asks once to allow Dr Claude to install apps; after that
 * an update is one tap (and on Android 12+ usually no system prompt at all).
 *
 * Nothing installs by itself: only the button starts it. Monitoring restarts on its own afterwards
 * (BootReceiver, MY_PACKAGE_REPLACED), and a notification says the new version is in.
 */
object AppUpdater {
    private const val TAG = "AppUpdater"
    private const val PREFS = "drclaude_update"
    private const val K_LAST_CHECK = "last_check"
    private const val K_MANIFEST = "manifest"
    private const val K_NOTIFIED = "notified_code"
    private const val K_INSTALLING = "installing_code"
    private const val CHANNEL_ID = "mechabetics_updates"
    private const val NOTIF_ID = 4400
    const val ACTION_INSTALL_STATUS = "com.drclaude.UPDATE_INSTALL_STATUS"

    /** On opening the app: at most once a minute (the announcement is a few hundred bytes). In the
     *  background: every hour. */
    const val FOREGROUND_EVERY_MS = 60_000L
    const val BACKGROUND_EVERY_MS = 60 * 60_000L

    enum class Failure { NETWORK, CORRUPT, OTHER_KEY, STORAGE, INSTALL }
    enum class CheckResult { AVAILABLE, UP_TO_DATE, ERROR, SKIPPED }

    sealed interface State {
        data object None : State
        data class Available(val info: UpdateInfo) : State
        data class Downloading(val info: UpdateInfo, val pct: Int) : State
        /** Android must allow Dr Claude to install apps (asked once, in its settings). */
        data class NeedsPermission(val info: UpdateInfo) : State
        data class Installing(val info: UpdateInfo) : State
        data class Failed(val info: UpdateInfo, val why: Failure, val detail: String? = null) : State
    }

    private val _state = MutableStateFlow<State>(State.None)
    val state: StateFlow<State> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    /** The previous version being installed on request ([goBack]). */
    @Volatile private var back: UpdateInfo? = null
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()
    /** For the question asked before an installation: the button must not hang on a bad network. */
    private val quick = http.newBuilder().callTimeout(6, TimeUnit.SECONDS).build()

    private val appId get() = BuildConfig.APPLICATION_ID
    private val running get() = BuildConfig.VERSION_CODE
    /** "4.4", not "4.4-debug" (the build-type suffix means nothing to the user). */
    private val shownVersion get() = BuildConfig.VERSION_NAME.removeSuffix("-debug")

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private class UpdateError(val why: Failure, msg: String) : Exception(msg)

    fun parse(json: String): UpdateInfo? = try {
        val o = JSONObject(json)
        val notes = o.optJSONObject("notes")
        UpdateInfo(
            applicationId = o.getString("applicationId"),
            versionCode = o.getInt("versionCode"),
            versionName = o.optString("versionName", ""),
            url = o.getString("url"),
            sha256 = o.getString("sha256").lowercase(),
            size = o.getLong("size"),
            notesFr = notes?.optString("fr").orEmpty(),
            notesEs = notes?.optString("es").orEmpty(),
        )
    } catch (e: Exception) {
        null
    }

    /** The last announcement seen, so the banner is there at once (even offline). */
    fun restore(context: Context) {
        if (_state.value != State.None) return
        val i = prefs(context).getString(K_MANIFEST, null)?.let { parse(it) } ?: return
        if (UpdateRules.accept(i, appId, running)) _state.value = State.Available(i)
        else prefs(context).edit().remove(K_MANIFEST).apply()
    }

    /** Ask the server (never throws). [minIntervalMs] = 0 forces the question. */
    suspend fun check(context: Context, minIntervalMs: Long): CheckResult = withContext(Dispatchers.IO) {
        restore(context)
        val p = prefs(context)
        val now = System.currentTimeMillis()
        if (minIntervalMs > 0 && now - p.getLong(K_LAST_CHECK, 0L) in 0 until minIntervalMs) {
            return@withContext if (_state.value is State.Available) CheckResult.AVAILABLE else CheckResult.SKIPPED
        }
        when (val a = ask(context, http)) {
            Answer.Error -> CheckResult.ERROR
            Answer.Nothing -> { withdraw(context); CheckResult.UP_TO_DATE }
            is Answer.Newer -> {
                // Never interrupt a download or an installation of that same version.
                when (val s = _state.value) {
                    is State.None, is State.Available -> _state.value = State.Available(a.info)
                    is State.Failed -> if (s.info != a.info) _state.value = State.Available(a.info)
                    is State.NeedsPermission -> if (s.info != a.info) _state.value = State.Available(a.info)
                    is State.Downloading, is State.Installing -> Unit
                }
                CheckResult.AVAILABLE
            }
        }
    }

    private sealed interface Answer {
        data class Newer(val info: UpdateInfo) : Answer
        data object Nothing : Answer
        data object Error : Answer
    }

    /** One question to the server; a usable answer is remembered (never throws, never touches [state]). */
    private suspend fun ask(context: Context, client: OkHttpClient): Answer = withContext(Dispatchers.IO) {
        val p = prefs(context)
        val now = System.currentTimeMillis()
        try {
            // The storage CDN keeps a public file for its max-age, query string or not:
            // 60 s through scripts/publish_update.py, longer when uploaded another way.
            val req = Request.Builder()
                .url(UpdateRules.manifestUrl(appId) + "?t=" + now / 60_000L)
                .header("Cache-Control", "no-cache")
                .build()
            client.newCall(req).execute().use { r ->
                // Nothing published for this build: storage answers 400/404 "not found".
                val body = when {
                    r.code == 400 || r.code == 404 -> null
                    r.isSuccessful -> r.body?.string() ?: return@use Answer.Error
                    else -> return@use Answer.Error
                }
                val i = body?.let { parse(it) ?: return@use Answer.Error }
                p.edit().putLong(K_LAST_CHECK, now).apply()
                if (i == null || !UpdateRules.accept(i, appId, running)) {
                    p.edit().remove(K_MANIFEST).apply()
                    Answer.Nothing
                } else {
                    p.edit().putString(K_MANIFEST, body).apply()
                    Answer.Newer(i)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "check failed", e)
            Answer.Error
        }
    }

    /** The previous version, when the server keeps one for this build (never throws; null = no way back). */
    suspend fun wayBack(): UpdateInfo? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url(UpdateRules.backUrl(appId) + "?t=" + System.currentTimeMillis() / 60_000L)
                .header("Cache-Control", "no-cache")
                .build()
            http.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.string()?.let { parse(it) } else null }
                ?.takeIf { UpdateRules.accept(it, appId, running) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "way back not read", e)
            null
        }
    }

    /** "Back to 5.0" (Profile): the same download, checks and installation as an update. */
    fun goBack(context: Context, info: UpdateInfo) {
        if (job?.isActive == true) return
        back = info
        _state.value = State.Available(info)
        start(context)
    }

    /** The server no longer announces anything newer: no banner, no stale notification. */
    private fun withdraw(context: Context) {
        prefs(context).edit().remove(K_MANIFEST).apply()
        when (val s = _state.value) {
            is State.Available, is State.Failed -> _state.value = State.None
            // Going back was asked for by hand: still true on return from Android's permission page.
            is State.NeedsPermission -> if (s.info != back) _state.value = State.None
            else -> Unit
        }
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID)
    }

    /** From the monitoring service: ask now and then, and tell once per version. */
    suspend fun checkAndNotify(context: Context) {
        check(context, BACKGROUND_EVERY_MS)
        val s = _state.value as? State.Available ?: return
        val p = prefs(context)
        if (p.getInt(K_NOTIFIED, 0) >= s.info.versionCode) return
        val es = CredentialsStore(context).language == "es"
        val title = if (es) "Nueva versión ${s.info.versionName} de Dr Claude" else "Nouvelle version ${s.info.versionName} de Dr Claude"
        val notes = if (es) s.info.notesEs.ifBlank { s.info.notesFr } else s.info.notesFr
        val body = (if (notes.isNotBlank()) "$notes\n" else "") +
            (if (es) "Toca para instalarla: un toque, no se pierde nada." else "Touche pour l'installer : un seul bouton, rien n'est perdu.")
        notify(context, title, body, openApp(context))
        p.edit().putInt(K_NOTIFIED, s.info.versionCode).apply()
    }

    /** The button. Ask the server which version is the newest NOW (the one on the banner may have been
     *  replaced since), download it (unless already there and intact), check, install. One at a time. */
    fun start(context: Context) {
        val app = context.applicationContext
        val info = when (val s = _state.value) {
            is State.Available -> s.info
            is State.Failed -> s.info
            is State.NeedsPermission -> s.info
            is State.Installing -> s.info // "Relancer": the system prompt may have been closed
            else -> return
        }
        if (job?.isActive == true) return
        job = scope.launch {
            // Going back was asked for by hand, for that very version: nothing to ask.
            if (info == back) return@launch run(app, info)
            _state.value = State.Downloading(info, 0) // the button answers at once
            when (val a = ask(app, quick)) {
                is Answer.Newer -> run(app, a.info)
                Answer.Error -> run(app, info) // not reachable: what was announced is still good
                Answer.Nothing -> { _state.value = State.None; withdraw(app) }
            }
        }
    }

    /** Back from Android's "install unknown apps" setting: carry on by itself if it was allowed. */
    fun onAppResumed(context: Context) {
        if (_state.value is State.NeedsPermission && canInstall(context)) start(context)
    }

    fun permissionIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))

    private fun canInstall(c: Context) =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || c.packageManager.canRequestPackageInstalls()

    private fun apkFile(c: Context, i: UpdateInfo) = File(File(c.cacheDir, "updates"), "${i.applicationId}-${i.versionCode}.apk")

    private suspend fun run(c: Context, info: UpdateInfo) {
        try {
            val file = apkFile(c, info)
            if (!(file.isFile && file.length() == info.size && sha256Hex(file) == info.sha256)) download(info, file)
            verifyArchive(c, info, file)?.let { why ->
                file.delete()
                _state.value = State.Failed(info, why)
                return
            }
            if (!canInstall(c)) {
                _state.value = State.NeedsPermission(info)
                return
            }
            install(c, info, file)
        } catch (e: CancellationException) {
            throw e
        } catch (e: UpdateError) {
            Log.e(TAG, "update failed: ${e.why}", e)
            _state.value = State.Failed(info, e.why, e.message)
        } catch (e: IOException) {
            Log.e(TAG, "update failed", e)
            val full = e.message?.contains("ENOSPC") == true || e.message?.contains("No space", ignoreCase = true) == true
            _state.value = State.Failed(info, if (full) Failure.STORAGE else Failure.NETWORK, e.message)
        } catch (e: Exception) {
            Log.e(TAG, "update failed", e)
            _state.value = State.Failed(info, Failure.INSTALL, e.message)
        }
    }

    private suspend fun download(info: UpdateInfo, file: File) {
        val dir = file.parentFile ?: throw UpdateError(Failure.STORAGE, "no dir")
        dir.mkdirs()
        dir.listFiles()?.forEach { if (it != file) it.delete() } // one APK kept at most
        val part = File(dir, file.name + ".part")
        _state.value = State.Downloading(info, 0)
        http.newCall(Request.Builder().url(info.url).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            val body = r.body ?: throw IOException("empty body")
            val md = MessageDigest.getInstance("SHA-256")
            var done = 0L
            var lastPct = -1
            body.byteStream().use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        md.update(buf, 0, n)
                        done += n
                        if (done > info.size) throw UpdateError(Failure.CORRUPT, "larger than announced")
                        val pct = UpdateRules.percent(done, info.size)
                        if (pct != lastPct) { lastPct = pct; _state.value = State.Downloading(info, pct) }
                    }
                }
            }
            if (done != info.size) { part.delete(); throw IOException("cut at $done / ${info.size}") }
            if (hex(md.digest()) != info.sha256) { part.delete(); throw UpdateError(Failure.CORRUPT, "sha256") }
        }
        file.delete()
        if (!part.renameTo(file)) { part.copyTo(file, overwrite = true); part.delete() }
    }

    /** The APK must be THIS app, the announced version, signed by the same key as the one installed
     *  (Android refuses otherwise anyway; this says it in words instead of a cryptic error). */
    @Suppress("DEPRECATION")
    private fun verifyArchive(c: Context, info: UpdateInfo, file: File): Failure? {
        val pm = c.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val archive = pm.getPackageArchiveInfo(file.path, flags) ?: return Failure.CORRUPT
        if (archive.packageName != c.packageName) return Failure.CORRUPT
        if (PackageInfoCompat.getLongVersionCode(archive) != info.versionCode.toLong()) return Failure.CORRUPT
        val mine = signers(pm.getPackageInfo(c.packageName, flags))
        val theirs = signers(archive)
        if (mine.isNotEmpty() && theirs.isNotEmpty() && mine.intersect(theirs).isEmpty()) return Failure.OTHER_KEY
        return null
    }

    @Suppress("DEPRECATION")
    private fun signers(p: PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            p.signingInfo?.let { if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory }
        } else p.signatures
        return sigs.orEmpty().map { hex(MessageDigest.getInstance("SHA-256").digest(it.toByteArray())) }.toSet()
    }

    private fun install(c: Context, info: UpdateInfo, file: File) {
        _state.value = State.Installing(info)
        prefs(c).edit().putInt(K_INSTALLING, info.versionCode).apply()
        val installer = c.packageManager.packageInstaller
        // A previous attempt whose system prompt was closed: start clean.
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(c.packageName)
            setSize(file.length())
            // Android 12+: an app updating itself may skip the system prompt (after the first time).
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { s ->
                file.inputStream().use { input ->
                    s.openWrite("base.apk", 0, file.length()).use { out ->
                        input.copyTo(out, 64 * 1024)
                        s.fsync(out)
                    }
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
                val status = Intent(c, UpdateInstallReceiver::class.java).setAction(ACTION_INSTALL_STATUS)
                s.commit(PendingIntent.getBroadcast(c, id, status, flags).intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw UpdateError(Failure.INSTALL, e.message ?: "session")
        }
    }

    /** Android's answer to the installation (see [UpdateInstallReceiver]). */
    fun onInstallStatus(c: Context, intent: Intent) {
        val info = when (val s = _state.value) {
            is State.Installing -> s.info
            is State.Available -> s.info
            is State.Failed -> s.info
            is State.NeedsPermission -> s.info
            is State.Downloading -> s.info
            State.None -> prefs(c).getString(K_MANIFEST, null)?.let { parse(it) }
        }
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        Log.i(TAG, "install status $status $msg")
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java) ?: return
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val shown = MonitorService.appForeground && runCatching { c.startActivity(confirm) }.isSuccess
                if (!shown) {
                    // The app went to the background meanwhile: Android won't open the prompt from
                    // there, so a notification carries it.
                    val es = CredentialsStore(c).language == "es"
                    val pi = PendingIntent.getActivity(c, 1, confirm, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                    notify(c, "Dr Claude", if (es) "Toca para terminar la actualización." else "Touche pour terminer la mise à jour.", pi)
                }
            }
            PackageInstaller.STATUS_SUCCESS -> _state.value = State.None // usually unseen: the app restarts
            PackageInstaller.STATUS_FAILURE_ABORTED -> // "Annuler": an update stays on offer, a way back does not
                if (info != null && info == back) { back = null; _state.value = State.None }
                else if (info != null) _state.value = State.Available(info)
            else -> if (info != null) _state.value = State.Failed(
                info,
                when (status) {
                    PackageInstaller.STATUS_FAILURE_CONFLICT -> Failure.OTHER_KEY
                    PackageInstaller.STATUS_FAILURE_STORAGE -> Failure.STORAGE
                    else -> Failure.INSTALL
                },
                msg,
            )
        }
    }

    /** First start of the new version (BootReceiver, MY_PACKAGE_REPLACED). */
    fun onPackageReplaced(c: Context) {
        val p = prefs(c)
        val installing = p.getInt(K_INSTALLING, 0)
        p.edit().remove(K_INSTALLING).remove(K_MANIFEST).apply()
        File(c.cacheDir, "updates").deleteRecursively()
        val nm = c.getSystemService(NotificationManager::class.java)
        if (installing == running) {
            val es = CredentialsStore(c).language == "es"
            notify(
                c,
                if (es) "Dr Claude $shownVersion instalada ✓" else "Dr Claude $shownVersion est installée ✓",
                if (es) "La vigilancia de la glucosa sigue. Toca para abrir." else "La surveillance de la glycémie continue. Touche pour ouvrir.",
                openApp(c),
            )
        } else nm?.cancel(NOTIF_ID)
    }

    private fun openApp(c: Context): PendingIntent = PendingIntent.getActivity(
        c, NOTIF_ID,
        Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun notify(c: Context, title: String, text: String, tap: PendingIntent) {
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        val es = CredentialsStore(c).language == "es"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, if (es) "Actualizaciones" else "Mises à jour", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val n = NotificationCompat.Builder(c, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(tap)
            .build()
        runCatching { nm.notify(NOTIF_ID, n) }
    }

    private fun sha256Hex(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return hex(md.digest())
    }

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
}
