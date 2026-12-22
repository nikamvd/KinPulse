package app.kinpulse.data

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver

/** In-memory database for desktop tests. */
actual class DriverFactory {
    actual fun create(): SqlDriver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { KinPulseDatabase.Schema.create(it) }
}
