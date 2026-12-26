package dev.stringdeck.ui

import androidx.compose.material.icons.outlined.BatterySaver
import androidx.compose.material.icons.outlined.CellTower
import android.Manifest
import android.content.pm.PackageManager
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.SpaceDashboard
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Timer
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.stringdeck.Dimmer
import dev.stringdeck.data.Conn
import dev.stringdeck.data.DockViewModel
import dev.stringdeck.data.Notice
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.S
import dev.stringdeck.ui.theme.Dock
import dev.stringdeck.ui.theme.T
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

enum class Dest(val id: String, val label: String, val icon: ImageVector) {
    Home("home", "Home", Icons.Outlined.SpaceDashboard),
    Screen("screen", "Screen", Icons.Outlined.DesktopWindows),
    Apps("apps", "Apps", Icons.Outlined.Apps),
    Controls("controls", "Controls", Icons.Outlined.Tune),
    Focus("focus", "Focus", Icons.Outlined.Timer),
    Clipboard("clipboard", "Clipboard", Icons.Outlined.ContentPaste),
    More("more", "More", Icons.Outlined.MoreHoriz),
}

/** What the More page holds: pages that don't need a place in the top bar. */
enum class MoreSection(val id: String, val label: String, val icon: ImageVector) {
    /** Not a page: it switches the app to the stream-only deck. The top tabs have their own tile for it. */
    Stream("stream", "Stream only", Icons.Outlined.CellTower),
    Processes("processes", "Processes", Icons.AutoMirrored.Outlined.ListAlt),
    Pcs("pcs", "PCs", Icons.Outlined.Computer),
    Saver("saver", "Power saver", Icons.Outlined.BatterySaver),
    Update("update", "Updates", Icons.Outlined.SystemUpdate),
}

