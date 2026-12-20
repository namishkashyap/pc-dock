package dev.stringdeck.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File

/**
 * The page under Home: a wallpaper you choose, with a big clock over it. Everything here is the phone's own
 * taste, so it is kept on the phone (not in the PC's dock settings).
 */
class Ambient(context: Context) {
    private val prefs = context.getSharedPreferences("ambient", Context.MODE_PRIVATE)
    private val photoFile = File(context.filesDir, "ambient-photo.jpg")
    private val pcFile = File(context.filesDir, "ambient-pc.jpg")

    /** aurora (the deck's own glow) | strings (the assistant's orb, slowly) | photo (from the phone) | pc (the PC's wallpaper) */
    var source by mutableStateOf(prefs.getString("source", "aurora") ?: "aurora"); private set
    var dim by mutableFloatStateOf(prefs.getFloat("dim", 0.35f)); private set       // 0..0.8: a black veil over the picture
    var blur by mutableFloatStateOf(prefs.getFloat("blur", 0f)); private set        // 0..24 dp
    var clock by mutableStateOf(prefs.getString("clock", "thin") ?: "thin"); private set  // thin | bold
    var digits by mutableStateOf(prefs.getString("digits", "lcd") ?: "lcd"); private set  // the clock's font: lcd | pixel | clean
    var showMedia by mutableStateOf(prefs.getBoolean("media", true)); private set
    var showStats by mutableStateOf(prefs.getBoolean("stats", true)); private set
    /** The string wallpaper: its pattern (0 = the original orb), string colours and background (indexes into the lists in StringWallpaper.kt). */
    var stringSeed by mutableStateOf(prefs.getInt("stringSeed", 0)); private set
    var stringPalette by mutableStateOf(prefs.getInt("stringPalette", 0)); private set
    var stringBackground by mutableStateOf(prefs.getInt("stringBg", 0)); private set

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
    /** A new random pattern, with new string colours. The background stays as chosen. */
    fun shuffleStrings(palettes: Int) {
        val r = java.util.Random()
        stringSeed = 1 + r.nextInt(Int.MAX_VALUE - 1)
        stringPalette = (stringPalette + 1 + r.nextInt(palettes - 1)) % palettes
        prefs.edit().putInt("stringSeed", stringSeed).putInt("stringPalette", stringPalette).apply()
        choose("strings")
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
