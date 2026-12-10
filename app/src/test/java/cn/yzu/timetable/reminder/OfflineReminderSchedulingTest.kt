package cn.yzu.timetable.reminder

import cn.yzu.timetable.data.AcademicSnapshot
import cn.yzu.timetable.data.SemesterDates
import cn.yzu.timetable.data.model.ScheduleLesson
import cn.yzu.timetable.ui.components.SeasonMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class OfflineReminderSchedulingTest {
    private val semester = SemesterDates("2026-08-31", "2027-01-17", "test", true)

    private fun lesson(id: String, day: Int, start: Int, end: Int) =
        ScheduleLesson(id, "C", "课程-$id", "老师", "文津楼101", day, start, end, 1..18, 0, (1..18).toSet())

    @Test fun plansMultipleIndependentSlotsWithAlarmClockOnNextReminder() {
        val snapshot = AcademicSnapshot(
            semester = semester,
            lessons = listOf(lesson("a", 3, 1, 2), lesson("b", 3, 6, 7), lesson("c", 4, 3, 4)),
        )
        val now = LocalDateTime.of(2026, 10, 28, 7, 0) // 周三第 9 周
        val events = ClassReminders.events(snapshot, now, 3, ClassReminders.Settings(true, 15, true, SeasonMode.Auto))
        val slots = ClassReminders.planAlarmSlots(events, now)

        assertTrue("应预排多个独立闹钟槽位以防单链断裂", slots.size >= 6)
        assertEquals(LocalDateTime.of(2026, 10, 28, 7, 45), slots.first().at)
        assertTrue("最近一次上课提醒应使用 setAlarmClock", slots.first().useAlarmClock)
        assertEquals(1, slots.count { it.useAlarmClock })
    }

    @Test fun selectsDueEventsWithDeduplicationAndClassEndGuard() {
        val snapshot = AcademicSnapshot(semester = semester, lessons = listOf(lesson("a", 3, 1, 2)))
        val events = ClassReminders.events(snapshot, LocalDateTime.of(2026, 10, 28, 7, 0), 0, ClassReminders.Settings(true, 15, false, SeasonMode.Auto))
        val remind = events.single()

        // 提前 30 秒触发也命中
        val earlyDue = ClassReminders.selectDueEvents(events, LocalDateTime.of(2026, 10, 28, 7, 44, 30), emptySet())
        assertEquals(1, earlyDue.size)

        // 延迟 10 分钟仍补发，但记录去重键后不再重复发
        val delayedDue = ClassReminders.selectDueEvents(events, LocalDateTime.of(2026, 10, 28, 7, 55), emptySet())
        assertEquals(1, delayedDue.size)
        val deduped = ClassReminders.selectDueEvents(events, LocalDateTime.of(2026, 10, 28, 7, 55), setOf(ClassReminders.eventKey(remind)))
        assertTrue(deduped.isEmpty())

        // 已经下课后不再补发提醒
        val afterClass = ClassReminders.selectDueEvents(events, LocalDateTime.of(2026, 10, 28, 9, 45), emptySet())
        assertTrue(afterClass.isEmpty())
    }

    @Test fun includesCustomLessonsInReminderEvents() {
        val snapshot = AcademicSnapshot(semester = semester, lessons = emptyList())
        val custom = listOf(lesson("custom-1", 3, 6, 7))
        val events = ClassReminders.events(snapshot, LocalDateTime.of(2026, 10, 28, 7, 0), 0, ClassReminders.Settings(true, 15, false, SeasonMode.Auto), custom)
        assertEquals(1, events.size)
        assertFalse(events.first().lesson.courseName.isBlank())
    }

    @Test fun schedulesExamRemindersEvenWithoutSemesterDates() {
        val exam = cn.yzu.timetable.ui.components.TrackedExam(
            key = "cexam-1",
            courseName = "高等数学",
            startTime = "2026-12-10 09:00",
            endTime = "2026-12-10 11:00",
            location = "文津楼N104",
            note = "",
            isCustom = true,
        )
        val now = LocalDateTime.of(2026, 12, 10, 8, 0)
        val events = ClassReminders.events(
            snapshot = AcademicSnapshot(semester = null),
            from = now,
            days = 3,
            s = ClassReminders.Settings(true, 15, false, SeasonMode.Auto),
            extraLessons = emptyList(),
            trackedExams = listOf(exam),
        )
        assertEquals(1, events.size)
        assertTrue(events.single().isExam)
        assertEquals(LocalDateTime.of(2026, 12, 10, 8, 45), events.single().at)
        val slots = ClassReminders.planAlarmSlots(events, now)
        assertEquals(1, slots.size)
        assertTrue(slots.single().useAlarmClock)
    }
}
