package app.kinpulse.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import app.kinpulse.ui.components.PagerDots
import app.kinpulse.ui.screens.AddOximeterScreen
import app.kinpulse.ui.screens.DeviceDetailScreen
import app.kinpulse.ui.screens.DevicesScreen
import app.kinpulse.ui.screens.HistoryScreen
import app.kinpulse.ui.screens.HomeScreen
import app.kinpulse.ui.screens.LiveScreen
import app.kinpulse.ui.screens.RecordingScreen
import app.kinpulse.ui.screens.RemovedScreen
import app.kinpulse.ui.screens.SpotCheckSavedScreen
import app.kinpulse.ui.theme.Kp
import app.kinpulse.ui.theme.KpTheme
import kotlinx.coroutines.launch

private val PAGES = listOf("Home", "Live", "History", "Devices")

/** Root composable shared by Android and iOS. */
@Composable
fun KinPulseApp(controller: AppController, reduceMotion: Boolean = false) {
    KpTheme(reduceMotion = reduceMotion) {
        val ui by controller.ui.collectAsState()
        val pager = rememberPagerState(pageCount = { PAGES.size })
        val scope = rememberCoroutineScope()
        fun goTo(page: Int) { scope.launch { pager.animateScrollToPage(page) } }
        val c = Kp.colors
        var openDevice by remember { mutableStateOf<String?>(null) }
        var showRemoved by remember { mutableStateOf(false) }

        Box(
            Modifier.fillMaxSize().background(
                Brush.radialGradient(listOf(c.deep, c.space), center = Offset(540f, 700f), radius = 1700f),
            ),
        ) {
            // Full-screen flows sit above the pager.
            val overlay = when {
                ui.add != null -> "add"
                ui.recording != null -> "recording"
                ui.justSaved != null -> "saved"
                showRemoved -> "removed"
                openDevice != null -> "device"
                else -> "pager"
            }
            AnimatedContent(overlay, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "overlay") { mode ->
                Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                    when (mode) {
                        "add" -> ui.add?.let { state ->
                            AddOximeterScreen(
                                state,
                                batteryPercent = ui.profile?.batteryPercent,
                                onSearch = controller::searchForNew,
                                onNotListed = controller::showNotFound,
                                onChoose = controller::addDevice,
                                onFinish = { name -> controller.completeAdd(name); goTo(0) },
                                onClose = controller::closeAdd,
                            )
                        }
                        "device" -> ui.devices.firstOrNull { it.key == openDevice }?.let { device ->
                            DeviceDetailScreen(
                                ui, device,
                                onRename = { controller.rename(device.key, it) },
                                onAutoConnect = { controller.setAutoConnect(device.key, it) },
                                onRemove = { deleteReadings -> controller.remove(device.key, deleteReadings); showRemoved = true; openDevice = null },
                                onClose = { openDevice = null },
                            )
                        }
                        "removed" -> RemovedScreen(onDone = { showRemoved = false })
                        "recording" -> RecordingScreen(ui, onStop = controller::stopRecording, onCancel = controller::cancelRecording)
                        "saved" -> ui.justSaved?.let { sc ->
                            SpotCheckSavedScreen(
                                sc,
                                onDone = controller::dismissSaved,
                                onHistory = { controller.dismissSaved(); goTo(2) },
                            )
                        }
                        else -> Column(Modifier.fillMaxSize()) {
                            HorizontalPager(state = pager, modifier = Modifier.weight(1f)) { page ->
                                when (page) {
                                    0 -> HomeScreen(ui, onAdd = controller::openAdd)
                                    1 -> LiveScreen(ui, onRecord = controller::startRecording, onSpotCheck = controller::saveSpotCheck)
                                    2 -> HistoryScreen(ui)
                                    else -> DevicesScreen(ui, onAdd = controller::openAdd, onOpen = { openDevice = it })
                                }
                            }
                            PagerDots(selected = pager.currentPage, labels = PAGES) { goTo(it) }
                        }
                    }
                }
            }
        }
    }
}
