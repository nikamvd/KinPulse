package app.kinpulse.simulator.identity

import android.content.Context

/** Keeps the serial between runs, like a number set in the factory. Reinstalling creates a new one. */
class IdentityStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("identity", Context.MODE_PRIVATE)

    fun loadOrCreate(): String = prefs.getString(KEY, null) ?: SerialNumbers.create().also(::save)

    fun save(serial: String) = prefs.edit().putString(KEY, serial).apply()

    private companion object { const val KEY = "serial" }
}
