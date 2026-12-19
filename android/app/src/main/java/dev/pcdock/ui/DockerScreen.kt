package dev.pcdock.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.pcdock.data.DockerState
import dev.pcdock.ui.theme.C
import dev.pcdock.ui.theme.T

@Composable
fun DockerScreen(state: DockerState, busy: Set<String>, send: (String, Map<String, Any>) -> Unit) {
    LaunchedEffect(Unit) { send("docker_list", emptyMap()) }
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Docker containers", style = T.title, color = C.textHi, modifier = Modifier.weight(1f))
            ActionTile(Icons.Outlined.Refresh, if (state.loading) "Checking…" else "Refresh", { send("docker_list", emptyMap()) },
                enabled = !state.loading)
        }
        Spacer(Modifier.height(16.dp))
        when {
            !state.loaded -> Text("Asking Docker…", style = T.text, color = C.textMid)
            state.error != null -> {
                Text(state.error, style = T.body, color = C.textHi)
                Text("Start Docker Desktop on the PC, then refresh.", style = T.text, color = C.textMid)
            }
            state.items.isEmpty() -> {
                Text("No containers yet", style = T.body, color = C.textHi)
                Text("Containers you create on the PC will show up here.", style = T.text, color = C.textMid)
            }
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(state.items, key = { it.id }) { c ->
                    val running = c.state == "running"
                    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(if (running) C.accent else C.textLow))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(c.name, style = T.body, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${c.image}  ·  ${c.status}", style = T.label, color = C.textLow, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        val working = busy.any { it.startsWith("docker_") && it != "docker_list" }
                        if (running) {
                            ActionTile(Icons.Outlined.RestartAlt, "Restart", { send("docker_restart", mapOf("id" to c.id)) }, enabled = !working)
                            Spacer(Modifier.width(8.dp))
                            ActionTile(Icons.Outlined.Stop, "Stop", { send("docker_stop", mapOf("id" to c.id)) }, enabled = !working)
                        } else {
                            ActionTile(Icons.Outlined.PlayArrow, "Start", { send("docker_start", mapOf("id" to c.id)) }, enabled = !working)
                        }
                    }
                }
            }
        }
    }
}
