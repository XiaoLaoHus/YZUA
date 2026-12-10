package cn.yzu.timetable.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import cn.yzu.timetable.MainActivity
import cn.yzu.timetable.data.AcademicCache
import cn.yzu.timetable.data.AcademicCalendar
import cn.yzu.timetable.data.AcademicSnapshot
import cn.yzu.timetable.data.model.ScheduleLesson
import cn.yzu.timetable.ui.components.ExamScoreMatcher
import cn.yzu.timetable.ui.components.ExamTrackerStore
import cn.yzu.timetable.ui.components.SeasonMode
import cn.yzu.timetable.ui.components.TrackedExam
import cn.yzu.timetable.ui.components.YzuTimetable
import cn.yzu.timetable.ui.components.loadSavedCustomLessons
import cn.yzu.timetable.ui.screens.parseExamTime
import java.io.File
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * 上课提醒与上课静音的离线本地调度器（无需常驻后台进程）：
 * - 只读取本机 academic-v1.json 缓存与自定义课程（不写入教务缓存、不联网），按扬大作息计算节次时间；
 * - 对下一次上课提醒优先使用系统最高优先级 AlarmManager.setAlarmClock，穿透 Doze 与后台清理；
 * - 同时将未来 7 天内的全部提醒/静音时间点分别独立注册到 AlarmManager（最多 24 个槽位），避免单链断裂；
 * - 配合 JobScheduler 持久化周期自愈与清晨兜底闹钟，软件不在后台也可准时拉起发送通知。
 */
object ClassReminders {
    const val PREFS = "yzua_display_prefs"
    const val KEY_REMINDER = "reminder_enabled"
    const val KEY_LEAD = "reminder_lead_minutes"
    const val KEY_MUTE = "auto_mute_enabled"
    const val KEY_SEASON = "season_mode"
    internal const val KEY_LAST_FIRED = "reminder_last_fired"
    internal const val KEY_FIRED_KEYS = "reminder_fired_keys_v2"
    internal const val ACTION_FIRE = "cn.yzu.timetable.reminder.FIRE"
    internal const val ACTION_RESCHEDULE = "cn.yzu.timetable.reminder.RESCHEDULE"
    const val DEFAULT_LEAD = 15
    internal const val MAX_SCHEDULED_ALARMS = 24
    internal const val BASE_ALARM_CODE = 1000
    private const val RESCHEDULE_CODE = 1
    private const val SHOW_ALARM_CODE = 2
    internal const val LOOKBACK_MINUTES = 20L
    private const val MAX_FIRED_HISTORY = 64

    enum class Kind { Remind, Mute, Unmute }
    data class Event(
        val at: LocalDateTime,
        val kind: Kind,
        val lesson: ScheduleLesson,
        val start: LocalDateTime,
        val end: LocalDateTime,
        val isExam: Boolean = false,
    )
    data class PlannedAlarm(val at: LocalDateTime, val useAlarmClock: Boolean)
    data class Settings(val remind: Boolean, val lead: Int, val mute: Boolean, val season: SeasonMode)

    /** 通知触发或重排后的可选钩子（例如刷新桌面小组件），避免强耦合。 */
    @Volatile internal var onScheduleUpdated: ((Context) -> Unit)? = null

