package app.kinpulse.ui

import androidx.compose.ui.window.ComposeUIViewController
import app.kinpulse.ble.KableTransport
import app.kinpulse.devices.KeyValueStore
import app.kinpulse.devices.SavedDeviceStore
import app.kinpulse.devices.plx.KotlinxDeviceTimeConverter
import app.kinpulse.devices.plx.PlxHandler
import app.kinpulse.protocol.KinPulseAdvert
import kotlinx.coroutines.MainScope
import platform.Foundation.NSDate
import platform.Foundation.NSUserDefaults
import platform.Foundation.timeIntervalSince1970

private class UserDefaultsStore : KeyValueStore {
    private val defaults = NSUserDefaults.standardUserDefaults
    override fun get(key: String): String? = defaults.stringForKey(key)
    override fun put(key: String, value: String) = defaults.setObject(value, forKey = key)
}

/** Entry point called from the SwiftUI host (iosApp/ContentView.swift). */
fun MainViewController() = run {
    val scope = MainScope()
    val clock = { (NSDate().timeIntervalSince1970 * 1000).toLong() }
    val controller = AppController(
        transport = KableTransport(scope, KinPulseAdvert.COMPANY_ID),
        handler = PlxHandler(KotlinxDeviceTimeConverter(), clock = clock),
        scope = scope,
        clock = clock,
        store = SavedDeviceStore(UserDefaultsStore()),
    )
    controller.start()
    ComposeUIViewController { KinPulseApp(controller) }
}
