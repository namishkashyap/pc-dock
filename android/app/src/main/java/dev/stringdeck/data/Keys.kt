package dev.stringdeck.data

import org.json.JSONArray
import org.json.JSONObject

/** One thing the PC does for a key. do: keys | text | open | wait | action (the agent's keys.py has the same list). */
data class Step(
    val kind: String, val keys: List<String> = emptyList(), val text: String = "", val app: String? = null, val run: String? = null,
    val name: String = "", val ms: Int = 0, val action: String = "",
) {
    fun json(): JSONObject = JSONObject().put("do", kind).apply {
        when (kind) {
            "keys" -> put("keys", JSONArray(keys))
            "text" -> put("text", text)
            "open" -> { if (app != null) put("app", app) else put("run", run ?: ""); if (name.isNotBlank()) put("name", name) }
            "wait" -> put("ms", ms)
            "action" -> put("action", action)
        }
    }

    /** What the step does, in a few words. */
    val label: String get() = when (kind) {
        "keys" -> "Press ${comboName(keys)}"
        "text" -> "Type “${text.trim().replace("\n", " ↵ ")}”"
        "open" -> "Open ${name.ifBlank { run ?: "an app" }}"
        "wait" -> "Wait ${waitName(ms)}"
        else -> ACTION_NAMES[action] ?: KEY_NAMES[action] ?: action
    }
}

/** A key you made: what a tap does, and if it has them, what the second tap (on/off keys) and a hold do. */
data class OwnKey(
    val id: String = "", val name: String = "", val icon: String? = null, val color: String? = null,
    val steps: List<Step> = emptyList(), val offName: String = "", val off: List<Step> = emptyList(), val hold: List<Step> = emptyList(),
) {
    fun json(): JSONObject = JSONObject().put("id", id).put("name", name.trim()).put("steps", array(steps)).apply {
        icon?.let { put("icon", it) }
        color?.let { put("color", it) }
        if (off.isNotEmpty()) put("off", JSONObject().put("name", offName.trim()).put("steps", array(off)))
        if (hold.isNotEmpty()) put("hold", JSONObject().put("steps", array(hold)))
    }

    private fun array(s: List<Step>) = JSONArray(s.map { it.json() })
}

data class KeyPage(val id: String, val name: String)

/** A layout file on the PC, with everything its keys can open or type, to look at before using it. */
data class KeyLayout(val file: String, val name: String, val at: Long, val keys: Int, val pages: List<String>, val opens: List<String>, val types: List<String>)

private fun JSONObject.str(k: String) = if (isNull(k)) null else optString(k).takeIf { it.isNotBlank() }
private fun JSONArray?.texts(): List<String> = if (this == null) emptyList() else List(length()) { optString(it) }

fun parseSteps(a: JSONArray?): List<Step> = if (a == null) emptyList() else List(a.length()) { i ->
    val o = a.getJSONObject(i)
    Step(o.optString("do"), o.optJSONArray("keys").texts(), if (o.isNull("text")) "" else o.optString("text"), o.str("app"), o.str("run"),
        o.str("name") ?: "", o.optInt("ms"), o.str("action") ?: "")
}

fun parseLauncherItem(o: JSONObject): LauncherItem {
    val own = o.optJSONObject("own")?.let {
        OwnKey(it.optString("id"), it.optString("name"), it.str("icon"), it.str("color"), parseSteps(it.optJSONArray("steps")),
            it.optJSONObject("off")?.str("name") ?: "", parseSteps(it.optJSONObject("off")?.optJSONArray("steps")),
            parseSteps(it.optJSONObject("hold")?.optJSONArray("steps")))
    }
    return LauncherItem(o.optString("name"), o.optString("kind"), o.str("icon"), o.str("action"),
        o.str("page") ?: "main", o.str("glyph"), o.str("color"), if (own?.off?.isNotEmpty() == true) o.optBoolean("on") else null, own)
}

/** The key pages, or null from a PC whose String Deck is older than own keys. */
fun parseKeyPages(a: JSONArray?): List<KeyPage>? = a?.let { List(it.length()) { i -> it.getJSONObject(i).let { p -> KeyPage(p.optString("id"), p.optString("name")) } } }

fun parseLayouts(a: JSONArray?): List<KeyLayout> = if (a == null) emptyList() else List(a.length()) {
    val o = a.getJSONObject(it)
    KeyLayout(o.optString("file"), o.optString("name"), o.optLong("at"), o.optInt("keys"), o.optJSONArray("pages").texts(),
        o.optJSONArray("opens").texts(), o.optJSONArray("types").texts())
}

/** What an action step can do besides the shortcuts in [KEY_NAMES] (the agent's keys.ACTIONS). */
val ACTION_NAMES = linkedMapOf(
    "toggle_mute" to "Mute or unmute", "vol_up" to "Volume up", "vol_down" to "Volume down", "play_pause" to "Play or pause",
    "next" to "Next track", "prev" to "Previous track", "lock" to "Lock the PC", "screen_off" to "Screen off", "sleep" to "Sleep",
)

val MODIFIERS = listOf("ctrl", "shift", "alt", "win")

/** Keys that aren't a letter or a digit, in the order the editor shows them. */
val SPECIAL_KEYS = linkedMapOf(
    "enter" to "Enter", "esc" to "Esc", "tab" to "Tab", "space" to "Space", "delete" to "Delete", "backspace" to "Backspace",
    "left" to "←", "right" to "→", "up" to "↑", "down" to "↓", "home" to "Home", "end" to "End", "pgup" to "Page up", "pgdn" to "Page down",
    "insert" to "Insert", "prtsc" to "Print screen",
) + (1..24).associate { "f$it" to "F$it" } + (0..9).associate { "num$it" to "Num $it" } +
    mapOf("numdot" to "Num .", "numplus" to "Num +", "numminus" to "Num −", "nummultiply" to "Num ×", "numdivide" to "Num ÷")
private val SIGNS = mapOf("plus" to "+", "minus" to "−", "comma" to ",", "period" to ".", "capslock" to "Caps lock",
    "ctrl" to "Ctrl", "shift" to "Shift", "alt" to "Alt", "win" to "Win")

fun keyName(k: String) = SPECIAL_KEYS[k] ?: SIGNS[k] ?: k.uppercase()
fun comboName(keys: List<String>) = keys.joinToString(" + ") { keyName(it) }

/** The key a typed character stands for, or null when no key has it alone. */
fun keyOfChar(c: Char): String? = when (c) {
    '+' -> "plus"; '-' -> "minus"; ',' -> "comma"; '.' -> "period"; ' ' -> "space"
    in 'a'..'z', in '0'..'9', '/', ';', '\'', '[', ']', '\\', '`', '=' -> c.toString()
    in 'A'..'Z' -> c.lowercase()
    else -> null
}

fun waitName(ms: Int) = if (ms % 1000 == 0) "${ms / 1000} s" else "${ms / 1000.0} s"
