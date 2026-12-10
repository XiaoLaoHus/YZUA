package cn.yzu.timetable.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager

/**
 * 接收离线提醒闹钟，以及开机、时间/时区变化、精确闹钟授权变更、应用更新后的重新排程。
 * 持短暂 CPU WakeLock 配合 goAsync()，避免熄屏休眠唤醒后线程尚未发送通知即被挂起。
 */
class ClassReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext
        val wakeLock = runCatching {
            app.getSystemService(PowerManager::class.java)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "YZUA:ClassReminder")
                ?.apply { acquire(15_000L) }
        }.getOrNull()
        Thread {
            try {
                when (intent.action) {
                    ClassReminders.ACTION_FIRE -> ClassReminders.fire(app)
                    else -> ClassReminders.reschedule(app)
                }
            } finally {
                runCatching { if (wakeLock?.isHeld == true) wakeLock.release() }
                pending.finish()
            }
        }.start()
    }
}