    fun settings(context: Context): Settings {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return Settings(p.getBoolean(KEY_REMINDER, true), p.getInt(KEY_LEAD, DEFAULT_LEAD), p.getBoolean(KEY_MUTE, false),
            runCatching { SeasonMode.valueOf(p.getString(KEY_SEASON, null) ?: "Auto") }.getOrDefault(SeasonMode.Auto))
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean =
        runCatching { context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true }.getOrDefault(false)

    private val hasClockRegex = Regex("""\d{1,2}:\d{2}""")

    /** 计算 from 之后若干天内的提醒/静音/解除事件，按时间排序（保留原 4 参签名兼容既有调用与单测）。 */
    fun events(snapshot: AcademicSnapshot, from: LocalDateTime, days: Int, s: Settings): List<Event> =
        events(snapshot, from, days, s, emptyList(), emptyList())

    /** 计算包含自定义课程在内的提醒/静音/解除事件，按时间排序（保留 5 参签名兼容）。 */
    fun events(snapshot: AcademicSnapshot, from: LocalDateTime, days: Int, s: Settings, extraLessons: List<ScheduleLesson>): List<Event> =
        events(snapshot, from, days, s, extraLessons, emptyList())

    /** 计算包含自定义课程与考试安排在内的全部提醒/静音/解除事件，按时间排序。 */
    fun events(
        snapshot: AcademicSnapshot,
        from: LocalDateTime,
        days: Int,
        s: Settings,
        extraLessons: List<ScheduleLesson>,
        trackedExams: List<TrackedExam>,
    ): List<Event> {
        val semester = snapshot.semester
        val mergedLessons = if (extraLessons.isEmpty()) snapshot.lessons else snapshot.lessons + extraLessons
        val lessonEvents = if (semester == null) emptyList() else (0..days).flatMap { offset ->
            val date = from.toLocalDate().plusDays(offset.toLong())
            val season = YzuTimetable.season(date, s.season)
            val lessons = runCatching { AcademicCalendar.todayLessons(date, semester, mergedLessons) }.getOrDefault(emptyList())
            lessons.flatMap { lesson ->
                val range = YzuTimetable.lessonRange(lesson, season, snapshot.periods) ?: return@flatMap emptyList()
                val start = date.atTime(range.first.start); val end = date.atTime(range.second.end)
                buildList {
                    if (s.remind) add(Event(start.minusMinutes(s.lead.toLong()), Kind.Remind, lesson, start, end))
                    if (s.mute) { add(Event(start, Kind.Mute, lesson, start, end)); add(Event(end, Kind.Unmute, lesson, start, end)) }
                }
            }
        }
        val examEvents = examEvents(trackedExams, from, days, s)
        return (lessonEvents + examEvents).sortedWith(compareBy<Event> { it.at }.thenBy { it.kind.ordinal }.thenBy { if (it.isExam) 0 else 1 })
    }

    /** 将待进行考试转为开考前离线提醒事件。 */
    fun examEvents(exams: List<TrackedExam>, from: LocalDateTime, days: Int, s: Settings): List<Event> {
        if (!s.remind || exams.isEmpty()) return emptyList()
        val minDate = from.toLocalDate()
        val maxDate = minDate.plusDays(days.toLong())
        return exams.mapNotNull { exam ->
            val parsedStart = parseExamTime(exam.startTime) ?: return@mapNotNull null
            val examDate = parsedStart.toLocalDate()
            if (examDate.isBefore(minDate) || examDate.isAfter(maxDate)) return@mapNotNull null
            val start = if (hasClockRegex.containsMatchIn(exam.startTime)) parsedStart else examDate.atTime(8, 0)
            val end = parseExamTime(exam.endTime)?.takeIf { hasClockRegex.containsMatchIn(exam.endTime) && it.isAfter(start) }
                ?: start.plusHours(2)
            val remindAt = start.minusMinutes(s.lead.toLong())
            val holder = ScheduleLesson(
                id = exam.key,
                courseCode = "",
                courseName = exam.courseName,
                teacher = "",
                classroom = exam.location,
                dayOfWeek = start.dayOfWeek.value,
                startPeriod = 0,
                endPeriod = 0,
                weeks = 1..1,
                colorIndex = 0,
                weekNumbers = setOf(1),
            )
            Event(at = remindAt, kind = Kind.Remind, lesson = holder, start = start, end = end, isExam = true)
        }
    }

    internal fun eventKey(event: Event): String =
        "${if (event.isExam) "EXAM" else event.kind.name}|${event.lesson.id}|${event.lesson.startPeriod}|${event.at.toLocalDate()}|${event.at.toLocalTime()}"

    /** 规划待注册的独立闹钟时间点：首个包含上课提醒的时间点使用 setAlarmClock 穿透后台限制，其余作为独立闹钟预排。 */
    internal fun planAlarmSlots(events: List<Event>, now: LocalDateTime, limit: Int = MAX_SCHEDULED_ALARMS): List<PlannedAlarm> {
        val grouped = events.filter { it.at.isAfter(now) }.groupBy { it.at }.toSortedMap()
        val firstRemindAt = grouped.entries.firstOrNull { (_, list) -> list.any { it.kind == Kind.Remind } }?.key
        return grouped.keys.take(limit).map { at -> PlannedAlarm(at, useAlarmClock = at == firstRemindAt) }
    }

    /** 筛选当前窗口内到期且尚未触发的事件（支持提前 45 秒唤醒容差与延迟 20 分钟补发）。 */
    internal fun selectDueEvents(events: List<Event>, now: LocalDateTime, firedKeys: Set<String>, lookbackMinutes: Long = LOOKBACK_MINUTES): List<Event> {
        val floor = now.minusMinutes(lookbackMinutes)
        val ceiling = now.plusSeconds(45)
        return events.filter { e ->
            !e.at.isBefore(floor) && !e.at.isAfter(ceiling) &&
                eventKey(e) !in firedKeys &&
                (e.kind != Kind.Remind || now.isBefore(e.end))
        }
    }

    internal fun readSnapshot(context: Context): AcademicSnapshot? =
        runCatching { AcademicCache(File(context.noBackupFilesDir, "academic-v1.json")).read().snapshot }.getOrNull()

    private fun pending(context: Context, action: String = ACTION_FIRE, code: Int = 0) = PendingIntent.getBroadcast(context, code,
        Intent(context, ClassReminderReceiver::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun showAppIntent(context: Context) = PendingIntent.getActivity(context, SHOW_ALARM_CODE,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun cancelAllAlarms(app: Context, alarm: AlarmManager) {
        alarm.cancel(pending(app, ACTION_FIRE, 0))
        alarm.cancel(pending(app, ACTION_RESCHEDULE, RESCHEDULE_CODE))
        for (i in 0 until MAX_SCHEDULED_ALARMS) {
            alarm.cancel(pending(app, ACTION_FIRE, BASE_ALARM_CODE + i))
        }
    }

    /** 供设置页展示：接下来最多三条待触发事件（含自定义课程与待进行考试）。 */
    fun nextEvents(context: Context, limit: Int = 5): List<Event> {
        val app = context.applicationContext
        val snapshot = readSnapshot(app) ?: AcademicSnapshot()
        val now = LocalDateTime.now()
        val custom = loadSavedCustomLessons(app)
        val exams = ExamTrackerStore.loadTrackedExams(app, snapshot.exams)
        return events(snapshot, now, 8, settings(app), custom, exams).filter { it.at.isAfter(now) }.take(limit)
    }

    /** 重新预排未来 7 天所有独立闹钟；关闭全部功能时取消闹钟与自愈任务，并恢复由本应用开启的静音。 */
    fun reschedule(context: Context) {
        val app = context.applicationContext
        val alarm = app.getSystemService(AlarmManager::class.java) ?: return
        cancelAllAlarms(app, alarm)
        val s = settings(app)
        if (!s.mute) ClassMute.restore(app)
        if (!s.remind && !s.mute) {
            ReminderMaintenanceJobService.cancel(app)
            return
        }
        val snapshot = readSnapshot(app) ?: AcademicSnapshot()
        val now = LocalDateTime.now()
        val custom = loadSavedCustomLessons(app)
        val exams = ExamTrackerStore.loadTrackedExams(app, snapshot.exams)
        val upcoming = events(snapshot, now, 8, s, custom, exams)
        val slots = planAlarmSlots(upcoming, now)
        val zone = ZoneId.systemDefault()
        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarm.canScheduleExactAlarms()
        val showIntent = showAppIntent(app)
        slots.forEachIndexed { index, slot ->
            val millis = slot.at.atZone(zone).toInstant().toEpochMilli()
            val pi = pending(app, ACTION_FIRE, BASE_ALARM_CODE + index)
            scheduleSingleAlarm(alarm, millis, pi, showIntent, slot.useAlarmClock, canExact)
        }
        if (slots.isNotEmpty()) {
            android.util.Log.i(TAG, "scheduled ${slots.size} offline alarm slot(s), next=${slots.first().at} (alarmClock=${slots.first().useAlarmClock})")
        }
        // 自愈闹钟：每天清晨触发一次，补齐未来一周闹钟队列。
        val morning = now.toLocalDate().plusDays(1).atTime(5, 30)
        alarm.setWindow(AlarmManager.RTC_WAKEUP, morning.atZone(zone).toInstant().toEpochMilli(), 30 * 60_000L, pending(app, ACTION_RESCHEDULE, RESCHEDULE_CODE))
        // 持久化周期 JobScheduler 自愈（重启不丢、不依赖常驻后台）。
        ReminderMaintenanceJobService.schedule(app)
        syncCurrentClassState(app, s, snapshot, custom, now)
        onScheduleUpdated?.invoke(app)
        runCatching { cn.yzu.timetable.widget.UpcomingClassesWidgetProvider.refreshAll(app) }
    }

    private fun scheduleSingleAlarm(alarm: AlarmManager, millis: Long, operation: PendingIntent, showIntent: PendingIntent, useAlarmClock: Boolean, canExact: Boolean) {
        try {
            when {
                useAlarmClock && canExact -> alarm.setAlarmClock(AlarmManager.AlarmClockInfo(millis, showIntent), operation)
                canExact -> alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, operation)
                else -> alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, operation)
            }
        } catch (_: SecurityException) {
            runCatching { alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, operation) }
        }
    }

    /** 打开 App 或重排时，若正处于上课区间则补齐静音/恢复状态。 */
    private fun syncCurrentClassState(app: Context, s: Settings, snapshot: AcademicSnapshot, custom: List<ScheduleLesson>, now: LocalDateTime) {
        if (!s.mute) return
        val ongoing = events(snapshot, now.toLocalDate().atStartOfDay(), 0, s, custom)
            .firstOrNull { it.kind == Kind.Mute && !now.isBefore(it.start) && now.isBefore(it.end) }
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        when {
            ongoing != null && !prefs.contains(ClassMute.KEY_APPLIED) -> ClassMute.mute(app)
            ongoing == null && prefs.contains(ClassMute.KEY_APPLIED) -> ClassMute.restore(app)
        }
    }

    private fun readFiredKeys(prefs: android.content.SharedPreferences): List<String> =
        prefs.getString(KEY_FIRED_KEYS, null)?.split('\n')?.filter { it.isNotBlank() }.orEmpty()

    /** 闹钟触发：处理到期且未触发过的全部事件，记录去重键，再刷新后续独立闹钟队列。 */
    internal fun fire(context: Context) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val s = settings(app)
        val snapshot = readSnapshot(app) ?: AcademicSnapshot()
        val now = LocalDateTime.now()
        val zone = ZoneId.systemDefault()
        val custom = loadSavedCustomLessons(app)
        val exams = ExamTrackerStore.loadTrackedExams(app, snapshot.exams)
        val firedHistory = readFiredKeys(prefs)
        val candidates = events(snapshot, now.minusMinutes(LOOKBACK_MINUTES).toLocalDate().atStartOfDay(), 1, s, custom, exams)
        val due = selectDueEvents(candidates, now, firedHistory.toSet())
        android.util.Log.i(TAG, "fire: ${due.size} due event(s) at $now")
        due.forEach { e ->
            when (e.kind) {
                Kind.Remind -> ClassNotifier.notify(app, e, now)
                Kind.Mute -> ClassMute.mute(app)
                Kind.Unmute -> ClassMute.restore(app)
            }
        }
        if (due.isNotEmpty()) {
            val updatedKeys = (firedHistory + due.map(::eventKey)).distinct().takeLast(MAX_FIRED_HISTORY)
            val latestMillis = due.maxOf { it.at }.atZone(zone).toInstant().toEpochMilli()
            prefs.edit()
                .putLong(KEY_LAST_FIRED, latestMillis)
                .putString(KEY_FIRED_KEYS, updatedKeys.joinToString("\n"))
                .apply()
        }
        reschedule(app)
    }

    private const val TAG = "YZUA-Reminder"

    fun formatTime(t: LocalTime): String = "%02d:%02d".format(t.hour, t.minute)
}
