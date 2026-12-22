package app.kinpulse.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.kinpulse.domain.SignalState
import app.kinpulse.ui.theme.Kp
import app.kinpulse.ui.theme.KpColors

/** Visual mode of the orb. [Disconnected] is separate from [SignalState] because it's about the link. */
sealed interface OrbMode {
    data class Signal(val state: SignalState) : OrbMode
    data object Disconnected : OrbMode
}

/**
 * The Bio-Orb (docs/design/design-tokens.md §3–4).
 * Colour encodes signal/connection state only — never whether a value is good or bad.
 *
 * @param pulseBpm drives beat period (60 / bpm s, clamped 0.3–1.5 s).
 * @param orbSize diameter of the sphere; the composable reserves 1.4× for ripples and glow.
 */
@Composable
fun BioOrb(
    mode: OrbMode,
    pulseBpm: Double?,
    orbSize: Dp = 150.dp,
    accessibilityLabel: String,
    showOrbit: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val c = Kp.colors
    val reduceMotion = Kp.reduceMotion
    val periodMs = ((60_000.0 / (pulseBpm ?: 72.0)).toInt()).coerceIn(300, 1500)
    val t = rememberInfiniteTransition(label = "orb")

    val beat by t.animateFloat(
        initialValue = 1f, targetValue = 1f, label = "beat",
        animationSpec = infiniteRepeatable(keyframes {
            durationMillis = periodMs
            1.05f at (periodMs * 0.12f).toInt()
            0.99f at (periodMs * 0.28f).toInt()
            1.02f at (periodMs * 0.40f).toInt()
        }),
    )
    val breathe by t.animateFloat(0.98f, 1.01f, infiniteRepeatable(tween(2400), RepeatMode.Reverse), label = "breathe")
    val ripple by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2500, easing = LinearEasing)), label = "ripple")
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(6000, easing = LinearEasing)), label = "spin")
    val flicker by t.animateFloat(0.82f, 1f, infiniteRepeatable(tween(400), RepeatMode.Reverse), label = "flicker")
    val orbit by t.animateFloat(0f, 360f, infiniteRepeatable(tween(14_000, easing = LinearEasing)), label = "orbit")

    val signal = (mode as? OrbMode.Signal)?.state
    val scale = when {
        reduceMotion -> 1f
        signal == SignalState.STEADY || signal == SignalState.WEAK -> beat
        signal == SignalState.MEASURING || signal == SignalState.NO_FINGER -> breathe
        else -> 1f
    }
    val alpha = when {
        reduceMotion -> 1f
        signal == SignalState.WEAK -> flicker
        signal == SignalState.MEASURING -> 0.75f
        signal == SignalState.DEVICE_ERROR -> 0.5f
        else -> 1f
    }
    val showRipples = !reduceMotion && signal == SignalState.STEADY

    Box(
        modifier = modifier
            .size(orbSize * 1.4f)
            .semantics { contentDescription = accessibilityLabel },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val r = orbSize.toPx() / 2f
            if (showRipples) {
                for (i in 0 until 3) {
                    val p = (ripple + i / 3f) % 1f
                    drawCircle(c.teal.copy(alpha = 0.5f * (1f - p)), radius = r * (1f + 0.4f * p), style = Stroke(1.dp.toPx()))
                }
            }
            if (showOrbit && mode is OrbMode.Signal && signal != SignalState.NO_FINGER && signal != SignalState.DEVICE_ERROR) {
                // Three particles orbiting just outside the ripples (design-tokens.md §4).
                val orbitR = r * 1.32f
                val phases = floatArrayOf(0f, 130f, 245f)
                val alphas = floatArrayOf(1f, 0.6f, 0.4f)
                for (i in phases.indices) {
                    val deg = (if (reduceMotion) 0f else orbit) + phases[i]
                    val rad = deg * (kotlin.math.PI.toFloat() / 180f)
                    val p = Offset(center.x + orbitR * kotlin.math.cos(rad), center.y + orbitR * kotlin.math.sin(rad))
                    drawCircle(c.teal.copy(alpha = 0.35f * alphas[i]), radius = 6.dp.toPx(), center = p)
                    drawCircle(Color(0xFF99F6E4).copy(alpha = alphas[i]), radius = 2.5.dp.toPx(), center = p)
                }
            }
            if (mode is OrbMode.Disconnected) {
                rotate(if (reduceMotion) 0f else spin) {
                    drawCircle(
                        c.teal.copy(alpha = 0.55f), radius = r,
                        style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 6.dp.toPx()))),
                    )
                }
            }
        }
        if (mode is OrbMode.Signal) {
            val stops = orbStops(c, mode.state)
            Canvas(
                // Large enough for the 1.6x glow: a layer with alpha < 1 is clipped to its own bounds.
                Modifier.requiredSize(orbSize * 1.7f).graphicsLayer { scaleX = scale; scaleY = scale; this.alpha = alpha },
            ) {
                val r = orbSize.toPx() / 2f
                // outer glow
                drawCircle(
                    Brush.radialGradient(listOf(stops.glow.copy(alpha = 0.45f), Color.Transparent), center, r * 1.6f),
                    radius = r * 1.6f,
                )
                // sphere
                drawCircle(
                    Brush.radialGradient(
                        0f to stops.hi, 0.18f to stops.light, 0.55f to stops.mid, 0.85f to stops.low,
                        center = Offset(center.x - r * 0.30f, center.y - r * 0.40f), radius = r * 1.25f,
                    ),
                    radius = r,
                )
            }
        }
        Box(Modifier.size(orbSize), contentAlignment = Alignment.Center, content = content)
    }
}

