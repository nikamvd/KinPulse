package app.kinpulse.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.kinpulse.domain.SignalState
import app.kinpulse.ui.AddState
import app.kinpulse.ui.FoundDevice
import app.kinpulse.ui.components.BioOrb
import app.kinpulse.ui.components.Chevron
import app.kinpulse.ui.components.ConnectRing
import app.kinpulse.ui.components.FlowBar
import app.kinpulse.ui.components.ListRow
import app.kinpulse.ui.components.MiniOrb
import app.kinpulse.ui.components.OrbMode
import app.kinpulse.ui.components.Panel
import app.kinpulse.ui.components.PillButton
import app.kinpulse.ui.components.Radar
import app.kinpulse.ui.components.Row2
import app.kinpulse.ui.components.whole
import app.kinpulse.ui.theme.Kp

/** The whole "Add oximeter" flow. Nothing is saved, and nothing connects, until the user picks a device. */
@Composable
fun AddOximeterScreen(
    state: AddState,
    batteryPercent: Int?,
    onSearch: () -> Unit,
    onNotListed: () -> Unit,
    onChoose: (FoundDevice) -> Unit,
    onFinish: (String) -> Unit,
    onClose: () -> Unit,
) {
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 20.dp)) {
        when (state) {
            AddState.GetReady -> GetReady(onSearch, onClose)
            is AddState.Searching -> Searching(state.found, onChoose, onNotListed, onClose)
            AddState.NotFound -> NotFound(onSearch, onClose)
            is AddState.Connecting -> Connecting(state, onClose)
            is AddState.Ready -> Ready(state, batteryPercent, onFinish)
            is AddState.Problem -> Problem(state.message, onSearch, onClose)
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun Heading(text: String, body: String? = null, centered: Boolean = false) {
    val align = if (centered) TextAlign.Center else TextAlign.Start
    Text(text, style = Kp.type.title, color = Kp.colors.text, textAlign = align, modifier = Modifier.fillMaxWidth())
    if (body != null) Text(body, style = Kp.type.body, color = Kp.colors.text2, textAlign = align, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
}

@Composable
private fun ColumnScope.GetReady(onSearch: () -> Unit, onClose: () -> Unit) {
    val c = Kp.colors
    FlowBar("✕", "Close", "Step 1 of 3", onClose)
    Spacer(Modifier.height(24.dp))
    Heading("Put the oximeter in setup mode")
    Spacer(Modifier.height(28.dp))
    OximeterDrawing(Modifier.align(Alignment.CenterHorizontally))
    Spacer(Modifier.height(24.dp))
    Text("Hold the button for 3 seconds, until the light blinks. Keep it close to your phone.", style = Kp.type.body, color = c.text)
    Text("Using the simulator? Tap Setup mode in the simulator app.", style = Kp.type.label, color = c.text2, modifier = Modifier.padding(top = 10.dp))
    Spacer(Modifier.weight(1f))
    Panel {
        Text(
            "Your phone may ask to use Bluetooth. KinPulse uses it only to talk to the health devices you add.",
            style = Kp.type.label, color = c.text2, modifier = Modifier.padding(vertical = 14.dp),
        )
    }
    Spacer(Modifier.height(16.dp))
    PillButton("Light is blinking", solid = true, modifier = Modifier.fillMaxWidth(), onClick = onSearch)
}

@Composable
private fun ColumnScope.Searching(found: List<FoundDevice>, onChoose: (FoundDevice) -> Unit, onNotListed: () -> Unit, onClose: () -> Unit) {
    val c = Kp.colors
    FlowBar("✕", "Close", "Step 2 of 3", onClose)
    Spacer(Modifier.height(24.dp))
    Heading(
        if (found.isEmpty()) "Looking for your oximeter" else "Which one is yours?",
        if (found.isEmpty()) "Keep it close to your phone." else "Match the last 4 digits to the label on the oximeter.",
    )
    Spacer(Modifier.height(24.dp))
    if (found.isEmpty()) {
        // Nothing to list yet, so the radar takes the free space.
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Radar(minOf(maxWidth, maxHeight, 300.dp))
        }
        Spacer(Modifier.height(16.dp))
        Panel { Text(SETUP_MODE_HINT, style = Kp.type.label, color = c.text2, modifier = Modifier.padding(vertical = 14.dp)) }
    } else {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Radar(190.dp, found.map { it.closeness() }, Modifier.align(Alignment.CenterHorizontally))
            Spacer(Modifier.height(24.dp))
            Panel {
                found.forEachIndexed { i, d ->
                    ListRow(
                        title = d.label?.let { "Ends in $it" } ?: d.name?.takeIf { it.isNotBlank() } ?: "Pulse oximeter",
                        subtitle = "${if (d.label != null) "KinPulse Oximeter" else "Other oximeter"} · ${d.distance()}",
                        last = i == found.lastIndex,
                        onClick = { onChoose(d) },
                        lead = { MiniOrb(on = true, size = 36.dp) },
                        trail = { Chevron() },
                    )
                }
            }
            Text(SETUP_MODE_HINT, style = Kp.type.label, color = c.text2, modifier = Modifier.padding(top = 12.dp, start = 4.dp))
        }
    }
    Spacer(Modifier.height(16.dp))
    PillButton("I don't see mine", modifier = Modifier.fillMaxWidth(), onClick = onNotListed)
}

private const val SETUP_MODE_HINT = "KinPulse oximeters appear here only in setup mode."

/** Where a device's dot sits on the radar: 0 = centre, 1 = outer ring. */
private fun FoundDevice.closeness() = when {
    rssi >= -60 -> 0.5f
    rssi >= -80 -> 0.68f
    else -> 0.88f
}

private fun FoundDevice.distance() = when {
    rssi >= -60 -> "very close"
    rssi >= -80 -> "nearby"
    else -> "further away"
}

@Composable
private fun ColumnScope.NotFound(onSearch: () -> Unit, onClose: () -> Unit) {
    FlowBar("✕", "Close", "Step 2 of 3", onClose)
    Spacer(Modifier.weight(1f))
    Heading("We can't find it yet", centered = true)
    Spacer(Modifier.height(20.dp))
    Panel {
        ListRow("Is the light blinking?", "Hold the button for 3 seconds again.")
        ListRow("Is it close enough?", "Keep it within arm's reach of your phone.")
        ListRow("Is it connected to another phone?", "Remove it there first, then try again.")
        ListRow("Is the battery low?", "Replace or charge it.", last = true)
    }
    Spacer(Modifier.weight(1f))
    PillButton("Search again", solid = true, modifier = Modifier.fillMaxWidth(), onClick = onSearch)
}

@Composable
private fun ColumnScope.Connecting(state: AddState.Connecting, onClose: () -> Unit) {
    FlowBar("✕", "Cancel", "Step 3 of 3", onClose)
    Spacer(Modifier.weight(1f))
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        BioOrb(OrbMode.Signal(SignalState.MEASURING), pulseBpm = null, orbSize = 150.dp, accessibilityLabel = "Connecting")
        ConnectRing((state.step + 1) / 5f, 200.dp)
    }
    Spacer(Modifier.height(24.dp))
    Heading("Setting up ${state.device.label ?: "your oximeter"}", "Keep it close to your phone.", centered = true)
    Spacer(Modifier.height(24.dp))
    Panel {
        Spacer(Modifier.height(8.dp))
        listOf("Connected", "Oximeter checked", "Serial number read", "First reading").forEachIndexed { i, t ->
            StepLine(if (i == 3 && state.step == 3) "Waiting for the first reading" else t, done = state.step > i, now = state.step == i)
        }
        Spacer(Modifier.height(8.dp))
    }
    Spacer(Modifier.weight(1f))
}

