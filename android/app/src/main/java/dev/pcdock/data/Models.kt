package dev.pcdock.data

import org.json.JSONObject

data class Welcome(
    val name: String, val os: String, val cpu: String, val cores: Int,
    val gpu: String?, val apps: List<String>, val version: String,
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
)

data class Proc(val pid: Int, val name: String, val cpu: Double, val mem: Double)

data class Container(val id: String, val name: String, val image: String, val state: String, val status: String)

internal fun JSONObject.dbl(k: String): Double? =
    if (!has(k) || isNull(k)) null else optDouble(k).takeUnless { it.isNaN() }

internal fun JSONObject.obj(k: String): JSONObject? = if (!has(k) || isNull(k)) null else optJSONObject(k)

internal fun parseWelcome(j: JSONObject) = Welcome(
    name = j.optString("name", "PC"), os = j.optString("os"), cpu = j.optString("cpu"),
    cores = j.optInt("cores"), gpu = if (j.isNull("gpu")) null else j.optString("gpu"),
    apps = j.optJSONArray("apps")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList(),
    version = j.optString("version"),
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
    )
}
