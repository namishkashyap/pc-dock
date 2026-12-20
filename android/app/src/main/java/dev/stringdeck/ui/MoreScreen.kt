package dev.stringdeck.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.T

/** More: the pages that don't need a place in the top bar, picked with a small row of chips. */
@Composable
fun MoreScreen(
    sections: List<MoreSection>,
    section: MoreSection,
    onSelect: (MoreSection) -> Unit,
    content: @Composable (MoreSection) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        if (sections.size > 1) {
            Row(
                Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) { sections.forEach { s -> SectionChip(s, s == section) { onSelect(s) } } }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) { content(section) }
    }
}

@Composable
private fun SectionChip(s: MoreSection, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val fill by animateColorAsState(if (selected) C.selected else C.surface.copy(alpha = 0f), tween(150), label = "chip")
    Row(
        Modifier.heightIn(min = 44.dp).clip(shape).background(fill)
            .border(1.dp, if (selected) C.accent.copy(alpha = 0.6f) else C.line, shape)
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(s.icon, contentDescription = null, tint = if (selected) C.textHi else C.textMid, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(s.label, style = T.body, color = if (selected) C.textHi else C.textMid, maxLines = 1)
    }
}
