package app.closer

import android.app.Application
import android.content.Context
import androidx.room3.Room
import androidx.work.Configuration
import androidx.sqlite.driver.AndroidSQLiteDriver
import app.closer.data.AddressBook
import app.closer.data.BeeperSource
import app.closer.data.CallLogSource
import app.closer.data.Db
import app.closer.data.PhoneCalendar
import app.closer.data.Repository
import app.closer.data.SmsMmsSource
import app.closer.work.DailyCheck
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

class CloserApp : Application(), Configuration.Provider {
    override val workManagerConfiguration get() = Configuration.Builder().build()

    /** For work that must finish even if the screen or service that started it goes away. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val clock: Clock = PhoneClock

    val repository by lazy {
        // The file is called after the app ID, which is older than the name Closer. Another name would start empty.
        val db = Room.databaseBuilder(this, Db::class.java, packageName.substringAfterLast('.') + ".db").setDriver(AndroidSQLiteDriver()).build()
        Repository(this, db.dao(), AddressBook(contentResolver),
            listOf(CallLogSource(contentResolver), SmsMmsSource(contentResolver), BeeperSource(contentResolver)), PhoneCalendar(contentResolver), clock)
    }

    override fun onCreate() {
        super.onCreate()
        DailyCheck.start(this)
    }
}

/** Follows the phone when its time zone changes; Clock.systemDefaultZone() keeps the zone it was made in. */
private object PhoneClock : Clock() {
    override fun getZone(): ZoneId = ZoneId.systemDefault()
    override fun withZone(zone: ZoneId): Clock = system(zone)
    override fun instant(): Instant = Instant.now()
}

val Context.app get() = applicationContext as CloserApp
