package cn.yzu.timetable.widget

import cn.yzu.timetable.data.AcademicCalendar
import cn.yzu.timetable.data.AcademicSnapshot
import cn.yzu.timetable.data.model.ScheduleLesson
import cn.yzu.timetable.ui.components.SeasonMode
import cn.yzu.timetable.ui.components.TrackedExam
import cn.yzu.timetable.ui.components.YzuTimetable
import cn.yzu.timetable.ui.screens.parseExamTime
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

data class WidgetLessonRow(
    val courseName: String,
    val statusLabel: String,
    val metaLine: String,
    val ongoing: Boolean,
    val compactMeta: String = metaLine,
    val isExam: Boolean = false,
)

data class UpcomingWidgetState(
    val headerDate: String,
    val shortDate: String,
    val headerWeek: String,
    val badgeText: String,
    val badgeHighlight: Boolean,
    val rows: List<WidgetLessonRow>,
    val moreCount: Int,
    val emptyTitle: String?,
    val emptySubtitle: String?,
    val nextRefreshAt: LocalDateTime?,
)

private data class ActiveSlot(
    val title: String,
    val startAt: LocalDateTime?,
    val endAt: LocalDateTime?,
    val timeRange: String,
    val shortStart: String,
    val location: String,
    val fallbackStatus: String,
    val ongoing: Boolean,
    val sortPeriod: Int,
    val isExam: Boolean,
)

