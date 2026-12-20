package dev.stringdeck.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.ContentPasteGo
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Screenshot
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.ViewCarousel
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.stringdeck.data.Clip
import dev.stringdeck.data.InstalledApp
import dev.stringdeck.data.KEY_NAMES
import dev.stringdeck.data.LauncherItem
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.Dock
import dev.stringdeck.ui.theme.S
import dev.stringdeck.ui.theme.T
import kotlin.math.ceil

/** Icon for a built-in key or for an item without an app icon. */
fun keyIcon(item: LauncherItem): ImageVector = when (item.action) {
    "screen_record" -> Icons.Outlined.RadioButtonChecked
    "snip" -> Icons.Outlined.ContentCut
    "screenshot" -> Icons.Outlined.Screenshot
    "show_desktop" -> Icons.Outlined.DesktopWindows
    "task_view" -> Icons.Outlined.ViewCarousel
    "game_bar" -> Icons.Outlined.SportsEsports
    "clipboard_history" -> Icons.Outlined.ContentPasteGo
    "emoji" -> Icons.Outlined.EmojiEmotions
    "copy" -> Icons.Outlined.ContentCopy
    "paste" -> Icons.Outlined.ContentPaste
    "undo" -> Icons.AutoMirrored.Outlined.Undo
    "save" -> Icons.Outlined.Save
    else -> when (item.kind) {
        "link" -> Icons.Outlined.Language
        "run" -> Icons.Outlined.FolderOpen
        else -> Icons.Outlined.Apps
    }
}

/**
 * One key, like a Stream Deck key: the app's own icon (from the PC) over a short label.
 * Long press opens the edit menu. [plain] draws it without the key cap.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppKey(
    item: LauncherItem,
    icon: ImageBitmap?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    iconSize: Dp = 40.dp,
    plain: Boolean = Dock.config.layout.keyStyle == "plain",
    showLabel: Boolean = true,
    labelLines: Int = 1,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current
    val fill by animateColorAsState(
        when {
            pressed -> C.pressed
            plain -> Color.Transparent
            else -> C.card
        }, tween(110), label = "key",
    )
    Column(
        modifier
            .clip(shape)
            .background(fill)
            .then(if (!plain) Modifier.border(1.dp, C.line, shape) else Modifier)
            .combinedClickable(
                interactionSource = interaction, indication = null, role = Role.Button,
                onLongClick = onLongClick?.let { { haptic.performHapticFeedback(HapticFeedbackType.LongPress); it() } },
            ) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick() }
            .padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val scale = if (pressed) 0.92f else 1f
        Box(Modifier.size(iconSize * scale), contentAlignment = Alignment.Center) {
            if (icon != null) {
                Image(icon, contentDescription = null, modifier = Modifier.fillMaxSize())
            } else {
                val tint = if (item.action == "screen_record") C.hot else C.textHi
                Icon(keyIcon(item), contentDescription = null, tint = tint, modifier = Modifier.fillMaxSize(0.72f))
            }
        }
        if (showLabel) {
            Spacer(Modifier.height(6.dp))
            Text(item.name, style = T.label, color = C.textHi, maxLines = labelLines, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
    }
}

/** The "+" key at the end of the grid. */
@Composable
private fun AddKey(onClick: () -> Unit, modifier: Modifier) {
    val dashed = C.line
    Column(
        modifier.clip(shape).border(1.dp, dashed, shape).clickable(role = Role.Button, onClick = onClick).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Outlined.Add, contentDescription = null, tint = C.textMid, modifier = Modifier.size(28.dp))
        Spacer(Modifier.height(6.dp))
        Text("Add app", style = T.label, color = C.textMid)
    }
}

