@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package dev.stringdeck.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.stringdeck.data.*
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.T

/** What the Apps page needs for your own keys. [pages] is null when the PC's String Deck is too old for them. */
class KeyDeck(
    val pages: List<KeyPage>?, val layouts: List<KeyLayout>?,
    val ask: (String, Map<String, Any>, (String?) -> Unit) -> Unit,
    val record: ((List<String>?) -> Unit) -> Unit,
)

/** The icons a key can wear. The names are stored on the PC, so they never change. */
val GLYPHS: Map<String, ImageVector> by lazy {
    linkedMapOf(
        "bolt" to Icons.Outlined.Bolt, "star" to Icons.Outlined.StarOutline, "heart" to Icons.Outlined.FavoriteBorder,
        "keyboard" to Icons.Outlined.Keyboard, "text" to Icons.Outlined.TextFields, "link" to Icons.Outlined.Link,
        "globe" to Icons.Outlined.Language, "folder" to Icons.Outlined.FolderOpen, "file" to Icons.Outlined.Description,
        "terminal" to Icons.Outlined.Terminal, "code" to Icons.Outlined.Code, "bug" to Icons.Outlined.BugReport,
        "play" to Icons.Outlined.PlayArrow, "stop" to Icons.Outlined.Stop, "record" to Icons.Outlined.RadioButtonChecked,
        "refresh" to Icons.Outlined.Refresh, "undo" to Icons.AutoMirrored.Outlined.Undo, "redo" to Icons.AutoMirrored.Outlined.Redo,
        "save" to Icons.Outlined.Save, "copy" to Icons.Outlined.ContentCopy, "paste" to Icons.Outlined.ContentPaste,
        "cut" to Icons.Outlined.ContentCut, "delete" to Icons.Outlined.Delete, "add" to Icons.Outlined.Add,
        "check" to Icons.Outlined.Check, "close" to Icons.Outlined.Close, "search" to Icons.Outlined.Search,
        "zoomin" to Icons.Outlined.ZoomIn, "zoomout" to Icons.Outlined.ZoomOut, "fit" to Icons.Outlined.FitScreen,
        "eye" to Icons.Outlined.Visibility, "eyeoff" to Icons.Outlined.VisibilityOff, "lock" to Icons.Outlined.Lock,
        "unlock" to Icons.Outlined.LockOpen, "brush" to Icons.Outlined.Brush, "palette" to Icons.Outlined.Palette,
        "drop" to Icons.Outlined.WaterDrop, "layers" to Icons.Outlined.Layers, "crop" to Icons.Outlined.Crop,
        "image" to Icons.Outlined.Image, "camera" to Icons.Outlined.PhotoCamera, "video" to Icons.Outlined.Videocam,
        "movie" to Icons.Outlined.Movie, "cube" to Icons.Outlined.ViewInAr, "grid" to Icons.Outlined.GridOn,
        "move" to Icons.Outlined.OpenWith, "rotate" to Icons.AutoMirrored.Outlined.RotateRight, "scale" to Icons.Outlined.OpenInFull,
        "light" to Icons.Outlined.Lightbulb, "sun" to Icons.Outlined.WbSunny, "moon" to Icons.Outlined.DarkMode,
        "mic" to Icons.Outlined.Mic, "micoff" to Icons.Outlined.MicOff, "sound" to Icons.AutoMirrored.Outlined.VolumeUp,
        "mute" to Icons.AutoMirrored.Outlined.VolumeOff, "music" to Icons.Outlined.MusicNote, "chat" to Icons.AutoMirrored.Outlined.Chat,
        "mail" to Icons.Outlined.MailOutline, "phone" to Icons.Outlined.Phone, "person" to Icons.Outlined.Person,
        "calendar" to Icons.Outlined.CalendarMonth, "clock" to Icons.Outlined.Schedule, "note" to Icons.AutoMirrored.Outlined.StickyNote2,
        "download" to Icons.Outlined.Download, "upload" to Icons.Outlined.Upload, "print" to Icons.Outlined.Print,
        "window" to Icons.Outlined.WebAsset, "monitor" to Icons.Outlined.DesktopWindows, "game" to Icons.Outlined.SportsEsports,
        "home" to Icons.Outlined.Home, "settings" to Icons.Outlined.Settings, "power" to Icons.Outlined.PowerSettingsNew,
    )
}

