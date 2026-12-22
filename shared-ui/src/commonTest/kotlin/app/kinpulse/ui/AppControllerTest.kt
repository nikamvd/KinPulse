package app.kinpulse.ui

import app.kinpulse.ble.Advertisement
import app.kinpulse.ble.BleTransport
import app.kinpulse.ble.BleUnavailableException
import app.kinpulse.ble.BleUuid
import app.kinpulse.ble.FakeGattConnection
import app.kinpulse.ble.GattConnection
import app.kinpulse.ble.LinkState
import app.kinpulse.devices.InMemoryKeyValueStore
import app.kinpulse.devices.SavedDeviceStore
import app.kinpulse.devices.plx.DeviceTimeConverter
import app.kinpulse.devices.plx.PlxHandler
import app.kinpulse.protocol.GattUuids
import app.kinpulse.protocol.KinPulseAdvert
import app.kinpulse.protocol.codec.hexToBytes
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A pretend room full of oximeters that can be switched on and off. */
private class Room : BleTransport {
    class Oximeter(var id: String, val serial: String, var on: Boolean = true, var setup: Boolean = false, val branded: Boolean = true) {
        var link: FakeGattConnection? = null
        fun switchOff() { on = false; link?.disconnect("off") }
    }

    val oximeters = mutableListOf<Oximeter>()
    var bluetoothOn = true
    var scanning = 0
    val connects = mutableListOf<String>()

    fun add(o: Oximeter) = o.also { oximeters += it }

    override fun scan(serviceFilter: Set<BleUuid>): Flow<Advertisement> = flow {
        if (!bluetoothOn) throw BleUnavailableException(BleUnavailableException.Reason.TURNED_OFF)
        scanning++
        try {
            while (true) {
                oximeters.filter { it.on && it.link == null }.forEach { o ->
                    val data = if (o.branded) KinPulseAdvert(o.serial.takeLast(4), o.setup).encode() else null
                    emit(Advertisement(o.id, "Pixel 9", -50, serviceFilter, data))
                }
                delay(100)
            }
        } finally { scanning-- }
    }

    override suspend fun connect(identifier: String): GattConnection {
        val o = oximeters.first { it.id == identifier }
        connects += o.serial
        if (!o.on) error("not reachable")
        val c = FakeGattConnection()
        c.services += listOf(BleUuid.of16(0x1822), BleUuid.of16(GattUuids.DEVICE_INFORMATION_SERVICE))
        c.readValues[BleUuid.of16(GattUuids.PLX_FEATURES)] = hexToBytes("00 00")
        c.readValues[BleUuid.of16(GattUuids.SERIAL_NUMBER)] = o.serial.encodeToByteArray()
        c.linkState.value = LinkState.Connected
        o.link = c
        return object : GattConnection by c {
            override suspend fun close() { c.close(); if (o.link === c) o.link = null }
        }
    }

    fun reading(o: Oximeter, hex: String = "00 62 00 48 00") =
        o.link!!.emit(BleUuid.of16(GattUuids.PLX_CONTINUOUS_MEASUREMENT), hexToBytes(hex))
}

class AppControllerTest {

    private val room = Room()
    private val disk = InMemoryKeyValueStore()

    private fun TestScope.controller() = AppController(
        room, PlxHandler(DeviceTimeConverter { null }, clock = { testScheduler.currentTime }),
        backgroundScope, { testScheduler.currentTime }, SavedDeviceStore(disk),
    )

    /** Walks the whole Add flow for one oximeter. */
    private suspend fun AppController.addOximeter(o: Room.Oximeter, name: String) {
        o.setup = true
        openAdd(); searchForNew()
        val found = (ui.first { (it.add as? AddState.Searching)?.found?.any { f -> f.identifier == o.id } == true }.add as AddState.Searching).found
        addDevice(found.first { it.identifier == o.id })
        ui.first { (it.add as? AddState.Connecting)?.step == 3 }
        room.reading(o)
        ui.first { it.add is AddState.Ready }
        completeAdd(name)
        o.setup = false
    }

    @Test fun doesNotTouchBluetoothUntilADeviceIsAdded() = runTest {
        room.add(Room.Oximeter("a", "KP-SIM-004821", setup = true))
        controller().start()
        delay(30_000)
        assertEquals(0, room.scanning)
        assertTrue(room.connects.isEmpty())
    }

