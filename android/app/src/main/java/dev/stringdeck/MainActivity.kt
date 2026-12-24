package dev.stringdeck

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.mutableIntStateOf
import kotlin.math.sqrt
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.stringdeck.data.DockViewModel
import dev.stringdeck.ui.LocalDimmer
import dev.stringdeck.ui.StringDeckApp
import dev.stringdeck.ui.theme.StringDeckTheme

class MainActivity : ComponentActivity() {
    private val vm: DockViewModel by viewModels()
    private val dimmer by lazy { Dimmer(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideSystemBars()
        dimmer.onSaver = { on -> runCatching { if (on) wifiLock.release() else wifiLock.acquire() } }
        setContent { StringDeckTheme { CompositionLocalProvider(LocalDimmer provides dimmer) { StringDeckApp(vm, dimmer) } } }
        if (savedInstanceState == null) handleShare(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    /** Something shared to "Send to PC": files go to the PC's Downloads, a link opens there, text goes to its clipboard. */
    private fun handleShare(intent: Intent?) {
        intent ?: return
        @Suppress("DEPRECATION")
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                if (uri != null) vm.sendFiles(listOf(uri))
                else intent.getStringExtra(Intent.EXTRA_TEXT)?.let(vm::shareText)
            }
            Intent.ACTION_SEND_MULTIPLE -> intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let { vm.sendFiles(it) }
        }
        intent.action = null
    }

    // Keep Wi-Fi out of power-save while the dock is on screen: stats and taps arrive without the
    // 100-300 ms wake-up delays a sleeping radio adds.
    private val wifiLock by lazy {
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        @Suppress("DEPRECATION")
        val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
        wm.createWifiLock(mode, "stringdeck:dock").apply { setReferenceCounted(false) }
    }

    override fun onResume() {
        super.onResume()
        runCatching { if (!dimmer.saver) wifiLock.acquire() }
        dimmer.watchMotion(true)
    }

    override fun onPause() {
        dimmer.watchMotion(false)
        runCatching { wifiLock.release() }
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}

/**
 * Dims the phone's backlight after a while without a touch, and later turns on the power saver (ui/PowerSaver.kt).
 * A touch brings it back, and so does picking the phone up.
 */
class Dimmer(private val activity: Activity) : SensorEventListener {
    var dimmed by mutableStateOf(false)
        private set
    /** Set from the PC's dock settings. 0 = never dim. */
    var idleMinutes: Int = 5
    /** True while something must stay readable (the focus screen): no dimming. */
    var hold: Boolean = false
    /** The black screen is up in place of the deck. */
    var saver by mutableStateOf(false)
        private set
    /** True while the PC's screen is being watched: dimming is fine, the power saver isn't. */
    var holdSaver: Boolean = false
    var onSaver: (Boolean) -> Unit = {}
    private var lastTouch = SystemClock.elapsedRealtime()
    private val prefs = activity.getSharedPreferences("dimmer", Activity.MODE_PRIVATE)

    /** The phone's own brightness for this app, 0.01..1, set from the Screen view; null = the system's. */
    var level by mutableStateOf(prefs.getFloat("level", -1f).takeIf { it > 0f })
        private set

    /** Minutes without a touch or a move before the power saver; 0 = never. */
    var saverMinutes by mutableIntStateOf(prefs.getInt("saverMin", 10))
        private set
    var wakeOnMove by mutableStateOf(prefs.getBoolean("wakeOnMove", true))
        private set

    fun changeSaver(min: Int) { saverMinutes = min; prefs.edit().putInt("saverMin", min).apply() }
    fun changeWakeOnMove(on: Boolean) { wakeOnMove = on; prefs.edit().putBoolean("wakeOnMove", on).apply(); watchMotion(true) }

    fun startSaver() {
        if (saver) return
        saver = true
        dimmed = false
        restG = null // where the phone rests now is the place it has to leave
        apply()
        onSaver(true)
    }

    /** Back to the deck. */
    fun wake() {
        lastTouch = SystemClock.elapsedRealtime()
        if (!saver && !dimmed) return
        val was = saver
        saver = false
        dimmed = false
        apply()
        if (was) onSaver(false)
    }

    // ---- moved? The way gravity points tells if the phone was picked up or tilted; a bumped desk doesn't change it.
    private val sensors get() = activity.getSystemService(Activity.SENSOR_SERVICE) as SensorManager
    private var g: FloatArray? = null
    private var restG: FloatArray? = null

    fun watchMotion(on: Boolean) {
        sensors.unregisterListener(this)
        g = null; restG = null
        if (on && wakeOnMove) sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
            sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
    }

    override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
    override fun onSensorChanged(e: SensorEvent) {
        val f = g ?: e.values.copyOf(3).also { g = it }
        for (i in 0..2) f[i] += (e.values[i] - f[i]) * 0.25f
        val r = restG ?: f.copyOf().also { restG = it }
        val dot = f[0] * r[0] + f[1] * r[1] + f[2] * r[2]
        val len = sqrt((f[0] * f[0] + f[1] * f[1] + f[2] * f[2]) * (r[0] * r[0] + r[1] * r[1] + r[2] * r[2]))
        if (len > 1f && dot / len < 0.978f) { // turned by more than 12 degrees
            restG = f.copyOf()
            wake()
        }
    }

    fun changeLevel(v: Float?) {
        level = v?.coerceIn(0.01f, 1f)
        prefs.edit().putFloat("level", level ?: -1f).apply()
        apply()
    }

    /** Where the system's brightness is now, 0..1 (to start the slider from). */
    fun systemLevel(): Float = runCatching {
        android.provider.Settings.System.getInt(activity.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS) / 255f
    }.getOrDefault(0.5f).coerceIn(0.01f, 1f)

    /** Returns true if this touch woke the screen (so it should not also press a button). */
    fun touch(): Boolean {
        lastTouch = SystemClock.elapsedRealtime()
        if (!dimmed) return false
        dimmed = false
        apply()
        return true
    }

    fun check() {
        val idle = SystemClock.elapsedRealtime() - lastTouch
        if (saver) return
        if (!hold && !holdSaver && saverMinutes > 0 && idle > saverMinutes * 60_000L) { startSaver(); return }
        if (!dimmed && !hold && idleMinutes > 0 && SystemClock.elapsedRealtime() - lastTouch > idleMinutes * 60_000L) {
            dimmed = true
            apply()
        }
    }

    private fun apply() {
        val lp = activity.window.attributes
        lp.preferredRefreshRate = if (saver) 60f else 0f // no need to redraw a still clock 90 times a second
        lp.screenBrightness = if (saver) 0.05f else if (dimmed) 0.02f else level ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        activity.window.attributes = lp
    }
}
