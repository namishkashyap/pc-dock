package dev.stringdeck.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import dev.stringdeck.Dimmer
import dev.stringdeck.data.Stats
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.T
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** The phone's own backlight, for the tiles that set it. */
val LocalDimmer = staticCompositionLocalOf<Dimmer?> { null }

/** The phone's media volume. It follows the side keys and other apps too. */
class PhoneVolume(context: Context) {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    var level by mutableIntStateOf(0)
        private set
    var muted by mutableStateOf(false)
        private set

    init { read() }

    fun read() {
        val max = audio.getStreamMaxVolume(STREAM).coerceAtLeast(1)
        level = (audio.getStreamVolume(STREAM) * 100f / max).roundToInt()
        muted = audio.isStreamMute(STREAM)
    }

    // Android refuses a change now and then (Do not disturb, a fixed-volume output): then the slider goes back.
    fun set(percent: Int) = change {
        val max = audio.getStreamMaxVolume(STREAM)
        val step = (percent * max / 100f).roundToInt().let { if (percent > 0) it.coerceAtLeast(1) else it }
        if (step > 0 && audio.isStreamMute(STREAM)) audio.adjustStreamVolume(STREAM, AudioManager.ADJUST_UNMUTE, 0)
        audio.setStreamVolume(STREAM, step, 0)
    }

    fun toggleMute() = change { audio.adjustStreamVolume(STREAM, AudioManager.ADJUST_TOGGLE_MUTE, 0) }

    private fun change(f: () -> Unit) { runCatching(f); read() }

    companion object {
        const val STREAM = AudioManager.STREAM_MUSIC
        val CHANGES = listOf("android.media.VOLUME_CHANGED_ACTION", "android.media.STREAM_MUTE_CHANGED_ACTION")
    }
}

@Composable
private fun rememberPhoneVolume(): PhoneVolume {
    val context = LocalContext.current
    val volume = remember { PhoneVolume(context.applicationContext) }
    DisposableEffect(Unit) {
        val heard = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) = volume.read()
        }
        ContextCompat.registerReceiver(context, heard, IntentFilter().apply { PhoneVolume.CHANGES.forEach(::addAction) },
            ContextCompat.RECEIVER_NOT_EXPORTED)
        volume.read()
        onDispose { context.unregisterReceiver(heard) }
    }
    return volume
}

/** A swipe that runs past the card's last page ends there, so it doesn't also turn Home's own page. */
private object StayInside : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = Offset(available.x, 0f)
    override suspend fun onPostFling(consumed: Velocity, available: Velocity) = Velocity(available.x, 0f)
}

/**
 * Sound and brightness on two pages: the PC's, and a slide to the left the phone's. Slide the card anywhere beside the
 * sliders, or tap PC / Phone. One row high there is room for the volume only, and a button turns the page.
 */
@Composable
fun SoundTile(s: Stats?, send: Send, cells: Int, editing: Boolean) {
    val pages = rememberPagerState { 2 }
    val scope = rememberCoroutineScope()
    val phone = rememberPhoneVolume()
    val dimmer = LocalDimmer.current
    val go: (Int) -> Unit = { scope.launch { pages.animateScrollToPage(it) } }
    val tall = cells >= 2
    Card(Modifier.fillMaxSize().nestedScroll(StayInside), padding = if (tall) 10.dp else 8.dp) {
        if (tall) Row(
            Modifier.fillMaxWidth().scrollable(pages, Orientation.Horizontal, enabled = !editing, reverseDirection = true,
                flingBehavior = PagerDefaults.flingBehavior(pages)),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            PageTab(Icons.Outlined.Computer, "PC", pages.targetPage == 0, !editing) { go(0) }
            PageTab(Icons.Outlined.Smartphone, "Phone", pages.targetPage == 1, !editing) { go(1) }
        }
        Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
            HorizontalPager(pages, Modifier.weight(1f).fillMaxHeight(), userScrollEnabled = !editing, beyondViewportPageCount = 1) { page ->
                if (page == 0) LevelRows(
                    "PC", s?.volume, s?.muted == true, { send("volume", mapOf("level" to it)) }, { send("toggle_mute", emptyMap()) },
                    s?.brightness, { send("brightness", mapOf("level" to it)) }, null, tall, editing,
                    if (s == null) "Reading the PC…" else "This PC's screen can't be dimmed from here",
                ) else LevelRows(
                    "phone", phone.level, phone.muted, phone::set, phone::toggleMute,
                    dimmer?.let { ((it.level ?: it.systemLevel()) * 100).roundToInt() }, { dimmer?.changeLevel(it.coerceAtLeast(1) / 100f) },
                    if (dimmer?.level != null) ({ dimmer.changeLevel(null) }) else null, tall, editing, "",
                )
            }
            if (!tall) {
                val onPhone = pages.targetPage == 1
                RoundKey(if (onPhone) Icons.Outlined.Smartphone else Icons.Outlined.Computer,
                    if (onPhone) "Phone's volume. Switch to the PC" else "PC's volume. Switch to the phone", 40.dp, C.textMid, null, !editing) { go(if (onPhone) 0 else 1) }
            }
        }
    }
}

