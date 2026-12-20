package dev.pcdock.ui

import android.text.format.DateFormat
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.SpaceDashboard
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Wifi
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
import androidx.compose.ui.graphics.asImageBitmap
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
import dev.pcdock.ui.theme.Dock
import dev.pcdock.ui.theme.T
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

enum class Dest(val id: String, val label: String, val icon: ImageVector) {
    Home("home", "Home", Icons.Outlined.SpaceDashboard),
    Screen("screen", "Screen", Icons.Outlined.DesktopWindows),
    Apps("apps", "Apps", Icons.Outlined.Apps),
    Controls("controls", "Controls", Icons.Outlined.Tune),
    Clipboard("clipboard", "Clipboard", Icons.Outlined.ContentPaste),
    Processes("processes", "Processes", Icons.AutoMirrored.Outlined.ListAlt),
    Docker("docker", "Docker", Icons.Outlined.Inventory2),
    Settings("settings", "PCs", Icons.Outlined.Computer),
}

@Composable
fun PcDockApp(vm: DockViewModel, dimmer: Dimmer) {
    val conn by vm.conn.collectAsStateWithLifecycle()
    val stats by vm.stats.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val procs by vm.procs.collectAsStateWithLifecycle()
    val docker by vm.docker.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    val found by vm.found.collectAsStateWithLifecycle()
    val searching by vm.searching.collectAsStateWithLifecycle()
    val launcher by vm.launcher.collectAsStateWithLifecycle()
    val icons by vm.icons.collectAsStateWithLifecycle()
    val installed by vm.installed.collectAsStateWithLifecycle()
    val clips by vm.clips.collectAsStateWithLifecycle()
    val transfer by vm.transfer.collectAsStateWithLifecycle()
    val latency by vm.latency.collectAsStateWithLifecycle()
    val savedPcs by vm.savedPcs.collectAsStateWithLifecycle()
    val media by vm.media.collectAsStateWithLifecycle()
    val mediaArtRaw by vm.mediaArt.collectAsStateWithLifecycle()
    val mediaArt = remember(mediaArtRaw, media.art) {
        mediaArtRaw?.takeIf { it.first == media.art }?.second?.asImageBitmap()
    }
    var destId by rememberSaveable { mutableStateOf("home") }
    val send: Send = { a, args -> vm.send(a, args) }
    val cfg = Dock.config

    // Pages the PC has turned off disappear from the rail; fall back to Home if you were on one.
    val dests = Dest.entries.filter { it == Dest.Home || it == Dest.Screen || it == Dest.Settings || it.id in cfg.layout.pages }
    val dest = dests.firstOrNull { it.id == destId } ?: Dest.Home

    // Burn-in protection: move everything by up to 2 dp every 2 minutes.
    var shiftStep by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(120_000); shiftStep = (shiftStep + 1) % 4 } }
    val shift = if (cfg.behavior.burnInShift) listOf(0 to 0, 2 to 0, 2 to 2, 0 to 2)[shiftStep] else 0 to 0

    LaunchedEffect(cfg.behavior.dimAfterMin) { dimmer.idleMinutes = cfg.behavior.dimAfterMin }
    LaunchedEffect(Unit) { while (true) { delay(10_000); dimmer.check() } }
    // Keep the ping in the top bar fresh.
    LaunchedEffect(conn is Conn.Live) { while (conn is Conn.Live) { vm.ping(); delay(15_000) } }

    DockBackground(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                // See every touch before the UI does. If the screen was dimmed, the touch only wakes it.
                awaitPointerEventScope {
                    var swallowing = false
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        if (e.changes.any { it.pressed && !it.previousPressed } && dimmer.touch()) swallowing = true
                        if (swallowing) {
                            e.changes.forEach { it.consume() }
                            if (e.changes.none { it.pressed }) swallowing = false
                        }
                    }
                }
            }
            .offset(shift.first.dp, shift.second.dp),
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
            val railRight = cfg.layout.railRight
            val select: (Dest) -> Unit = { destId = it.id; HomeEdit.editing = false }
            val content: @Composable (Modifier) -> Unit = { m ->
                Box(m) {
                    Crossfade(dest, animationSpec = tween(200), label = "dest") { d ->
                        when (d) {
                            Dest.Home -> HomeScreen(pc, stats, !live, history, send, { destId = it }, launcher, icons, latency, media, mediaArt)
                            Dest.Apps -> AppsScreen(launcher, icons, installed, clips.lastOrNull(), send, vm::requestIcon,
                                vm::loadInstalled, { vm.copyToPhone(it) }, { destId = "clipboard" })
                            Dest.Controls -> ControlsScreen(pc, stats, send, media, mediaArt)
                            Dest.Clipboard -> ClipboardScreen(clips, transfer, send, { vm.copyToPhone(it) }, vm::sendFiles, vm::tell)
                            Dest.Processes -> ProcessesScreen(procs, send)
                            Dest.Docker -> DockerScreen(docker, busy, send)
                            Dest.Screen -> {}
                            Dest.Settings -> PcsScreen(pc, stats, vm.savedHost, live, latency, savedPcs, found, searching,
                                vm::discover, vm::ping, vm::switchTo, vm::wake, { vm.disconnect(false) }, vm::forgetPc)
                        }
                    }
                    notice?.let { NoticeBar(it, vm::dismissNotice, send) }
                }
            }
            if (dest == Dest.Screen) {
                // The PC's screen takes the whole phone; its own Dock button brings the tabs back.
                ScreenScreen(vm.savedHost, vm.savedPort, vm.savedCode) { select(Dest.Home) }
            } else when (cfg.layout.navStyle) {
                "tabs" -> Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) {
                    if (HomeEdit.editing && dest == Dest.Home) {
                        EditBar(Modifier.fillMaxWidth().height(64.dp).padding(start = 16.dp, end = 24.dp, top = 8.dp), floating = false)
                    } else TopTabs(dests, dest, select, live, pc.name, latency)
                    content(Modifier.weight(1f).fillMaxWidth())
                }
                "floating" -> Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) {
                    content(Modifier.fillMaxSize().padding(start = if (railRight) 0.dp else 76.dp, end = if (railRight) 76.dp else 0.dp))
                    FloatingNav(dests, dest, select, live, Modifier.align(if (railRight) Alignment.CenterEnd else Alignment.CenterStart))
                }
                else -> Row(Modifier.fillMaxSize()) {
                    val slim = cfg.layout.navStyle == "icons"
                    if (!railRight) Rail(dests, dest, select, live, pc.name, railRight, slim)
                    content(Modifier.weight(1f).fillMaxHeight().windowInsetsPadding(
                        WindowInsets.displayCutout.only(if (railRight) WindowInsetsSides.Start else WindowInsetsSides.End)))
                    if (railRight) Rail(dests, dest, select, live, pc.name, railRight, slim)
                }
            }
        }
        if (dimmer.dimmed) Box(Modifier.fillMaxSize().background(C.bg.copy(alpha = 0.6f)))
    }
}

