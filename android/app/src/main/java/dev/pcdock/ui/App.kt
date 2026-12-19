package dev.pcdock.ui

import android.text.format.DateFormat
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SpaceDashboard
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.pcdock.Dimmer
import dev.pcdock.data.Conn
import dev.pcdock.data.DockViewModel
import dev.pcdock.data.Notice
import dev.pcdock.ui.theme.C
import dev.pcdock.ui.theme.T
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

enum class Dest(val label: String, val icon: ImageVector) {
    Home("Home", Icons.Outlined.SpaceDashboard),
    Controls("Controls", Icons.Outlined.Tune),
    Processes("Processes", Icons.AutoMirrored.Outlined.ListAlt),
    Docker("Docker", Icons.Outlined.Inventory2),
    Settings("PC", Icons.Outlined.Settings),
}

@Composable
fun PcDockApp(vm: DockViewModel, dimmer: Dimmer) {
    val conn by vm.conn.collectAsStateWithLifecycle()
    val stats by vm.stats.collectAsStateWithLifecycle()
    val temps by vm.tempHistory.collectAsStateWithLifecycle()
    val loads by vm.loadHistory.collectAsStateWithLifecycle()
    val procs by vm.procs.collectAsStateWithLifecycle()
    val docker by vm.docker.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    val found by vm.found.collectAsStateWithLifecycle()
    val searching by vm.searching.collectAsStateWithLifecycle()
    var dest by rememberSaveable { mutableStateOf(Dest.Home) }
    val send: (String, Map<String, Any>) -> Unit = { a, args -> vm.send(a, args) }

    // Burn-in protection: move everything by up to 2 dp every 2 minutes.
    var shiftStep by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(120_000); shiftStep = (shiftStep + 1) % 4 } }
    val shifts = listOf(0 to 0, 2 to 0, 2 to 2, 0 to 2)

    LaunchedEffect(Unit) { while (true) { delay(10_000); dimmer.check() } }

    Box(
        Modifier
            .fillMaxSize()
            .background(C.bg)
            .pointerInput(Unit) {
                // Watch every touch before the UI sees it. If the screen was dimmed, the touch only wakes it.
                awaitPointerEventScope {
                    var swallowing = false
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        if (e.changes.any { it.pressed && !it.previousPressed }) {
                            if (dimmer.touch()) swallowing = true
                        }
                        if (swallowing) {
                            e.changes.forEach { it.consume() }
                            if (e.changes.none { it.pressed }) swallowing = false
                        }
                    }
                }
            }
            .offset(shifts[shiftStep].first.dp, shifts[shiftStep].second.dp),
    ) {
        val pc = when (val c = conn) {
            is Conn.Live -> c.pc
            is Conn.Reconnecting -> c.pc
            else -> null
        }
        if (pc == null) {
            Box(Modifier.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) {
                ConnectScreen(conn, found, searching, vm.savedHost, vm.savedPort, vm::discover, vm::connect)
            }
        } else {
            val live = conn is Conn.Live
            Row(Modifier.fillMaxSize()) {
                // The rail's background runs under the camera cutout; only its content steps around it.
                Rail(dest, { dest = it }, live, pc.name)
                Box(Modifier.weight(1f).fillMaxHeight().windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.End))) {
                    Crossfade(dest, animationSpec = tween(200), label = "dest") { d ->
                        when (d) {
                            Dest.Home -> HomeScreen(pc, stats, !live, temps, loads, send)
                            Dest.Controls -> ControlsScreen(pc, stats, send)
                            Dest.Processes -> ProcessesScreen(procs, send)
                            Dest.Docker -> DockerScreen(docker, busy, send)
                            Dest.Settings -> PcScreen(pc, vm.savedHost, live, { vm.disconnect(false) }, { vm.disconnect(true) })
                        }
                    }
                    notice?.let { NoticeBar(it, vm::dismissNotice, send) }
                }
            }
        }
        if (dimmer.dimmed) Box(Modifier.fillMaxSize().background(C.bg.copy(alpha = 0.6f)))
    }
}

@Composable
private fun Rail(dest: Dest, onSelect: (Dest) -> Unit, live: Boolean, pcName: String) {
    val context = LocalContext.current
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { now = LocalDateTime.now(); delay(1000) } }
    val time = DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm").format(now)
    Column(
        Modifier.fillMaxHeight().background(C.surface)
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Start))
            .width(88.dp).padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(time, style = T.num, color = C.textHi)
        Text(DateTimeFormatter.ofPattern("EEE d").format(now), style = T.label, color = C.textLow)
        Spacer(Modifier.height(12.dp))
        Dest.entries.filter { it != Dest.Settings }.forEach { RailItem(it, it == dest, onSelect) }
        Spacer(Modifier.weight(1f))
        RailItem(Dest.Settings, dest == Dest.Settings, onSelect)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp)) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(if (live) C.accent else C.warm))
            Spacer(Modifier.width(6.dp))
            Text(if (live) pcName else "Reconnecting", style = T.label, color = if (live) C.textLow else C.warm,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun RailItem(d: Dest, selected: Boolean, onSelect: (Dest) -> Unit) {
    Box(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Tab) { onSelect(d) },
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Box(Modifier.align(Alignment.CenterStart).width(3.dp).height(32.dp).background(C.accent))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(d.icon, contentDescription = null, tint = if (selected) C.textHi else C.textLow, modifier = Modifier.size(24.dp))
            Spacer(Modifier.height(4.dp))
            Text(d.label, style = T.label, color = if (selected) C.textHi else C.textLow, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun BoxScope.NoticeBar(n: Notice, dismiss: (Long) -> Unit, send: (String, Map<String, Any>) -> Unit) {
    LaunchedEffect(n.id) {
        delay(if (n.undoAction != null) 10_000 else 3_000)
        dismiss(n.id)
    }
    Row(
        Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 16.dp).widthIn(max = 420.dp)
            .clip(RoundedCornerShape(8.dp)).background(C.surfaceHi).padding(start = 12.dp, end = 4.dp)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (n.ok) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline, null,
            tint = if (n.ok) C.textMid else C.hot, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(n.text, style = T.text, color = C.textHi, modifier = Modifier.padding(end = 8.dp))
        if (n.undoAction != null) {
            Box(
                Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp))
                    .clickable { send(n.undoAction, emptyMap()); dismiss(n.id) }.padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) { Text(n.undoLabel ?: "Undo", style = T.section, color = C.accent) }
        } else {
            Spacer(Modifier.width(8.dp))
        }
    }
}
