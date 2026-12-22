package app.kinpulse.simulator.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kinpulse.protocol.KinPulseAdvert
import app.kinpulse.protocol.plx.DeviceSensorStatus
import app.kinpulse.protocol.plx.MeasurementStatus
import app.kinpulse.simulator.LogEntry
import app.kinpulse.simulator.SimulatorState
import app.kinpulse.simulator.SimulatorState.Command
import app.kinpulse.simulator.identity.IdentityStore
import app.kinpulse.simulator.identity.SerialNumbers
import app.kinpulse.simulator.scenario.Scenario
import app.kinpulse.simulator.service.SimulatorService
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update

// Dark amber "instrument" theme — deliberately unlike the Health App (wireframes-v1.html S1–S5).
private val Bg = Color(0xFF1E293B)
private val Card = Color(0xFF273449)
private val Ink = Color(0xFFE2E8F0)
private val Sub = Color(0xFF94A3B8)
private val Amber = Color(0xFFF59E0B)

class MainActivity : ComponentActivity() {

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val identity = IdentityStore(this)
        if (SimulatorState.serial.value.isEmpty()) SimulatorState.serial.value = identity.loadOrCreate()
        permissions.launch(buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) { add(Manifest.permission.BLUETOOTH_ADVERTISE); add(Manifest.permission.BLUETOOTH_CONNECT) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
        }.toTypedArray())

        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Amber, background = Bg, surface = Card)) {
                SimulatorScreen(
                    onStart = { startForegroundService(Intent(this, SimulatorService::class.java)) },
                    onStop = { stopService(Intent(this, SimulatorService::class.java)) },
                    onSerial = { identity.save(it); SimulatorState.setupUntilMillis.value = null; SimulatorState.serial.value = it },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SimulatorScreen(onStart: () -> Unit, onStop: () -> Unit, onSerial: (String) -> Unit) {
    val running by SimulatorState.running.collectAsState()
    val advertising by SimulatorState.advertising.collectAsState()
    val paused by SimulatorState.paused.collectAsState()
    val scenario by SimulatorState.scenario.collectAsState()
    val current by SimulatorState.current.collectAsState()
    val centrals by SimulatorState.centrals.collectAsState()
    val subs by SimulatorState.subscriptions.collectAsState()
    val counts by SimulatorState.sentCounts.collectAsState()
    val config by SimulatorState.config.collectAsState()
    var tab by remember { mutableIntStateOf(0) }

    Column(Modifier.fillMaxSize().background(Bg).safeDrawingPadding().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("SIM-PLX", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Pill(if (advertising) "● Advertising" else if (running) "Starting…" else "Stopped", on = advertising)
        }
        Spacer(Modifier.height(12.dp))

        TabRow(selectedTabIndex = tab, containerColor = Bg, contentColor = Amber) {
            listOf("Control", "Manual", "Faults", "Log").forEachIndexed { i, t -> Tab(tab == i, { tab = i }, text = { Text(t) }) }
        }
        Spacer(Modifier.height(12.dp))

        when (tab) {
            0 -> Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LabelCard(running = running, onSerial = onSerial)
                Panel {
                    Kv("Service", "Pulse Oximeter 0x1822")
                    Kv("Central", centrals.firstOrNull() ?: "—")
                    Kv("Subscribed", subs.sorted().joinToString(" · ").ifEmpty { "—" })
                    Kv("Sent", "${counts.first} notif · ${counts.second} ind")
                }
                Panel {
                    Text("Scenario", color = Sub, fontSize = 12.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Scenario.entries.forEach { s -> Pill(s.label, on = s == scenario) { SimulatorState.scenario.value = s } }
                    }
                }
                Panel {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                        Big("SpO₂", current.first?.toInt()?.toString() ?: "—", Color(0xFF7DD3FC))
                        Big("PR", current.second?.toInt()?.toString() ?: "—", Color(0xFFFDA4AF))
                        Big("PAI", current.third?.toString() ?: "—", Ink)
                    }
                }
                Toggle("Mark data as testing (MS bit 11)", config.markAsTesting) { v -> SimulatorState.config.update { it.copy(markAsTesting = v) } }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { SimulatorState.commands.tryEmit(Command.SpotCheck) }, enabled = running, modifier = Modifier.weight(1f)) { Text("Spot-check") }
                    OutlinedButton(onClick = { SimulatorState.paused.value = !paused }, enabled = running, modifier = Modifier.weight(1f)) { Text(if (paused) "▶ Resume" else "❚❚ Pause") }
                }
                Button(
                    onClick = { if (running) onStop() else onStart() },
                    colors = ButtonDefaults.buttonColors(containerColor = if (running) Card else Amber, contentColor = if (running) Ink else Bg),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (running) "Stop simulator" else "Start simulator") }
            }
            1 -> ManualTab()
            2 -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ SimulatorState.commands.tryEmit(Command.DropConnection) }, Modifier.fillMaxWidth()) { Text("Drop connection") }
                OutlinedButton({ SimulatorState.commands.tryEmit(Command.SendMalformed) }, Modifier.fillMaxWidth()) { Text("Send malformed packet") }
                Toggle("Device clock not set", config.deviceClockNotSet) { v -> SimulatorState.config.update { it.copy(deviceClockNotSet = v) } }
                Toggle("Report SpO₂PR fast / slow", config.reportFastSlow) { v -> SimulatorState.config.update { it.copy(reportFastSlow = v) } }
                Text("More faults (go silent, delay indications, require encryption) — see DESIGN.md §10.5", color = Sub, fontSize = 12.sp)
            }
            else -> LogTab()
        }
    }
}