/** Fluent NavigationView, compact: icon + label, selected item gets a subtle fill and an accent pill. */
@Composable
private fun Rail(dests: List<Dest>, dest: Dest, onSelect: (Dest) -> Unit, live: Boolean, pcName: String, right: Boolean, slim: Boolean) {
    val now = rememberNow()
    BoxWithConstraints(
        Modifier.fillMaxHeight().background(C.surface)
            .windowInsetsPadding(WindowInsets.displayCutout.only(if (right) WindowInsetsSides.End else WindowInsetsSides.Start))
            .width(if (slim) 68.dp else 92.dp).padding(horizontal = 6.dp, vertical = 12.dp),
    ) {
        // Fit every page: items shrink (and the date goes) before anything is cut off.
        val n = dests.size
        val withDate = Dock.config.layout.showClock && !slim && maxHeight >= 60.dp + 56.dp * n
        val clockH = if (!Dock.config.layout.showClock) 0.dp else if (withDate) 56.dp else 32.dp
        val itemH = ((maxHeight - clockH) / n).coerceIn(44.dp, if (slim) 52.dp else 60.dp)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (Dock.config.layout.showClock) {
                Text(clockText(now), style = if (slim) T.section else T.num, color = C.textHi)
                if (withDate) Text(DateTimeFormatter.ofPattern("EEE d").format(now), style = T.label, color = C.textMid)
                Spacer(Modifier.height(if (withDate) 12.dp else 6.dp))
            }
            dests.filter { it != Dest.Settings }.forEach { RailItem(it, it == dest, onSelect, itemH, slim) }
            Spacer(Modifier.weight(1f))
            // The PCs item carries the connection state: a dot on its icon, and its label says "Offline" when not live.
            RailItem(Dest.Settings, dest == Dest.Settings, onSelect, itemH, slim, badge = if (live) C.accent else C.warm,
                labelOverride = if (live) null else "Offline")
        }
    }
}

@Composable
private fun rememberNow(): LocalDateTime {
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { now = LocalDateTime.now(); delay(1000) } }
    return now
}

@Composable
private fun clockText(now: LocalDateTime): String =
    DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(LocalContext.current)) "HH:mm" else "h:mm").format(now)

