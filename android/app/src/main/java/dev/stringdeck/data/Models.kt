package dev.stringdeck.data

import androidx.compose.ui.graphics.Color
import dev.stringdeck.ui.theme.Behavior
import dev.stringdeck.ui.theme.DockConfig
import dev.stringdeck.ui.theme.Layout
import dev.stringdeck.ui.theme.Look
import dev.stringdeck.ui.theme.Palette
import dev.stringdeck.ui.theme.DefaultTiles
import dev.stringdeck.ui.theme.Tile
import dev.stringdeck.ui.theme.TileIds
import org.json.JSONArray
import org.json.JSONObject

private fun hex(s: String?, fallback: Color): Color =
    runCatching { Color(android.graphics.Color.parseColor(s)) }.getOrDefault(fallback)

private fun JSONArray?.strings(fallback: List<String>): List<String> =
    this?.let { a -> List(a.length()) { a.optString(it) }.filter { it.isNotBlank() } } ?: fallback

/** The agent validates everything; this only maps it, falling back to defaults for anything missing. */
internal fun parseDock(j: JSONObject): DockConfig {
    val d = DockConfig.Default
    val t = j.optJSONObject("theme") ?: JSONObject()
    val c = t.optJSONObject("colors") ?: JSONObject()
    val l = j.optJSONObject("layout") ?: JSONObject()
    val b = j.optJSONObject("behavior") ?: JSONObject()
    val p = d.look.palette
    val palette = Palette(
        bg = hex(c.optString("background"), p.bg), surface = hex(c.optString("surface"), p.surface),
        tile = hex(c.optString("tile"), p.tile), line = hex(c.optString("line"), p.line),
        textHi = hex(c.optString("text"), p.textHi), textMid = hex(c.optString("textMuted"), p.textMid),
        textLow = hex(c.optString("textFaint"), p.textLow), accent = hex(c.optString("accent"), p.accent),
        onAccent = hex(c.optString("onAccent"), p.onAccent), warm = hex(c.optString("warm"), p.warm), hot = hex(c.optString("hot"), p.hot),
        accent2 = hex(c.optString("accent2"), hex(c.optString("accent"), p.accent)),
    )
    val cols = l.optInt("gridCols", if (l.has("tiles")) 5 else 6).coerceIn(4, 6)
    val rows = l.optInt("gridRows", if (l.has("tiles")) 3 else 4).coerceIn(2, 4)
    val tiles = l.optJSONArray("tiles")?.let { a ->
        List(a.length()) { a.optJSONObject(it) }.filterNotNull().mapNotNull { o ->
            o.optString("id").takeIf { it in TileIds }?.let { Tile(it, o.optInt("w", 1).coerceIn(1, cols), o.optInt("h", 1).coerceIn(1, rows)) }
        }.distinctBy { it.id }
    } ?: DefaultTiles
    return DockConfig(
        Look(
            palette = palette,
            gradientTo = if (t.optString("backgroundStyle") == "gradient") hex(t.optString("gradientTo"), palette.bg) else null,
            aurora = t.optString("backgroundStyle") == "aurora",
            radius = t.optInt("radius", d.look.radius),
            font = t.optString("font", d.look.font),
            monoNumbers = t.optBoolean("monoNumbers", d.look.monoNumbers),
            scale = t.optDouble("fontScale", 1.0).toFloat(),
        ),
        Layout(
            hero = l.optString("hero", d.layout.hero),
            heroGraph = l.optBoolean("heroGraph", d.layout.heroGraph),
            heroStyle = l.optString("heroStyle", d.layout.heroStyle),
            readouts = l.optJSONArray("readouts").strings(d.layout.readouts),
            quickActions = l.optJSONArray("quickActions").strings(d.layout.quickActions),
            pages = l.optJSONArray("pages").strings(d.layout.pages),
            railRight = l.optString("railSide") == "right",
            showClock = l.optBoolean("showClock", true),
            compact = l.optString("density") == "compact",
            navStyle = l.optString("navStyle", d.layout.navStyle),
            homeRow = l.optString("homeRow", d.layout.homeRow),
            appColumns = l.optInt("appColumns", d.layout.appColumns).coerceIn(3, 8),
            keyStyle = l.optString("keyStyle", d.layout.keyStyle),
            tiles = tiles, gridCols = cols, gridRows = rows,
        ),
        Behavior(
            refreshMs = b.optInt("refreshMs", 1000), dimAfterMin = b.optInt("dimAfterMin", 5),
            burnInShift = b.optBoolean("burnInShift", true), fahrenheit = b.optString("tempUnit") == "F",
            warmAt = b.optInt("warmAt", 70), hotAt = b.optInt("hotAt", 85),
            clipToPhone = b.optBoolean("clipToPhone", true), clipAutoCopy = b.optBoolean("clipAutoCopy", false),
        ),
    )
}

