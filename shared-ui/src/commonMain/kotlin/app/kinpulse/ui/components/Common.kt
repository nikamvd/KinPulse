package app.kinpulse.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.kinpulse.ui.theme.Kp

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val c = Kp.colors
    Column(
        modifier
            .fillMaxWidth()
            .background(c.panel, RoundedCornerShape(20.dp))
            .border(1.dp, c.hairline, RoundedCornerShape(20.dp))
            .padding(horizontal = 16.dp, vertical = 2.dp),
        content = content,
    )
}

@Composable
fun Row2(label: String, value: String, last: Boolean = false) {
    val c = Kp.colors
    Row(Modifier.fillMaxWidth().padding(vertical = 15.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = Kp.type.body, color = c.text2)
        Text(value, style = Kp.type.body, color = c.text)
    }
    if (!last) HorizontalDivider(color = c.hairline)
}

@Composable
fun Chip(text: String, tint: Color = Kp.colors.teal) {
    Box(
        Modifier
            .background(tint.copy(alpha = 0.10f), CircleShape)
            .border(1.dp, tint.copy(alpha = 0.28f), CircleShape)
            .padding(horizontal = 12.dp, vertical = 5.dp),
    ) { Text(text, style = Kp.type.label, color = tint) }
}

@Composable
fun PillButton(text: String, solid: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = Kp.colors
    Box(
        modifier
            .height(54.dp)
            .background(if (solid) c.teal else c.teal.copy(alpha = 0.08f), CircleShape)
            .border(1.dp, c.teal.copy(alpha = if (solid) 1f else 0.45f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = Kp.type.body, color = if (solid) c.onTeal else c.text) }
}

/** 4-dot pager navigation (Home, Live, History, Devices). Active dot stretches to a pill. */
@Composable
fun PagerDots(selected: Int, count: Int = 4, labels: List<String>, onSelect: (Int) -> Unit) {
    val c = Kp.colors
    Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 18.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            Box(
                Modifier
                    .padding(horizontal = 10.dp)
                    .size(width = if (i == selected) 22.dp else 6.dp, height = 6.dp)
                    .background(if (i == selected) c.teal else c.text.copy(alpha = 0.25f), CircleShape)
                    .clickable(onClickLabel = labels.getOrNull(i)) { onSelect(i) },
            )
        }
    }
}

@Composable
fun Spacer8() = androidx.compose.foundation.layout.Spacer(Modifier.height(8.dp).width(8.dp))
