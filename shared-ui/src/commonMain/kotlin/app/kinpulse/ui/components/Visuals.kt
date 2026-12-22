package app.kinpulse.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.kinpulse.ui.theme.Kp
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.math.roundToInt
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * Scrolling plethysmograph-style waveform. One cycle per heartbeat, so it speeds up with the pulse.
 * Decorative (derived from pulse rate, not raw sensor data — PLX doesn't carry the waveform).
 */
@Composable
fun PlethWave(
    pulseBpm: Double?,
    color: Color,
    modifier: Modifier = Modifier,
    height: Dp = 44.dp,
    strokeWidth: Dp = 1.5.dp,
    active: Boolean = true,
) {
    val reduceMotion = Kp.reduceMotion
    val periodMs = ((60_000.0 / (pulseBpm ?: 72.0)).toInt()).coerceIn(300, 1500)
    val t = rememberInfiniteTransition(label = "pleth")
    val shift by t.animateFloat(
        0f, 1f, infiniteRepeatable(tween(periodMs, easing = LinearEasing)), label = "shift",
    )
    Canvas(modifier.fillMaxWidth().height(height)) {
        val cycleW = 72.dp.toPx()
        val h = size.height
        val base = h * 0.92f
        val amp = h * 0.84f
        fun y(f: Float) = base - f * amp
        val offset = if (reduceMotion || !active) 0f else shift * cycleW
        val path = Path()
        var x = -cycleW - offset
        path.moveTo(x, y(0.05f))
        while (x < size.width + cycleW) {
            path.cubicTo(x + cycleW * 0.15f, y(0.05f), x + cycleW * 0.20f, y(1f), x + cycleW * 0.32f, y(1f))
            path.cubicTo(x + cycleW * 0.43f, y(1f), x + cycleW * 0.48f, y(0.48f), x + cycleW * 0.55f, y(0.45f))
            path.cubicTo(x + cycleW * 0.61f, y(0.43f), x + cycleW * 0.65f, y(0.55f), x + cycleW * 0.71f, y(0.52f))
            path.cubicTo(x + cycleW * 0.82f, y(0.46f), x + cycleW * 0.88f, y(0.05f), x + cycleW, y(0.05f))
            x += cycleW
        }
        clipRect {
            drawPath(path, color.copy(alpha = if (active) 0.85f else 0.25f), style = Stroke(strokeWidth.toPx(), cap = StrokeCap.Round))
        }
    }
}

/** "♥ 72 bpm" with the heart beating at the pulse rate in the heart colour. */
@Composable
fun BeatingHeartValue(pulseBpm: Double?, text: String, style: TextStyle, modifier: Modifier = Modifier) {
    val c = Kp.colors
    val periodMs = ((60_000.0 / (pulseBpm ?: 72.0)).toInt()).coerceIn(300, 1500)
    val t = rememberInfiniteTransition(label = "heart")
    val s by t.animateFloat(
        1f, 1f, label = "heartScale",
        animationSpec = infiniteRepeatable(keyframes {
            durationMillis = periodMs
            1.18f at (periodMs * 0.12f).toInt()
            0.96f at (periodMs * 0.28f).toInt()
            1.08f at (periodMs * 0.40f).toInt()
        }),
    )
    val scale = if (Kp.reduceMotion || pulseBpm == null) 1f else s
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text("♥", style = style, color = c.heart, modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale })
        Text(" $text", style = style, color = c.text)
    }
}

// ------------------------------------------------------------------ formatting helpers

private val zone get() = TimeZone.currentSystemDefault()

fun nowMillis(): Long = Clock.System.now().toEpochMilliseconds()

private fun Int.pad2() = toString().padStart(2, '0')

/** "7:12" style local time. */
fun Long.timeLabel(): String {
    val t = Instant.fromEpochMilliseconds(this).toLocalDateTime(zone)
    return "${t.hour}:${t.minute.pad2()}"
}

/** "Today 7:12", "Yesterday 21:04" or "Dec 18 7:12". */
fun Long.dayTimeLabel(now: Long = nowMillis()): String {
    val t = Instant.fromEpochMilliseconds(this).toLocalDateTime(zone)
    val n = Instant.fromEpochMilliseconds(now).toLocalDateTime(zone)
    val day = when {
        t.date == n.date -> "Today"
        t.date.toEpochDays() == n.date.toEpochDays() - 1 -> "Yesterday"
        else -> "${t.month.name.lowercase().replaceFirstChar { it.uppercase() }.take(3)} ${t.day}"
    }
    return "$day ${t.hour}:${t.minute.pad2()}"
}

fun greetingFor(now: Long = nowMillis()): String = when (Instant.fromEpochMilliseconds(now).toLocalDateTime(zone).hour) {
    in 5..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    in 17..21 -> "Good evening"
    else -> "Hello"
}

/** "4:12" from a millisecond duration. */
fun Long.durationLabel(): String {
    val total = (this / 1000).toInt().coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "$h:${m.pad2()}:${s.pad2()}" else "${m.pad2()}:${s.pad2()}"
}

fun Double?.whole(): String = this?.roundToInt()?.toString() ?: "—"

fun Double?.oneDecimal(): String = this?.let { ((it * 10).roundToInt() / 10.0).toString() } ?: "—"
