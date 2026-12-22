package app.kinpulse.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kinpulse.devices.SessionState
import app.kinpulse.domain.Capability
import app.kinpulse.domain.PulseOxReading
import app.kinpulse.domain.Quality
import app.kinpulse.domain.SignalState
import app.kinpulse.ui.AppUiState
import app.kinpulse.ui.RecordedSession
import app.kinpulse.ui.SpotCheck
import app.kinpulse.ui.components.BeatingHeartValue
import app.kinpulse.ui.components.BioOrb
import app.kinpulse.ui.components.Chip
import app.kinpulse.ui.components.ConnectRing
import app.kinpulse.ui.components.OrbMode
import app.kinpulse.ui.components.Panel
import app.kinpulse.ui.components.PillButton
import app.kinpulse.ui.components.PlethWave
import app.kinpulse.ui.components.Row2
import app.kinpulse.ui.components.dayTimeLabel
import app.kinpulse.ui.components.durationLabel
import app.kinpulse.ui.components.greetingFor
import app.kinpulse.ui.components.label
import app.kinpulse.ui.components.nowMillis
import app.kinpulse.ui.components.oneDecimal
import app.kinpulse.ui.components.timeLabel
import app.kinpulse.ui.components.whole
import app.kinpulse.ui.isSimulated
import app.kinpulse.ui.theme.Kp
import kotlinx.coroutines.delay

// ------------------------------------------------------------------ shared helpers

/** Friendly device name: Device Information model, else advertised name, else generic. Never the raw iOS UUID. */
fun AppUiState.friendlyDeviceName(): String {
    val info = profile?.info
    val fromInfo = listOfNotNull(info?.manufacturer, info?.model).joinToString(" ").ifBlank { null }
    val adv = deviceName?.takeIf { it.isNotBlank() && !it.looksLikeUuid() }
    return fromInfo ?: adv ?: "Pulse oximeter"
}

private fun String.looksLikeUuid() = Regex("^[0-9a-fA-F-]{30,}$").matches(this)

private fun orbMode(ui: AppUiState): OrbMode = when {
    ui.recovering -> OrbMode.Disconnected
    ui.progress != null -> OrbMode.Signal(SignalState.MEASURING)   // dim teal, breathing
    ui.latest == null && !ui.connected -> OrbMode.Signal(SignalState.NO_FINGER)
    else -> OrbMode.Signal(ui.latest?.signal ?: SignalState.MEASURING)
}

private fun a11y(r: PulseOxReading?): String =
    if (r?.spo2Percent == null) "No reading yet"
    else "Oxygen ${r.spo2Percent.whole()} percent, pulse ${r.pulseRateBpm.whole()}, ${r.signal.label()}"

@Composable
private fun OrbValue(r: PulseOxReading?, sub: String = "SpO₂", big: Boolean = false) {
    val c = Kp.colors
    val show = r?.spo2Percent != null && r.signal != SignalState.NO_FINGER && r.signal != SignalState.DEVICE_ERROR
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(if (show) r!!.spo2Percent.whole() else "—", style = Kp.type.orbValue.copy(fontSize = if (big) 60.sp else 52.sp), color = c.onTeal)
            if (show) Text("%", style = Kp.type.headline, color = c.onTeal, modifier = Modifier.padding(bottom = 10.dp))
        }
        Text(if (r?.signal == SignalState.WEAK) "ESTIMATE" else sub, style = Kp.type.micro, color = c.tealLow)
    }
}

@Composable
private fun SectionLabel(text: String) =
    Text(text, style = Kp.type.label, color = Kp.colors.text2, modifier = Modifier.fillMaxWidth().padding(start = 2.dp, top = 4.dp, bottom = 6.dp))

@Composable
private fun qualityChip(q: Quality, simulatedOk: Boolean = true) {
    val c = Kp.colors
    when (q) {
        Quality.SIMULATED -> if (simulatedOk) Chip("✦ Sim", c.violet)
        Quality.QUESTIONABLE -> Chip("Weak signal", c.amber)
        Quality.PROVISIONAL -> Chip("Estimate", c.teal)
        Quality.VALID -> Chip("Steady")
    }
}

// ------------------------------------------------------------------ Home

/** Orb diameter scales with screen height so the hero fills tall phones and still fits small ones. */
private fun heroOrb(maxHeight: Dp, fraction: Float, min: Dp, max: Dp): Dp = (maxHeight * fraction).coerceIn(min, max)