@Composable
fun AppsScreen(
    items: List<LauncherItem>,
    icons: Map<String, ImageBitmap>,
    installed: List<InstalledApp>?,
    latestClip: Clip?,
    send: Send,
    requestIcon: (String) -> Unit,
    loadInstalled: (Boolean) -> Unit,
    copyToPhone: (String) -> Unit,
    openClipboard: () -> Unit,
) {
    var editing by remember { mutableStateOf<Int?>(null) }
    var arranging by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val cols = Dock.config.layout.appColumns
    val showClip = "clipboard" in Dock.config.layout.pages && cols <= 6

    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxSize().padding(S.pad), horizontalArrangement = Arrangement.spacedBy(S.gap)) {
            Box(Modifier.weight(1f).fillMaxHeight()) {
                // Every key gets a stable id (the same app twice gets #2), plus the fixed "Add app" key at the end.
                val seen = HashMap<String, Int>()
                val keys = items.mapIndexed { i, it ->
                    val base = "${it.name}|${it.icon}|${it.action}"
                    val n = (seen[base] ?: 0) + 1
                    seen[base] = n
                    "$base#$n" to i
                } + ("+add" to -1)
                val rows = ceil(keys.size / cols.toFloat()).toInt().coerceAtLeast(3)
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val keyH = (maxHeight - S.gap * (rows - 1)) / rows
                    DragGrid(
                        items = keys, keyOf = { it.first }, sizeOf = { 1 to 1 }, cols = cols, rows = rows,
                        editing = arranging, onStartEditing = { arranging = true },
                        onCommit = { now ->
                            val before = keys.map { it.first }
                            val after = now.map { it.first }
                            val moved = before.firstOrNull { k -> before.indexOf(k) != after.indexOf(k) && before.minus(k) == after.minus(k) }
                            if (moved != null) send("move_app", mapOf("index" to before.indexOf(moved), "to" to after.indexOf(moved)))
                        },
                        modifier = Modifier.fillMaxSize(),
                        fixed = { it.second < 0 },
                    ) { (_, i), _, _, _ ->
                        if (i < 0) {
                            AddKey({ adding = true; loadInstalled(false) }, Modifier.fillMaxSize())
                        } else items.getOrNull(i)?.let { item ->
                            Box(Modifier.fillMaxSize()) {
                                AppKey(item, item.icon?.let { icons[it] }, { if (arranging) editing = i else send("launch", mapOf("index" to i)) },
                                    Modifier.fillMaxSize(), iconSize = (keyH * 0.4f).coerceIn(28.dp, 56.dp), labelLines = if (keyH >= 92.dp) 2 else 1)
                                if (arranging) Box(
                                    Modifier.align(Alignment.TopEnd).padding(4.dp).size(30.dp).clip(CircleShape).background(C.surface)
                                        .border(1.dp, C.line, CircleShape).clickable(role = Role.Button) { send("remove_app", mapOf("index" to i)) },
                                    contentAlignment = Alignment.Center,
                                ) { Icon(Icons.Outlined.Close, "Remove ${item.name}", tint = C.textHi, modifier = Modifier.size(16.dp)) }
                            }
                        }
                    }
                }
                if (arranging) Row(
                    Modifier.align(Alignment.BottomCenter).clip(RoundedCornerShape(28.dp)).background(C.surface)
                        .border(1.dp, C.line, RoundedCornerShape(28.dp)).padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Drag keys to reorder · tap one to edit", style = T.text, color = C.textMid, modifier = Modifier.padding(horizontal = 14.dp))
                    PrimaryButton("Done", { arranging = false }, Modifier.width(104.dp))
                }
            }
            if (showClip) ClipPanel(latestClip, copyToPhone, openClipboard, Modifier.width(232.dp).fillMaxHeight())
        }
        editing?.let { i ->
            items.getOrNull(i)?.let { item ->
                EditKey(item, i, items.size, item.icon?.let { icons[it] },
                    move = { to -> send("move_app", mapOf("index" to i, "to" to to)); editing = to },
                    remove = { send("remove_app", mapOf("index" to i)); editing = null },
                    close = { editing = null })
            }
        }
        if (adding) AddSheet(installed, icons, requestIcon, { loadInstalled(true) }, send, close = { adding = false })
    }
}