@Composable
private fun StepLine(text: String, done: Boolean, now: Boolean) {
    val c = Kp.colors
    Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(24.dp)
                .background(if (done) c.teal else Color.Transparent, CircleShape)
                .border(2.dp, if (done || now) c.teal else c.text.copy(alpha = 0.25f), CircleShape),
            contentAlignment = Alignment.Center,
        ) { if (done) Text("✓", style = Kp.type.label, color = c.onTeal) }
        Text(text, style = Kp.type.body, color = if (done || now) c.text else c.text2, modifier = Modifier.padding(start = 14.dp))
    }
}

@Composable
private fun ColumnScope.Ready(state: AddState.Ready, batteryPercent: Int?, onFinish: (String) -> Unit) {
    val c = Kp.colors
    var name by remember(state.device.key) { mutableStateOf(state.device.name) }
    val r = state.firstReading
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
        Spacer(Modifier.height(32.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            BioOrb(OrbMode.Signal(SignalState.STEADY), pulseBpm = r?.pulseRateBpm, orbSize = 150.dp, accessibilityLabel = "Oximeter ready") {
                Text(if (r?.spo2Percent != null) "${r.spo2Percent.whole()}%" else "✓", style = Kp.type.display, color = c.onTeal)
            }
        }
        Spacer(Modifier.height(20.dp))
        Heading(
            if (state.alreadyAdded) "This oximeter was already added" else "Your oximeter is ready",
            "From now on, just put it on. KinPulse connects by itself.", centered = true,
        )
        Spacer(Modifier.height(24.dp))
        Text("Name this oximeter", style = Kp.type.label, color = c.text2, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        NameField(name) { name = it }
        Spacer(Modifier.height(20.dp))
        Panel {
            Row2("Label ends in", state.device.label ?: "—")
            Row2("Serial number", state.device.serial ?: "—")
            Row2("Battery", batteryPercent?.let { "$it%" } ?: "—", last = true)
        }
        Spacer(Modifier.height(20.dp))
    }
    PillButton("Done", solid = true, modifier = Modifier.fillMaxWidth()) { onFinish(name) }
}

@Composable
internal fun NameField(value: String, onChange: (String) -> Unit) {
    val c = Kp.colors
    BasicTextField(
        value = value,
        onValueChange = { onChange(it.take(40)) },
        singleLine = true,
        textStyle = Kp.type.body.copy(color = c.text),
        cursorBrush = SolidColor(c.teal),
        modifier = Modifier
            .fillMaxWidth()
            .background(c.panel, RoundedCornerShape(16.dp))
            .border(1.dp, c.teal.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 16.dp)
            .semantics { contentDescription = "Name of this oximeter" },
    )
}

@Composable
private fun ColumnScope.Problem(message: String, onSearch: () -> Unit, onClose: () -> Unit) {
    FlowBar("✕", "Close", "Add oximeter", onClose)
    Spacer(Modifier.weight(1f))
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        BioOrb(OrbMode.Signal(SignalState.NO_FINGER), pulseBpm = null, orbSize = 130.dp, accessibilityLabel = "Not connected")
    }
    Spacer(Modifier.height(20.dp))
    Heading("That didn't work", message, centered = true)
    Spacer(Modifier.weight(1f))
    PillButton("Try again", solid = true, modifier = Modifier.fillMaxWidth(), onClick = onSearch)
}

