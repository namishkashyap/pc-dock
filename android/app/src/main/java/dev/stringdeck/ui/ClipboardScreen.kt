package dev.stringdeck.ui

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.ContentPasteGo
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.stringdeck.data.Clip
import dev.stringdeck.data.Transfer
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.Dock
import dev.stringdeck.ui.theme.S
import dev.stringdeck.ui.theme.T

private val URL = Regex("""^https?://\S+$""")

@Composable
fun ClipboardScreen(
    clips: List<Clip>,
    transfer: Transfer?,
    send: Send,
    copyToPhone: (String) -> Unit,
    sendFiles: (List<Uri>) -> Unit,
    tell: (String) -> Unit,
) {
    val context = LocalContext.current
    var typed by rememberSaveable { mutableStateOf("") }
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { sendFiles(it) }
    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { sendFiles(it) }

    // Android lets a foreground app read the clipboard when the person asks it to, so read it on the tap.
    fun phoneClip(): String? {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        return cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()?.takeIf { it.isNotBlank() }
    }

    Row(Modifier.fillMaxSize().padding(S.pad), horizontalArrangement = Arrangement.spacedBy(S.gap)) {
        Column(Modifier.weight(0.44f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(S.gap)) {
            Card(Modifier.fillMaxWidth(), padding = 16.dp) {
                Text("From this phone", style = T.section, color = C.textHi)
                Text("Send what you copied here to the PC's clipboard.", style = T.label, color = C.textMid)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton("Send to PC", {
                        phoneClip()?.let { send("set_clipboard", mapOf("text" to it)) } ?: tell("Nothing is copied on this phone yet")
                    }, Modifier.weight(1f))
                    ActionTile(Icons.Outlined.ContentPasteGo, "Paste on PC", {
                        phoneClip()?.let { send("set_clipboard", mapOf("text" to it, "paste" to true)) } ?: tell("Nothing is copied on this phone yet")
                    }, Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SearchField(typed, { typed = it }, "Type text for the PC", icon = Icons.Outlined.Edit, modifier = Modifier.weight(1f))
                    IconButton(Icons.AutoMirrored.Outlined.Send, "Send typed text to PC") {
                        if (typed.isNotBlank()) { send("set_clipboard", mapOf("text" to typed)); typed = "" }
                    }
                }
            }
            Card(Modifier.fillMaxWidth().weight(1f), padding = 16.dp) {
                Text("Files", style = T.section, color = C.textHi)
                Text("They land in Downloads\\String Deck on the PC. You can also share to String Deck from any app.",
                    style = T.label, color = C.textMid)
                Spacer(Modifier.height(12.dp))
                if (transfer != null) {
                    val count = if (transfer.count > 1) " (${transfer.index + 1} of ${transfer.count})" else ""
                    Text("Sending ${transfer.name}$count", style = T.text, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(8.dp))
                    Meter(transfer.sent.toFloat() / transfer.total.coerceAtLeast(1))
                    Spacer(Modifier.height(4.dp))
                    Text("${transfer.sent / 1_048_576} of ${(transfer.total / 1_048_576).coerceAtLeast(1)} MB", style = T.label, color = C.textMid)
                } else {
                    Spacer(Modifier.weight(1f))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionTile(Icons.Outlined.UploadFile, "Send files", { pickFiles.launch(arrayOf("*/*")) }, Modifier.weight(1f))
                        ActionTile(Icons.Outlined.PhotoLibrary, "Send photos", {
                            pickMedia.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                        }, Modifier.weight(1f))
                    }
                }
            }
        }
        Card(Modifier.weight(0.56f).fillMaxHeight(), padding = 16.dp) {
            Text("History", style = T.section, color = C.textHi)
            Text(if (Dock.config.behavior.clipToPhone) "Text copied on your PC and sent from this phone, newest first."
                 else "Sending the PC's clipboard to the phone is turned off in the String Deck app.", style = T.label, color = C.textMid)
            Spacer(Modifier.height(8.dp))
            if (clips.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Outlined.ContentPaste, null, tint = C.textLow, modifier = Modifier.size(32.dp))
                        Spacer(Modifier.height(8.dp))
                        Text("Copy something on your PC and it shows up here.", style = T.text, color = C.textMid)
                    }
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(clips.reversed(), key = { "${it.at}:${it.text.hashCode()}" }) { c -> ClipRow(c, copyToPhone) }
                }
            }
        }
    }
}

@Composable
private fun ClipRow(c: Clip, copyToPhone: (String) -> Unit) {
    val context = LocalContext.current
    val s = RoundedCornerShape(minOf(Dock.config.look.radius, 8).dp)
    val link = URL.matches(c.text.trim())
    Row(
        Modifier.fillMaxWidth().clip(s).background(C.bg).border(1.dp, C.line, s).padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (c.fromPc) Icons.Outlined.Computer else Icons.Outlined.PhoneAndroid, null, tint = C.textMid, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(c.text.trim(), style = T.text, color = if (link) C.accent else C.textHi, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${if (c.fromPc) "Copied on PC" else "From this phone"} · ${ago(c.at)}", style = T.label, color = C.textMid)
        }
        if (link) IconButton(Icons.AutoMirrored.Outlined.OpenInNew, "Open on this phone") {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(c.text.trim())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
        IconButton(Icons.Outlined.ContentCopy, "Copy on this phone") { copyToPhone(c.text) }
    }
}

private fun ago(at: Long): String {
    val s = System.currentTimeMillis() / 1000 - at
    return when {
        s < 60 -> "just now"
        s < 3600 -> "${s / 60} min ago"
        s < 86400 -> "${s / 3600} h ago"
        else -> "${s / 86400} d ago"
    }
}