@Composable
fun HomeScreen(ui: AppUiState, onConnect: () -> Unit, onCancel: () -> Unit) {
    val c = Kp.colors
    val r = ui.latest
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val roomy = maxHeight > 640.dp
        val orb = heroOrb(maxHeight, 0.27f, 140.dp, 220.dp)
        Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            // ---- header zone
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(greetingFor(), style = Kp.type.label, color = c.text2, modifier = Modifier.weight(1f))
                Box(
                    Modifier.size(34.dp).background(c.teal.copy(alpha = 0.14f), CircleShape).border(1.dp, c.teal.copy(alpha = 0.3f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Text(ui.personName.take(1), style = Kp.type.body, color = c.teal) }
            }
            val status = when {
                ui.recovering -> "reconnecting…"
                ui.scanning -> "searching…"
                ui.progress != null -> "connecting…"
                r == null -> if (ui.connected) "waiting for a reading" else "no device connected"
                else -> r.signal.label().lowercase()
            }
            Text("${ui.personName} · $status", style = Kp.type.title, color = c.text, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))

            // ---- hero zone
            Spacer(Modifier.weight(1f))
            val progress = ui.progress.takeIf { r == null }
            Box(contentAlignment = Alignment.Center) {
                BioOrb(
                    mode = orbMode(ui), pulseBpm = r?.pulseRateBpm, orbSize = orb,
                    accessibilityLabel = progress?.title ?: a11y(r), showOrbit = progress == null,
                ) { if (r != null) OrbValue(r, big = orb >= 190.dp) }
                if (progress != null) ConnectRing(progress.fraction, orb * 1.3f)
            }
            Spacer(Modifier.height(if (roomy) 24.dp else 14.dp))

            if (r != null) {
                BeatingHeartValue(r.pulseRateBpm, "${r.pulseRateBpm.whole()} bpm", Kp.type.title)
                Text("${ui.friendlyDeviceName()} · " + if (ui.recovering) "last reading ${ui.lastReceivedMillis?.timeLabel() ?: "—"}" else "just now", style = Kp.type.label, color = c.text2, modifier = Modifier.padding(top = 8.dp))
                if (r.isSimulated) { Spacer(Modifier.height(if (roomy) 18.dp else 10.dp)); Chip("✦ Simulated data", c.violet) }

                // ---- info zone
                Spacer(Modifier.weight(1f))
                val avg = ui.historyPoints.map { it.spo2 }
                Panel {
                    Row2("Session average", if (avg.isEmpty()) "—" else "${avg.average().oneDecimal()}%")
                    Row2("Last spot-check", ui.lastSpotCheck?.let { "${it.spo2.whole()}% · ${it.atMillis.timeLabel()}" } ?: "—")
                    Row2("Battery", ui.profile?.batteryPercent?.let { "$it%" } ?: "—", last = true)
                }
            } else if (progress != null) {
                Text(progress.title, style = Kp.type.title, color = c.text, textAlign = TextAlign.Center)
                Text(progress.hint, style = Kp.type.body, color = c.text2, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
                Spacer(Modifier.weight(1f))
                PillButton("Cancel", modifier = Modifier.fillMaxWidth(), onClick = onCancel)
            } else {
                Text(
                    ui.connectError ?: if (ui.connected) "Connected to ${ui.friendlyDeviceName()}.\nPlace a finger in the oximeter."
                    else "Turn on your pulse oximeter and keep it close to your phone.",
                    style = Kp.type.body, color = if (ui.connectError != null) c.amber else c.text2, textAlign = TextAlign.Center,
                )
                Spacer(Modifier.weight(1f))
                if (!ui.connected) {
                    PillButton(if (ui.connectError != null) "Try again" else "Connect oximeter", solid = true, modifier = Modifier.fillMaxWidth(), onClick = onConnect)
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

// ------------------------------------------------------------------ Live

@Composable
fun LiveScreen(ui: AppUiState, onRecord: () -> Unit, onSpotCheck: () -> Boolean) {
    val c = Kp.colors
    val r = ui.latest
    val reconnecting = ui.recovering
    val attempt = (ui.session as? SessionState.Reconnecting)?.attempt
    var hint by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(hint) { if (hint != null) { delay(2500); hint = null } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val roomy = maxHeight > 640.dp
        val orb = heroOrb(maxHeight, 0.29f, 150.dp, 230.dp)
        Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            // ---- header zone
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                when {
                    reconnecting -> Chip(if (attempt != null) "Reconnecting · attempt $attempt" else "Reconnecting…", c.idle)
                    ui.scanning -> Chip("Searching…")
                    ui.progress != null -> Chip("Connecting…")
                    !ui.connected -> Chip("Not connected", c.idle)
                    r?.signal == SignalState.WEAK -> Chip("Weak signal", c.amber)
                    r?.signal == SignalState.NO_FINGER -> Chip("No finger detected", c.idle)
                    r?.signal == SignalState.MEASURING -> Chip("Measuring…")
                    r?.signal == SignalState.DEVICE_ERROR -> Chip("Device error", c.idle)
                    else -> Chip("● Live")
                }
                Text("keep your hand still", style = Kp.type.label, color = c.text2)
            }

            // ---- hero zone
            Spacer(Modifier.weight(0.8f))
            BioOrb(mode = orbMode(ui), pulseBpm = r?.pulseRateBpm, orbSize = orb, accessibilityLabel = a11y(r)) {
                if (reconnecting) Text(ui.friendlyDeviceName(), style = Kp.type.headline, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                else if (r != null) OrbValue(r, big = true)
            }
            Spacer(Modifier.height(if (roomy) 24.dp else 14.dp))

            val (title, body) = when {
                ui.progress != null && !reconnecting -> ui.progress!!.title to ui.progress!!.hint
                r == null && !ui.connected -> "No oximeter connected" to "Connect it from the Home screen to see live readings."
                reconnecting -> "Lost connection to the oximeter" to "Make sure it's on and within a few metres. We'll keep trying."
                r?.signal == SignalState.NO_FINGER -> "Place a finger in the oximeter" to "Push the finger all the way in, nail facing up. The reading starts on its own."
                r?.signal == SignalState.WEAK -> "The signal is weak" to "Warm your hand, rest it on a table and stay still for a few seconds."
                r?.signal == SignalState.DEVICE_ERROR -> "The oximeter reported a problem" to "Take it off, wait a moment and try again."
                else -> null to null
            }
            if (title != null) {
                Text(title, style = Kp.type.headline, color = c.text, textAlign = TextAlign.Center)
                Text(body!!, style = Kp.type.label, color = c.text2, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, start = 8.dp, end = 8.dp))
            } else if (r != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(48.dp)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        BeatingHeartValue(r.pulseRateBpm, r.pulseRateBpm.whole(), Kp.type.title)
                        Text("bpm", style = Kp.type.label, color = c.text2, modifier = Modifier.padding(top = 2.dp))
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(r.perfusionIndexPercent.oneDecimal(), style = Kp.type.title, color = c.text)
                        Text("perfusion %", style = Kp.type.label, color = c.text2, modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }

            // ---- waveform zone
            Spacer(Modifier.weight(0.5f))
            PlethWave(
                pulseBpm = r?.pulseRateBpm,
                color = if (r?.signal == SignalState.WEAK) c.amber else c.teal,
                active = !reconnecting && r?.signal != SignalState.NO_FINGER && r != null,
                height = if (roomy) 64.dp else 44.dp,
            )

            // ---- info zone
            Spacer(Modifier.weight(0.5f))
            if (r != null && !reconnecting) {
                Panel {
                    Row2("Signal", when (r.signal) {
                        SignalState.STEADY -> "Steady"; SignalState.WEAK -> "Weak"; SignalState.MEASURING -> "Measuring"
                        SignalState.NO_FINGER -> "No finger"; SignalState.DEVICE_ERROR -> "Device error"
                    })
                    Row2("Pulse range (5 min)", ui.recent.mapNotNull { it.pulseRateBpm }.let { if (it.isEmpty()) "—" else "${it.min().whole()}–${it.max().whole()}" })
                    Row2("SpO₂ range (5 min)", ui.recent.mapNotNull { it.spo2Percent }.let { if (it.isEmpty()) "—" else "${it.min().whole()}–${it.max().whole()}%" }, last = true)
                }
            }

            // ---- action zone
            Spacer(Modifier.weight(0.6f))
            hint?.let { Text(it, style = Kp.type.label, color = c.amber, modifier = Modifier.padding(bottom = 10.dp)) }
            Row(Modifier.fillMaxWidth()) {
                PillButton("● Record", modifier = Modifier.weight(1f)) {
                    if (ui.connected && r != null) onRecord() else hint = "Connect the oximeter to record"
                }
                Spacer(Modifier.width(12.dp))
                PillButton("Spot-check", modifier = Modifier.weight(1f)) {
                    if (!onSpotCheck()) hint = "Need a steady reading to save a spot-check"
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

// ------------------------------------------------------------------ Recording

@Composable
fun RecordingScreen(ui: AppUiState, onStop: () -> Unit, onCancel: () -> Unit) {
    val c = Kp.colors
    val rec = ui.recording ?: return
    var now by remember { mutableLongStateOf(nowMillis()) }
    LaunchedEffect(rec.startedAtMillis) { while (true) { now = nowMillis(); delay(500) } }
    val elapsed = now - rec.startedAtMillis
    val steady = rec.samples.filter { it.storable && it.signal == SignalState.STEADY }
    val r = ui.latest

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(30.dp).border(1.dp, c.hairline, CircleShape), contentAlignment = Alignment.Center) {
                PillButton("✕", modifier = Modifier.size(30.dp), onClick = onCancel)
            }
            Text("Recording", style = Kp.type.label, color = c.text2, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(30.dp))
        }
        Spacer(Modifier.weight(0.5f))
        Text(elapsed.durationLabel(), style = Kp.type.display, color = c.text)
        Text("Session for ${ui.personName}", style = Kp.type.label, color = c.text2, modifier = Modifier.padding(top = 4.dp))

        Spacer(Modifier.weight(0.5f))
        Box(contentAlignment = Alignment.Center) {
            val progress = ((elapsed % 60_000L) / 60_000f)
            Canvas(Modifier.size(240.dp)) {
                val stroke = 2.dp.toPx()
                drawCircle(Color.White.copy(alpha = 0.07f), radius = size.minDimension / 2 - stroke, style = Stroke(stroke))
                drawArc(c.heart, -90f, 360f * progress, false, style = Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round),
                    topLeft = Offset(stroke, stroke), size = androidx.compose.ui.geometry.Size(size.width - 2 * stroke, size.height - 2 * stroke))
            }
            BioOrb(mode = orbMode(ui), pulseBpm = r?.pulseRateBpm, orbSize = 160.dp, accessibilityLabel = a11y(r)) {
                if (r != null) OrbValue(r, sub = "♥ ${r.pulseRateBpm.whole()} BPM")
            }
        }

        Spacer(Modifier.weight(0.6f))
        Panel {
            Row2("SpO₂ range so far", steady.mapNotNull { it.spo2Percent }.let { if (it.isEmpty()) "—" else "${it.min().whole()}–${it.max().whole()}%" })
            Row2("Pulse range so far", steady.mapNotNull { it.pulseRateBpm }.let { if (it.isEmpty()) "—" else "${it.min().whole()}–${it.max().whole()}" })
            Row2("Readings", "${rec.samples.size} (${steady.size} steady)", last = true)
        }
        Spacer(Modifier.weight(0.6f))
        PillButton("Stop & save", solid = true, modifier = Modifier.fillMaxWidth(), onClick = onStop)
        Spacer(Modifier.height(20.dp))
    }
}

// ------------------------------------------------------------------ Spot-check saved

@Composable
fun SpotCheckSavedScreen(sc: SpotCheck, onDone: () -> Unit, onHistory: () -> Unit) {
    val c = Kp.colors
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.weight(1f))
        BioOrb(mode = OrbMode.Signal(SignalState.MEASURING), pulseBpm = null, orbSize = 110.dp, accessibilityLabel = "Spot-check saved") {
            Text("✓", style = Kp.type.display, color = c.onTeal)
        }
        Text("Spot-check saved", style = Kp.type.title, color = c.text)
        Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 10.dp)) {
            Text("${sc.spo2.whole()}%", style = Kp.type.display, color = c.text)
            Text("  · ${sc.pulse.whole()} bpm", style = Kp.type.title, color = c.text)
        }
        Text(
            "${sc.atMillis.dayTimeLabel()} · " + if (sc.fromDevice) "from the oximeter" else "saved from live reading",
            style = Kp.type.label, color = c.text2, modifier = Modifier.padding(top = 4.dp),
        )
        if (sc.quality == Quality.SIMULATED) { Spacer(Modifier.height(10.dp)); Chip("✦ Simulated data", c.violet) }
        Spacer(Modifier.weight(1f))
        PillButton("Done", solid = true, modifier = Modifier.fillMaxWidth(), onClick = onDone)
        Spacer(Modifier.height(10.dp))
        PillButton("View history", modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp), onClick = onHistory)
    }
}

