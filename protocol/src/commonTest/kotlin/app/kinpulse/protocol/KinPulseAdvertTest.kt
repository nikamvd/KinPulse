package app.kinpulse.protocol

import app.kinpulse.protocol.codec.hexToBytes
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KinPulseAdvertTest {

    @Test fun encodesTheDocumentedLayout() {
        assertContentEquals(hexToBytes("4B 50 01 01 34 38 32 31"), KinPulseAdvert("4821", setupMode = true).encode())
        assertContentEquals(hexToBytes("4B 50 01 00 30 30 30 37"), KinPulseAdvert("0007", setupMode = false).encode())
    }

    @Test fun parsesBack() {
        assertEquals(KinPulseAdvert("4821", true), KinPulseAdvert.parse(hexToBytes("4B 50 01 01 34 38 32 31")))
        assertEquals(KinPulseAdvert("4821", false), KinPulseAdvert.parse(hexToBytes("4B 50 01 00 34 38 32 31")))
    }

    @Test fun ignoresOtherPeoplesData() {
        assertNull(KinPulseAdvert.parse(null))
        assertNull(KinPulseAdvert.parse(ByteArray(0)))
        assertNull(KinPulseAdvert.parse(hexToBytes("4B 50 01 01 34 38")))          // too short
        assertNull(KinPulseAdvert.parse(hexToBytes("4C 50 01 01 34 38 32 31")))    // not ours
        assertNull(KinPulseAdvert.parse(hexToBytes("4B 50 02 01 34 38 32 31")))    // unknown version
        assertNull(KinPulseAdvert.parse(hexToBytes("4B 50 01 01 34 38 32 41")))    // not digits
    }

    @Test fun labelIsTheLastFourDigitsOfTheSerial() {
        assertEquals("4821", KinPulseAdvert.labelOf("KP-SIM-004821"))
        assertEquals("0001", KinPulseAdvert.labelOf("SIM-0001"))
        assertNull(KinPulseAdvert.labelOf("ABC"))
        assertNull(KinPulseAdvert.labelOf(null))
    }
}
