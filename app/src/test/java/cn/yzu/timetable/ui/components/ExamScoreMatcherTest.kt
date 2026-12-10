package cn.yzu.timetable.ui.components

import cn.yzu.timetable.data.model.ScoreRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class ExamScoreMatcherTest {
    private fun score(name: String, value: String = "90", code: String = name.hashCode().toString()) = ScoreRecord(
        courseCode = code,
        courseSequence = "01",
        courseName = name,
        credit = "4.0",
        property = "必修",
        maxScore = "98",
        minScore = "60",
        averageScore = "82",
        score = value,
        unpassedReason = "",
        englishCourseName = "",
        termLabel = "2026-2027秋",
    )

    private fun exam(name: String, start: String = "2026-12-10 09:00", end: String = "2026-12-10 11:00") = TrackedExam(
        key = "cexam-1",
        courseName = name,
        startTime = start,
        endTime = end,
        location = "教1-101",
        note = "",
        isCustom = true,
    )

    @Test fun fuzzyMatchesVariantsAndAbbreviations() {
        val scores = listOf(
            score("高等数学A(1)", "93"),
            score("线性代数", "88"),
            score("大学英语(3)", "85"),
            score("体育(3)", "优秀"),
        )

        val m1 = ExamScoreMatcher.findBestMatch(exam("高等数学(上)"), scores)
        assertNotNull(m1)
        assertEquals("高等数学A(1)", m1!!.score.courseName)

        val m2 = ExamScoreMatcher.findBestMatch(exam("高数"), scores)
        assertNotNull(m2)
        assertEquals("高等数学A(1)", m2!!.score.courseName)

        val m3 = ExamScoreMatcher.findBestMatch(exam("线代"), scores)
        assertNotNull(m3)
        assertEquals("线性代数", m3!!.score.courseName)

        val m4 = ExamScoreMatcher.findBestMatch(exam("大英"), scores)
        assertNotNull(m4)
        assertEquals("大学英语(3)", m4!!.score.courseName)
    }

    @Test fun doesNotFalseMatchUnrelatedCoursesAndRespectsDeclinedKeys() {
        val scores = listOf(score("高等数学A(1)", "93"), score("线性代数", "88"))

        assertNull(ExamScoreMatcher.findBestMatch(exam("马克思主义基本原理"), scores))

        val first = ExamScoreMatcher.findBestMatch(exam("高等数学"), scores)
        assertNotNull(first)
        val afterDecline = ExamScoreMatcher.findBestMatch(exam("高等数学"), scores, declinedKeys = setOf(first!!.scoreKey))
        assertNull(afterDecline)
    }

    @Test fun movesExamToCompletedAfterConfiguredEndTime() {
        val item = exam("数据结构", start = "2026-12-10 14:00", end = "2026-12-10 16:00")
        assertFalse(ExamScoreMatcher.isEnded(item, LocalDateTime.of(2026, 12, 10, 15, 59)))
        assertFalse(ExamScoreMatcher.isEnded(item, LocalDateTime.of(2026, 12, 10, 16, 0)))
        assertTrue(ExamScoreMatcher.isEnded(item, LocalDateTime.of(2026, 12, 10, 16, 1)))
    }

    @Test fun mergesUrpOverridesAndCustomExams() {
        val urp = cn.yzu.timetable.data.model.ExamSchedule("大学物理", "2026-12-12 09:00", "2026-12-12 11:00", "", "")
        val urpKey = ExamScoreMatcher.urpExamKey(urp)
        val override = CustomExam(urpKey, "大学物理（重编）", "2026-12-13 14:00", "2026-12-13 16:00", "教2-305")
        val custom = CustomExam("cexam-2", "离散数学", "2026-12-11 09:00", "2026-12-11 11:00", "")

        val merged = ExamScoreMatcher.mergeExams(listOf(urp), listOf(custom), mapOf(urpKey to override))
        assertEquals(2, merged.size)
        assertEquals("离散数学", merged[0].courseName)
        assertEquals("大学物理（重编）", merged[1].courseName)
        assertEquals("教2-305", merged[1].location)
        assertTrue(merged[1].isEdited)
        assertFalse(merged[1].isCustom)
    }
}