/** Stands in for the sticker on the back of a real oximeter, plus its setup button. */
@Composable
private fun LabelCard(running: Boolean, onSerial: (String) -> Unit) {
    val serial by SimulatorState.serial.collectAsState()
    val until by SimulatorState.setupUntilMillis.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var editing by remember { mutableStateOf(false) }

    LaunchedEffect(until) {
        val end = until ?: return@LaunchedEffect
        while (true) {
            now = System.currentTimeMillis()
            if (now >= end) { SimulatorState.setupUntilMillis.value = null; break }
            delay(500)
        }
    }

    Panel {
        Text("Device label", color = Sub, fontSize = 12.sp)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(KinPulseAdvert.labelOf(serial) ?: "—", color = Amber, fontSize = 34.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = { editing = true }) { Text(serial, color = Ink, fontFamily = FontFamily.Monospace, fontSize = 13.sp) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val left = until?.let { ((it - now).coerceAtLeast(0) + 999) / 1000 }
            Button(
                onClick = {
                    SimulatorState.setupUntilMillis.value =
                        if (left == null) System.currentTimeMillis() + SimulatorState.SETUP_MODE_MS else null
                },
                enabled = running,
                modifier = Modifier.weight(1f),
            ) { Text(if (left == null) "Setup mode" else "Setup · ${left / 60}:${(left % 60).toString().padStart(2, '0')}") }
            OutlinedButton(onClick = { onSerial(SerialNumbers.create(previous = serial)) }, modifier = Modifier.weight(1f)) { Text("New oximeter") }
        }
        Text(
            if (until != null) "Ready to add. In KinPulse, choose the oximeter that ends in ${KinPulseAdvert.labelOf(serial)}."
            else "Setup mode makes it appear in KinPulse's Add list. Tap the serial number to change it.",
            color = Sub, fontSize = 12.sp,
        )
    }

    if (editing) SerialDialog(serial, onDismiss = { editing = false }) { onSerial(it); editing = false }
}

