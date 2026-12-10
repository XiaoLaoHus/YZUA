package cn.yzu.timetable.reminder

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context

/**
 * 系统原生持久化自愈任务（minSdk 26，零额外依赖）：
 * 每 12 小时在后台无感唤醒极短时间，自动补齐未来 7 天的离线提醒闹钟队列，防止长时间不打开 App 导致提醒过期。
 */
class ReminderMaintenanceJobService : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        val app = applicationContext
        Thread {
            try {
                ClassReminders.reschedule(app)
            } finally {
                jobFinished(params, false)
            }
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = false

    companion object {
        private const val JOB_ID = 20261

        fun schedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            val existing = scheduler.getPendingJob(JOB_ID)
            if (existing != null) return
            val info = JobInfo.Builder(JOB_ID, ComponentName(context, ReminderMaintenanceJobService::class.java))
                .setPeriodic(12 * 60 * 60 * 1000L)
                .setPersisted(true)
                .build()
            runCatching { scheduler.schedule(info) }
        }

        fun cancel(context: Context) {
            runCatching { context.getSystemService(JobScheduler::class.java)?.cancel(JOB_ID) }
        }
    }
}