data class Welcome(
    val name: String, val os: String, val cpu: String, val cores: Int,
    val gpu: String?, val apps: List<String>, val version: String,
    val model: String? = null, val ram: Double? = null, val ip: String? = null, val mac: String? = null,
)

/**
 * One key on the Apps page. kind: app | run | link | key | own. icon: what to ask the PC for, or null.
 * [glyph] and [color] are the look you chose; [on] is set for on/off keys only; [own] is there for a key you made.
 */
data class LauncherItem(
    val name: String, val kind: String, val icon: String?, val action: String?,
    val page: String = "main", val glyph: String? = null, val color: String? = null, val on: Boolean? = null, val own: OwnKey? = null,
)

data class InstalledApp(val name: String, val id: String)

data class Clip(val text: String, val at: Long, val fromPc: Boolean)

/** A PC this phone has paired with, kept so it can switch between PCs and wake them. */
data class SavedPc(val name: String, val host: String, val port: Int, val code: String, val mac: String?)

/** Built-in keys the PC can press (same ids as the agent's apps.KEYS). */
val KEY_NAMES = linkedMapOf(
    "screen_record" to "Screen record", "snip" to "Snip", "screenshot" to "Screenshot", "show_desktop" to "Desktop",
    "task_view" to "Task view", "game_bar" to "Game Bar", "clipboard_history" to "Clipboard history", "emoji" to "Emoji",
    "copy" to "Copy", "paste" to "Paste", "undo" to "Undo", "save" to "Save",
)

data class Gpu(val name: String?, val temp: Double?, val load: Double?, val memUsed: Double?, val memTotal: Double?)

data class Stats(
    val cpuLoad: Double, val cpuTemp: Double?, val cpuClock: Double?,
    val gpu: Gpu?,
    val memUsed: Double, val memTotal: Double,
    val diskName: String, val diskUsed: Double, val diskTotal: Double,
    val netDown: Double, val netUp: Double,
    val battery: Int?, val plugged: Boolean?,
    val uptime: Long, val tempSource: String?,
    val brightness: Int?, val volume: Int?, val muted: Boolean?,
    /** Apps using the mic and the camera right now, as Windows sees it. */
    val micApps: List<String> = emptyList(), val camApps: List<String> = emptyList(),
    val meeting: Meeting? = null,
)

/**
 * The call on the PC (any app or browser tab), which of its buttons the phone can press, and what its buttons say now:
 * [mic] and [cam] true when on, false when muted / off, null when the PC can't tell.
 */
data class Meeting(val id: String, val app: String, val can: Set<String>, val mic: Boolean?, val cam: Boolean?, val hand: Boolean?)

data class Proc(val pid: Int, val name: String, val cpu: Double, val mem: Double)

internal fun JSONObject.dbl(k: String): Double? =
    if (!has(k) || isNull(k)) null else optDouble(k).takeUnless { it.isNaN() }

internal fun JSONObject.bool(k: String): Boolean? = if (!has(k) || isNull(k)) null else optBoolean(k)

internal fun JSONObject.strings(k: String): List<String> =
    optJSONArray(k)?.let { a -> List(a.length()) { a.optString(it) } } ?: emptyList()

internal fun JSONObject.obj(k: String): JSONObject? = if (!has(k) || isNull(k)) null else optJSONObject(k)

internal fun parseWelcome(j: JSONObject) = Welcome(
    name = j.optString("name", "PC"), os = j.optString("os"), cpu = j.optString("cpu"),
    cores = j.optInt("cores"), gpu = if (j.isNull("gpu")) null else j.optString("gpu"),
    apps = j.optJSONArray("apps")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList(),
    version = j.optString("version"),
    model = j.optString("model").takeIf { it.isNotBlank() && it != "null" },
    ram = j.dbl("ram"),
    ip = j.optString("ip").takeIf { it.isNotBlank() && it != "null" },
    mac = j.optString("mac").takeIf { it.isNotBlank() && it != "null" },
)