val KEY_COLORS = listOf("#F87171" to "Red", "#FB923C" to "Orange", "#FACC15" to "Yellow", "#4ADE80" to "Green", "#2DD4BF" to "Teal",
    "#38BDF8" to "Sky", "#818CF8" to "Indigo", "#C084FC" to "Purple", "#F472B6" to "Pink", "#E5E7EB" to "White")

fun keyColor(hex: String?): Color? = hex?.let { runCatching { Color(android.graphics.Color.parseColor(it)) }.getOrNull() }

/** Text and icons that stay readable on a filled key. */
fun inkOn(fill: Color) = if (fill.luminance() > 0.32f) Color(0xFF101114) else Color.White

fun stepIcon(s: Step): ImageVector = when (s.kind) {
    "keys" -> Icons.Outlined.Keyboard
    "text" -> Icons.Outlined.TextFields
    "open" -> Icons.AutoMirrored.Outlined.OpenInNew
    "wait" -> Icons.Outlined.Schedule
    else -> Icons.Outlined.Bolt
}

private enum class Part(val title: String, val empty: String) {
    Tap("Tap", "What should this key do? Add the first step."),
    Off("Second tap", "Makes this an on/off key: the next tap does these steps instead, then it starts over."),
    Hold("Hold", "Steps for holding the key, a second job for the same key."),
}

/** Rounded choice, one of several. */
@Composable
internal fun Choice(text: String, on: Boolean, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, onClick: () -> Unit) {
    val s = RoundedCornerShape(22.dp)
    Row(
        modifier.heightIn(min = 44.dp).widthIn(min = 48.dp).clip(s).background(if (on) C.accent.copy(alpha = 0.22f) else C.tile)
            .border(1.dp, if (on) C.accent else C.line, s).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { selected = on }.padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = if (!enabled) C.textLow else if (on) C.textHi else C.textMid, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = T.text, color = if (!enabled) C.textLow else if (on) C.textHi else C.textMid, maxLines = 1)
    }
}

/** A panel over the whole app that a stray tap outside doesn't close, for forms with work in them. */
@Composable
internal fun Sheet(back: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler { back() }
    val round = RoundedCornerShape(20.dp)
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f))
            .clickable(remember { MutableInteractionSource() }, indication = null) {}.imePadding().padding(8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(Modifier.widthIn(max = 900.dp).fillMaxSize().clip(round).background(C.surface).border(1.dp, C.line, round)
            .padding(horizontal = 16.dp, vertical = 10.dp), content = content)
    }
}

/**
 * Make a key or change one. A key of your own has steps; any other key only gets a name, an icon and a colour.
 * [index] is null for a new key.
 */
