package dev.stringdeck.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import dev.stringdeck.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** A release on GitHub that is newer than this app. [sha256] is GitHub's own checksum of the file, when it gives one. */
data class Release(val version: String, val notes: String, val url: String, val size: Long, val sha256: String?)

enum class UpdatePhase { Idle, Checking, Current, Available, Downloading, NeedsPermission, Ready, Failed }

data class UpdateUi(
    val phase: UpdatePhase = UpdatePhase.Idle,
    val release: Release? = null,
    val progress: Float = 0f,
    val error: String? = null,
    /** The question is on screen. "Later" closes it for this version; the chip in the top bar stays. */
    val asking: Boolean = false,
)

/**
 * Updates from the project's GitHub releases. The check only reads the public release page: nothing about the phone or
 * the PC is sent. The file must match GitHub's checksum and be signed with this app's own key; then Android's installer
 * asks the person, as it does for any app from outside the Play Store.
 */
class Updater(private val app: Context, private val scope: CoroutineScope) {
    private val prefs = app.getSharedPreferences("update", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    private val dir get() = File(app.cacheDir, "updates")
    private var job: Job? = null
    /** Not kept between starts: the app always looks once when it opens. */
    private var lastLook = 0L

    val ui = MutableStateFlow(UpdateUi())
    val auto = MutableStateFlow(prefs.getBoolean("auto", true))
    val version: String get() = BuildConfig.VERSION_NAME

    /** Beta: the versions made from the dev branch, as well as the stable ones. An app that is a beta itself starts on Beta. */
    val beta = MutableStateFlow(prefs.getBoolean("beta", '-' in BuildConfig.VERSION_NAME))

    /** Stable or Beta, then looks at once: what was found for the other one no longer counts. */
    fun setBeta(on: Boolean) {
        if (on == beta.value) return
        beta.value = on
        prefs.edit().putBoolean("beta", on).apply()
        job?.cancel()
        job = null
        ui.value = UpdateUi()
        check(false)
    }

    fun setAuto(on: Boolean) {
        auto.value = on
        prefs.edit().putBoolean("auto", on).apply()
    }

    /** [quiet]: the app looking by itself (when it opens, then every 6 hours), so no error is shown and "Later" is respected. */
    fun check(quiet: Boolean) {
        if (job?.isActive == true) return
        if (quiet && (!auto.value || ui.value.release != null || System.currentTimeMillis() - lastLook < EVERY)) return
        lastLook = System.currentTimeMillis()
        val before = ui.value
        ui.value = before.copy(phase = UpdatePhase.Checking, error = null)
        job = scope.launch(Dispatchers.IO) {
            try {
                val r = latest(beta.value)
                ensureActive() // switched between Stable and Beta meanwhile: this answer is for the other one
                if (r == null || !newer(r.version, version)) {
                    dir.deleteRecursively() // an installed update's file
                    ui.value = UpdateUi(UpdatePhase.Current)
                } else {
                    ui.value = UpdateUi(UpdatePhase.Available, r, asking = quiet && prefs.getString("later", null) != r.version)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                ui.value = if (quiet) before else UpdateUi(UpdatePhase.Failed, error = e.message?.takeIf { e is Problem }
                    ?: "Couldn't reach GitHub. Check the phone's internet and try again.")
            }
        }
    }

    fun later() {
        ui.value.release?.let { prefs.edit().putString("later", it.version).apply() }
        ui.update { it.copy(asking = false) }
    }

    /** The one button: downloads, then hands over to Android's installer. */
    fun start() {
        val r = ui.value.release ?: return check(false)
        if (job?.isActive == true) return
        val file = File(dir, "string-deck.apk")
        if (ui.value.phase in setOf(UpdatePhase.Ready, UpdatePhase.NeedsPermission) && file.exists()) return install(file)
        ui.update { it.copy(phase = UpdatePhase.Downloading, progress = 0f, error = null) }
        job = scope.launch(Dispatchers.IO) {
            try {
                download(r, file)
                verify(r, file)
                install(file)
            } catch (e: CancellationException) {
                file.delete()
                throw e
            } catch (e: Exception) {
                file.delete()
                ui.update { it.copy(phase = UpdatePhase.Failed, error = e.message?.takeIf { _ -> e is Problem } ?: "The download stopped. Try again.") }
            }
        }
    }

    fun cancel() {
        job?.cancel()
        ui.update { it.copy(phase = UpdatePhase.Available, progress = 0f) }
    }

    /** Back from Android's settings: carry on if installs are allowed now. */
    fun resumed() {
        if (ui.value.phase == UpdatePhase.NeedsPermission && app.packageManager.canRequestPackageInstalls()) start()
    }

    private class Problem(message: String) : Exception(message)

    /** GitHub's "latest" never is a beta (a pre-release), so for Beta the newest one is picked from the whole list. */
    private fun latest(beta: Boolean): Release? {
        val req = Request.Builder().url(if (beta) BuildConfig.UPDATE_URL.removeSuffix("/latest") + "?per_page=30" else BuildConfig.UPDATE_URL)
            .header("Accept", "application/vnd.github+json").header("User-Agent", "StringDeck-Android").build()
        http.newCall(req).execute().use { res ->
            if (res.code == 404) return null // no release yet
            if (res.code == 403 || res.code == 429) throw Problem("GitHub is busy. Try again in an hour.")
            if (!res.isSuccessful) throw Problem("GitHub answered with an error (${res.code}). Try again later.")
            val text = res.body!!.string()
            if (!beta) return release(JSONObject(text))
            val all = JSONArray(text)
            return (0 until all.length()).mapNotNull { release(all.getJSONObject(it)) }
                .reduceOrNull { best, r -> if (newer(r.version, best.version)) r else best }
        }
    }

    /** Null when there is no phone app in it. */
    private fun release(j: JSONObject): Release? {
        val assets = j.optJSONArray("assets") ?: return null
        val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
            .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) } ?: return null
        return Release(j.optString("tag_name").removePrefix("v"), plain(j.optString("body")), apk.getString("browser_download_url"),
            apk.optLong("size"), apk.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:"))
    }

    private suspend fun download(r: Release, to: File) {
        dir.deleteRecursively()
        dir.mkdirs()
        http.newCall(Request.Builder().url(r.url).header("User-Agent", "StringDeck-Android").build()).execute().use { res ->
            if (!res.isSuccessful) throw Problem("GitHub answered with an error (${res.code}). Try again later.")
            val body = res.body!!
            val total = if (r.size > 0) r.size else body.contentLength()
            body.byteStream().use { input ->
                to.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) ui.update { it.copy(progress = (done.toFloat() / total).coerceAtMost(1f)) }
                    }
                }
            }
        }
    }

    private fun verify(r: Release, file: File) {
        if (r.size > 0 && file.length() != r.size) throw Problem("The download is incomplete. Try again.")
        if (r.sha256 != null) {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { s -> val b = ByteArray(64 * 1024); while (true) { val n = s.read(b); if (n < 0) break; md.update(b, 0, n) } }
            if (!md.digest().joinToString("") { "%02x".format(it) }.equals(r.sha256, ignoreCase = true))
                throw Problem("The file doesn't match the one on GitHub, so it wasn't installed.")
        }
        val pm = app.packageManager
        if (Build.VERSION.SDK_INT >= 28) {
            val flag = PackageManager.GET_SIGNING_CERTIFICATES
            val new = pm.getPackageArchiveInfo(file.path, flag) ?: throw Problem("The file isn't a working app. Try again later.")
            val mine = pm.getPackageInfo(app.packageName, flag)
            if (new.packageName != app.packageName) throw Problem("The release holds a different app, so it wasn't installed.")
            val keys = mine.signingInfo?.apkContentsSigners?.toSet()
            // Some Android versions can't read a file's key here; the installer itself always refuses a different one.
            val theirs = new.signingInfo?.apkContentsSigners?.toSet()
            if (!keys.isNullOrEmpty() && !theirs.isNullOrEmpty() && theirs != keys)
                throw Problem("This release is signed with a different key, so Android can't install it over this app.")
            if (new.longVersionCode < mine.longVersionCode) throw Problem("The release is older than this app, so it wasn't installed.")
        }
    }

    private fun install(file: File) {
        if (!app.packageManager.canRequestPackageInstalls()) {
            ui.update { it.copy(phase = UpdatePhase.NeedsPermission, asking = true) }
            return
        }
        ui.update { it.copy(phase = UpdatePhase.Ready, progress = 1f) }
        runCatching {
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.updates", file)
            app.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { ui.update { it.copy(phase = UpdatePhase.Failed, error = "Couldn't open Android's installer.") } }
    }

    fun openInstallSettings() {
        runCatching {
            app.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    companion object {
        private const val EVERY = 6 * 60 * 60 * 1000L

        /** "0.7.1-beta.2" as people say it: "0.7.1 beta 2". */
        fun spoken(v: String) = v.replace('-', ' ').replace(Regex("(?<=[a-z])\\."), " ")

        /** Oldest to newest: "0.6.0", "0.7.0-dev", "0.7.0-beta.1", "0.7.0-beta.2", "0.7.0". */
        fun newer(a: String, b: String): Boolean {
            fun nums(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
            val x = nums(a)
            val y = nums(b)
            for (i in 0 until maxOf(x.size, y.size)) {
                val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
                if (d != 0) return d > 0
            }
            fun stage(v: String): Int { // how far along towards the version itself
                val pre = v.substringAfter('-', "")
                return when {
                    '-' !in v -> Int.MAX_VALUE
                    pre.startsWith("beta") -> 1 + (pre.substringAfter('.', "").toIntOrNull() ?: 0)
                    else -> 0
                }
            }
            return stage(a) > stage(b)
        }

        /** Release notes are Markdown; the phone shows plain text. */
        fun plain(md: String) = md.replace("\r", "").lines().map { l ->
            l.replace(Regex("^#+\\s*"), "").replace(Regex("^\\s*[-*]\\s+"), "• ").replace("**", "").replace("`", "")
                .replace(Regex("!\\[[^]]*]\\([^)]*\\)"), "").replace(Regex("\\[([^]]*)]\\([^)]*\\)"), "$1")
        }.joinToString("\n").replace(Regex("\n{3,}"), "\n\n").trim()
    }
}