@Composable
fun StringDeckApp(vm: DockViewModel, dimmer: Dimmer) {
    val conn by vm.conn.collectAsStateWithLifecycle()
    val stats by vm.stats.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val procs by vm.procs.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    val found by vm.found.collectAsStateWithLifecycle()
    val searching by vm.searching.collectAsStateWithLifecycle()
    val pairing by vm.pairing.collectAsStateWithLifecycle()
    val launcher by vm.launcher.collectAsStateWithLifecycle()
    val icons by vm.icons.collectAsStateWithLifecycle()
    val installed by vm.installed.collectAsStateWithLifecycle()
    val keyPages by vm.keyPages.collectAsStateWithLifecycle()
    val layouts by vm.layouts.collectAsStateWithLifecycle()
    val clips by vm.clips.collectAsStateWithLifecycle()
    val transfer by vm.transfer.collectAsStateWithLifecycle()
    val latency by vm.latency.collectAsStateWithLifecycle()
    val savedPcs by vm.savedPcs.collectAsStateWithLifecycle()
    val media by vm.media.collectAsStateWithLifecycle()
    val mediaArtRaw by vm.mediaArt.collectAsStateWithLifecycle()
    val stream by vm.stream.collectAsStateWithLifecycle()
    val shots by vm.shots.collectAsStateWithLifecycle()
    val streamOnly by vm.streamOnly.collectAsStateWithLifecycle()
    val streamSlide by vm.streamSlide.collectAsStateWithLifecycle()
    var streamTabId by rememberSaveable { mutableStateOf(StreamTab.Live.name) }
    val streamTab = StreamTab.valueOf(streamTabId)
    var streamEdit by remember { mutableStateOf(false) }
    val asst by vm.assistant.collectAsStateWithLifecycle()
    val asstLevel by vm.voiceLevel.collectAsStateWithLifecycle()
    val asstSpeak by vm.speakReplies.collectAsStateWithLifecycle()
    // The mic needs the person's OK once; without it the assistant still works by typing.
    val context = LocalContext.current
    val micAsk = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.listen() else vm.micDenied()
    }
    val listen: () -> Unit = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) vm.listen()
        else { vm.openAssistant(false); micAsk.launch(Manifest.permission.RECORD_AUDIO) }
    }
    // Home's tile: null opens the assistant listening; a suggestion is asked straight away.
    val askAssistant: (String?) -> Unit = { q -> if (q == null) listen() else vm.ask(q) }
    val mediaArt = remember(mediaArtRaw, media.art) {
        mediaArtRaw?.takeIf { it.first == media.art }?.second?.asImageBitmap()
    }
    var destId by rememberSaveable { mutableStateOf("home") }
    var moreId by rememberSaveable { mutableStateOf("pcs") }
    var menuOpen by remember { mutableStateOf(false) }
    var meetOpen by remember { mutableStateOf(false) }
    // Home's tiles open pages by id; the ones that moved into More open there.
    val open: (String) -> Unit = { id ->
        when (id) {
            "processes" -> { moreId = "processes"; destId = "more" }
            "settings", "pcs" -> { moreId = "pcs"; destId = "more" }
            else -> destId = id
        }
    }
    val send: Send = { a, args -> vm.send(a, args) }
    val select0: (Dest) -> Unit = { destId = it.id; HomeEdit.editing = false; menuOpen = false; meetOpen = false }
    val cfg = Dock.config
    val safe = rememberSafeEdges()
    val short = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 385
    if (S.short != short) S.short = short

    // Pages the PC has turned off disappear from the rail; fall back to Home if you were on one.
    val dests = Dest.entries.filter { it == Dest.Home || it == Dest.Screen || it == Dest.Focus || it == Dest.More || it.id in cfg.layout.pages }
    val sections = MoreSection.entries.filter { it == MoreSection.Pcs || it == MoreSection.Update || it == MoreSection.Saver || it.id in cfg.layout.pages ||
        it == MoreSection.Stream && cfg.layout.navStyle != "tabs" }
    val section = sections.firstOrNull { it.id == moreId } ?: MoreSection.Pcs
    val dest = dests.firstOrNull { it.id == destId } ?: Dest.Home

    // Burn-in protection: move everything by up to 2 dp every 2 minutes.
    var shiftStep by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(120_000); shiftStep = (shiftStep + 1) % 4 } }
    val shift = if (cfg.behavior.burnInShift) listOf(0 to 0, 2 to 0, 2 to 2, 0 to 2)[shiftStep] else 0 to 0

    LaunchedEffect(cfg.behavior.dimAfterMin) { dimmer.idleMinutes = cfg.behavior.dimAfterMin }
    // Focus: its timer runs whatever page is up; a finished block wakes the screen and shows itself.
    val focus = vm.focus
    LaunchedEffect(Unit) { while (true) { focus.tick(); delay(1000) } }
    LaunchedEffect(focus.finished) { if (focus.finished != null) { dimmer.wake(); if (!focus.fullScreen) destId = "focus" } }
    // The stream is followed only while its page is up. On air, that page never dims: the first tap has to count.
    val onStream = !dimmer.saver && (streamOnly || dest == Dest.Home && HomePage.onStream)
    LaunchedEffect(onStream) { vm.watchStream(onStream) }
    LifecycleResumeEffect(onStream) { vm.watchStream(onStream); onPauseOrDispose { vm.watchStream(false) } }
    val onAir = onStream && (stream.live || stream.rec)
    LaunchedEffect(focus.fullScreen, onAir) { dimmer.hold = focus.fullScreen || onAir; if (focus.fullScreen) dimmer.wake() }
    LaunchedEffect(dest, onAir, streamOnly) { dimmer.holdSaver = dest == Dest.Screen && !streamOnly || onAir }
    LaunchedEffect(focus.fullScreen, focus.running, focus.silence) { focus.quiet(focus.fullScreen && focus.running && focus.silence) }
    LaunchedEffect(Unit) { while (true) { delay(10_000); dimmer.check() } }
    // A newer release on GitHub? Looks when the app opens, then every 6 hours.
    LaunchedEffect(Unit) { while (true) { vm.updater.check(quiet = true); delay(15 * 60_000) } }
    LifecycleResumeEffect(Unit) { vm.updater.resumed(); onPauseOrDispose { } }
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
        if (dimmer.saver) { // nothing else is drawn, so nothing else uses power
            PowerSaver(stats, conn is Conn.Live, media, send, dimmer::wake)
            return@DockBackground
        }
        // The ambient page's wallpaper fills the whole phone, behind the top bar too, as Home slides away.
        if (pc != null && dest == Dest.Home && HomePage.progress > 0f) {
            AmbientBackdrop(vm.ambient, Modifier.fillMaxSize().alpha(HomePage.progress))
        }
        if (pc == null) {
            Box(Modifier.padding(safe.padding)) {
                ConnectScreen(conn, found, searching, vm.savedHost, vm.savedPort, vm::discover, vm::connect, vm::askToPair)
            }
        } else {
            val live = conn is Conn.Live
            val railRight = cfg.layout.railRight
            val select: (Dest) -> Unit = { destId = it.id; HomeEdit.editing = false; menuOpen = false; meetOpen = false }
            // On a bare wallpaper (nothing over it) the bar fades away with the page's buttons; a tap brings both back.
            val bare by animateFloatAsState(if (vm.ambient.wallOnly && !HomePage.chrome) 1f else 0f, tween(450), label = "bare")
            val barAlpha = if (dest == Dest.Home) 1f - HomePage.progress * bare else 1f
            val only: (Boolean) -> Unit = { on -> menuOpen = false; meetOpen = false; HomeEdit.editing = false; vm.changeStreamOnly(on); if (!on) destId = "home" }
            val content: @Composable (Modifier) -> Unit = { m ->
                Box(m) {
                    Crossfade(dest, animationSpec = tween(200), label = "dest") { d ->
                        when (d) {
                            Dest.Home -> HomePager(HomeEdit.editing, vm.ambient.swipe == "horizontal", stream = if (!streamSlide) null else ({
                                StreamSlide(stream, shots, send, { send("set_clipboard", mapOf("text" to it)) }, streamTab, { streamTabId = it.name }, { streamEdit = true }) { only(true) }
                            }), home = {
                                HomeScreen(pc, stats, !live, history, send, open, launcher, icons, latency, media, mediaArt, askAssistant) { meetOpen = true }
                            }) { goHome ->
                                AmbientPage(vm.ambient, stats, media, mediaArt, pc.name, send, vm::pickPhoto, vm::requestWallpaper, goHome)
                            }
                            Dest.Apps -> AppsScreen(launcher, icons, installed, clips.lastOrNull(), send, vm::requestIcon,
                                vm::loadInstalled, { vm.copyToPhone(it) }, { destId = "clipboard" }, KeyDeck(keyPages, layouts, vm::ask, vm::recordKeys))
                            Dest.Controls -> ControlsScreen(pc, stats, send, media, mediaArt) { meetOpen = true }
                            Dest.Focus -> FocusScreen(focus, vm::sendFocusLog)
                            Dest.Clipboard -> ClipboardScreen(clips, transfer, send, { vm.copyToPhone(it) }, vm::sendFiles, vm::tell)
                            Dest.Screen -> {}
                            // With the top tabs the More menu picks the section, so the page needs no chips of its own.
                            Dest.More -> MoreScreen(if (cfg.layout.navStyle == "tabs") listOf(section) else sections, section, { if (it == MoreSection.Stream) only(true) else moreId = it.id }) { s ->
                                when (s) {
                                    MoreSection.Processes -> ProcessesScreen(procs, send)
                                    MoreSection.Stream -> {}
                                    MoreSection.Saver -> PowerSaverScreen(dimmer)
                                    MoreSection.Update -> UpdateScreen(vm.updater)
                                    MoreSection.Pcs -> PcsScreen(pc, stats, vm.savedHost, live, latency, savedPcs, found, searching,
                                        vm::discover, vm::ping, vm::switchTo, vm::wake, { vm.disconnect(false) }, vm::askToPair, vm::forgetPc)
                                }
                            }
                        }
                    }
                    notice?.let { NoticeBar(it, vm::dismissNotice, send) }
                }
            }
            if (streamOnly) {
                // The stream-only deck: its three pages and the way back, whatever navigation the full deck uses.
                Column(Modifier.fillMaxSize().padding(safe.padding)) {
                    StreamBar(streamTab, { streamTabId = it.name }, stream, live, listen) { only(false) }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        StreamScreen(streamTab, stream, shots, send, { send("set_clipboard", mapOf("text" to it)) }, { streamEdit = true })
                        notice?.let { NoticeBar(it, vm::dismissNotice, send) }
                    }
                }
            } else if (dest == Dest.Screen) {
                // The PC's screen takes the whole phone; its own Dock button brings the tabs back.
                Box(Modifier.fillMaxSize().background(Color.Black).padding(safe.padding)) {
                    ScreenScreen(vm.savedHost, vm.savedPort, vm.savedCode,
                        Brightness(dimmer.level, dimmer::systemLevel, dimmer::changeLevel, stats?.brightness) {
                            send("brightness", mapOf("level" to it))
                        }) { select(Dest.Home) }
                }
            } else when (cfg.layout.navStyle) {
                "tabs" -> Box(Modifier.fillMaxSize().padding(safe.padding)) {
                    // Home and Focus are tabs; every other page is one tap away in the More menu.
                    val menu = buildList {
                        add(MenuItem(Dest.Screen.label, Dest.Screen.icon, false) { select(Dest.Screen) })
                        add(MenuItem("Meeting", Icons.Outlined.Groups, meetOpen) { menuOpen = false; meetOpen = true })
                        listOf(Dest.Apps, Dest.Controls, Dest.Clipboard).filter { it in dests }.forEach { d ->
                            add(MenuItem(d.label, d.icon, dest == d) { select(d) })
                        }
                        sections.forEach { m -> add(MenuItem(m.label, m.icon, dest == Dest.More && section == m) { moreId = m.id; select(Dest.More) }) }
                    }
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxWidth().height(S.bar).alpha(barAlpha)) {
                            if (HomeEdit.editing && dest == Dest.Home) {
                                EditBar(Modifier.fillMaxWidth().height(S.bar).padding(start = 16.dp, end = 24.dp, top = 8.dp), floating = false)
                            } else if (barAlpha > 0.02f) TopTabs(
                                tabs = listOf(Dest.Home, Dest.Focus).filter { it in dests }, dest = dest, onSelect = select,
                                here = if (dest == Dest.More) section.label else dest.label, menuOpen = menuOpen, openMenu = { menuOpen = !menuOpen },
                                live = live, assistant = listen,
                            ) {
                                MeetingChip(stats) { menuOpen = false; meetOpen = !meetOpen }
                                if (meetingChipShown(stats) && focus.running) Spacer(Modifier.width(8.dp))
                                FocusChip(focus) { select(Dest.Focus) }
                                UpdateChip(vm.updater) { moreId = "update"; select(Dest.More) }
                            }
                        }
                        content(Modifier.weight(1f).fillMaxWidth())
                    }
                    MenuPanel(menuOpen, menu, live, pc.name, latency, { only(true) }, { menuOpen = false })
                }
                "floating" -> Box(Modifier.fillMaxSize().padding(safe.padding)) {
                    content(Modifier.fillMaxSize().padding(start = if (railRight) 0.dp else 76.dp, end = if (railRight) 76.dp else 0.dp))
                    if (barAlpha > 0.02f) FloatingNav(dests, dest, select, live,
                        Modifier.align(if (railRight) Alignment.CenterEnd else Alignment.CenterStart).alpha(barAlpha), listen)
                }
                else -> Row(Modifier.fillMaxSize()) {
                    val slim = cfg.layout.navStyle == "icons"
                    if (!railRight) Rail(dests, dest, select, live, pc.name, railRight, slim, safe, listen)
                    content(Modifier.weight(1f).fillMaxHeight().padding(
                        start = if (railRight) safe.h else 0.dp, end = if (railRight) 0.dp else safe.h, top = safe.v, bottom = safe.v))
                    if (railRight) Rail(dests, dest, select, live, pc.name, railRight, slim, safe, listen)
                }
            }
        }
        if (pc != null) MeetingPanel(meetOpen && conn is Conn.Live, stats, send, { select0(Dest.Screen) }) { meetOpen = false }
        if (pc != null) AssistantLayer(asst.open) {
            AssistantOverlay(asst, asstLevel, asstSpeak, AssistantActions(
                listen = listen, stop = vm::stopListening, ask = vm::ask, undo = vm::undoAssistant,
                close = vm::closeAssistant, setSpeak = vm::setSpeakReplies))
        }
        if (pc != null) StreamSettings(streamEdit, stream, send, streamSlide, vm::changeStreamSlide) { streamEdit = false }
        UpdateDialog(vm.updater)
        PairDialog(pairing, { pairing?.let { vm.askToPair(it.pc) } }, vm::cancelPair)
        // The focus screen covers everything, the PC or no PC.
        if (focus.fullScreen) FocusMode(focus, safe)
        if (dimmer.dimmed) Box(Modifier.fillMaxSize().background(C.bg.copy(alpha = 0.6f)))
    }
}