@Composable
fun KeyEditor(
    item: LauncherItem?, index: Int?, page: String, icon: ImageBitmap?, deck: KeyDeck,
    installed: List<InstalledApp>?, icons: Map<String, ImageBitmap>, requestIcon: (String) -> Unit, loadInstalled: () -> Unit, close: () -> Unit,
) {
    val own = item == null || item.own != null
    val first = remember { item?.own ?: OwnKey(name = item?.name ?: "", icon = item?.glyph, color = item?.color) }
    var key by remember { mutableStateOf(first) }
    var part by remember { mutableStateOf(Part.Tap) }
    var look by remember { mutableStateOf(!own) }
    var form by remember { mutableStateOf<Pair<Int, Step>?>(null) }   // the step being made (at the end) or changed
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var leaving by remember { mutableStateOf(false) }
    var trying by remember { mutableStateOf(false) }

    fun steps() = when (part) { Part.Tap -> key.steps; Part.Off -> key.off; Part.Hold -> key.hold }
    fun put(s: List<Step>) {
        key = when (part) { Part.Tap -> key.copy(steps = s); Part.Off -> key.copy(off = s); Part.Hold -> key.copy(hold = s) }
        error = null
    }
    fun leave() { if (key == first || leaving) close() else leaving = true }
    fun save() {
        saving = true
        error = null
        val args: Map<String, Any> = if (own) buildMap {
            index?.let { put("index", it) }
            put("page", page)
            put("item", key.json())
        } else buildMap {
            put("index", index ?: 0)
            put("name", key.name.trim())
            key.icon?.let { put("icon", it) }
            key.color?.let { put("color", it) }
        }
        deck.ask(if (own) "set_key" else "set_look", args) { bad -> saving = false; if (bad == null) close() else error = bad }
    }
    val preview = LauncherItem(key.name.ifBlank { "Name" }, item?.kind ?: "own", item?.icon, item?.action, glyph = key.icon, color = key.color)

    Sheet({ if (form != null) form = null else leave() }) {
        val f = form
        if (f != null) {
            StepForm(f.second, deck, installed, icons, requestIcon, loadInstalled, back = { form = null }) { s ->
                put(steps().toMutableList().apply { if (f.first < size) this[f.first] = s else add(s) })
                form = null
            }
            return@Sheet
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (leaving) "Leave without saving?" else error ?: if (item == null) "New key" else "Edit key", style = T.title,
                color = if (error != null && !leaving) C.hot else C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (leaving) {
                Choice("Keep editing", false) { leaving = false }
                Choice("Leave", false, onClick = close)
            } else {
                if (own) Choice(if (trying) "Doing it…" else "Try on PC", false, icon = Icons.Outlined.PlayArrow, enabled = steps().isNotEmpty() && !trying) {
                    trying = true
                    error = null
                    deck.ask("try_steps", mapOf("steps" to org.json.JSONArray(steps().map { it.json() }))) { bad -> trying = false; error = bad }
                }
                PrimaryButton(if (saving) "Saving…" else "Save", ::save, Modifier.width(112.dp),
                    enabled = !saving && key.name.isNotBlank() && (!own || key.steps.isNotEmpty()))
                IconButton(Icons.Outlined.Close, "Close", ::leave)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Column(Modifier.width(212.dp).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Field("Name", key.name, { key = key.copy(name = it.take(40)); error = null })
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppKey(preview, icon, { look = own.not() || !look }, Modifier.size(104.dp, 96.dp))
                    if (own) Choice(if (look) "Steps" else "Look", false, icon = if (look) Icons.AutoMirrored.Outlined.List else Icons.Outlined.Palette) { look = !look }
                }
                if (own && key.off.isNotEmpty()) Field("Name while on", key.offName, { key = key.copy(offName = it.take(40)) })
            }
            if (look) LookPicker(key, item != null && !own, Modifier.weight(1f)) { key = it }
            else Column(Modifier.weight(1f).fillMaxHeight()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Part.entries.forEach { p ->
                        val n = when (p) { Part.Tap -> key.steps; Part.Off -> key.off; Part.Hold -> key.hold }.size
                        Choice(if (n > 0) "${p.title} · $n" else p.title, part == p) { part = p }
                    }
                }
                Spacer(Modifier.height(8.dp))
                val list = steps()
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (list.isEmpty()) Text(part.empty, style = T.text, color = C.textMid, modifier = Modifier.padding(vertical = 8.dp))
                    list.forEachIndexed { i, s ->
                        val shape = RoundedCornerShape(10.dp)
                        Row(Modifier.fillMaxWidth().clip(shape).background(C.tile).border(1.dp, C.line, shape)
                            .clickable(role = Role.Button) { form = i to s }.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(stepIcon(s), null, tint = C.textMid, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(s.label, style = T.text, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (i > 0) IconButton(Icons.Outlined.ArrowUpward, "Do step ${i + 1} earlier") { put(list.toMutableList().apply { add(i - 1, removeAt(i)) }) }
                            IconButton(Icons.Outlined.Delete, "Remove step ${i + 1}") { put(list.toMutableList().apply { removeAt(i) }) }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (list.size < 20) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("keys" to "Shortcut", "text" to "Text", "open" to "Open", "wait" to "Wait", "action" to "PC action").forEach { (kind, name) ->
                        Choice(name, false, icon = stepIcon(Step(kind))) { form = list.size to Step(kind, ms = 500) }
                    }
                }
            }
        }
    }
}

/** Icon and colour. */
@Composable
private fun LookPicker(key: OwnKey, hasIcon: Boolean, modifier: Modifier, change: (OwnKey) -> Unit) {
    Column(modifier.fillMaxHeight().verticalScroll(rememberScrollState())) {
        Text("Colour", style = T.label, color = C.textMid)
        Spacer(Modifier.height(4.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            (listOf<Pair<String?, String>>(null to "No colour") + KEY_COLORS).forEach { (hex, name) ->
                val on = key.color.equals(hex, ignoreCase = true)
                Box(Modifier.size(44.dp).clip(CircleShape).border(2.dp, if (on) C.textHi else Color.Transparent, CircleShape)
                    .clickable(role = Role.Button) { change(key.copy(color = hex)) }.semantics { contentDescription = name; selected = on },
                    contentAlignment = Alignment.Center) {
                    Box(Modifier.size(30.dp).clip(CircleShape).background(keyColor(hex) ?: C.tile).border(1.dp, C.line, CircleShape), contentAlignment = Alignment.Center) {
                        if (hex == null) Icon(Icons.Outlined.Close, null, tint = C.textMid, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("Icon", style = T.label, color = C.textMid)
        Spacer(Modifier.height(4.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (hasIcon) Choice("Its own icon", key.icon == null) { change(key.copy(icon = null)) }
            GLYPHS.forEach { (id, g) ->
                val on = key.icon == id
                val s = RoundedCornerShape(10.dp)
                Box(Modifier.size(44.dp).clip(s).background(if (on) C.accent.copy(alpha = 0.22f) else Color.Transparent)
                    .border(1.dp, if (on) C.accent else Color.Transparent, s).clickable(role = Role.Button) { change(key.copy(icon = id)) }
                    .semantics { contentDescription = "Icon: $id"; selected = on }, contentAlignment = Alignment.Center) {
                    Icon(g, null, tint = if (on) C.textHi else C.textMid, modifier = Modifier.size(24.dp))
                }
            }
        }
    }
}

/** One step: what to press, type, open, wait for or do. */
@Composable
private fun ColumnScope.StepForm(
    start: Step, deck: KeyDeck, installed: List<InstalledApp>?, icons: Map<String, ImageBitmap>, requestIcon: (String) -> Unit,
    loadInstalled: () -> Unit, back: () -> Unit, done: (Step) -> Unit,
) {
    var s by remember { mutableStateOf(start) }
    val ready = when (s.kind) {
        "keys" -> s.keys.isNotEmpty()
        "text" -> s.text.isNotEmpty()
        "open" -> s.app != null || !s.run.isNullOrBlank()
        "wait" -> true
        else -> s.action.isNotEmpty()
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        IconButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back to the key", back)
        Text(when (s.kind) { "keys" -> if (s.keys.isEmpty()) "Which shortcut?" else comboName(s.keys); "text" -> "What should it type?"
            "open" -> "What should it open?"; "wait" -> "Wait how long?"; else -> "What should the PC do?" },
            style = T.title, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        PrimaryButton("OK", { done(s) }, Modifier.width(96.dp), enabled = ready)
    }
    Spacer(Modifier.height(8.dp))
    when (s.kind) {
        "keys" -> ShortcutForm(s, deck) { s = it }
        "text" -> {
            val shape = RoundedCornerShape(10.dp)
            BasicTextField(s.text, { s = s.copy(text = it.take(2000)) }, textStyle = T.body.copy(color = C.textHi), cursorBrush = SolidColor(C.accent),
                modifier = Modifier.fillMaxWidth().weight(1f).clip(shape).background(C.tile).border(1.dp, C.line, shape).padding(12.dp))
            Spacer(Modifier.height(6.dp))
            Text("Typed where the cursor is on the PC. A new line presses Enter. Don't put passwords here: keys are stored as plain text.",
                style = T.label, color = C.textMid)
        }
        "open" -> {
            var query by remember { mutableStateOf("") }
            LaunchedEffect(Unit) { loadInstalled() }
            Field("A link, file, folder or program on the PC", s.run ?: "", { s = s.copy(run = it.take(400), app = null, name = "") })
            Spacer(Modifier.height(8.dp))
            SearchField(query, { query = it }, "Or search the PC's apps")
            val shown = installed?.filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }
            if (shown == null) Text("Loading the apps on your PC…", style = T.text, color = C.textMid, modifier = Modifier.padding(8.dp))
            else LazyColumn(Modifier.weight(1f)) {
                items(shown, key = { it.id }) { app ->
                    val k = "app:${app.id}"
                    LaunchedEffect(k) { requestIcon(k) }
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp))
                        .background(if (s.app == app.id) C.accent.copy(alpha = 0.22f) else Color.Transparent)
                        .clickable(role = Role.Button) { s = s.copy(app = app.id, run = null, name = app.name) }.padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(28.dp)) { icons[k]?.let { Image(it, null, Modifier.fillMaxSize()) } }
                        Spacer(Modifier.width(12.dp))
                        Text(app.name, style = T.body, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        if (s.app == app.id) Icon(Icons.Outlined.Check, "Chosen", tint = C.textHi, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
        "wait" -> {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(100, 200, 500, 1000, 2000, 3000, 5000, 10_000, 20_000, 30_000).forEach { ms -> Choice(waitName(ms), s.ms == ms) { s = s.copy(ms = ms) } }
            }
            Spacer(Modifier.height(12.dp))
            Text("Give an app time to open before the next step types into it.", style = T.text, color = C.textMid)
        }
        else -> FlowRow(Modifier.weight(1f).verticalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            (ACTION_NAMES + KEY_NAMES).forEach { (id, name) -> Choice(name, s.action == id) { s = s.copy(action = id) } }
        }
    }
}

@Composable
private fun ColumnScope.ShortcutForm(s: Step, deck: KeyDeck, change: (Step) -> Unit) {
    var listening by remember { mutableStateOf(false) }
    val mods = s.keys.filter { it in MODIFIERS }
    val main = s.keys.firstOrNull { it !in MODIFIERS }
    fun set(m: List<String>, k: String?) = change(s.copy(keys = MODIFIERS.filter { it in m } + listOfNotNull(k)))
    DisposableEffect(Unit) { onDispose { if (listening) deck.ask("record_stop", emptyMap()) {} } }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Choice(if (listening) "Now press it on the PC's keyboard…" else "Press it on the PC", listening, icon = Icons.Outlined.Keyboard, enabled = !listening) {
            listening = true
            deck.record { keys -> listening = false; if (keys != null) change(s.copy(keys = keys)) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MODIFIERS.forEach { m -> Choice(keyName(m), m in mods) { set(if (m in mods) mods - m else mods + m, main) } }
            // One letter, digit or sign; typing another replaces it.
            val shape = RoundedCornerShape(10.dp)
            val typed = main?.takeIf { it !in SPECIAL_KEYS }?.let { keyName(it) } ?: ""
            Box(Modifier.size(132.dp, 44.dp).clip(shape).background(C.tile).border(1.dp, if (typed.isNotEmpty()) C.accent else C.line, shape),
                contentAlignment = Alignment.Center) {
                if (typed.isEmpty()) Text("Letter or digit", style = T.label, color = C.textMid)
                BasicTextField(typed, { t -> set(mods, if (t.isEmpty()) null else t.reversed().firstNotNullOfOrNull { c -> keyOfChar(c)?.takeIf { k -> t.length == 1 || k != main } } ?: main) },
                    singleLine = true, textStyle = T.body.copy(color = C.textHi, textAlign = androidx.compose.ui.text.style.TextAlign.Center),
                    cursorBrush = SolidColor(C.accent), modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Letter or digit" })
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SPECIAL_KEYS.forEach { (k, name) -> Choice(name, main == k) { set(mods, if (main == k) null else k) } }
        }
    }
}

/** Save all keys to a file on the PC, or look into a saved or shared one and use it. */
@Composable
fun LayoutSheet(deck: KeyDeck, close: () -> Unit) {
    var open by remember { mutableStateOf<KeyLayout?>(null) }
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun reload() = deck.ask("layout_list", emptyMap()) { error = it }
    LaunchedEffect(Unit) { reload() }
    Sheet({ if (open != null) open = null else close() }) {
        val l = open
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (l != null) IconButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back to the layouts") { open = null }
            Text(error ?: l?.name ?: "Saved layouts", style = T.title, color = if (error != null) C.hot else C.textHi, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (l != null) PrimaryButton(if (busy) "Changing…" else "Use these keys", {
                busy = true
                deck.ask("layout_load", mapOf("file" to l.file)) { bad -> busy = false; error = bad; if (bad == null) close() }
            }, Modifier.width(176.dp), enabled = !busy)
            IconButton(Icons.Outlined.Close, "Close", close)
        }
        Spacer(Modifier.height(8.dp))
        if (l != null) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${l.keys} keys on ${l.pages.joinToString(", ")}. They replace the keys you have now, and those are saved here first.", style = T.text, color = C.textHi)
                if (l.opens.isEmpty() && l.types.isEmpty()) Text("Its keys only press shortcuts.", style = T.text, color = C.textMid)
                else Text("Did you get it from someone else? Read what its keys can do. They only do it when you press them.", style = T.text, color = C.textMid)
                Contents("Opens", l.opens)
                Contents("Types", l.types)
            }
            return@Sheet
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field("Save the keys you have now as", name, { name = it.take(60) }, Modifier.weight(1f))
            PrimaryButton("Save", {
                busy = true
                deck.ask("layout_save", mapOf("name" to name)) { bad -> busy = false; error = bad; if (bad == null) { name = ""; reload() } }
            }, Modifier.width(104.dp), enabled = !busy)
        }
        Spacer(Modifier.height(6.dp))
        Text("Kept on the PC in Downloads, String Deck, Layouts. Send that file to share your keys; put one you were sent there to use it.",
            style = T.label, color = C.textMid)
        Spacer(Modifier.height(8.dp))
        val list = deck.layouts
        if (list != null && list.isEmpty()) Text("Nothing saved yet.", style = T.text, color = C.textMid)
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(list ?: emptyList(), key = { it.file }) { x ->
                val shape = RoundedCornerShape(10.dp)
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(shape).background(C.tile).border(1.dp, C.line, shape)
                    .clickable(role = Role.Button) { open = x; error = null }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(x.name, style = T.body, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(12.dp))
                    Text("${x.keys} keys · ${java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault()).format(java.util.Date(x.at * 1000))}",
                        style = T.label, color = C.textMid)
                }
            }
        }
    }
}

@Composable
private fun Contents(title: String, lines: List<String>) {
    if (lines.isEmpty()) return
    Text(title, style = T.section, color = C.textHi, modifier = Modifier.padding(top = 6.dp))
    lines.forEach { Text(it, style = T.text, color = C.textMid) }
}

/** Name a page, or make a new one. An empty page can be removed. */
@Composable
fun PageSheet(p: KeyPage?, empty: Boolean, deck: KeyDeck, close: () -> Unit) {
    var name by remember { mutableStateOf(p?.name ?: "") }
    var error by remember { mutableStateOf<String?>(null) }
    BackHandler { close() }
    Box(Modifier.fillMaxSize().imePadding()) {
        Scrim(close) {
            Card(Modifier.width(420.dp), padding = 20.dp) {
                Text(error ?: if (p == null) "New page" else "Page", style = T.title, color = if (error != null) C.hot else C.textHi)
                Spacer(Modifier.height(10.dp))
                Field("Name, like the app its keys are for", name, { name = it.take(24) })
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton(if (p == null) "Add" else "Save", {
                        val args = if (p == null) mapOf("name" to name) else mapOf("id" to p.id, "name" to name)
                        deck.ask(if (p == null) "page_add" else "page_rename", args) { bad -> error = bad; if (bad == null) close() }
                    }, Modifier.width(112.dp), enabled = name.isNotBlank())
                    if (p != null && p.id != "main") ActionTile(Icons.Outlined.Delete, if (empty) "Remove page" else "Has keys on it", {
                        deck.ask("page_remove", mapOf("id" to p.id)) { bad -> error = bad; if (bad == null) close() }
                    }, enabled = empty)
                }
            }
        }
    }
}
