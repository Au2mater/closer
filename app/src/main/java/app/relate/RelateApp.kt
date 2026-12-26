package app.relate

import android.app.Application
import android.content.Context
import androidx.room3.Room
import androidx.work.Configuration
import androidx.sqlite.driver.AndroidSQLiteDriver
import app.relate.data.AddressBook
import app.relate.data.CallLogSource
import app.relate.data.Db
import app.relate.data.Repository
import app.relate.data.SmsMmsSource
import app.relate.work.DailyCheck
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.time.Clock

class RelateApp : Application(), Configuration.Provider {
    override val workManagerConfiguration get() = Configuration.Builder().build()

    /** For work that must finish even if the screen or service that started it goes away. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val clock: Clock get() = Clock.systemDefaultZone()

    val repository by lazy {
        val db = Room.databaseBuilder(this, Db::class.java, "relate.db").setDriver(AndroidSQLiteDriver()).build()
        Repository(this, db.dao(), AddressBook(contentResolver),
            listOf(CallLogSource(contentResolver), SmsMmsSource(contentResolver)), clock)
    }

    override fun onCreate() {
        super.onCreate()
        DailyCheck.start(this)
    }
}

val Context.app get() = applicationContext as RelateApp