/** Fluent NavigationView, compact: icon + label, selected item gets a subtle fill and an accent pill. */
@Composable
private fun Rail(dests: List<Dest>, dest: Dest, onSelect: (Dest) -> Unit, live: Boolean, pcName: String, right: Boolean, slim: Boolean,
                 safe: SafeEdges, assistant: () -> Unit) {
    val now = rememberNow()
    BoxWithConstraints(
        Modifier.fillMaxHeight().background(C.surface)
            .padding(start = if (right) 0.dp else safe.h, end = if (right) safe.h else 0.dp, top = safe.v, bottom = safe.v)
            .width(if (slim) 68.dp else 92.dp).padding(horizontal = 6.dp, vertical = 12.dp),
    ) {
        // Fit every page: items shrink (and the date goes) before anything is cut off.
        val n = dests.size + 1 // + the assistant's orb
        val withDate = Dock.config.layout.showClock && !slim && maxHeight >= 60.dp + 56.dp * n
        val clockH = if (!Dock.config.layout.showClock) 0.dp else if (withDate) 56.dp else 32.dp
        val itemH = ((maxHeight - clockH) / n).coerceIn(44.dp, if (slim) 52.dp else 60.dp)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (Dock.config.layout.showClock) {
                Text(clockText(now), style = if (slim) T.section else T.num, color = C.textHi)
                if (withDate) Text(DateTimeFormatter.ofPattern("EEE d").format(now), style = T.label, color = C.textMid)
                Spacer(Modifier.height(if (withDate) 12.dp else 6.dp))
            }
            dests.filter { it != Dest.More }.forEach { RailItem(it, it == dest, onSelect, itemH, slim) }
            Spacer(Modifier.weight(1f))
            AssistantButton(36.dp, assistant)
            // More (where PCs live) carries the connection state: a dot on its icon, and its label says "Offline" when not live.
            RailItem(Dest.More, dest == Dest.More, onSelect, itemH, slim, badge = if (live) C.accent else C.warm,
                labelOverride = if (live) null else "Offline")
        }
    }
}

