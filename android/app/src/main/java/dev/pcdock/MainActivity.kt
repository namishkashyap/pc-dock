package dev.pcdock

import android.app.Activity
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.pcdock.data.DockViewModel
import dev.pcdock.ui.PcDockApp
import dev.pcdock.ui.theme.PcDockTheme

class MainActivity : ComponentActivity() {
    private val vm: DockViewModel by viewModels()
    private val dimmer by lazy { Dimmer(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideSystemBars()
        setContent { PcDockTheme { PcDockApp(vm, dimmer) } }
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

/** Dims the phone's backlight after a while without a touch; the next touch brings it back. */
class Dimmer(private val activity: Activity, private val idleMs: Long = 5 * 60_000L) {
    var dimmed by mutableStateOf(false)
        private set
    private var lastTouch = SystemClock.elapsedRealtime()

    /** Returns true if this touch woke the screen (so it should not also press a button). */
    fun touch(): Boolean {
        lastTouch = SystemClock.elapsedRealtime()
        if (!dimmed) return false
        dimmed = false
        apply()
        return true
    }

    fun check() {
        if (!dimmed && SystemClock.elapsedRealtime() - lastTouch > idleMs) {
            dimmed = true
            apply()
        }
    }

    private fun apply() {
        val lp = activity.window.attributes
        lp.screenBrightness = if (dimmed) 0.02f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        activity.window.attributes = lp
    }
}
