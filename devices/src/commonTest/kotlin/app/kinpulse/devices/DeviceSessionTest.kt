package app.kinpulse.devices

import app.kinpulse.ble.BleUuid
import app.kinpulse.ble.FakeTransport
import app.kinpulse.devices.plx.DeviceTimeConverter
import app.kinpulse.devices.plx.PlxHandler
import app.kinpulse.domain.DeviceId
import app.kinpulse.domain.PulseOxReading
import app.kinpulse.protocol.GattUuids
import app.kinpulse.protocol.codec.hexToBytes
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DeviceSessionTest {

    private val handler = PlxHandler(DeviceTimeConverter { null }, clock = { 0L })

    private fun transport(withPlx: Boolean = true) = FakeTransport().also { t ->
        if (withPlx) t.connection.services += BleUuid.of16(0x1822)
        t.connection.readValues[BleUuid.of16(GattUuids.PLX_FEATURES)] = hexToBytes("00 00")
    }

    @Test fun backoffDoublesAndCaps() {
        val b = Backoff(baseMillis = 1_000, maxDelayMillis = 30_000)
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L), (1..7).map(b::delayFor))
    }

    @Test fun streamsThenReconnectsAfterDisconnect() = runTest {
        val t = transport()
        val session = DeviceSession(t, handler, DeviceId("SIM"), backgroundScope, Backoff(baseMillis = 10, maxAttempts = 3))
        val firstReading = backgroundScope.launch { session.readings.first() }
        session.start()

        session.state.first { it is SessionState.Streaming }
        t.connection.emit(BleUuid.of16(GattUuids.PLX_CONTINUOUS_MEASUREMENT), hexToBytes("00 62 00 48 00"))
        firstReading.join()

        t.connection.disconnect("out of range")
        val reconnecting = session.state.first { it is SessionState.Reconnecting } as SessionState.Reconnecting
        assertEquals(1, reconnecting.attempt)
        session.stop()
    }

    @Test fun deviceWithoutPlxServiceIsUnsupported() = runTest {
        val session = DeviceSession(transport(withPlx = false), handler, DeviceId("X"), backgroundScope)
        session.start()
        assertTrue(session.state.first { it is SessionState.Unsupported } is SessionState.Unsupported)
    }
}
