package dev.stringdeck.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.stringdeck.data.PairAsk
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.T

/**
 * Pairing by asking (after hopo's nearby pairing): the phone asks a PC it found, the PC shows a Yes/No question,
 * and both screens show the same four digits so the person can tell it's really this phone.
 */
@Composable
fun PairDialog(ask: PairAsk?, retry: () -> Unit, close: () -> Unit) {
    // Keeps the last request on screen while the card animates away.
    var shown by remember { mutableStateOf(ask) }
    if (ask != null) shown = ask
    AnimatedVisibility(ask != null, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).pointerInput(Unit) { detectTapGestures { } },
            contentAlignment = Alignment.Center) {
            val a = shown ?: return@Box
            Column(
                Modifier.width(440.dp).clip(RoundedCornerShape(24.dp)).background(C.card)
                    .border(1.dp, C.line, RoundedCornerShape(24.dp)).padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Pair with ${a.pc.name}", style = T.title, color = C.textHi, textAlign = TextAlign.Center, maxLines = 2)
                Spacer(Modifier.height(20.dp))
                when {
                    a.error != null -> {
                        Text(a.error, style = T.body, color = C.hot, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(24.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            ActionTile(Icons.Outlined.Close, "Close", close, Modifier.weight(1f))
                            ActionTile(Icons.Outlined.Refresh, "Ask again", retry, Modifier.weight(1f), toggled = true)
                        }
                    }
                    a.match == null -> {
                        CircularProgressIndicator(color = C.accent, strokeWidth = 3.dp, modifier = Modifier.size(36.dp))
                        Spacer(Modifier.height(16.dp))
                        Text("Asking the PC…", style = T.body, color = C.textMid)
                        Spacer(Modifier.height(24.dp))
                        ActionTile(Icons.Outlined.Close, "Cancel", close, Modifier.fillMaxWidth())
                    }
                    else -> {
                        Text("On the PC, choose Yes if it shows", style = T.body, color = C.textMid, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(12.dp))
                        Text(a.match, style = T.num.copy(fontSize = 56.sp, letterSpacing = 12.sp), color = C.textHi,
                            modifier = Modifier.semantics { contentDescription = "Match number ${a.match.toList().joinToString(" ")}" })
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(color = C.textLow, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Waiting for an answer", style = T.label, color = C.textLow)
                        }
                        Spacer(Modifier.height(24.dp))
                        ActionTile(Icons.Outlined.Close, "Cancel", close, Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}