/** Generic fingertip oximeter with an arrow to its button. */
@Composable
private fun OximeterDrawing(modifier: Modifier = Modifier) {
    val c = Kp.colors
    Canvas(modifier.size(240.dp, 130.dp).semantics { contentDescription = "Fingertip oximeter with its button held down" }) {
        val u = size.width / 240f
        val line = Stroke(1.6f * u)
        fun shell(y: Float, h: Float) {
            val at = Offset(66f * u, y * u); val sz = Size(150f * u, h * u); val r = CornerRadius(20f * u)
            drawRoundRect(c.deep, at, sz, r)
            drawRoundRect(c.teal.copy(alpha = 0.12f), at, sz, r)
            drawRoundRect(c.teal, at, sz, r, style = line)
        }
        drawRect(
            Brush.horizontalGradient(listOf(Color.Transparent, c.idle.copy(alpha = 0.55f)), startX = 0f, endX = 90f * u),
            Offset(0f, 62f * u), Size(90f * u, 28f * u),
        )
        shell(30f, 48f)
        shell(82f, 36f)
        drawRoundRect(c.space, Offset(88f * u, 41f * u), Size(60f * u, 26f * u), CornerRadius(8f * u))
        val y = 54f * u
        val points = listOf(96f to 0f, 108f to 0f, 113f to -8f, 120f to 7f, 125f to 0f, 140f to 0f)
        points.zipWithNext { a, b ->
            drawLine(c.teal, Offset(a.first * u, y + a.second * u), Offset(b.first * u, y + b.second * u), 2f * u, StrokeCap.Round)
        }
        val button = Offset(180f * u, y)
        drawCircle(c.teal, 11f * u, button)
        drawCircle(c.teal.copy(alpha = 0.5f), 17f * u, button, style = line)
        drawCircle(c.tealHi, 3f * u, Offset(206f * u, y))
        val tip = Offset(180f * u, 30f * u)
        drawLine(c.text, Offset(180f * u, 4f * u), tip, 1.6f * u, StrokeCap.Round)
        drawLine(c.text, tip, tip + Offset(-6f * u, -7f * u), 1.6f * u, StrokeCap.Round)
        drawLine(c.text, tip, tip + Offset(6f * u, -7f * u), 1.6f * u, StrokeCap.Round)
    }
}
