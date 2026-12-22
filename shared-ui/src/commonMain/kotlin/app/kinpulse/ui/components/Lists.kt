package app.kinpulse.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.kinpulse.ui.theme.Kp

/** Small still orb used in lists. Teal = live or in range, grey = off. */
@Composable
fun MiniOrb(on: Boolean, size: Dp = 40.dp) {
    val c = Kp.colors
    val stops = if (on) listOf(c.tealHi, c.teal, c.tealMid) else listOf(c.idleHi, c.idle, c.idleMid)
    Box(Modifier.size(size).background(Brush.linearGradient(stops), CircleShape))
}

/** Tappable row with an optional leading element, a second line and something at the end. */
@Composable
fun ListRow(
    title: String,
    subtitle: String? = null,
    last: Boolean = false,
    onClick: (() -> Unit)? = null,
    lead: (@Composable () -> Unit)? = null,
    trail: (@Composable () -> Unit)? = null,
) {
    val c = Kp.colors
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 64.dp)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (lead != null) { lead(); Spacer(Modifier.width(14.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = Kp.type.body, color = c.text)
            if (subtitle != null) Text(subtitle, style = Kp.type.label, color = c.text2, modifier = Modifier.padding(top = 3.dp))
        }
        if (trail != null) { Spacer(Modifier.width(12.dp)); trail() }
    }
    if (!last) HorizontalDivider(color = c.hairline)
}

@Composable
fun Chevron() = Text("›", style = Kp.type.title, color = Kp.colors.text2)

/** Round Back / Close button with a full-size touch target. */
@Composable
fun CircleButton(symbol: String, label: String, onClick: () -> Unit) {
    val c = Kp.colors
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .border(1.dp, c.text.copy(alpha = 0.18f), CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Text(symbol, style = Kp.type.headline, color = c.text) }
}

/** Header of a full-screen flow: a round button and a short caption. */
@Composable
fun FlowBar(symbol: String, label: String, caption: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        CircleButton(symbol, label, onClick)
        Text(caption, style = Kp.type.label, color = Kp.colors.text2, modifier = Modifier.padding(start = 14.dp))
    }
}

/** One choice out of several. */
@Composable
fun RadioRow(title: String, subtitle: String, selected: Boolean, last: Boolean = false, onClick: () -> Unit) {
    val c = Kp.colors
    ListRow(title, subtitle, last, onClick) {
        Box(
            Modifier
                .size(24.dp)
                .border(if (selected) 7.dp else 1.5.dp, if (selected) c.teal else c.text.copy(alpha = 0.45f), CircleShape)
                .semantics { contentDescription = if (selected) "Selected" else "Not selected" },
        )
    }
}
