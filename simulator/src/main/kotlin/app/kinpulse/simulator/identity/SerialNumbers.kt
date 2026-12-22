package app.kinpulse.simulator.identity

import app.kinpulse.protocol.KinPulseAdvert
import kotlin.random.Random

/** Serial numbers for the pretend oximeter, e.g. KP-SIM-004821. The last four digits are its label. */
object SerialNumbers {
    const val PREFIX = "KP-SIM-"
    const val MAX_LENGTH = 20
    private val ALLOWED = Regex("[A-Z0-9-]+")

    /** A new "factory" serial whose label differs from [previous], so the change is visible. */
    fun create(previous: String? = null, random: Random = Random.Default): String {
        while (true) {
            val serial = PREFIX + random.nextInt(0, 1_000_000).toString().padStart(6, '0')
            if (KinPulseAdvert.labelOf(serial) != KinPulseAdvert.labelOf(previous)) return serial
        }
    }

    /** Tidies typed input; null when it can't be used as a serial. */
    fun clean(typed: String): String? =
        typed.trim().uppercase().takeIf { it.length <= MAX_LENGTH && ALLOWED.matches(it) && KinPulseAdvert.labelOf(it) != null }
}
