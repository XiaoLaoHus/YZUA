package cn.yzu.timetable.widget

import cn.yzu.timetable.data.AcademicSnapshot
import cn.yzu.timetable.data.SemesterDates
import cn.yzu.timetable.data.model.ScheduleLesson
import cn.yzu.timetable.ui.components.SeasonMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class UpcomingWidgetDataTest {
    private val semester = SemesterDates("2026-08-31", "2027-01-17", "2026-2027 秋学期", true)

    private fun lesson(id: String, name: String, day: Int, start: Int, end: Int, room: String = "文津楼N104") =
        ScheduleLesson(id, "C", name, "张老师", room, day, start, end, 1..18, 0, (1..18).toSet())

    @Test fun showsEmptyPromptWhenScheduleNotImported() {
        val state = UpcomingWidgetData.build(
            snapshot = AcademicSnapshot(),
            customLessons = emptyList(),
            seasonMode = SeasonMode.Auto,
            now = LocalDateTime.of(2026, 10, 28, 8, 10),
        )
        assertTrue(state.rows.isEmpty())
        assertEquals("尚未导入课表", state.emptyTitle)
    }

    @Test fun prioritizesOngoingLessonAndListsUpcomingIncludingCustom() {
        val snapshot = AcademicSnapshot(
            semester = semester,
            scheduleUpdated = "2026-10-20",
            lessons = listOf(
                lesson("1", "高等数学", 3, 1, 2, "教1-101"), // 08:00-09:40 进行中
                lesson("2", "大学物理", 3, 6, 7, "教2-201"), // 14:00-15:40 待上
                lesson("3", "大学英语", 3, 9, 10, "教3-301"), // 16:45-18:25 待上
            ),
        )
        val custom = listOf(lesson("custom-1", "晚间选修", 3, 11, 12, "实验楼"))
        val state = UpcomingWidgetData.build(snapshot, custom, SeasonMode.Auto, LocalDateTime.of(2026, 10, 28, 8, 30), maxRows = 3)

        assertNull(state.emptyTitle)
        assertEquals("进行中", state.badgeText)
        assertEquals(3, state.rows.size)
        assertEquals(1, state.moreCount)
        assertTrue(state.rows[0].ongoing)
        assertEquals("高等数学", state.rows[0].courseName)
        assertEquals("大学物理", state.rows[1].courseName)
        assertNotNull(state.nextRefreshAt)
    }

    @Test fun previewsTomorrowsFirstLessonAfterTodayEnds() {
        val snapshot = AcademicSnapshot(
            semester = semester,
            scheduleUpdated = "2026-10-20",
            lessons = listOf(
                lesson("1", "高等数学", 3, 1, 2, "教1-101"),
                lesson("2", "数据结构", 4, 1, 2, "文津楼N201"),
            ),
        )
        val state = UpcomingWidgetData.build(snapshot, emptyList(), SeasonMode.Auto, LocalDateTime.of(2026, 10, 28, 21, 30))

        assertTrue(state.rows.isEmpty())
        assertEquals("今日课程已全部结束", state.emptyTitle)
        assertTrue(state.emptySubtitle.orEmpty().contains("数据结构"))
        assertTrue(state.emptySubtitle.orEmpty().contains("08:00"))
    }

    @Test fun includesTodayExamsAlongsideLessonsAndExposesFourSizes() {
        val snapshot = AcademicSnapshot(
            semester = semester,
            scheduleUpdated = "2026-10-20",
            lessons = listOf(lesson("1", "大学物理", 3, 6, 7, "教2-201")),
        )
        val exam = cn.yzu.timetable.ui.components.TrackedExam(
            key = "cexam-1",
            courseName = "线性代数",
            startTime = "2026-10-28 09:00",
            endTime = "2026-10-28 11:00",
            location = "文津楼N101",
            note = "",
            isCustom = true,
        )
        val state = UpcomingWidgetData.build(snapshot, emptyList(), SeasonMode.Auto, LocalDateTime.of(2026, 10, 28, 8, 30), maxRows = 3, trackedExams = listOf(exam))
        assertEquals(2, state.rows.size)
        assertTrue(state.rows[0].isExam)
        assertTrue(state.rows[0].courseName.contains("线性代数"))
        assertEquals("大学物理", state.rows[1].courseName)
        assertEquals(listOf("1×2", "1×4", "2×2", "4×2"), WidgetSize.entries.map { it.gridLabel })
    }
}