@Composable
internal fun PageTab(icon: ImageVector, label: String, on: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val view = LocalView.current
    val a by animateFloatAsState(if (on) 1f else 0f, label = "tab")
    Row(
        Modifier.height(32.dp).clip(CircleShape).background(C.accent.copy(alpha = 0.22f * a)).border(1.dp, C.accent.copy(alpha = a), CircleShape)
            .clickable(enabled = enabled, role = Role.Tab) { tap(view); onClick() }.semantics { selected = on }.padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, contentDescription = null, tint = if (on) C.textHi else C.textMid, modifier = Modifier.size(16.dp))
        Text(label, style = T.section, color = if (on) C.textHi else C.textMid, maxLines = 1)
    }
}

@Composable
internal fun RoundKey(icon: ImageVector, label: String, size: Dp, tint: Color, ring: Color?, enabled: Boolean, onClick: () -> Unit) {
    val view = LocalView.current
    Box(
        Modifier.size(size).clip(CircleShape).background(ring?.copy(alpha = 0.2f) ?: C.surface).border(1.dp, ring ?: C.line, CircleShape)
            .clickable(enabled = enabled, role = Role.Button) { tap(view); onClick() },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = tint, modifier = Modifier.size(20.dp)) }
}

/** One page: the volume with its mute button and, when there is room, the brightness. [auto] gives brightness back to the phone. */
@Composable
private fun LevelRows(
    whose: String, volume: Int?, muted: Boolean, setVolume: (Int) -> Unit, mute: () -> Unit,
    brightness: Int?, setBrightness: (Int) -> Unit, auto: (() -> Unit)?, tall: Boolean, editing: Boolean, noBrightness: String,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Short tiles (a small phone, large text) get smaller round buttons instead of cut-off ones.
        val key = (if (tall) maxHeight / 2 - 4.dp else maxHeight).coerceIn(28.dp, 44.dp)
        Column(Modifier.fillMaxSize()) {
            val row = Modifier.fillMaxWidth().weight(1f)
            Box(row, contentAlignment = Alignment.CenterStart) {
                LiveSlider("Volume", volume, enabled = !editing && volume != null, lead = {
                    Box(Modifier.padding(end = 8.dp)) {
                        RoundKey(if (muted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
                            if (muted) "Unmute the $whose" else "Mute the $whose", key, if (muted) C.hot else C.textHi, if (muted) C.hot else null, !editing, mute)
                    }
                }, onSend = setVolume)
            }
            if (tall) Box(row, contentAlignment = Alignment.CenterStart) {
                if (brightness == null) Text(noBrightness, style = T.label, color = C.textMid, maxLines = 2)
                else LiveSlider("Brightness", brightness, enabled = !editing, lead = {
                    Box(Modifier.padding(end = 8.dp).size(key), contentAlignment = Alignment.Center) {
                        if (auto != null) RoundKey(Icons.Outlined.LightMode, "Go back to the phone's own brightness", key, C.accent, C.accent, !editing, auto)
                        else Icon(Icons.Outlined.LightMode, "Brightness of the $whose", tint = C.textMid, modifier = Modifier.size(20.dp))
                    }
                }, onSend = setBrightness)
            }
        }
    }
}