@Composable
internal fun rememberNow(): LocalDateTime {
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { now = LocalDateTime.now(); delay(1000) } }
    return now
}

@Composable
internal fun clockText(now: LocalDateTime): String =
    DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(LocalContext.current)) "HH:mm" else "h:mm").format(now)

/** Floating pill bar (concept 2, "Fluent bento"): icons only, over the content edge. */
@Composable
private fun FloatingNav(dests: List<Dest>, dest: Dest, onSelect: (Dest) -> Unit, live: Boolean, modifier: Modifier, assistant: () -> Unit) {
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
                if (d == Dest.More) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(8.dp).clip(CircleShape)
                    .background(if (live) C.accent else C.warm))
            }
        }
        AssistantButton(32.dp, assistant)
    }
}

/**
 * The top bar, kept short: Home and Focus as tabs, the page you're on when it lives in the menu, and More, which
 * opens every other page. On the right only the focus timer, the assistant, the connection dot and the clock.
 */
@Composable
private fun TopTabs(tabs: List<Dest>, dest: Dest, onSelect: (Dest) -> Unit, here: String, menuOpen: Boolean, openMenu: () -> Unit,
                    live: Boolean, assistant: () -> Unit, timer: @Composable () -> Unit = {}) {
    val now = rememberNow()
    Row(Modifier.fillMaxWidth().height(S.bar).padding(start = 16.dp, end = 24.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        tabs.forEach { d -> TabPill(d.label, d == dest) { onSelect(d) } }
        if (dest !in tabs) TabPill(here, true) { openMenu() }
        Spacer(Modifier.width(4.dp))
        val shape = RoundedCornerShape(14.dp)
        val fill by animateColorAsState(if (menuOpen) C.selected else C.surface.copy(alpha = 0f), tween(150), label = "menu")
        val turn by animateFloatAsState(if (menuOpen) 180f else 0f, spring(dampingRatio = 0.8f, stiffness = 500f), label = "chevron")
        Row(
            Modifier.heightIn(min = 44.dp).clip(shape).background(fill).border(1.dp, C.line, shape)
                .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClickLabel = "Open the menu", onClick = openMenu)
                .padding(start = 12.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.GridView, contentDescription = null, tint = C.textMid, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("More", style = T.body, color = C.textMid, maxLines = 1)
            Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = null, tint = C.textMid,
                modifier = Modifier.padding(start = 2.dp).size(20.dp).graphicsLayer { rotationZ = turn })
        }
        Spacer(Modifier.weight(1f))
        timer()
        Spacer(Modifier.width(12.dp))
        AssistantButton(38.dp, assistant)
        Spacer(Modifier.width(16.dp))
        Box(Modifier.size(10.dp).clip(CircleShape).background(if (live) C.accent2 else C.warm)
            .semantics { contentDescription = if (live) "Connected" else "Offline" })
        if (Dock.config.layout.showClock) {
            Spacer(Modifier.width(12.dp))
            Text(clockText(now), style = T.numM, color = C.textHi, maxLines = 1, softWrap = false)
        }
    }
}

