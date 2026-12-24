package dev.stringdeck.data

import android.os.SystemClock
import org.json.JSONObject

/** One sound source in OBS: its slider position (0..100) and whether it's muted. */
data class StreamSound(val name: String, val level: Int, val muted: Boolean)

/** One thing in the current scene: the webcam, the game, a picture. */
data class StreamSource(val id: Int, val name: String, val on: Boolean)

/** What String Deck's own graphics show on the picture right now. */
data class StreamGraphics(
    val on: Set<String> = emptySet(), val card: String? = null, val score: Pair<Int, Int> = 0 to 0,
    val texts: Map<String, String> = emptyMap(), val minutes: Int = 5, val url: String? = null,
    /** How many streaming apps have the graphics page open. */
    val pages: Int = 0,
    /** The countdown's end on this phone's clock (elapsedRealtime), so the two clocks needn't agree. */
    val endsAt: Long? = null,
)

/**
 * The stream, as OBS on the PC reports it. [obs]: connected, or why not: connecting, closed, off (its remote control is
 * turned off), refused, none (not installed), old (the PC runs a String Deck without streaming).
 */
data class StreamState(
    val obs: String = "connecting",
    val scene: String? = null, val scenes: List<String> = emptyList(),
    val live: Boolean = false, val reconnecting: Boolean = false, val seconds: Int = 0, val kbps: Int = 0, val dropped: Double = 0.0,
    val fps: Int = 0, val rec: Boolean = false, val recPaused: Boolean = false, val recSeconds: Int = 0,
    /** null when this OBS has no virtual camera, or no replay buffer turned on. */
    val vcam: Boolean? = null, val replay: Boolean? = null,
    val sound: List<StreamSound> = emptyList(), val sources: List<StreamSource> = emptyList(),
    /** The graphics are part of the current scene. */
    val overlay: Boolean = false,
    val graphics: StreamGraphics = StreamGraphics(),
) {
    val connected get() = obs == "connected"
    /** The one a streamer mutes in a hurry: the source that sounds like a microphone. */
    val mic get() = sound.firstOrNull { it.name.contains("mic", ignoreCase = true) }
}

private fun <R> JSONObject.each(k: String, f: (JSONObject) -> R): List<R> =
    optJSONArray(k)?.let { a -> List(a.length()) { f(a.getJSONObject(it)) } } ?: emptyList()

internal fun parseStream(j: JSONObject): StreamState {
    val g = j.obj("graphics")
    val t = g?.obj("texts")
    val score = g?.optJSONArray("score")
    return StreamState(
        obs = j.optString("obs", "closed"),
        scene = if (j.isNull("scene")) null else j.optString("scene"), scenes = j.strings("scenes"),
        live = j.optBoolean("live"), reconnecting = j.optBoolean("reconnecting"), seconds = j.optInt("time"), kbps = j.optInt("kbps"),
        dropped = j.dbl("dropped") ?: 0.0, fps = j.optInt("fps"),
        rec = j.optBoolean("rec"), recPaused = j.optBoolean("recPaused"), recSeconds = j.optInt("recTime"),
        vcam = j.bool("vcam"), replay = j.bool("replay"),
        sound = j.each("audio") { StreamSound(it.optString("name"), it.optInt("level"), it.optBoolean("muted")) },
        sources = j.each("sources") { StreamSource(it.optInt("id"), it.optString("name"), it.optBoolean("on")) },
        overlay = j.optBoolean("overlay"),
        graphics = if (g == null) StreamGraphics() else StreamGraphics(
            on = g.strings("on").toSet(), card = if (g.isNull("card")) null else g.optString("card"),
            score = (score?.optInt(0) ?: 0) to (score?.optInt(1) ?: 0),
            texts = t?.keys()?.asSequence()?.filter { it != "minutes" }?.associateWith { t.optString(it) } ?: emptyMap(),
            minutes = t?.optInt("minutes", 5) ?: 5, url = if (g.isNull("url")) null else g.optString("url"), pages = g.optInt("pages"),
            endsAt = g.dbl("left")?.let { SystemClock.elapsedRealtime() + (it * 1000).toLong() },
        ),
    )
}
