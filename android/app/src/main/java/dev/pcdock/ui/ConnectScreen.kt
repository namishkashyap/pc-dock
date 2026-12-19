package dev.pcdock.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.pcdock.data.Conn
import dev.pcdock.data.Found
import dev.pcdock.data.Welcome
import dev.pcdock.ui.theme.C
import dev.pcdock.ui.theme.T

@Composable
fun ConnectScreen(
    conn: Conn,
    found: List<Found>,
    searching: Boolean,
    savedHost: String,
    savedPort: Int,
    onSearch: () -> Unit,
    onConnect: (String, Int, String) -> Unit,
) {
    var host by rememberSaveable { mutableStateOf(savedHost) }
    var port by rememberSaveable { mutableStateOf(savedPort.toString()) }
    var code by rememberSaveable { mutableStateOf("") }
    val connecting = conn is Conn.Connecting
    val failed = conn as? Conn.Failed
    val focus = LocalFocusManager.current

    Row(Modifier.fillMaxSize().imePadding().padding(horizontal = 32.dp, vertical = 24.dp), horizontalArrangement = Arrangement.spacedBy(48.dp)) {
        // ---- left: what to do ----
        Column(Modifier.weight(0.9f).fillMaxHeight().verticalScroll(rememberScrollState())) {
            Text("Connect to your PC", style = T.title, color = C.textHi)
            Spacer(Modifier.height(16.dp))
            Step(1, "On the PC, start the PC Dock agent.")
            Step(2, "Pick your PC from the list, or type its address.")
            Step(3, "Enter the 6-digit pairing code shown in the agent window.")
            Spacer(Modifier.height(24.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Found on this Wi-Fi", style = T.section, color = C.textMid, modifier = Modifier.weight(1f))
                ActionTile(Icons.Outlined.Refresh, if (searching) "Searching…" else "Search again", onSearch, enabled = !searching)
            }
            Spacer(Modifier.height(8.dp))
            if (found.isEmpty()) {
                Text(
                    if (searching) "Looking for PCs running the agent…"
                    else "None found. Check that the agent is running and the PC allows it through the firewall, or type the address.",
                    style = T.text, color = C.textLow,
                )
            }
            found.forEach { f ->
                val sel = f.host == host
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(12.dp))
                        .background(if (sel) C.surfaceHi else C.bg)
                        .clickable { host = f.host; port = f.port.toString() }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Computer, null, tint = if (sel) C.accent else C.textMid)
                    Spacer(Modifier.width(12.dp))
                    Text(f.name, style = T.body, color = C.textHi, modifier = Modifier.weight(1f))
                    Text(f.host, style = T.text, color = C.textLow)
                }
            }
        }

        // ---- right: the form ----
        Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Field("PC address", host, { host = it }, Modifier.weight(1f), KeyboardType.Uri, placeholder = "192.168.1.29")
                Field("Port", port, { port = it.filter(Char::isDigit).take(5) }, Modifier.width(96.dp), KeyboardType.Number)
            }
            Spacer(Modifier.height(16.dp))
            Field("Pairing code", code, { code = it.filter(Char::isDigit).take(6) }, Modifier.fillMaxWidth(), KeyboardType.NumberPassword,
                isError = failed?.wrongCode == true,
                onDone = {
                    focus.clearFocus()
                    if (host.isNotBlank() && code.length == 6 && !connecting) onConnect(host.trim(), port.toIntOrNull() ?: 8765, code)
                })
            if (failed != null) {
                Text(failed.reason, style = T.text, color = C.hot, modifier = Modifier.padding(top = 8.dp))
            }
            Spacer(Modifier.height(24.dp))
            val ready = host.isNotBlank() && code.length == 6 && !connecting
            Box(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (ready) C.accent else C.surfaceHi)
                    .clickable(enabled = ready) { onConnect(host.trim(), port.toIntOrNull() ?: 8765, code) },
                contentAlignment = Alignment.Center,
            ) {
                Text(if (connecting) "Connecting…" else "Connect", style = T.section, color = if (ready) C.onAccent else C.textLow)
            }
            Spacer(Modifier.height(12.dp))
            ActionTile(Icons.Outlined.Usb, "Use the USB cable instead", { host = "127.0.0.1"; port = "8765" }, Modifier.fillMaxWidth())
            Text("USB needs “adb reverse tcp:8765 tcp:8765” run once on the PC.", style = T.label, color = C.textLow,
                modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun Step(n: Int, text: String) {
    Row(Modifier.padding(bottom = 8.dp)) {
        Text("$n", style = T.num.copy(fontSize = T.text.fontSize), color = C.textLow, modifier = Modifier.width(24.dp))
        Text(text, style = T.body, color = C.textHi)
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier,
    keyboard: KeyboardType,
    placeholder: String? = null,
    isError: Boolean = false,
    onDone: (() -> Unit)? = null,
) {
    Column(modifier) {
        Text(label, style = T.text, color = C.textMid, modifier = Modifier.padding(bottom = 4.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            isError = isError,
            textStyle = T.num.copy(color = C.textHi),
            placeholder = placeholder?.let { { Text(it, style = T.num, color = C.textLow) } },
            keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = if (onDone != null) ImeAction.Done else ImeAction.Next),
            keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
            shape = RoundedCornerShape(8.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = C.accent, unfocusedBorderColor = C.line, errorBorderColor = C.hot,
                cursorColor = C.accent, focusedContainerColor = C.bg, unfocusedContainerColor = C.bg,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** "Settings" destination while connected: what you're connected to, and how to leave. */
@Composable
fun PcScreen(pc: Welcome, host: String, live: Boolean, onDisconnect: () -> Unit, onForget: () -> Unit) {
    Row(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(48.dp)) {
        Column(Modifier.weight(1f)) {
            Text(pc.name, style = T.title, color = C.textHi)
            Text(if (live) "Connected at $host" else "Reconnecting to $host…", style = T.text, color = if (live) C.textMid else C.warm)
            Spacer(Modifier.height(24.dp))
            Info("System", pc.os)
            Info("Processor", pc.cpu.replace("(R)", "").replace("(TM)", "") + "  ·  ${pc.cores} threads")
            pc.gpu?.let { Info("Graphics", it) }
            Info("Agent", "Version ${pc.version}")
        }
        Column(Modifier.width(280.dp)) {
            SectionTitle("Connection")
            ActionTile(Icons.Outlined.Computer, "Switch to another PC", onDisconnect, Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            HoldButton(Icons.Outlined.Refresh, "Forget pairing", onForget, Modifier.fillMaxWidth(), color = C.textMid)
            Spacer(Modifier.height(16.dp))
            Text("The screen dims after 5 minutes without a touch. Content shifts slightly every 2 minutes to protect the OLED screen.",
                style = T.label, color = C.textLow)
        }
    }
}

@Composable
private fun Info(label: String, value: String) {
    Row(Modifier.padding(bottom = 12.dp)) {
        Text(label, style = T.text, color = C.textLow, modifier = Modifier.width(96.dp))
        Text(value, style = T.text, color = C.textHi)
    }
}