    @Test fun addListShowsOnlyOximetersInSetupModeAndOtherMakes() = runTest {
        room.add(Room.Oximeter("a", "KP-SIM-004821", setup = true))
        room.add(Room.Oximeter("b", "KP-SIM-007730"))
        room.add(Room.Oximeter("c", "N-1", branded = false))
        val app = controller()
        app.openAdd(); app.searchForNew()
        delay(2_500)
        assertEquals(listOf("4821", null), assertIs<AddState.Searching>(app.ui.value.add).found.map { it.label })
        assertTrue(room.connects.isEmpty(), "nothing may connect before the user chooses")
    }

    @Test fun foundDeviceDisappearsWhenSwitchedOff() = runTest {
        val o = room.add(Room.Oximeter("a", "KP-SIM-004821", setup = true))
        val app = controller()
        app.openAdd(); app.searchForNew(); delay(2_000)
        o.on = false; delay(9_000)
        assertEquals(emptyList(), assertIs<AddState.Searching>(app.ui.value.add).found)
    }

    @Test fun nothingFoundStopsTheSearch() = runTest {
        val app = controller()
        app.openAdd(); app.searchForNew(); delay(21_000)
        assertIs<AddState.NotFound>(app.ui.value.add)
        assertEquals(0, room.scanning)
    }

    @Test fun notSeeingMineStopsTheSearchAndCanSearchAgain() = runTest {
        room.add(Room.Oximeter("a", "KP-SIM-004821", setup = true))
        val app = controller()
        app.openAdd(); app.searchForNew(); delay(2_000)
        app.showNotFound(); delay(1_000)
        assertIs<AddState.NotFound>(app.ui.value.add)
        assertEquals(0, room.scanning)
        app.searchForNew(); delay(2_000)
        assertEquals(1, assertIs<AddState.Searching>(app.ui.value.add).found.size)
    }

    @Test fun addingSavesTheDeviceAndShowsItsReadings() = runTest {
        val o = room.add(Room.Oximeter("a", "KP-SIM-004821"))
        val app = controller()
        app.addOximeter(o, "  Aai's oximeter ")
        val saved = SavedDeviceStore(disk).load().single()
        assertEquals("Aai's oximeter", saved.name)
        assertEquals("KP-SIM-004821", saved.key)
        assertEquals("4821", saved.label)
        assertTrue(app.ui.value.connected)
        assertEquals(98.0, app.ui.value.latest?.spo2Percent)
        assertNull(app.ui.value.add)
    }

    @Test fun setupContinuesWithoutAFinger() = runTest {
        val o = room.add(Room.Oximeter("a", "KP-SIM-004821", setup = true))
        val app = controller()
        app.openAdd(); app.searchForNew(); delay(500)
        app.addDevice((app.ui.value.add as AddState.Searching).found.single())
        delay(9_000)
        assertNull(assertIs<AddState.Ready>(app.ui.value.add).firstReading)
        assertNotNull(o.link)
    }

    @Test fun cancellingHalfwaySavesNothing() = runTest {
        val o = room.add(Room.Oximeter("a", "KP-SIM-004821", setup = true))
        val app = controller()
        app.openAdd(); app.searchForNew(); delay(500)
        app.addDevice((app.ui.value.add as AddState.Searching).found.single()); delay(1_000)
        app.closeAdd(); delay(20_000)
        assertTrue(app.ui.value.devices.isEmpty())
        assertNull(app.ui.value.add)
        assertNull(o.link, "the connection must be let go")
    }

    @Test fun addingTheSameOximeterTwiceKeepsOneEntry() = runTest {
        val o = room.add(Room.Oximeter("a", "KP-SIM-004821"))
        val app = controller()
        app.addOximeter(o, "First"); app.addOximeter(o, "Second")
        assertEquals(listOf("Second"), app.ui.value.devices.map { it.name })
    }

    @Test fun reconnectsByItselfAfterAnAppRestartEvenWithANewAddress() = runTest {
        val o = room.add(Room.Oximeter("a", "KP-SIM-004821"))
        controller().also { it.addOximeter(o, "Mine"); it.openAdd(); it.searchForNew() } // lets go of the link
        delay(1_000)
        o.id = "a2"
        val second = controller()
        second.start()
        second.ui.first { it.connected }
        assertEquals("a2", second.ui.value.devices.single().identifier)
    }

