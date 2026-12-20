package dev.stringdeck.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.stringdeck.data.Proc
import dev.stringdeck.data.bytesShort
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.T
import java.util.Locale

@Composable
fun ProcessesScreen(procs: List<Proc>, send: (String, Map<String, Any>) -> Unit) {
    var selectedPid by remember { mutableStateOf<Int?>(null) }
    val selected = procs.firstOrNull { it.pid == selectedPid }
    Row(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("Processes", style = T.title, color = C.textHi)
                Spacer(Modifier.width(12.dp))
                Text("Busiest first, updates every 3 s", style = T.text, color = C.textLow, modifier = Modifier.padding(bottom = 2.dp))
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                Text("Name", style = T.label, color = C.textLow, modifier = Modifier.weight(1f))
                Text("CPU", style = T.label, color = C.textLow, textAlign = TextAlign.End, modifier = Modifier.width(72.dp))
                Text("Memory", style = T.label, color = C.textLow, textAlign = TextAlign.End, modifier = Modifier.width(96.dp))
            }
            Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(1.dp).background(C.line))
            if (procs.isEmpty()) {
                Text("Waiting for the process list…", style = T.text, color = C.textMid, modifier = Modifier.padding(top = 16.dp))
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(procs, key = { it.pid }) { p ->
                    val isSel = p.pid == selectedPid
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSel) C.surfaceHi else C.bg)
                            .clickable { selectedPid = if (isSel) null else p.pid }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(p.name, style = T.body, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(String.format(Locale.US, "%.1f%%", p.cpu), style = T.numPlain.copy(fontSize = T.text.fontSize),
                            color = if (p.cpu >= 25) C.warm else C.textHi, textAlign = TextAlign.End, modifier = Modifier.width(72.dp))
                        Text(bytesShort(p.mem), style = T.numPlain.copy(fontSize = T.text.fontSize), color = C.textMid,
                            textAlign = TextAlign.End, modifier = Modifier.width(96.dp))
                    }
                }
            }
        }
        if (selected != null) {
            Spacer(Modifier.width(24.dp))
            Column(Modifier.width(260.dp).fillMaxHeight()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(selected.name, style = T.title, color = C.textHi, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    ActionTile(Icons.Outlined.Close, "Close", { selectedPid = null })
                }
                Spacer(Modifier.height(12.dp))
                Text("Process ID ${selected.pid}", style = T.text, color = C.textMid)
                Text(String.format(Locale.US, "CPU %.1f%%  ·  Memory %s", selected.cpu, bytesShort(selected.mem)), style = T.text, color = C.textMid)
                Spacer(Modifier.weight(1f))
                Text("Unsaved work in this app will be lost.", style = T.label, color = C.textLow, modifier = Modifier.padding(bottom = 8.dp))
                HoldButton(Icons.Outlined.Close, "End task", {
                    send("end_process", mapOf("pid" to selected.pid))
                    selectedPid = null
                }, Modifier.fillMaxWidth())
            }
        }
    }
}
