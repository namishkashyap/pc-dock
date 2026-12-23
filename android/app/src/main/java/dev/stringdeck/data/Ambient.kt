package dev.stringdeck.data

import androidx.compose.runtime.mutableStateMapOf
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File

val AmbientItems = listOf("clock", "date", "media", "stats")

/** One thing on the page: its middle as a fraction of the page (below 0 = still in its own place) and its size. */
data class Place(val x: Float = -1f, val y: Float = -1f, val scale: Float = 1f) {
    val placed get() = x >= 0f && y >= 0f
    override fun toString() = "$x,$y,$scale"

    companion object {
        const val MIN = 0.4f
        const val MAX = 3f
        fun parse(s: String): Place? = s.split(",").mapNotNull { it.toFloatOrNull() }.filter { it.isFinite() }.takeIf { it.size == 3 }
            ?.let { (x, y, z) -> Place(x.coerceAtMost(1f), y.coerceAtMost(1f), z.coerceIn(MIN, MAX)) }
    }
}

/**
 * The page under Home: a wallpaper you choose, with a big clock over it. Everything here is the phone's own
 * taste, so it is kept on the phone (not in the PC's dock settings).
 */
class Ambient(context: Context) {
    private val prefs = context.getSharedPreferences("ambient", Context.MODE_PRIVATE)
    private val photoFile = File(context.filesDir, "ambient-photo.jpg")
    private val pcFile = File(context.filesDir, "ambient-pc.jpg")

    /** aurora (the deck's own glow) | strings (moving strings) | plain (one colour) | photo (from the phone) | pc (the PC's wallpaper) */
    var source by mutableStateOf(prefs.getString("source", "aurora") ?: "aurora"); private set
    var dim by mutableFloatStateOf(prefs.getFloat("dim", 0.35f)); private set       // 0..0.8: a black veil over the picture
    var blur by mutableFloatStateOf(prefs.getFloat("blur", 0f)); private set        // 0..24 dp
    var clock by mutableStateOf(prefs.getString("clock", "thin") ?: "thin"); private set  // thin | bold
    var digits by mutableStateOf(prefs.getString("digits", "lcd") ?: "lcd"); private set  // the clock's font: lcd | pixel | clean
    var showMedia by mutableStateOf(prefs.getBoolean("media", true)); private set
    var showStats by mutableStateOf(prefs.getBoolean("stats", true)); private set
    var showClock by mutableStateOf(prefs.getBoolean("clockOn", true)); private set
    var showDate by mutableStateOf(prefs.getBoolean("dateOn", true)); private set
    /** Nothing over the wallpaper: the page is only the (moving) picture, and its buttons show on a tap. */
    val wallOnly: Boolean get() = !showClock && !showDate && !showMedia && !showStats
    /** How you get from Home to this page: vertical (swipe up) | horizontal (swipe sideways). */
    var swipe by mutableStateOf(prefs.getString("swipe", "vertical") ?: "vertical"); private set
    /** The string wallpaper: its pattern (0 = the original orb), string colours and background (indexes into the lists in StringWallpaper.kt). */
    var stringSeed by mutableStateOf(prefs.getInt("stringSeed", 0)); private set
    var stringPalette by mutableStateOf(prefs.getInt("stringPalette", 0)); private set
    var stringBackground by mutableStateOf(prefs.getInt("stringBg", 0)); private set
    /** -1 = the pattern the seed picked; 0 one orb, 1 two orbs, 2 waves. */
    var stringStyle by mutableIntStateOf(prefs.getInt("stringStyle", -1)); private set
    /** How many strings; 0 = as many as the pattern picked. */
    var stringCount by mutableIntStateOf(prefs.getInt("stringCount", 0)); private set
    var stringGlow by mutableFloatStateOf(prefs.getFloat("stringGlow", 1f)); private set    // 0..2
    var stringSpeed by mutableFloatStateOf(prefs.getFloat("stringSpeed", 1f)); private set  // 0.2..3
    /** Where the strings sit, moved by dragging them: a fraction of the screen from where the pattern put them. */
    var stringX by mutableFloatStateOf(prefs.getFloat("stringX", 0f)); private set
    var stringY by mutableFloatStateOf(prefs.getFloat("stringY", 0f)); private set
    /** Gradients made on the phone, each 2 to 5 colours (ARGB). A palette index of 100 + i picks gradient i. */
    var gradients by mutableStateOf(loadGradients()); private set

