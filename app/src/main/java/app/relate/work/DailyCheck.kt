package app.relate.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.relate.app
import app.relate.domain.Setting
import app.relate.notify.Reminders
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.launch

/** Once a day, at the hour the user chose: read new calls, texts and plans, then remind. */
class DailyCheck(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.app
        app.repository.sync()
        Reminders(app).update(app.repository, app.clock.zone)
        schedule(app, hour(app), ExistingPeriodicWorkPolicy.UPDATE)
        return Result.success()
    }

    companion object {
        const val NAME = "daily-check"
        const val HOUR = "reminderHour"
        const val DEFAULT_HOUR = 18L

        private suspend fun hour(context: Context) = (context.app.repository.dao.setting(HOUR) ?: DEFAULT_HOUR).toInt()

        /** On app start. Keeps an existing schedule, which may be due this very moment. */
        fun start(context: Context) {
            context.app.scope.launch { schedule(context, hour(context), ExistingPeriodicWorkPolicy.KEEP) }
        }

        suspend fun setHour(context: Context, hour: Int) {
            context.app.repository.dao.put(Setting(HOUR, hour.toLong()))
            schedule(context, hour, ExistingPeriodicWorkPolicy.UPDATE)
        }

        fun next(now: ZonedDateTime, hour: Int): ZonedDateTime {
            val today = now.toLocalDate().atTime(hour, 0).atZone(now.zone)
            return if (today.isAfter(now)) today else now.toLocalDate().plusDays(1).atTime(hour, 0).atZone(now.zone)
        }

        private fun schedule(context: Context, hour: Int, policy: ExistingPeriodicWorkPolicy) {
            // Naming the exact next time keeps it from drifting, also across summer time.
            val at = next(ZonedDateTime.now(context.app.clock), hour).toInstant().toEpochMilli()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, policy,
                PeriodicWorkRequestBuilder<DailyCheck>(1, TimeUnit.DAYS).setNextScheduleTimeOverride(at).build())
        }
    }
}