/** Latest clipboard entry beside the keys (from concept 1, "Key deck"). */
@Composable
private fun ClipPanel(clip: Clip?, copyToPhone: (String) -> Unit, openClipboard: () -> Unit, modifier: Modifier) {
    Card(modifier, padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.ContentPaste, null, tint = C.textMid, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Clipboard", style = T.section, color = C.textHi)
        }
        Spacer(Modifier.height(12.dp))
        if (clip == null) {
            Text("Copy something on your PC and it shows up here.", style = T.text, color = C.textMid)
        } else {
            Text(if (clip.fromPc) "Copied on PC" else "Sent from this phone", style = T.label, color = C.textMid)
            Spacer(Modifier.height(4.dp))
            Text(clip.text.trim(), style = T.text, color = C.textHi, maxLines = 5, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.weight(1f))
        if (clip != null) {
            ActionTile(Icons.Outlined.ContentCopy, "Copy here", { copyToPhone(clip.text) }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
        }
        ActionTile(Icons.Outlined.ContentPasteGo, "Clipboard", openClipboard, Modifier.fillMaxWidth())
    }
}

/** Long-press menu for a key: move it or take it off. */
@Composable
private fun EditKey(item: LauncherItem, index: Int, count: Int, icon: ImageBitmap?, move: (Int) -> Unit, remove: () -> Unit, close: () -> Unit) {
    Scrim(close) {
        Card(Modifier.width(360.dp), padding = 20.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppKey(item, icon, {}, Modifier.size(72.dp), showLabel = false, iconSize = 40.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.name, style = T.title, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("Key ${index + 1} of $count", style = T.label, color = C.textMid)
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionTile(Icons.AutoMirrored.Outlined.ArrowBack, "Earlier", { move(index - 1) }, Modifier.weight(1f), enabled = index > 0)
                ActionTile(Icons.AutoMirrored.Outlined.ArrowForward, "Later", { move(index + 1) }, Modifier.weight(1f), enabled = index < count - 1)
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionTile(Icons.Outlined.Delete, "Remove", remove, Modifier.weight(1f))
                ActionTile(Icons.Outlined.Close, "Done", close, Modifier.weight(1f))
            }
        }
    }
}

/** Pick any app installed on the PC (with its icon), or a built-in key. */
@Composable
private fun AddSheet(
    installed: List<InstalledApp>?,
    icons: Map<String, ImageBitmap>,
    requestIcon: (String) -> Unit,
    refresh: () -> Unit,
    send: Send,
    close: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    Scrim(close) {
        Card(Modifier.fillMaxWidth(0.92f).fillMaxHeight(0.9f), padding = 20.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Add to the dock", style = T.title, color = C.textHi, modifier = Modifier.weight(1f))
                IconButton(Icons.Outlined.Refresh, "Reload the PC's apps", refresh)
                IconButton(Icons.Outlined.Close, "Close", close)
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Column(Modifier.weight(0.62f).fillMaxHeight()) {
                    SearchField(query, { query = it }, "Search the PC's apps")
                    Spacer(Modifier.height(8.dp))
                    when {
                        installed == null -> Text("Loading the apps on your PC…", style = T.text, color = C.textMid, modifier = Modifier.padding(8.dp))
                        else -> {
                            val shown = installed.filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }
                            if (shown.isEmpty()) Text("No app called \"$query\" on the PC.", style = T.text, color = C.textMid, modifier = Modifier.padding(8.dp))
                            LazyColumn(Modifier.fillMaxSize()) {
                                items(shown, key = { it.id }) { app ->
                                    val key = "app:${app.id}"
                                    LaunchedEffect(key) { requestIcon(key) }
                                    Row(
                                        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(6.dp))
                                            .clickable { send("add_app", mapOf("id" to app.id, "name" to app.name)) }
                                            .padding(horizontal = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        val bmp = icons[key]
                                        Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                                            if (bmp != null) Image(bmp, null, Modifier.fillMaxSize())
                                            else Box(Modifier.size(24.dp).clip(RoundedCornerShape(6.dp)).background(C.line))
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Text(app.name, style = T.body, color = C.textHi, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Icon(Icons.Outlined.Add, "Add ${app.name}", tint = C.accent, modifier = Modifier.size(22.dp))
                                    }
                                }
                            }
                        }
                    }
                }
                Column(Modifier.weight(0.38f).fillMaxHeight()) {
                    Text("Keys", style = T.section, color = C.textHi)
                    Text("Shortcuts the PC presses for you.", style = T.label, color = C.textMid)
                    Spacer(Modifier.height(8.dp))
                    LazyVerticalGrid(GridCells.Fixed(2), horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 8.dp)) {
                        items(KEY_NAMES.entries.toList().size) { i ->
                            val (id, name) = KEY_NAMES.entries.toList()[i]
                            ActionTile(keyIcon(LauncherItem(name, "key", null, id)), name, { send("add_key", mapOf("action" to id)) },
                                Modifier.fillMaxWidth(), stacked = true)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun IconButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = label, tint = C.textMid, modifier = Modifier.size(22.dp))
    }
}

@Composable
fun SearchField(value: String, onChange: (String) -> Unit, placeholder: String, icon: ImageVector = Icons.Outlined.Search, modifier: Modifier = Modifier) {
    val s = RoundedCornerShape(minOf(Dock.config.look.radius, 8).dp)
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).clip(s).background(C.bg).border(1.dp, C.line, s).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = C.textMid, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(placeholder, style = T.body, color = C.textLow)
            BasicTextField(value, onChange, singleLine = true, textStyle = T.body.copy(color = C.textHi), cursorBrush = SolidColor(C.accent),
                modifier = Modifier.fillMaxWidth())
        }
    }
}

/** Dims the screen behind a centred panel; tapping outside closes it. */
@Composable
fun Scrim(close: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f))
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = close),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.clickable(remember { MutableInteractionSource() }, indication = null) {}) { content() }
    }
}
