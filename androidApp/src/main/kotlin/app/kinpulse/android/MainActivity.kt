package app.kinpulse.android

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import app.kinpulse.ble.KableTransport
import app.kinpulse.devices.plx.KotlinxDeviceTimeConverter
import app.kinpulse.devices.plx.PlxHandler
import app.kinpulse.ui.AppController
import app.kinpulse.ui.KinPulseApp

class MainActivity : ComponentActivity() {

    private lateinit var controller: AppController

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        if (results.values.all { it }) controller.connectFirstDevice()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        controller = AppController(
            transport = KableTransport(lifecycleScope),
            handler = PlxHandler(
                timeConverter = KotlinxDeviceTimeConverter(),
                clock = System::currentTimeMillis,
                onParseError = { ch, bytes, e -> android.util.Log.w("KinPulse", "Bad 0x${ch.toString(16)} packet ${bytes.size}B: ${e.message}") },
            ),
            scope = lifecycleScope,
            clock = System::currentTimeMillis,
        )

        // Respect the system "remove animations" setting (design-tokens.md §4, reduce motion).
        val reduceMotion = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

        setContent { KinPulseApp(controller, reduceMotion = reduceMotion) }

        permissionLauncher.launch(requiredPermissions())
    }

    private fun requiredPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
}