// ------------------------------------------------------------------ History

/** One row in the merged "Recent" list. */
private data class TimelineItem(val atMillis: Long, val title: String, val subtitle: String, val quality: Quality?, val weakSeconds: Int = 0)

private fun AppUiState.timeline(): List<TimelineItem> {
    val sessionItems = sessions.map { s ->
        TimelineItem(
            s.startedAtMillis,
            "Session · ${(s.endedAtMillis - s.startedAtMillis).durationLabel()}",
            "${s.startedAtMillis.dayTimeLabel()} · ${s.spo2Min.whole()}–${s.spo2Max.whole()}% · ${s.pulseMin.whole()}–${s.pulseMax.whole()} bpm",
            if (s.simulated) Quality.SIMULATED else null, s.weakSeconds,
        )
    }
    val spotItems = spotChecks.map { sc ->
        TimelineItem(
            sc.atMillis,
            "Spot-check · ${sc.spo2.whole()}% · ${sc.pulse.whole()} bpm",
            sc.atMillis.dayTimeLabel() + if (sc.fromDevice) " · from oximeter" else " · from live reading",
            sc.quality,
        )
    }
    return (sessionItems + spotItems).sortedByDescending { it.atMillis }
}

@Composable
fun HistoryScreen(ui: AppUiState) {
    val c = Kp.colors
    val pts = ui.historyPoints
    val simulated = pts.any { it.quality == Quality.SIMULATED } || ui.spotChecks.any { it.quality == Quality.SIMULATED }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val chartHeight = (maxHeight * 0.30f).coerceIn(180.dp, 280.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            // ---- header zone
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${if (ui.personName == "Me") "Your" else ui.personName + "'s"} readings", style = Kp.type.title, color = c.text)
                    Text("This session", style = Kp.type.label, color = c.text2, modifier = Modifier.padding(top = 2.dp))
                }
                if (simulated) Chip("✦ Simulated", c.violet)
            }

            // ---- summary (hero) card
            Spacer(Modifier.height(24.dp))
            val avgSpo2 = pts.map { it.spo2 }.takeIf { it.isNotEmpty() }?.average()
            val avgPulse = pts.mapNotNull { it.pulse }.takeIf { it.isNotEmpty() }?.average()
            Panel {
                Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    BioOrb(
                        mode = OrbMode.Signal(if (avgSpo2 == null) SignalState.MEASURING else SignalState.STEADY),
                        pulseBpm = avgPulse, orbSize = 52.dp, accessibilityLabel = "Average oxygen ${avgSpo2.oneDecimal()} percent",
                    )
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(if (avgSpo2 == null) "—" else "${avgSpo2.oneDecimal()}%", style = Kp.type.display.copy(fontSize = 34.sp), color = c.text)
                        Text("average SpO₂", style = Kp.type.label, color = c.text2)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        BeatingHeartValue(avgPulse, avgPulse.whole(), Kp.type.title)
                        Text("avg bpm", style = Kp.type.label, color = c.text2)
                    }
                }
                androidx.compose.material3.HorizontalDivider(color = c.hairline)
                Row2("Readings", "${pts.size + ui.spotChecks.size}")
                Row2("Time monitored", pts.firstOrNull()?.let { (nowMillis() - it.atMillis).durationLabel() } ?: "—", last = true)
            }

            // ---- timeline card
            Spacer(Modifier.height(24.dp))
            SectionLabel("Timeline")
            Panel {
                Spacer(Modifier.height(12.dp))
                Constellation(ui, chartHeight)
                Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    LegendDot(Color(0xFFCCFBF1), "Reading")
                    LegendDot(c.heart, "Spot-check")
                    LegendDot(c.amber, "Weak signal", ring = true)
                }
            }

            // ---- recent list
            Spacer(Modifier.height(24.dp))
            SectionLabel("Recent")
            val items = ui.timeline()
            Panel {
                if (items.isEmpty()) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 15.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("No sessions or spot-checks yet", style = Kp.type.body, color = c.text2, modifier = Modifier.weight(1f))
                        Text("Live ›", style = Kp.type.body, color = c.teal)
                    }
                } else {
                    items.take(20).forEachIndexed { i, it ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(it.title, style = Kp.type.body, color = c.text)
                                Text(it.subtitle, style = Kp.type.label, color = c.text2, modifier = Modifier.padding(top = 2.dp))
                            }
                            when {
                                it.quality != null -> qualityChip(it.quality)
                                it.weakSeconds > 0 -> Chip("Weak ${it.weakSeconds}s", c.amber)
                            }
                        }
                        if (i < minOf(items.size, 20) - 1) androidx.compose.material3.HorizontalDivider(color = c.hairline)
                    }
                }
            }
            Text("Kept until the app closes · saving to your phone is coming next",
                style = Kp.type.label, color = c.text2.copy(alpha = 0.6f), textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 24.dp))
        }
    }
}

