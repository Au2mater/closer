package app.closer.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.closer.app
import app.closer.domain.Setting
import app.closer.notify.Reminders
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.launch

/** Once a day, at the hour the user chose: read new calls, texts and plans, then remind. */
class DailyCheck(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.app
        app.repository.sync()
        Reminders(app).update(app.repository, app.clock.zone)
        // In case the morning was missed, or the date was only added since.
        MorningCheck.remind(app)
        schedule<DailyCheck>(app, NAME, hour(app), ExistingPeriodicWorkPolicy.UPDATE)
        return Result.success()
    }

    companion object {
        /** Not "daily-check": until version 0.23 that named a class which is gone, and [start] would keep it. */
        const val NAME = "daily"
        const val HOUR = "reminderHour"
        const val DEFAULT_HOUR = 18L

        private suspend fun hour(context: Context) = (context.app.repository.dao.setting(HOUR) ?: DEFAULT_HOUR).toInt()

        /** On app start. Keeps an existing schedule, which may be due this very moment. */
        fun start(context: Context) {
            context.app.scope.launch {
                schedule<DailyCheck>(context, NAME, hour(context), ExistingPeriodicWorkPolicy.KEEP)
                schedule<MorningCheck>(context, MorningCheck.NAME, MorningCheck.HOUR, ExistingPeriodicWorkPolicy.KEEP)
            }
        }

        suspend fun setHour(context: Context, hour: Int) {
            context.app.repository.dao.put(Setting(HOUR, hour.toLong()))
            schedule<DailyCheck>(context, NAME, hour, ExistingPeriodicWorkPolicy.UPDATE)
        }

        fun next(now: ZonedDateTime, hour: Int): ZonedDateTime {
            val today = now.toLocalDate().atTime(hour, 0).atZone(now.zone)
            return if (today.isAfter(now)) today else now.toLocalDate().plusDays(1).atTime(hour, 0).atZone(now.zone)
        }

        internal inline fun <reified W : ListenableWorker> schedule(context: Context, name: String, hour: Int, policy: ExistingPeriodicWorkPolicy) {
            // Naming the exact next time keeps it from drifting, also across summer time.
            val at = next(ZonedDateTime.now(context.app.clock), hour).toInstant().toEpochMilli()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(name, policy,
                PeriodicWorkRequestBuilder<W>(1, TimeUnit.DAYS).setNextScheduleTimeOverride(at).build())
        }
    }
}

/** Birthdays are for the morning, whatever the hour for other reminders. */
class MorningCheck(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.app
        app.repository.sync()
        remind(app)
        DailyCheck.schedule<MorningCheck>(app, NAME, HOUR, ExistingPeriodicWorkPolicy.UPDATE)
        return Result.success()
    }

    companion object {
        const val NAME = "morning"
        const val HOUR = 9

        /** Not before the hour: after a flight west the check can come at night, and is then set for the morning again. */
        suspend fun remind(context: Context) {
            val app = context.app
            if (ZonedDateTime.now(app.clock).hour >= HOUR) Reminders(app).occasions(app.repository, app.clock.zone)
        }
    }
}