/** The stream-only deck's bar: Live, Graphics and Mixer, and the button back to the full deck. */
@Composable
private fun StreamBar(tab: StreamTab, onSelect: (StreamTab) -> Unit, s: dev.stringdeck.data.StreamState, live: Boolean, assistant: () -> Unit, leave: () -> Unit) {
    val now = rememberNow()
    Row(Modifier.fillMaxWidth().height(S.bar).padding(start = 16.dp, end = 24.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        StreamTab.entries.forEach { t -> TabPill(t.label, t == tab) { onSelect(t) } }
        Spacer(Modifier.width(4.dp))
        val shape = RoundedCornerShape(14.dp)
        Row(
            Modifier.heightIn(min = 44.dp).clip(shape).border(1.dp, C.line, shape).clickable(role = Role.Button, onClick = leave).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.GridView, contentDescription = null, tint = C.textMid, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Full deck", style = T.body, color = C.textMid, maxLines = 1)
        }
        Spacer(Modifier.weight(1f))
        // On the Live page the picture already says it.
        if (tab != StreamTab.Live) StreamChips(s)
        Spacer(Modifier.width(12.dp))
        AssistantButton(38.dp, assistant)
        Spacer(Modifier.width(16.dp))
        Box(Modifier.size(10.dp).clip(CircleShape).background(if (live) C.accent2 else C.warm)
            .semantics { contentDescription = if (live) "Connected" else "Offline" })
        if (Dock.config.layout.showClock) {
            Spacer(Modifier.width(12.dp))
            Text(clockText(now), style = T.numM, color = C.textHi, maxLines = 1, softWrap = false)
        }
    }
}

/** One place in the More menu. */
private class MenuItem(val label: String, val icon: ImageVector, val selected: Boolean, val onClick: () -> Unit)

/** The More menu: the PC and its ping on top, then every page that isn't a tab. A tap outside closes it. */
@Composable
private fun MenuPanel(open: Boolean, items: List<MenuItem>, live: Boolean, pcName: String, latency: Int?, stream: () -> Unit, close: () -> Unit) {
    if (open) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { close() } })
    AnimatedVisibility(
        open, Modifier.padding(start = 16.dp, top = 60.dp),
        enter = fadeIn(tween(160)) + scaleIn(spring(dampingRatio = 0.82f, stiffness = 520f), initialScale = 0.94f, transformOrigin = TransformOrigin(0.1f, 0f)),
        exit = fadeOut(tween(110)) + scaleOut(tween(110), targetScale = 0.96f, transformOrigin = TransformOrigin(0.1f, 0f)),
    ) {
        val shape = RoundedCornerShape(20.dp)
        Column(
            Modifier.width(600.dp).clip(shape).background(C.surface).border(1.dp, C.line, shape)
                .clickable(remember { MutableInteractionSource() }, indication = null) {}.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.padding(start = 6.dp, end = 6.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(if (live) C.accent2 else C.warm))
                Spacer(Modifier.width(10.dp))
                Text(if (live) pcName else "Offline", style = T.section, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
                if (live && latency != null) {
                    Icon(Icons.Outlined.Wifi, null, tint = C.textMid, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("$latency ms", style = T.text.copy(fontFeatureSettings = "tnum"), color = C.textMid, maxLines = 1)
                }
            }
            // Stream isn't one more page but a different deck, so it takes the wide place.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items.firstOrNull()?.let { MenuTile(it, Modifier.width(138.dp)) } // a column of the rows below: (600 - 2 x 12 - 3 x 8) / 4
                StreamTile(stream, Modifier.weight(1f))
            }
            items.drop(1).chunked(4).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { m -> MenuTile(m, Modifier.weight(1f)) }
                    repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun StreamTile(onClick: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier.height(84.dp).clip(shape).background(C.accent.copy(alpha = 0.14f)).border(1.dp, C.accent.copy(alpha = 0.5f), shape)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.CellTower, contentDescription = null, tint = C.accent, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text("Stream only", style = T.body.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = C.textHi, maxLines = 1)
            Text("Scenes, on-screen graphics and sound, and nothing else", style = T.label, color = C.textMid, maxLines = 2)
        }
    }
}

@Composable
private fun MenuTile(m: MenuItem, modifier: Modifier) {
    val shape = RoundedCornerShape(14.dp)
    val press = remember { MutableInteractionSource() }
    val down by press.collectIsPressedAsState()
    val scale by animateFloatAsState(if (down) 0.96f else 1f, spring(dampingRatio = 0.7f, stiffness = 700f), label = "tile")
    Column(
        modifier.height(84.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(shape)
            .background(if (m.selected) C.accent.copy(alpha = 0.22f) else C.surfaceHi)
            .border(1.dp, if (m.selected) C.accent else C.line, shape)
            .clickable(press, indication = null, role = Role.Button, onClick = m.onClick).padding(12.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Icon(m.icon, contentDescription = null, tint = if (m.selected) C.textHi else C.textMid, modifier = Modifier.size(24.dp))
        Text(m.label, style = T.body, color = if (m.selected) C.textHi else C.textMid, maxLines = 1)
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