/** 纯函数构建桌面小组件状态，与 TodayScreen 保持同一套学期周次、扬大作息及今日考试融合规则。 */
object UpcomingWidgetData {
    private val dateFmt = DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.SIMPLIFIED_CHINESE)
    private val shortDateFmt = DateTimeFormatter.ofPattern("M月d日", Locale.SIMPLIFIED_CHINESE)
    private val hhmmFmt = DateTimeFormatter.ofPattern("HH:mm")
    private val clockRegex = Regex("""\d{1,2}:\d{2}""")

    fun build(
        snapshot: AcademicSnapshot?,
        customLessons: List<ScheduleLesson>,
        seasonMode: SeasonMode,
        now: LocalDateTime,
        maxRows: Int = 3,
    ): UpcomingWidgetState = build(snapshot, customLessons, seasonMode, now, maxRows, emptyList())

    fun build(
        snapshot: AcademicSnapshot?,
        customLessons: List<ScheduleLesson>,
        seasonMode: SeasonMode,
        now: LocalDateTime,
        maxRows: Int = 3,
        trackedExams: List<TrackedExam> = emptyList(),
    ): UpcomingWidgetState {
        val today = now.toLocalDate()
        val time = now.toLocalTime()
        val headerDate = today.format(dateFmt)
        val shortDate = today.format(shortDateFmt)
        val semester = snapshot?.semester
        val week = semester?.weekOn(today)
        val season = YzuTimetable.season(today, seasonMode)
        val headerWeek = when {
            week != null -> "第 $week 周 · ${season.label}"
            semester != null -> "假期/学期外 · ${season.label}"
            else -> "YZUA 课表"
        }

        val todayExamSlots = trackedExams.mapNotNull { exam ->
            val parsedStart = parseExamTime(exam.startTime) ?: return@mapNotNull null
            if (parsedStart.toLocalDate() != today) return@mapNotNull null
            val hasStart = clockRegex.containsMatchIn(exam.startTime)
            val startAt = if (hasStart) parsedStart else null
            val endAt = parseExamTime(exam.endTime)?.takeIf { clockRegex.containsMatchIn(exam.endTime) && (startAt == null || it.isAfter(startAt)) }
                ?: startAt?.plusHours(2)
            if (endAt != null && !now.isBefore(endAt)) return@mapNotNull null
            val ongoing = startAt != null && endAt != null && !now.isBefore(startAt) && now.isBefore(endAt)
            val startText = startAt?.toLocalTime()?.format(hhmmFmt) ?: "今日"
            val endText = endAt?.toLocalTime()?.format(hhmmFmt)
            ActiveSlot(
                title = "[考试] ${exam.courseName}",
                startAt = startAt,
                endAt = endAt,
                timeRange = if (endText != null) "$startText–$endText" else startText,
                shortStart = startText,
                location = exam.location.ifBlank { "未填写地点" },
                fallbackStatus = "今日考试",
                ongoing = ongoing,
                sortPeriod = 0,
                isExam = true,
            )
        }

        val allLessons = (snapshot?.lessons.orEmpty()) + customLessons
        if (snapshot?.scheduleUpdated == null && customLessons.isEmpty() && todayExamSlots.isEmpty()) {
            return UpcomingWidgetState(
                headerDate = headerDate,
                shortDate = shortDate,
                headerWeek = headerWeek,
                badgeText = "未导入",
                badgeHighlight = false,
                rows = emptyList(),
                moreCount = 0,
                emptyTitle = "尚未导入课表",
                emptySubtitle = "点击打开 YZUA，在“我的”中登录导入课表",
                nextRefreshAt = null,
            )
        }
        if (semester == null && todayExamSlots.isEmpty()) {
            return UpcomingWidgetState(
                headerDate = headerDate,
                shortDate = shortDate,
                headerWeek = headerWeek,
                badgeText = "待校准",
                badgeHighlight = false,
                rows = emptyList(),
                moreCount = 0,
                emptyTitle = "请先校准学期日期",
                emptySubtitle = "点击打开 YZUA，在“我的”中设置开学第一周",
                nextRefreshAt = null,
            )
        }

        val periods = snapshot?.periods.orEmpty()
        val todayLessons = if (semester != null) AcademicCalendar.todayLessons(today, semester, allLessons) else emptyList()
        val lessonSlots = todayLessons.mapNotNull { lesson ->
            val range = YzuTimetable.lessonRange(lesson, season, periods)
            if (range != null && !time.isBefore(range.second.end)) return@mapNotNull null
            val ongoing = range != null && !time.isBefore(range.first.start) && time.isBefore(range.second.end)
            val startAt = range?.let { today.atTime(it.first.start) }
            val endAt = range?.let { today.atTime(it.second.end) }
            ActiveSlot(
                title = lesson.courseName,
                startAt = startAt,
                endAt = endAt,
                timeRange = range?.let { "${it.first.startText}–${it.second.endText}" } ?: "第 ${lesson.startPeriod}–${lesson.endPeriod} 节",
                shortStart = range?.first?.startText ?: "第${lesson.startPeriod}节",
                location = lesson.classroom.ifBlank { "未提供地点" },
                fallbackStatus = "第${lesson.startPeriod}–${lesson.endPeriod}节",
                ongoing = ongoing,
                sortPeriod = lesson.startPeriod,
                isExam = false,
            )
        }

        val active = (lessonSlots + todayExamSlots).sortedWith(
            compareByDescending<ActiveSlot> { it.ongoing }
                .thenBy { it.startAt ?: LocalDateTime.MAX }
                .thenBy { it.sortPeriod },
        )

        if (active.isEmpty()) {
            val tomorrow = today.plusDays(1)
            val tomorrowSeason = YzuTimetable.season(tomorrow, seasonMode)
            val tomorrowFirst = if (semester != null) AcademicCalendar.todayLessons(tomorrow, semester, allLessons).firstOrNull() else null
            val tomorrowHint = tomorrowFirst?.let { next ->
                val range = YzuTimetable.lessonRange(next, tomorrowSeason, periods)
                val t = range?.first?.startText ?: "第${next.startPeriod}节"
                val room = next.classroom.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                "明天首课 $t · ${next.courseName}$room"
            } ?: if (week == null) "今天不在已保存的学期日期范围内" else "明天也没有安排课程，好好休息"
            val title = when {
                week == null -> "今天不在学期内"
                todayLessons.isEmpty() -> "今天没有课程"
                else -> "今日课程已全部结束"
            }
            return UpcomingWidgetState(
                headerDate = headerDate,
                shortDate = shortDate,
                headerWeek = headerWeek,
                badgeText = if (todayLessons.isEmpty()) "无课" else "已结束",
                badgeHighlight = false,
                rows = emptyList(),
                moreCount = 0,
                emptyTitle = title,
                emptySubtitle = tomorrowHint,
                nextRefreshAt = today.plusDays(1).atTime(0, 1),
            )
        }

        val ongoingCount = active.count { it.ongoing }
        val badgeText = if (ongoingCount > 0) "进行中" else "待上 ${active.size} 项"
        val rows = active.take(maxRows).map { slot ->
            val status = when {
                slot.ongoing && slot.endAt != null -> {
                    val left = (ChronoUnit.MINUTES.between(now, slot.endAt) + 1).coerceAtLeast(1)
                    (if (slot.isExam) "考试中 · 剩" else "进行中 · 剩") + formatShortMinutes(left)
                }
                slot.startAt != null -> {
                    val wait = ChronoUnit.MINUTES.between(now, slot.startAt)
                    if (wait in 1..120) "${formatShortMinutes(wait)}后" else slot.fallbackStatus
                }
                else -> slot.fallbackStatus
            }
            WidgetLessonRow(
                courseName = slot.title,
                statusLabel = status,
                metaLine = "${slot.timeRange} · ${slot.location}",
                ongoing = slot.ongoing,
                compactMeta = "${slot.shortStart} · ${slot.location}",
                isExam = slot.isExam,
            )
        }

        val nextRefresh = buildList<LocalDateTime> {
            active.forEach { slot ->
                val startAt = slot.startAt
                val endAt = slot.endAt
                if (slot.ongoing && endAt != null) {
                    add(endAt)
                    val tick = now.plusMinutes(15)
                    if (tick.isBefore(endAt)) add(tick)
                } else if (startAt != null && startAt.isAfter(now)) {
                    add(startAt)
                    val pre = startAt.minusMinutes(15)
                    if (pre.isAfter(now)) add(pre)
                }
            }
        }.minOrNull() ?: today.plusDays(1).atTime(0, 1)

        return UpcomingWidgetState(
            headerDate = headerDate,
            shortDate = shortDate,
            headerWeek = headerWeek,
            badgeText = badgeText,
            badgeHighlight = true,
            rows = rows,
            moreCount = (active.size - rows.size).coerceAtLeast(0),
            emptyTitle = null,
            emptySubtitle = null,
            nextRefreshAt = nextRefresh,
        )
    }

    private fun formatShortMinutes(minutes: Long): String = when {
        minutes < 60 -> "${minutes}分"
        minutes % 60 == 0L -> "${minutes / 60}小时"
        else -> "${minutes / 60}时${minutes % 60}分"
    }
}