@Composable
private fun SerialDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var typed by remember { mutableStateOf(current) }
    val cleaned = SerialNumbers.clean(typed)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Serial number") },
        text = {
            OutlinedTextField(
                value = typed, onValueChange = { typed = it }, singleLine = true, isError = cleaned == null,
                supportingText = { Text("Letters, digits and dashes, ending in 4 digits.") },
            )
        },
        confirmButton = { TextButton(onClick = { cleaned?.let(onSave) }, enabled = cleaned != null) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ManualTab() {
    val m by SimulatorState.manual.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Select the Manual scenario on Control to use these values.", color = Sub, fontSize = 12.sp)
        SliderRow("SpO₂ %", m.spo2, 70f..100f) { v -> SimulatorState.manual.update { it.copy(spo2 = v) } }
        SliderRow("Pulse bpm", m.pulse, 30f..200f) { v -> SimulatorState.manual.update { it.copy(pulse = v) } }
        SliderRow("Perfusion %", m.perfusion, 0f..10f) { v -> SimulatorState.manual.update { it.copy(perfusion = v) } }
        Text("Measurement status", color = Sub, fontSize = 12.sp)
        listOf(MeasurementStatus.MEASUREMENT_ONGOING, MeasurementStatus.EARLY_ESTIMATED_DATA, MeasurementStatus.MEASUREMENT_UNAVAILABLE, MeasurementStatus.QUESTIONABLE_MEASUREMENT_DETECTED)
            .forEach { f -> Toggle("${f.name.lowercase().replace('_', ' ')} (${f.bit})", f in m.measurementStatus) { on -> SimulatorState.manual.update { it.copy(measurementStatus = if (on) it.measurementStatus + f else it.measurementStatus - f) } } }
        Text("Device & sensor status", color = Sub, fontSize = 12.sp)
        listOf(DeviceSensorStatus.LOW_PERFUSION_DETECTED, DeviceSensorStatus.SENSOR_UNCONNECTED_TO_USER, DeviceSensorStatus.EQUIPMENT_MALFUNCTION_DETECTED)
            .forEach { f -> Toggle("${f.name.lowercase().replace('_', ' ')} (${f.bit})", f in m.deviceSensorStatus) { on -> SimulatorState.manual.update { it.copy(deviceSensorStatus = if (on) it.deviceSensorStatus + f else it.deviceSensorStatus - f) } } }
    }
}

@Composable
private fun LogTab() {
    val log by SimulatorState.log.collectAsState()
    val state = rememberLazyListState()
    LaunchedEffect(log.size) { if (log.isNotEmpty()) state.animateScrollToItem(log.lastIndex) }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize().background(Card, RoundedCornerShape(12.dp)).padding(10.dp)) {
        items(log) { e ->
            val color = when (e.kind) { LogEntry.Kind.TX -> Color(0xFF7DD3FC); LogEntry.Kind.RX -> Color(0xFF86EFAC); LogEntry.Kind.EVENT -> Color(0xFFFCD34D) }
            Text(e.text, color = color, fontFamily = FontFamily.Monospace, fontSize = 11.sp, modifier = Modifier.padding(vertical = 3.dp))
        }
    }
}

// ---------------------------------------------------------------- small pieces

@Composable private fun Panel(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().background(Card, RoundedCornerShape(14.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)

@Composable private fun Kv(k: String, v: String) = Row(Modifier.fillMaxWidth()) {
    Text(k, color = Sub, fontSize = 13.sp, modifier = Modifier.weight(1f)); Text(v, color = Ink, fontSize = 13.sp)
}

@Composable private fun Big(label: String, value: String, color: Color) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Text(label, color = Sub, fontSize = 12.sp); Text(value, color = color, fontSize = 30.sp, fontWeight = FontWeight.Bold)
}

@Composable private fun Pill(text: String, on: Boolean, onClick: (() -> Unit)? = null) = Box(
    Modifier
        .background(if (on) Amber else Color.Transparent, CircleShape)
        .border(1.dp, if (on) Amber else Color(0xFF475569), CircleShape)
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
        .padding(horizontal = 10.dp, vertical = 5.dp),
) { Text(text, color = if (on) Bg else Ink, fontSize = 12.sp) }

@Composable private fun Toggle(label: String, value: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
) {
    Text(label, color = Ink, fontSize = 13.sp, modifier = Modifier.weight(1f))
    Switch(checked = value, onCheckedChange = onChange)
}

@Composable private fun SliderRow(label: String, value: Double, range: ClosedFloatingPointRange<Float>, onChange: (Double) -> Unit) = Column {
    Row { Text(label, color = Sub, fontSize = 12.sp, modifier = Modifier.weight(1f)); Text(((value * 10).toInt() / 10.0).toString(), color = Ink, fontSize = 12.sp) }
    Slider(value = value.toFloat(), onValueChange = { onChange(it.toDouble()) }, valueRange = range)
}
