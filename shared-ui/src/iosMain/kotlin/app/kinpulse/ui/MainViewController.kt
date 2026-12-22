package app.kinpulse.ui

import androidx.compose.ui.window.ComposeUIViewController
import app.kinpulse.ble.KableTransport
import app.kinpulse.devices.plx.KotlinxDeviceTimeConverter
import app.kinpulse.devices.plx.PlxHandler
import kotlinx.coroutines.MainScope
import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970

/** Entry point called from the SwiftUI host (iosApp/ContentView.swift). */
fun MainViewController() = run {
    val scope = MainScope()
    val clock = { (NSDate().timeIntervalSince1970 * 1000).toLong() }
    val controller = AppController(
        transport = KableTransport(scope),
        handler = PlxHandler(KotlinxDeviceTimeConverter(), clock = clock),
        scope = scope,
        clock = clock,
    )
    ComposeUIViewController { KinPulseApp(controller) }
}