    /** Where the clock, date, music and PC stats sit and how big they are, once moved or scaled by hand. */
    private val places = mutableStateMapOf<String, Place>().apply {
        AmbientItems.forEach { id -> prefs.getString("place_$id", null)?.let(Place::parse)?.let { put(id, it) } }
    }
    fun place(id: String): Place = places[id] ?: Place()
    fun setPlace(id: String, p: Place) { places[id] = p.copy(scale = p.scale.coerceIn(Place.MIN, Place.MAX)) }
    val anyPlaced: Boolean get() = places.values.any { it != Place() }
    fun savePlaces() {
        prefs.edit().apply { AmbientItems.forEach { id -> places[id]?.let { putString("place_$id", it.toString()) } ?: remove("place_$id") } }.apply()
    }
    fun resetPlaces() { places.clear(); savePlaces() }

    var photo by mutableStateOf<ImageBitmap?>(null); private set
    var pcWallpaper by mutableStateOf<ImageBitmap?>(null); private set
    /** Why the PC's wallpaper isn't shown, if it isn't (a plain-colour desktop, or not asked yet). */
    var pcNote by mutableStateOf<String?>(null)

    /** The picture behind the page now; null = draw aurora or strings. */
    val picture: ImageBitmap? get() = when (source) { "photo" -> photo; "pc" -> pcWallpaper; else -> null }

    fun load() {
        if (photo == null && photoFile.exists()) photo = decode(photoFile)
        if (pcWallpaper == null && pcFile.exists()) pcWallpaper = decode(pcFile)
    }

    fun choose(s: String) { source = s; prefs.edit().putString("source", s).apply() }
    fun changeDim(v: Float) { dim = v.coerceIn(0f, 0.8f); prefs.edit().putFloat("dim", dim).apply() }
    fun changeBlur(v: Float) { blur = v.coerceIn(0f, 24f); prefs.edit().putFloat("blur", blur).apply() }
    fun changeClock(v: String) { clock = v; prefs.edit().putString("clock", v).apply() }
    fun changeDigits(v: String) { digits = v; prefs.edit().putString("digits", v).apply() }
    fun toggleMedia() { showMedia = !showMedia; prefs.edit().putBoolean("media", showMedia).apply() }
    fun toggleStats() { showStats = !showStats; prefs.edit().putBoolean("stats", showStats).apply() }
    fun toggleClock() { showClock = !showClock; prefs.edit().putBoolean("clockOn", showClock).apply() }
    fun toggleDate() { showDate = !showDate; prefs.edit().putBoolean("dateOn", showDate).apply() }
    /** Wallpaper only hides everything over the picture; turning it off brings the clock and date back. */
    fun wallpaperOnly(on: Boolean) {
        if (on) { showClock = false; showDate = false; showMedia = false; showStats = false }
        else { showClock = true; showDate = true }
        prefs.edit().putBoolean("clockOn", showClock).putBoolean("dateOn", showDate)
            .putBoolean("media", showMedia).putBoolean("stats", showStats).apply()
    }
    fun changeSwipe(v: String) { swipe = v; prefs.edit().putString("swipe", v).apply() }