/** Floating pill bar (concept 2, "Fluent bento"): icons only, over the content edge. */
@Composable
private fun FloatingNav(dests: List<Dest>, dest: Dest, onSelect: (Dest) -> Unit, live: Boolean, modifier: Modifier) {
    val pill = RoundedCornerShape(32.dp)
    Column(
        modifier.padding(horizontal = 10.dp).clip(pill).background(C.surface).border(1.dp, C.line, pill).padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        dests.forEach { d ->
            val selected = d == dest
            val fill by animateColorAsState(if (selected) C.accent else C.surface, tween(150), label = "pill")
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(fill)
                    .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Tab) { onSelect(d) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(d.icon, contentDescription = d.label, tint = if (selected) C.onAccent else C.textMid, modifier = Modifier.size(22.dp))
                if (d == Dest.Settings) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(8.dp).clip(CircleShape)
                    .background(if (live) C.accent else C.warm))
            }
        }
    }
}

/** Bento tabs along the top: the page you are on is a filled pill; the PC, its ping and the clock sit on the right. */
@Composable
private fun TopTabs(dests: List<Dest>, dest: Dest, onSelect: (Dest) -> Unit, live: Boolean, pcName: String, latency: Int?) {
    val now = rememberNow()
    Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 16.dp, end = 24.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        dests.filter { it != Dest.Settings }.forEach { d -> TabPill(d.label, d == dest) { onSelect(d) } }
        TabPill("PCs", dest == Dest.Settings) { onSelect(Dest.Settings) }
        Spacer(Modifier.weight(1f))
        Box(Modifier.size(10.dp).clip(CircleShape).background(if (live) C.accent2 else C.warm))
        Spacer(Modifier.width(8.dp))
        Text(if (live) pcName else "Offline", style = T.body, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false).widthIn(max = 200.dp))
        if (live && latency != null) {
            Spacer(Modifier.width(16.dp))
            Icon(Icons.Outlined.Wifi, null, tint = C.textMid, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text("$latency ms", style = T.text.copy(fontFeatureSettings = "tnum"), color = C.textMid, maxLines = 1, softWrap = false)
        }
        if (Dock.config.layout.showClock) {
            Spacer(Modifier.width(20.dp))
            Text(clockText(now), style = T.numM, color = C.textHi, maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun TabPill(label: String, selected: Boolean, onClick: () -> Unit) {
    val fill by animateColorAsState(if (selected) C.accent else C.accent.copy(alpha = 0f), tween(180), label = "tab")
    Box(
        Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(14.dp)).background(fill)
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = T.body, color = if (selected) C.onAccent else C.textMid, maxLines = 1) }
}

@Composable
private fun RailItem(d: Dest, selected: Boolean, onSelect: (Dest) -> Unit, height: androidx.compose.ui.unit.Dp, slim: Boolean,
                     badge: androidx.compose.ui.graphics.Color? = null, labelOverride: String? = null) {
    val fill by animateColorAsState(if (selected) C.selected else C.surface, tween(150), label = "rail")
    val shape = RoundedCornerShape(minOf(Dock.config.look.radius, 8).dp)
    Box(
        Modifier.fillMaxWidth().padding(vertical = 2.dp).height(height - 4.dp).clip(shape).background(fill)
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Tab) { onSelect(d) },
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Box(Modifier.align(Alignment.CenterStart).width(3.dp).height(18.dp).clip(RoundedCornerShape(2.dp)).background(C.accent))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box {
                Icon(d.icon, contentDescription = null, tint = if (selected) C.textHi else C.textMid, modifier = Modifier.size(22.dp))
                if (badge != null) Box(Modifier.align(Alignment.TopEnd).offset(4.dp, (-2).dp).size(9.dp).clip(CircleShape)
                    .background(C.surface).padding(1.5.dp).clip(CircleShape).background(badge))
            }
            if (!slim) Spacer(Modifier.height(4.dp))
            if (!slim) Text(labelOverride ?: d.label, style = T.label, color = if (labelOverride != null) C.warm else if (selected) C.textHi else C.textMid,
                textAlign = TextAlign.Center, maxLines = 1)
        }
    }
}

/** Fluent InfoBar-style message, top right. */
@Composable
private fun BoxScope.NoticeBar(n: Notice, dismiss: (Long) -> Unit, send: Send) {
    LaunchedEffect(n.id) {
        delay(if (n.undoAction != null) 10_000 else 3_000)
        dismiss(n.id)
    }
    val shape = RoundedCornerShape(minOf(Dock.config.look.radius, 8).dp)
    Row(
        Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 16.dp).widthIn(max = 440.dp)
            .clip(shape).background(C.tile).border(1.dp, C.line, shape).padding(start = 12.dp, end = 4.dp).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (n.ok) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline, null,
            tint = if (n.ok) C.accent else C.hot, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(n.text, style = T.text, color = C.textHi, modifier = Modifier.padding(end = 8.dp))
        if (n.undoAction != null) {
            Box(
                Modifier.heightIn(min = 48.dp).clip(shape).clickable { send(n.undoAction, emptyMap()); dismiss(n.id) }.padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) { Text(n.undoLabel ?: "Undo", style = T.section, color = C.accent) }
        } else {
            Spacer(Modifier.width(8.dp))
        }
    }
}
