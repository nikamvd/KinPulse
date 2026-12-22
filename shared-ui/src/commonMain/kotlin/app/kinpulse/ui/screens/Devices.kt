package app.kinpulse.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.kinpulse.domain.SavedDevice
import app.kinpulse.domain.SignalState
import app.kinpulse.ui.AppUiState
import app.kinpulse.ui.components.BioOrb
import app.kinpulse.ui.components.Chevron
import app.kinpulse.ui.components.FlowBar
import app.kinpulse.ui.components.ListRow
import app.kinpulse.ui.components.MiniOrb
import app.kinpulse.ui.components.OrbMode
import app.kinpulse.ui.components.Panel
import app.kinpulse.ui.components.PillButton
import app.kinpulse.ui.components.RadioRow
import app.kinpulse.ui.components.Row2
import app.kinpulse.ui.components.dayTimeLabel
import app.kinpulse.ui.theme.Kp

private fun AppUiState.stateOf(d: SavedDevice): String = when {
    isLive(d) -> "live now"
    d.key == activeKey && recovering -> "reconnecting…"
    d.key == activeKey && progress != null -> "connecting…"
    !d.autoConnect -> "paused"
    else -> "off"
}

@Composable
fun DevicesScreen(ui: AppUiState, onAdd: () -> Unit, onOpen: (String) -> Unit) {
    val c = Kp.colors
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(16.dp))
        Text("Devices", style = Kp.type.title, color = c.text)
        Spacer(Modifier.height(24.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (ui.devices.isEmpty()) {
                Panel { Text("No oximeter yet. Add yours once, and KinPulse will connect to it by itself.", style = Kp.type.body, color = c.text2, modifier = Modifier.padding(vertical = 14.dp)) }
            } else {
                Panel {
                    ui.devices.forEachIndexed { i, d ->
                        ListRow(
                            title = d.name,
                            subtitle = listOfNotNull(d.label, ui.stateOf(d)).joinToString(" · "),
                            last = i == ui.devices.lastIndex,
                            onClick = { onOpen(d.key) },
                            lead = { MiniOrb(on = ui.isLive(d)) },
                            trail = { Chevron() },
                        )
                    }
                }
                Text("Oximeters connect by themselves when they turn on.", style = Kp.type.label, color = c.text2, modifier = Modifier.padding(top = 14.dp, start = 4.dp))
            }
        }
        PillButton("Add oximeter", solid = true, modifier = Modifier.fillMaxWidth(), onClick = onAdd)
        Spacer(Modifier.height(20.dp))
    }
}