    @Test fun neverConnectsToSomeoneElsesOximeter() = runTest {
        val mine = room.add(Room.Oximeter("a", "KP-SIM-004821"))
        val app = controller()
        app.addOximeter(mine, "Mine")
        mine.switchOff()
        room.connects.clear()
        room.add(Room.Oximeter("n", "KP-SIM-007730"))
        delay(60_000)
        assertTrue(room.connects.isEmpty())
        assertFalse(app.ui.value.connected)
    }

    @Test fun sameLastFourDigitsAreToldApartBySerial() = runTest {
        val mine = room.add(Room.Oximeter("a", "KP-SIM-004821"))
        val app = controller()
        app.addOximeter(mine, "Mine")
        mine.switchOff()
        val twin = room.add(Room.Oximeter("t", "KP-SIM-994821"))
        delay(30_000)
        assertFalse(app.ui.value.connected)
        assertNull(app.ui.value.latest)
        assertEquals(1, room.connects.count { it == twin.serial }, "checked once, then ignored")
        mine.on = true
        app.ui.first { it.connected }
        assertNotNull(mine.link)
    }

    @Test fun switchingOffLooksCalmAndComingBackIsAutomatic() = runTest {
        val o = room.add(Room.Oximeter("a", "KP-SIM-004821"))
        val app = controller()
        app.addOximeter(o, "Mine")
        o.switchOff(); delay(2_000)
        assertTrue(app.ui.value.recovering)
        delay(20_000)
        assertFalse(app.ui.value.recovering)
        assertNull(app.ui.value.latest)
        assertNull(app.ui.value.progress)
        delay(600_000) // ten minutes later it still notices
        o.on = true
        app.ui.first { it.connected }
    }

    @Test fun bluetoothOffIsReportedAndRecovers() = runTest {
        val o = room.add(Room.Oximeter("a", "KP-SIM-004821"))
        val app = controller()
        app.addOximeter(o, "Mine")
        room.bluetoothOn = false; o.switchOff(); delay(25_000)
        assertEquals(BluetoothProblem.TURNED_OFF, app.ui.value.bluetooth)
        room.bluetoothOn = true; o.on = true
        app.ui.first { it.connected }
        assertNull(app.ui.value.bluetooth)
    }

    @Test fun removeWhileConnectedKeepsReadingsByDefault() = runTest {
        val o = room.add(Room.Oximeter("a", "KP-SIM-004821"))
        val app = controller()
        app.addOximeter(o, "Mine")
        app.saveSpotCheck(); app.dismissSaved()
        val key = app.ui.value.devices.single().key
        assertTrue(app.ui.value.readingCount(key) > 0)
        app.remove(key, deleteReadings = false); delay(30_000)
        assertNull(o.link)
        assertNull(app.ui.value.latest)
        assertEquals(1, app.ui.value.spotChecks.size)
        assertTrue(SavedDeviceStore(disk).load().isEmpty())
        assertEquals(0, room.scanning)
    }

    @Test fun removeWhileItIsLostCanDeleteItsReadingsOnly() = runTest {
        val a = room.add(Room.Oximeter("a", "KP-SIM-004821"))
        val b = room.add(Room.Oximeter("b", "KP-SIM-007730"))
        val app = controller()
        app.addOximeter(a, "A"); app.saveSpotCheck(); app.dismissSaved(); a.switchOff(); delay(20_000)
        app.addOximeter(b, "B"); app.saveSpotCheck(); app.dismissSaved()
        app.remove("KP-SIM-004821", deleteReadings = true); delay(1_000)
        assertEquals(listOf<String?>("KP-SIM-007730"), app.ui.value.spotChecks.map { it.deviceKey })
        assertTrue(app.ui.value.connected, "the other oximeter stays connected")
    }

    @Test fun autoConnectOffLetsGoAndStaysOff() = runTest {
        val o = room.add(Room.Oximeter("a", "KP-SIM-004821"))
        val app = controller()
        app.addOximeter(o, "Mine")
        app.setAutoConnect("KP-SIM-004821", false); delay(30_000)
        assertNull(o.link)
        assertFalse(app.ui.value.connected)
        app.setAutoConnect("KP-SIM-004821", true)
        app.ui.first { it.connected }
    }
}