/**
 * Connection progress around the orb: a sweeping arc while searching ([fraction] null),
 * then an arc that fills as each connection step completes (bio-orb-screens.html §2).
 */
@Composable
fun ConnectRing(fraction: Float?, diameter: Dp, modifier: Modifier = Modifier) {
    val c = Kp.colors
    val t = rememberInfiniteTransition(label = "connect")
    val turn by t.animateFloat(0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "turn")
    val fill by animateFloatAsState(fraction ?: 0f, tween(500), label = "fill")
    Canvas(modifier.requiredSize(diameter)) {
        val stroke = Stroke(3.dp.toPx(), cap = StrokeCap.Round)
        val inset = 3.dp.toPx()
        val arc = Size(size.width - 2 * inset, size.height - 2 * inset)
        drawCircle(c.text.copy(alpha = 0.10f), radius = arc.width / 2f, style = Stroke(3.dp.toPx()))
        if (fraction == null) drawArc(c.teal, turn - 90f, 80f, false, Offset(inset, inset), arc, style = stroke)
        else drawArc(c.teal, -90f, 360f * fill, false, Offset(inset, inset), arc, style = stroke)
    }
}

private data class OrbStops(val hi: Color, val light: Color, val mid: Color, val low: Color, val glow: Color)

private fun orbStops(c: KpColors, s: SignalState): OrbStops = when (s) {
    SignalState.STEADY, SignalState.MEASURING -> OrbStops(c.tealHi, c.orbLight, c.orbMid, c.orbLow, c.teal)
    SignalState.WEAK -> OrbStops(c.amberHi, c.amber, c.amberMid, c.amberLow, c.amber)
    SignalState.NO_FINGER, SignalState.DEVICE_ERROR -> OrbStops(c.idleHi, c.idle, c.idleMid, c.idleLow, c.idle.copy(alpha = 0.4f))
}

/** Plain-language label for screen readers and the chip above the orb. */
fun SignalState.label(): String = when (this) {
    SignalState.STEADY -> "Signal steady"
    SignalState.MEASURING -> "Measuring…"
    SignalState.WEAK -> "Weak signal"
    SignalState.NO_FINGER -> "No finger detected"
    SignalState.DEVICE_ERROR -> "Device error"
}
