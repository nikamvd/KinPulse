package app.kinpulse.simulator

import app.kinpulse.protocol.KinPulseAdvert
import app.kinpulse.simulator.identity.SerialNumbers
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SerialNumbersTest {

    @Test fun createdSerialsAreUsable() {
        val random = Random(1)
        repeat(1_000) {
            val s = SerialNumbers.create(random = random)
            assertEquals(s, SerialNumbers.clean(s))
            assertNotNull(KinPulseAdvert.labelOf(s))
        }
    }

    @Test fun aNewOximeterAlwaysGetsADifferentLabel() {
        val random = Random(2)
        var last = SerialNumbers.create(random = random)
        repeat(1_000) {
            val next = SerialNumbers.create(last, random)
            assertNotEquals(KinPulseAdvert.labelOf(last), KinPulseAdvert.labelOf(next))
            last = next
        }
    }

    @Test fun typedSerialsAreTidiedOrRefused() {
        assertEquals("KP-SIM-994821", SerialNumbers.clean("  kp-sim-994821 "))
        assertNull(SerialNumbers.clean(""))
        assertNull(SerialNumbers.clean("KP-SIM-48A1"))
        assertNull(SerialNumbers.clean("KP SIM 4821"))
        assertNull(SerialNumbers.clean("KP-SIM-000000000000004821"))
    }
}