@Composable
private fun LegendDot(color: Color, text: String, ring: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(8.dp).then(
                if (ring) Modifier.border(1.dp, color, CircleShape) else Modifier.background(color, CircleShape),
            ),
        )
        Text(text, style = Kp.type.label, color = Kp.colors.text2, modifier = Modifier.padding(start = 6.dp))
    }
}

/** Star map of readings over time (design: bio-orb-screens.html §5), with axes fitted to the data. */
@Composable
private fun Constellation(ui: AppUiState, height: Dp) {
    val c = Kp.colors
    val pts = ui.historyPoints
    val spots = ui.spotChecks
    if (pts.isEmpty() && spots.isEmpty()) {
        Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
            Text("Your first stars appear after about 30 seconds of live readings.", style = Kp.type.body, color = c.text2,
                textAlign = TextAlign.Center, modifier = Modifier.padding(24.dp))
        }
        return
    }
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val labelStyle = Kp.type.micro.copy(color = c.text2)
    val now = nowMillis()
    val start = minOf(pts.firstOrNull()?.atMillis ?: now, spots.firstOrNull()?.atMillis ?: now)
    val end = maxOf(now, start + 2 * 60_000L)
    val values = pts.map { it.spo2 } + spots.map { it.spo2 }
    val lo = kotlin.math.floor((values.min() - 2.0) / 2.0) * 2.0
    val yMin = lo.coerceIn(80.0, 94.0)
    val yMax = 100.0
    val yMid = (yMin + yMax) / 2

    Canvas(Modifier.fillMaxWidth().height(height)) {
        val left = 30.dp.toPx(); val right = size.width - 6.dp.toPx()
        val top = 8.dp.toPx(); val bottom = size.height - 22.dp.toPx()
        fun x(t: Long) = left + (right - left) * ((t - start).toFloat() / (end - start).toFloat())
        fun y(v: Double) = bottom - (bottom - top) * ((v.coerceIn(yMin, yMax) - yMin) / (yMax - yMin)).toFloat()

        // gridlines + SpO₂ labels
        for (v in listOf(yMax, yMid, yMin)) {
            drawLine(Color.White.copy(alpha = 0.07f), Offset(left, y(v)), Offset(right, y(v)), strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 6.dp.toPx())))
            val m = measurer.measure("${v.toInt()}", labelStyle)
            drawText(m, topLeft = Offset(0f, y(v) - m.size.height / 2f))
        }
        // time labels
        val times = listOf(start to start.timeLabel(), (start + end) / 2 to ((start + end) / 2).timeLabel(), end to "now")
        times.forEachIndexed { i, (t, label) ->
            val m = measurer.measure(label, labelStyle)
            val cx = when (i) { 0 -> left; 2 -> right - m.size.width; else -> x(t) - m.size.width / 2f }
            drawText(m, topLeft = Offset(cx, size.height - m.size.height.toFloat()))
        }
        // links
        for (i in 1 until pts.size) {
            if (pts[i].atMillis - pts[i - 1].atMillis <= 3 * 60_000L) {
                drawLine(c.teal.copy(alpha = 0.25f), Offset(x(pts[i - 1].atMillis), y(pts[i - 1].spo2)), Offset(x(pts[i].atMillis), y(pts[i].spo2)), strokeWidth = 1.dp.toPx())
            }
        }
        // stars
        for (p in pts) {
            val center = Offset(x(p.atMillis), y(p.spo2))
            if (p.quality == Quality.QUESTIONABLE) {
                drawCircle(c.amber, radius = 6.dp.toPx(), center = center, style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 3f))))
                drawCircle(c.amber.copy(alpha = 0.7f), radius = 2.dp.toPx(), center = center)
            } else {
                val b = ((p.spo2 - yMin) / (yMax - yMin)).coerceIn(0.0, 1.0).toFloat()
                drawCircle(c.teal.copy(alpha = 0.22f), radius = (6 + 3 * b).dp.toPx(), center = center)
                drawCircle(Color(0xFFCCFBF1).copy(alpha = 0.55f + 0.45f * b), radius = (2f + 1.5f * b).dp.toPx(), center = center)
            }
        }
        for (s in spots) {
            val center = Offset(x(s.atMillis), y(s.spo2))
            drawCircle(c.heart.copy(alpha = 0.25f), radius = 9.dp.toPx(), center = center)
            drawCircle(c.heart, radius = 3.5f.dp.toPx(), center = center)
        }
    }
}

