package app.kinpulse.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.kinpulse.domain.SignalState
import app.kinpulse.ui.theme.Kp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Searching for devices (device-screens.md, screen 03). Each of [dots] is one device found, as its
 * distance from the centre (0..1). Bluetooth gives no direction, so the angles only keep dots apart.
 */
@Composable
fun Radar(diameter: Dp, dots: List<Float> = emptyList(), modifier: Modifier = Modifier) {
    val c = Kp.colors
    val angle = if (Kp.reduceMotion) RESTING_ANGLE else {
        val t = rememberInfiniteTransition(label = "radar")
        val turn by t.animateFloat(0f, 360f, infiniteRepeatable(tween(3200, easing = LinearEasing)), label = "sweep")
        turn
    }
    Box(modifier.size(diameter), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f - 1.dp.toPx()
            // The bright edge of the sweep is at 3 o'clock before rotating.
            // It stops at the orb, which is slightly see-through.
            val orb = Path().apply { addOval(Rect(center, size.minDimension * ORB_SHARE / 2f)) }
            clipPath(orb, ClipOp.Difference) { rotate(angle) {
                drawCircle(Brush.sweepGradient(0f to Color.Transparent, 0.75f to Color.Transparent, 1f to c.teal.copy(alpha = 0.45f), center = center), r)
            } }
            val ring = Stroke(1.dp.toPx())
            drawCircle(c.teal.copy(alpha = 0.30f), r, style = ring)
            drawCircle(c.teal.copy(alpha = 0.30f), r * 0.66f, style = ring)
            dots.forEachIndexed { i, distance ->
                val a = (-45f + i * 137f) * PI.toFloat() / 180f
                val at = center + Offset(cos(a), sin(a)) * (r * distance)
                drawCircle(c.teal.copy(alpha = 0.25f), 9.dp.toPx(), at)
                drawCircle(c.teal, 5.dp.toPx(), at)
            }
        }
        BioOrb(OrbMode.Signal(SignalState.MEASURING), pulseBpm = null, orbSize = diameter * ORB_SHARE, accessibilityLabel = "Searching")
    }
}

private const val RESTING_ANGLE = -45f
private const val ORB_SHARE = 0.31f
