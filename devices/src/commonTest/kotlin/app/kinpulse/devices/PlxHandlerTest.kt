package app.kinpulse.devices

import app.kinpulse.ble.Advertisement
import app.kinpulse.ble.BleUuid
import app.kinpulse.ble.FakeTransport
import app.kinpulse.devices.plx.DeviceTimeConverter
import app.kinpulse.devices.plx.PlxHandler
import app.kinpulse.domain.Capability
import app.kinpulse.domain.DeviceId
import app.kinpulse.domain.PulseOxReading
import app.kinpulse.domain.Quality
import app.kinpulse.domain.SignalState
import app.kinpulse.domain.TimeSource
import app.kinpulse.protocol.GattUuids
import app.kinpulse.protocol.codec.hexToBytes
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlxHandlerTest {

    private val id = DeviceId("SIM-PLX-01")
    private val fixedConverter = DeviceTimeConverter { 1_000_000L }
    private val handler = PlxHandler(fixedConverter, clock = { 42L })

    private fun fakeDevice(): FakeTransport {
        val t = FakeTransport(listOf(Advertisement("SIM-PLX-01", "SIM-PLX-01", -40, setOf(BleUuid.of16(0x1822)))))
        t.connection.services += setOf(BleUuid.of16(0x1822), BleUuid.of16(0x180A), BleUuid.of16(0x180F))
        t.connection.readValues[BleUuid.of16(GattUuids.PLX_FEATURES)] = hexToBytes("4B 00 60 E8 60 0C 00")
        t.connection.readValues[BleUuid.of16(GattUuids.MANUFACTURER_NAME)] = "KinPulse".encodeToByteArray()
        t.connection.readValues[BleUuid.of16(GattUuids.BATTERY_LEVEL)] = byteArrayOf(82)
        return t
    }

    @Test fun configureReadsFeaturesInfoAndBattery() = runTest {
        val t = fakeDevice()
        val profile = handler.configure(t.connect("SIM-PLX-01"))
        assertEquals("KinPulse", profile.info.manufacturer)
        assertEquals(82, profile.batteryPercent)
        assertTrue(Capability.PERFUSION_INDEX in profile.capabilities)
        assertTrue(Capability.TIMESTAMP in profile.capabilities)
        assertFalse(Capability.STORED_RECORDS in profile.capabilities)
    }

    @Test fun simulatedContinuousReadingIsSteadyButMarkedSimulated() = runTest {
        val t = fakeDevice()
        val c = t.connect("SIM-PLX-01")
        t.connection.emit(BleUuid.of16(GattUuids.PLX_CONTINUOUS_MEASUREMENT), hexToBytes("1C 62 00 48 00 00 08 00 00 00 23 F0"))
        val r = handler.readings(c, id).first() as PulseOxReading
        assertEquals(98.0, r.spo2Percent); assertEquals(72.0, r.pulseRateBpm); assertEquals(3.5, r.perfusionIndexPercent)
        assertEquals(SignalState.STEADY, r.signal)
        assertEquals(Quality.SIMULATED, r.quality)
        assertTrue(r.storable)
        assertEquals(TimeSource.RECEIVED, r.timeSource)
    }

    @Test fun fingerRemovedIsNotStorable() = runTest {
        val t = fakeDevice()
        val c = t.connect("SIM-PLX-01")
        t.connection.emit(BleUuid.of16(GattUuids.PLX_CONTINUOUS_MEASUREMENT), hexToBytes("0C FF 07 FF 07 00 20 00 08 00"))
        val r = handler.readings(c, id).first() as PulseOxReading
        assertEquals(SignalState.NO_FINGER, r.signal)
        assertFalse(r.storable)
    }

    @Test fun lowPerfusionIsWeakAndQuestionable() = runTest {
        val t = fakeDevice()
        val c = t.connect("SIM-PLX-01")
        t.connection.emit(BleUuid.of16(GattUuids.PLX_CONTINUOUS_MEASUREMENT), hexToBytes("08 5E 00 50 00 20 00 00"))
        val r = handler.readings(c, id).first() as PulseOxReading
        assertEquals(SignalState.WEAK, r.signal)
        assertEquals(Quality.QUESTIONABLE, r.quality)
        assertTrue(r.storable)
    }

    @Test fun spotCheckUsesDeviceTimestamp() = runTest {
        val t = fakeDevice()
        val c = t.connect("SIM-PLX-01")
        t.connection.emit(BleUuid.of16(GattUuids.PLX_SPOT_CHECK_MEASUREMENT), hexToBytes("01 61 00 50 00 EA 07 0C 15 0A 1E 00"))
        val r = handler.readings(c, id).first() as PulseOxReading
        assertEquals(PulseOxReading.Kind.SPOT_CHECK, r.kind)
        assertEquals(TimeSource.DEVICE, r.timeSource)
        assertEquals(1_000_000L, r.measuredAtMillis)
        assertEquals(Quality.VALID, r.quality)
    }

    @Test fun malformedPacketIsSkippedNotFatal() = runTest {
        var errors = 0
        val h = PlxHandler(fixedConverter, clock = { 0L }, onParseError = { _, _, _ -> errors++ })
        val t = fakeDevice()
        val c = t.connect("SIM-PLX-01")
        val ch = BleUuid.of16(GattUuids.PLX_CONTINUOUS_MEASUREMENT)
        t.connection.emit(ch, hexToBytes("00 62"))            // truncated
        t.connection.emit(ch, hexToBytes("00 62 00 48 00"))   // valid
        val readings = h.readings(c, id).take(1).toList()
        assertEquals(1, readings.size)
        assertEquals(1, errors)
    }
}