internal fun parseStats(j: JSONObject): Stats {
    val cpu = j.obj("cpu")
    val mem = j.obj("mem")
    val disk = j.obj("disk")
    val net = j.obj("net")
    val bat = j.obj("battery")
    val audio = j.obj("audio")
    val gpu = j.obj("gpu")?.let {
        Gpu(if (it.isNull("name")) null else it.optString("name"), it.dbl("temp"), it.dbl("load"), it.dbl("mem_used"), it.dbl("mem_total"))
    }
    return Stats(
        cpuLoad = cpu?.dbl("load") ?: 0.0, cpuTemp = cpu?.dbl("temp"), cpuClock = cpu?.dbl("clock"),
        gpu = gpu,
        memUsed = mem?.dbl("used") ?: 0.0, memTotal = mem?.dbl("total") ?: 1.0,
        diskName = disk?.optString("name") ?: "C:", diskUsed = disk?.dbl("used") ?: 0.0, diskTotal = disk?.dbl("total") ?: 1.0,
        netDown = net?.dbl("down") ?: 0.0, netUp = net?.dbl("up") ?: 0.0,
        battery = bat?.dbl("percent")?.toInt(), plugged = bat?.optBoolean("plugged"),
        uptime = j.optLong("uptime"), tempSource = if (j.isNull("temp_source")) null else j.optString("temp_source"),
        brightness = j.dbl("brightness")?.toInt(),
        volume = audio?.dbl("volume")?.toInt(), muted = audio?.optBoolean("muted"),
        micApps = j.obj("meeting")?.strings("mic_apps") ?: emptyList(),
        camApps = j.obj("meeting")?.strings("cam_apps") ?: emptyList(),
        meeting = j.obj("meeting")?.let { m ->
            if (m.isNull("id")) null else Meeting(m.optString("id"), m.optString("app"), m.strings("can").toSet(),
                m.bool("mic"), m.bool("cam"), m.bool("hand"))
        },
    )
}

/** One app that has media open on the PC (Windows media sessions). */
data class MediaApp(val id: String, val app: String, val current: Boolean)

/**
 * What the PC is playing. [pos] was true at [atMs] (this phone's elapsedRealtime when the message came in);
 * while playing, the position runs on from there at [rate].
 */
data class MediaState(
    val active: Boolean, val id: String = "", val app: String = "", val title: String = "", val artist: String = "",
    val album: String = "", val playing: Boolean = false, val pos: Double = 0.0, val dur: Double = 0.0,
    val atMs: Long = 0, val rate: Double = 1.0, val canSeek: Boolean = false, val canNext: Boolean = false,
    val canPrev: Boolean = false, val canPlayPause: Boolean = false, val art: String? = null,
    val sessions: List<MediaApp> = emptyList(),
) {
    /** Seconds into the track right now. */
    fun posNow(nowMs: Long = android.os.SystemClock.elapsedRealtime()): Double {
        val p = if (playing) pos + (nowMs - atMs) / 1000.0 * rate else pos
        return if (dur > 0) p.coerceIn(0.0, dur) else p.coerceAtLeast(0.0)
    }
}

internal fun parseMedia(j: JSONObject): MediaState {
    if (!j.optBoolean("active")) return MediaState(false)
    val a = j.optJSONArray("sessions") ?: JSONArray()
    return MediaState(
        active = true, id = j.optString("id"), app = j.optString("app"), title = j.optString("title"),
        artist = j.optString("artist"), album = j.optString("album"), playing = j.optBoolean("playing"),
        pos = j.optDouble("pos", 0.0), dur = j.optDouble("dur", 0.0), atMs = android.os.SystemClock.elapsedRealtime(),
        rate = j.optDouble("rate", 1.0).takeIf { it > 0 } ?: 1.0, canSeek = j.optBoolean("canSeek"),
        canNext = j.optBoolean("canNext"), canPrev = j.optBoolean("canPrev"), canPlayPause = j.optBoolean("canPlayPause"),
        art = if (j.isNull("art")) null else j.optString("art").ifBlank { null },
        sessions = List(a.length()) { val o = a.getJSONObject(it); MediaApp(o.optString("id"), o.optString("app"), o.optBoolean("current")) },
    )
}

// ---------- assistant ----------

enum class AsstPhase { Idle, Listening, Thinking, Answered, Error }

data class AsstStep(val ok: Boolean, val text: String)
data class AsstCmd(val action: String, val args: Map<String, Any>)

data class AssistantUi(
    val open: Boolean = false,
    val phase: AsstPhase = AsstPhase.Idle,
    /** What was heard so far (live while listening), or what was typed. */
    val heard: String = "",
    val say: String = "",
    val steps: List<AsstStep> = emptyList(),
    val undo: List<AsstCmd> = emptyList(),
    val error: String? = null,
    val speaking: Boolean = false,
)

internal fun parseAssistant(j: JSONObject, before: AssistantUi): AssistantUi {
    val steps = j.optJSONArray("steps")?.let { a -> List(a.length()) { a.getJSONObject(it).let { s -> AsstStep(s.optBoolean("ok"), s.optString("text")) } } }
    val undo = j.optJSONArray("undo")?.let { a ->
        List(a.length()) {
            val o = a.getJSONObject(it)
            val args = o.optJSONObject("args")
            AsstCmd(o.optString("action"), args?.keys()?.asSequence()?.associateWith { k -> args.get(k) } ?: emptyMap())
        }
    }
    return before.copy(phase = AsstPhase.Answered, heard = j.optString("heard", before.heard), say = j.optString("say"),
        steps = steps.orEmpty(), undo = undo.orEmpty(), error = null)
}
