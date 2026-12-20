package dev.stringdeck.data

import android.app.NotificationManager
import android.content.Context
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Currency
import java.util.Locale

/** A client or job you track time for, with what an hour of it is worth. */
data class Project(val id: String, val name: String, val rate: Double)

/** One stretch of tracked work. Times are epoch milliseconds; ms is the time actually worked (pauses left out). */
data class Session(val id: Long, val project: String, val name: String, val start: Long, val end: Long, val ms: Long, val rate: Double)

/**
 * Focus: a work timer for freelance hours. Count up while you work, or set a focus block (25, 50 or 90 minutes).
 * Every finished stretch goes into a log with its project, so the phone can add up hours and earnings per client.
 * It all lives on the phone and works without the PC; the timer keeps going if the app is closed.
 */
class Focus(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("focus", Context.MODE_PRIVATE)
    private val logFile = File(app.filesDir, "focus-log.json")

    var projects by mutableStateOf(loadProjects()); private set
    var sessions by mutableStateOf<List<Session>>(emptyList()); private set
    var projectId by mutableStateOf(prefs.getString("project", null) ?: projects.firstOrNull()?.id); private set
    /** Minutes in a focus block; 0 = count up with no end. */
    var blockMin by mutableIntStateOf(prefs.getInt("block", 0)); private set
    var currency by mutableStateOf(prefs.getString("currency", null) ?: defaultCurrency()); private set
    /** Turn on the phone's Do Not Disturb while the focus screen is up (needs the person's OK in Android settings). */
    var silence by mutableStateOf(prefs.getBoolean("silence", true)); private set
    /** The timer's font: lcd | pixel | clean. */
    var digits by mutableStateOf(prefs.getString("digits", "lcd") ?: "lcd"); private set

    // The running timer. Kept in prefs so it survives the app being closed.
    var running by mutableStateOf(prefs.getBoolean("running", false)); private set
    var paused by mutableStateOf(prefs.getBoolean("paused", false)); private set
    private var startedAt by mutableLongStateOf(prefs.getLong("startedAt", 0L))   // when the current unpaused stretch began
    private var banked by mutableLongStateOf(prefs.getLong("banked", 0L))         // ms worked before it
    private var sessionStart by mutableLongStateOf(prefs.getLong("sessionStart", 0L))

    /** The full-screen focus view: nothing but the timer. */
    var fullScreen by mutableStateOf(false)
    /** Set when a focus block has just run out, until the person taps on. */
    var finished by mutableStateOf<Session?>(null)
    /** A short break after a block: when it ends (epoch ms), or 0. Not logged. */
    var breakUntil by mutableLongStateOf(0L); private set

    val project: Project? get() = projects.firstOrNull { it.id == projectId }

    fun load() {
        val list = runCatching {
            val a = JSONArray(logFile.readText())
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                Session(o.getLong("id"), o.getString("project"), o.getString("name"), o.getLong("start"), o.getLong("end"),
                    o.getLong("ms"), o.optDouble("rate", 0.0))
            }
        }.getOrDefault(emptyList())
        sessions = list.sortedByDescending { it.end }
    }

    /** Time on the clock now, in ms. */
    fun elapsed(now: Long = System.currentTimeMillis()): Long =
        banked + if (running && !paused) (now - startedAt).coerceAtLeast(0L) else 0L

    fun start() {
        if (running) return
        val now = System.currentTimeMillis()
        finished = null
        breakUntil = 0L
        running = true; paused = false; startedAt = now; banked = 0L; sessionStart = now
        saveTimer()
    }

    fun pause() {
        if (!running || paused) return
        banked = elapsed(); paused = true
        saveTimer()
    }

    fun resume() {
        if (!running || !paused) return
        startedAt = System.currentTimeMillis(); paused = false
        saveTimer()
    }

    /** Stops the clock and logs the stretch. Returns what was logged, or null if it was under a minute. */
    fun stop(): Session? {
        if (!running) return null
        val ms = elapsed()
        val s = if (ms >= 60_000L) log(ms, System.currentTimeMillis()) else null
        reset()
        return s
    }

    /** Throws the running stretch away without logging it. */
    fun discard() = reset()

    /** Called every second while the timer shows: ends a focus block when its time is up. */
    fun tick(now: Long = System.currentTimeMillis()) {
        if (breakUntil in 1..now) { breakUntil = 0L; alert() }
        if (!running || blockMin <= 0) return
        val target = blockMin * 60_000L
        if (elapsed(now) >= target) {
            // If the app was closed past the end, the block still ends where it should have.
            val end = if (paused) now else minOf(now, startedAt + (target - banked))
            finished = log(target, end)
            reset()
            alert()
        }
    }

    fun takeBreak(minutes: Int) { finished = null; breakUntil = System.currentTimeMillis() + minutes * 60_000L }
    fun endBreak() { breakUntil = 0L }

    fun chooseProject(id: String) { projectId = id; prefs.edit().putString("project", id).apply() }
    fun chooseBlock(min: Int) { blockMin = min; prefs.edit().putInt("block", min).apply() }
    fun changeCurrency(c: String) { currency = c.trim().take(4); prefs.edit().putString("currency", currency).apply() }
    fun changeDigits(v: String) { digits = v; prefs.edit().putString("digits", v).apply() }
    fun toggleSilence() { silence = !silence; prefs.edit().putBoolean("silence", silence).apply() }

    fun saveProject(id: String?, name: String, rate: Double) {
        val clean = name.trim().ifEmpty { return }
        projects = if (id == null) {
            val p = Project(System.currentTimeMillis().toString(36), clean, rate)
            projectId = p.id
            prefs.edit().putString("project", p.id).apply()
            projects + p
        } else projects.map { if (it.id == id) it.copy(name = clean, rate = rate) else it }
        saveProjects()
    }

    /** Removes the project from the list. Its logged hours stay in the log under its name. */
    fun removeProject(id: String) {
        projects = projects.filter { it.id != id }
        if (projectId == id) chooseProject(projects.firstOrNull()?.id ?: "")
        saveProjects()
    }

    fun deleteSession(id: Long) { sessions = sessions.filter { it.id != id }; saveLog() }
    fun restoreSession(s: Session) { sessions = (sessions + s).sortedByDescending { it.end }; saveLog() }

    // Totals --------------------------------------------------------------------------------------------------------

    private val zone get() = ZoneId.systemDefault()
    private fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    fun today(): List<Session> = LocalDate.now().let { d -> sessions.filter { day(it.end) == d } }
    /** The last seven days, today included (the same days as the bars). */
    fun lastWeek(): List<Session> {
        val first = LocalDate.now().minusDays(6)
        return sessions.filter { !day(it.end).isBefore(first) }
    }

    /** Hours per day for the last [days] days, oldest first. */
    fun daily(days: Int = 7): List<Pair<LocalDate, Long>> {
        val today = LocalDate.now()
        return (days - 1 downTo 0).map { back ->
            val d = today.minusDays(back.toLong())
            d to sessions.filter { day(it.end) == d }.sumOf { it.ms }
        }
    }

    fun earned(list: List<Session>): Double = list.sumOf { it.ms / 3_600_000.0 * it.rate }

    /** The log as CSV, for an invoice or a spreadsheet. */
    fun csv(): String = buildString {
        val t = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        appendLine("Project,Date,Start,End,Hours,Rate,Amount")
        sessions.sortedBy { it.start }.forEach { s ->
            val start = Instant.ofEpochMilli(s.start).atZone(zone)
            val end = Instant.ofEpochMilli(s.end).atZone(zone)
            val h = s.ms / 3_600_000.0
            appendLine(listOf("\"${s.name.replace("\"", "\"\"")}\"", start.toLocalDate(), t.format(start).substring(11),
                t.format(end).substring(11), "%.2f".format(Locale.US, h), "%.2f".format(Locale.US, s.rate),
                "%.2f".format(Locale.US, h * s.rate)).joinToString(","))
        }
    }

    // Do Not Disturb ------------------------------------------------------------------------------------------------

    private val nm get() = app.getSystemService(NotificationManager::class.java)
    val canSilence: Boolean get() = nm.isNotificationPolicyAccessGranted

    /** Quiet the phone (priority only: alarms and the people you allow still get through). Remembers what it was. */
    fun quiet(on: Boolean) {
        if (!canSilence) return
        runCatching {
            if (on) {
                if (prefs.getInt("dndBefore", -1) == -1) prefs.edit().putInt("dndBefore", nm.currentInterruptionFilter).apply()
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
            } else {
                val before = prefs.getInt("dndBefore", -1)
                if (before != -1) {
                    nm.setInterruptionFilter(before)
                    prefs.edit().remove("dndBefore").apply()
                }
            }
        }
    }

    // Inside --------------------------------------------------------------------------------------------------------

    private fun log(ms: Long, end: Long): Session {
        val p = project
        val s = Session(end, p?.id ?: "", p?.name ?: "No project", sessionStart.takeIf { it > 0 } ?: (end - ms), end, ms, p?.rate ?: 0.0)
        sessions = listOf(s) + sessions
        saveLog()
        return s
    }

    private fun reset() {
        running = false; paused = false; startedAt = 0L; banked = 0L; sessionStart = 0L
        saveTimer()
    }

    private fun alert() {
        runCatching {
            val v = if (Build.VERSION.SDK_INT >= 31) app.getSystemService(VibratorManager::class.java).defaultVibrator
            else @Suppress("DEPRECATION") app.getSystemService(Vibrator::class.java)
            v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 180, 120, 180, 120, 360), -1))
        }
        runCatching { RingtoneManager.getRingtone(app, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))?.play() }
    }

    private fun saveTimer() = prefs.edit().putBoolean("running", running).putBoolean("paused", paused)
        .putLong("startedAt", startedAt).putLong("banked", banked).putLong("sessionStart", sessionStart).apply()

    private fun loadProjects(): List<Project> = runCatching {
        val a = JSONArray(prefs.getString("projects", "[]"))
        (0 until a.length()).map { i -> a.getJSONObject(i).let { Project(it.getString("id"), it.getString("name"), it.optDouble("rate", 0.0)) } }
    }.getOrDefault(emptyList())

    private fun saveProjects() {
        val a = JSONArray()
        projects.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("rate", it.rate)) }
        prefs.edit().putString("projects", a.toString()).apply()
    }

    private fun saveLog() {
        val a = JSONArray()
        sessions.forEach {
            a.put(JSONObject().put("id", it.id).put("project", it.project).put("name", it.name).put("start", it.start)
                .put("end", it.end).put("ms", it.ms).put("rate", it.rate))
        }
        runCatching { logFile.writeText(a.toString()) }
    }

    private fun defaultCurrency() = runCatching { Currency.getInstance(Locale.getDefault()).symbol }.getOrDefault("$")
}
