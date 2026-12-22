package app.kinpulse.simulator

import app.kinpulse.protocol.plx.DeviceSensorStatus
import app.kinpulse.protocol.plx.MeasurementStatus
import app.kinpulse.protocol.plx.PlxCodec
import app.kinpulse.simulator.scenario.Scenario
import app.kinpulse.simulator.scenario.ScenarioEngine
import app.kinpulse.simulator.scenario.SimConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScenarioEngineTest {

    @Test fun everyScenarioEncodesWithinMtuAndRoundTrips() {
        val e = ScenarioEngine()
        for (s in Scenario.entries) {
            e.switchTo(s, 0.0)
            repeat(130) { t ->
                val sample = e.tick(t.toDouble(), SimConfig(reportFastSlow = true))
                val bytes = PlxCodec.encodeContinuous(sample.measurement)
                assertTrue(bytes.size <= 20, "$s produced ${bytes.size} bytes")
                assertEquals(sample.measurement, PlxCodec.decodeContinuous(bytes))
            }
        }
    }

    @Test fun testingFlagIsSetByDefault() {
        val m = ScenarioEngine().tick(0.0, SimConfig()).measurement
        assertTrue(MeasurementStatus.DATA_FOR_TESTING in m.measurementStatus!!)
    }

    @Test fun fingerOutSendsUnavailableNaN() {
        val e = ScenarioEngine().apply { switchTo(Scenario.FINGER_OUT, 0.0) }
        val s = e.tick(1.0, SimConfig())
        assertNull(s.spo2); assertNull(s.measurement.normal.spo2.toDoubleOrNull())
        assertTrue(MeasurementStatus.MEASUREMENT_UNAVAILABLE in s.measurement.measurementStatus!!)
        assertTrue(DeviceSensorStatus.SENSOR_UNCONNECTED_TO_USER in s.measurement.deviceSensorStatus!!)
    }

    @Test fun desaturationDipsAndRecovers() {
        val e = ScenarioEngine().apply { switchTo(Scenario.DESATURATION, 0.0) }
        val values = (0..120).map { e.tick(it.toDouble(), SimConfig()).spo2!! }
        assertTrue(values.min() <= 86.0, "min was ${values.min()}")
        assertTrue(values.last() >= 95.0)
    }
}