// ------------------------------------------------------------------ Devices

@Composable
fun DevicesScreen(ui: AppUiState, onConnect: () -> Unit, onDisconnect: () -> Unit) {
    val c = Kp.colors
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(16.dp))
        Text("Devices", style = Kp.type.title, color = c.text)
        Spacer(Modifier.height(24.dp))

        if (ui.deviceId == null && !ui.connected) {
            Panel {
                Text(
                    ui.progress?.let { "${it.title}…" } ?: ui.connectError ?: "No device yet. Turn on your pulse oximeter and connect it.",
                    style = Kp.type.body, color = if (ui.progress == null && ui.connectError != null) c.amber else c.text2, modifier = Modifier.padding(vertical = 14.dp))
            }
            Spacer(Modifier.weight(1f))
            if (ui.progress != null) PillButton("Cancel", modifier = Modifier.fillMaxWidth(), onClick = onDisconnect)
            else PillButton("Connect oximeter", solid = true, modifier = Modifier.fillMaxWidth(), onClick = onConnect)
            Spacer(Modifier.height(20.dp))
            return@Column
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            BioOrb(mode = orbMode(ui), pulseBpm = ui.latest?.pulseRateBpm, orbSize = 56.dp, accessibilityLabel = "Device status")
            Column(Modifier.padding(start = 10.dp)) {
                Text(ui.friendlyDeviceName(), style = Kp.type.title, color = c.text)
                val state = if (ui.scanning) "Searching…" else when (val s = ui.session) {
                    is SessionState.Streaming -> "Connected"
                    is SessionState.Reconnecting -> "Reconnecting (attempt ${s.attempt})"
                    is SessionState.Connecting, is SessionState.Discovering, is SessionState.Configuring -> "Connecting…"
                    is SessionState.Failed -> "Couldn't connect"
                    is SessionState.Unsupported -> "Not a supported oximeter"
                    SessionState.Idle -> "Disconnected"
                }
                Text(state + (ui.profile?.batteryPercent?.let { " · Battery $it%" } ?: ""), style = Kp.type.body, color = c.text2, modifier = Modifier.padding(top = 2.dp))
            }
        }
        Spacer(Modifier.height(24.dp))
        val info = ui.profile?.info
        Panel {
            Row2("Manufacturer", info?.manufacturer ?: "—")
            Row2("Model", info?.model ?: "—")
            Row2("Serial", info?.serial ?: "—")
            Row2("Firmware", info?.firmware ?: "—")
            Row2("Last reading", ui.lastReceivedMillis?.timeLabel() ?: "—", last = true)
        }
        Spacer(Modifier.height(24.dp))
        SectionLabel("Supports")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            val caps = ui.profile?.capabilities.orEmpty()
            listOf(Capability.CONTINUOUS to "Live", Capability.SPOT_CHECK to "Spot-check", Capability.PERFUSION_INDEX to "Perfusion", Capability.STORED_RECORDS to "Stored")
                .forEach { (cap, label) -> Chip(label, if (cap in caps) c.teal else c.idle) }
        }

        // ---- action zone, anchored above the page dots
        Spacer(Modifier.weight(1f))
        if (ui.progress != null) {
            PillButton("Cancel", modifier = Modifier.fillMaxWidth(), onClick = onDisconnect)
        } else if (!ui.connected) {
            PillButton("Reconnect", solid = true, modifier = Modifier.fillMaxWidth(), onClick = onConnect)
        } else {
            PillButton("Disconnect", modifier = Modifier.fillMaxWidth(), onClick = onDisconnect)
        }
        Spacer(Modifier.height(20.dp))
    }
}