/** Details of one oximeter, and the steps for removing it. */
@Composable
fun DeviceDetailScreen(
    ui: AppUiState,
    device: SavedDevice,
    onRename: (String) -> Unit,
    onAutoConnect: (Boolean) -> Unit,
    onRemove: (deleteReadings: Boolean) -> Unit,
    onClose: () -> Unit,
) {
    var confirming by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 20.dp)) {
        if (confirming) ConfirmRemove(device, ui.readingCount(device.key), onRemove) { confirming = false }
        else Details(ui, device, onRename, onAutoConnect, onRemove = { confirming = true }, onClose = onClose)
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun ColumnScope.Details(
    ui: AppUiState, device: SavedDevice, onRename: (String) -> Unit, onAutoConnect: (Boolean) -> Unit, onRemove: () -> Unit, onClose: () -> Unit,
) {
    val c = Kp.colors
    var name by remember(device.key) { mutableStateOf(device.name) }
    val live = ui.isLive(device)
    FlowBar("‹", "Back", "Devices") { onRename(name); onClose() }
    Spacer(Modifier.height(20.dp))
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MiniOrb(on = live, size = 56.dp)
            Column(Modifier.padding(start = 16.dp)) {
                Text(device.name, style = Kp.type.title, color = c.text)
                val battery = ui.profile?.batteryPercent?.takeIf { live }?.let { " · battery $it%" }.orEmpty()
                Text(ui.stateOf(device).replaceFirstChar { it.uppercase() } + battery, style = Kp.type.label, color = c.text2, modifier = Modifier.padding(top = 3.dp))
            }
        }
        Spacer(Modifier.height(24.dp))
        Text("Name", style = Kp.type.label, color = c.text2, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        NameField(name) { name = it }
        Spacer(Modifier.height(16.dp))
        Panel {
            ListRow(
                "Connect automatically",
                if (device.autoConnect) "Joins whenever it turns on" else "Paused. KinPulse won't connect to it",
                last = true,
            ) {
                Switch(
                    checked = device.autoConnect, onCheckedChange = onAutoConnect,
                    colors = SwitchDefaults.colors(checkedTrackColor = c.teal, checkedThumbColor = c.onTeal),
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Panel {
            Row2("Label ends in", device.label ?: "—")
            Row2("Serial number", device.serial ?: "—")
            Row2("Model", listOfNotNull(device.manufacturer, device.model).joinToString(" ").ifBlank { "—" })
            Row2("Software", device.firmware ?: "—")
            Row2("Added", device.addedAtMillis.dayTimeLabel())
            Row2("Last connected", device.lastSeenAtMillis.dayTimeLabel(), last = true)
        }
        Spacer(Modifier.height(20.dp))
    }
    DangerButton("Remove oximeter", solid = false) { onRename(name); onRemove() }
}

@Composable
private fun ColumnScope.ConfirmRemove(device: SavedDevice, readings: Int, onRemove: (Boolean) -> Unit, onCancel: () -> Unit) {
    var delete by remember { mutableStateOf(false) }
    FlowBar("‹", "Back", device.name, onCancel)
    Spacer(Modifier.weight(1f))
    Text("Remove ${device.name}?", style = Kp.type.title, color = Kp.colors.text)
    Text("This phone will stop connecting to it. You can add it again later.", style = Kp.type.body, color = Kp.colors.text2, modifier = Modifier.padding(top = 8.dp))
    Spacer(Modifier.height(20.dp))
    if (readings > 0) {
        Panel {
            RadioRow("Keep the readings", "They stay in your history", selected = !delete) { delete = false }
            RadioRow("Delete the readings too", "This can't be undone", selected = delete, last = true) { delete = true }
        }
        Spacer(Modifier.height(24.dp))
    }
    DangerButton(if (delete) "Remove and delete readings" else "Remove oximeter", solid = true) { onRemove(delete) }
    Spacer(Modifier.height(12.dp))
    PillButton("Cancel", modifier = Modifier.fillMaxWidth(), onClick = onCancel)
}

@Composable
private fun DangerButton(text: String, solid: Boolean, onClick: () -> Unit) {
    val c = Kp.colors
    Box(
        Modifier.fillMaxWidth().height(54.dp)
            .background(if (solid) c.heart else c.heart.copy(alpha = 0.08f), CircleShape)
            .border(1.dp, c.heart.copy(alpha = if (solid) 1f else 0.5f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = Kp.type.body, color = if (solid) c.space else c.heart) }
}

/** Shown after removing, for people who are giving the oximeter away. */
@Composable
fun RemovedScreen(onDone: () -> Unit) {
    val c = Kp.colors
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.weight(1f))
        BioOrb(OrbMode.Signal(SignalState.NO_FINGER), pulseBpm = null, orbSize = 130.dp, accessibilityLabel = "Removed") {
            Text("✓", style = Kp.type.display, color = c.text)
        }
        Spacer(Modifier.height(20.dp))
        Text("Oximeter removed", style = Kp.type.title, color = c.text)
        Text("KinPulse won't connect to it any more.", style = Kp.type.body, color = c.text2, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        Spacer(Modifier.height(28.dp))
        Panel {
            ListRow("Giving it to someone else?", "Reset it first: hold its button for 10 seconds, until the light flashes twice.", last = true)
        }
        Spacer(Modifier.weight(1f))
        PillButton("Done", solid = true, modifier = Modifier.fillMaxWidth(), onClick = onDone)
        Spacer(Modifier.height(20.dp))
    }
}