    /** A new random pattern, with new string colours. Count, glow and speed stay as chosen. */
    fun shuffleStrings(palettes: Int) {
        val r = java.util.Random()
        stringSeed = 1 + r.nextInt(Int.MAX_VALUE - 1)
        stringPalette = if (stringPalette >= 100 || palettes < 2) r.nextInt(palettes) else (stringPalette + 1 + r.nextInt(palettes - 1)) % palettes
        stringStyle = r.nextInt(3)
        stringX = 0f; stringY = 0f
        prefs.edit().putInt("stringSeed", stringSeed).putInt("stringPalette", stringPalette).putInt("stringStyle", stringStyle)
            .putFloat("stringX", 0f).putFloat("stringY", 0f).apply()
        choose("strings")
    }
    fun chooseStringStyle(v: Int) {
        stringStyle = v
        if (stringSeed == 0 && v != 0) stringSeed = 1 + java.util.Random().nextInt(Int.MAX_VALUE - 1)
        stringX = 0f; stringY = 0f
        prefs.edit().putInt("stringStyle", v).putInt("stringSeed", stringSeed).putFloat("stringX", 0f).putFloat("stringY", 0f).apply()
    }
    fun changeStringCount(v: Int) { stringCount = v.coerceIn(0, 16); prefs.edit().putInt("stringCount", stringCount).apply() }
    fun changeStringGlow(v: Float) { stringGlow = v.coerceIn(0f, 2f); prefs.edit().putFloat("stringGlow", stringGlow).apply() }
    fun changeStringSpeed(v: Float) { stringSpeed = v.coerceIn(0.2f, 3f); prefs.edit().putFloat("stringSpeed", stringSpeed).apply() }
    /** Moves the strings by a fraction of the screen; saved when the drag ends. */
    fun moveStrings(dx: Float, dy: Float) { stringX = (stringX + dx).coerceIn(-0.5f, 0.5f); stringY = (stringY + dy).coerceIn(-0.5f, 0.5f) }
    fun saveStringPlace() { prefs.edit().putFloat("stringX", stringX).putFloat("stringY", stringY).apply() }
    fun centreStrings() { stringX = 0f; stringY = 0f; saveStringPlace() }

    /** Saves a gradient (a new one when [index] is null) and picks it. */
    fun saveGradient(index: Int?, colors: List<Int>) {
        val list = gradients.toMutableList()
        val at = if (index != null && index in list.indices) { list[index] = colors; index } else { list.add(colors); list.size - 1 }
        gradients = list
        storeGradients()
        chooseStringPalette(100 + at)
    }
    fun deleteGradient(index: Int) {
        if (index !in gradients.indices) return
        gradients = gradients.filterIndexed { i, _ -> i != index }
        storeGradients()
        when {
            stringPalette == 100 + index -> chooseStringPalette(0)
            stringPalette > 100 + index -> chooseStringPalette(stringPalette - 1)
        }
    }
    private fun storeGradients() {
        prefs.edit().putString("gradients", gradients.joinToString(";") { g -> g.joinToString(",") { "%08x".format(it) } }).apply()
    }
    private fun loadGradients(): List<List<Int>> =
        (prefs.getString("gradients", "") ?: "").split(";").filter { it.isNotBlank() }.mapNotNull { g ->
            g.split(",").mapNotNull { it.toLongOrNull(16)?.toInt() }.takeIf { it.size >= 2 }
        }
    fun chooseStringPalette(i: Int) { stringPalette = i; prefs.edit().putInt("stringPalette", i).apply() }
    fun chooseStringBackground(i: Int) { stringBackground = i; prefs.edit().putInt("stringBg", i).apply() }

    /** A photo picked on the phone: shrunk to at most 2400 px and kept in the app's own files. Call off the main thread. */
    fun setPhoto(context: Context, uri: Uri): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return false
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 2400) sample *= 2
        val bmp = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return false
        photoFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        photo = bmp.asImageBitmap()
        choose("photo")
        return true
    }

    /** The PC sent its wallpaper (JPEG bytes), or null when its desktop is a plain colour. */
    fun setPc(bytes: ByteArray?) {
        if (bytes == null) { pcNote = "The PC's desktop is a plain colour, so there's no picture to show."; return }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return
        runCatching { pcFile.writeBytes(bytes) }
        pcWallpaper = bmp.asImageBitmap()
        pcNote = null
    }

    private fun decode(f: File) = runCatching { BitmapFactory.decodeFile(f.path)?.asImageBitmap() }.getOrNull()
}
