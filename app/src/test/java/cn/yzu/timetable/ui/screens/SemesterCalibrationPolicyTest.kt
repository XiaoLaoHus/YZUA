package cn.yzu.timetable.ui.screens

import cn.yzu.timetable.data.SemesterDates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

class SemesterCalibrationPolicyTest {

    @Test fun autumn2026SelectedFromAugToDecAndJan2027() {
        val sampleDates = listOf(
            LocalDate.of(2026, 7, 15),
            LocalDate.of(2026, 8, 1),
            LocalDate.of(2026, 8, 31),
            LocalDate.of(2026, 9, 1),
            LocalDate.of(2026, 10, 15),
            LocalDate.of(2026, 11, 20),
            LocalDate.of(2026, 12, 31),
            LocalDate.of(2027, 1, 1),
            LocalDate.of(2027, 1, 17),
            LocalDate.of(2027, 1, 31),
        )
        for (today in sampleDates) {
            val g = SemesterCalibrationPolicy.guess(today, semester = null)
            assertTrue("Expected autumn term on $today", g.firstTerm)
            assertEquals("Expected termYear 2026 on $today", 2026, g.termYear)
            assertEquals("Expected first Monday 2026-08-31 on $today", LocalDate.of(2026, 8, 31), g.recommendedFirst)
            assertEquals(LocalDate.of(2026, 8, 31), g.first)
            assertEquals(20, g.recommendedWeeks)
            assertEquals(LocalDate.of(2027, 1, 11), g.last)
            assertEquals(LocalDate.of(2027, 1, 17), g.last.plusDays(6))
            assertEquals(20, ChronoUnit.WEEKS.between(g.first, g.last).toInt() + 1)
            assertNull(g.lanternFestival)
        }
    }

    @Test fun spring2027SelectedFromFebToJunAfterLanternFestival() {
        assertEquals(LocalDate.of(2027, 2, 20), SemesterCalibrationPolicy.lanternFestival(2027))
        assertEquals(LocalDate.of(2027, 2, 22), SemesterCalibrationPolicy.springStartMonday(2027))

        val sampleDates = listOf(
            LocalDate.of(2027, 2, 1),
            LocalDate.of(2027, 2, 20),
            LocalDate.of(2027, 2, 22),
            LocalDate.of(2027, 3, 15),
            LocalDate.of(2027, 4, 10),
            LocalDate.of(2027, 5, 1),
            LocalDate.of(2027, 6, 30),
        )
        for (today in sampleDates) {
            val g = SemesterCalibrationPolicy.guess(today, semester = null)
            assertFalse("Expected spring term on $today", g.firstTerm)
            assertEquals("Expected termYear 2027 on $today", 2027, g.termYear)
            assertEquals(LocalDate.of(2027, 2, 20), g.lanternFestival)
            assertEquals(LocalDate.of(2027, 2, 22), g.recommendedFirst)
            assertEquals(LocalDate.of(2027, 2, 22), g.first)
            assertEquals(19, g.recommendedWeeks)
            assertEquals(LocalDate.of(2027, 6, 28), g.last)
            assertEquals(LocalDate.of(2027, 7, 4), g.last.plusDays(6))
            assertEquals(19, ChronoUnit.WEEKS.between(g.first, g.last).toInt() + 1)
        }
    }

    @Test fun spring2026StartsWeekAfterMarch3LanternFestival() {
        assertEquals(LocalDate.of(2026, 3, 3), SemesterCalibrationPolicy.lanternFestival(2026))
        val g = SemesterCalibrationPolicy.guess(LocalDate.of(2026, 3, 10), semester = null)
        assertFalse(g.firstTerm)
        assertEquals(2026, g.termYear)
        assertEquals(LocalDate.of(2026, 3, 3), g.lanternFestival)
        assertEquals(LocalDate.of(2026, 3, 9), g.recommendedFirst)
        assertEquals(LocalDate.of(2026, 3, 9), g.first)
        assertEquals(19, g.recommendedWeeks)
        assertEquals(LocalDate.of(2026, 7, 13), g.last)
        assertEquals(LocalDate.of(2026, 7, 19), g.last.plusDays(6))
    }

    @Test fun expiredSemesterTriggersNewTermPreselectionWhileConfirmedActiveSemesterIsPreserved() {
        // 已过期的 2026 秋季学期，在 2027 春季自动触发 2027 春季校历预选
        val expiredAutumn = SemesterDates(
            firstMonday = "2026-08-31",
            lastDay = "2027-01-17",
            label = "2026-2027 秋学期",
            confirmed = true,
        )
        val springGuess = SemesterCalibrationPolicy.guess(LocalDate.of(2027, 2, 18), expiredAutumn)
        assertFalse(springGuess.firstTerm)
        assertEquals(LocalDate.of(2027, 2, 22), springGuess.first)
        assertEquals(LocalDate.of(2027, 6, 28), springGuess.last)

        // 当期已确认学期（用户手动调整为 9 月 7 日开学、18 周）应保留用户选择
        val activeConfirmed = SemesterDates(
            firstMonday = "2026-09-07",
            lastDay = "2027-01-10",
            label = "2026-2027 秋学期",
            confirmed = true,
        )
        val preserved = SemesterCalibrationPolicy.guess(LocalDate.of(2026, 10, 1), activeConfirmed)
        assertTrue(preserved.firstTerm)
        assertEquals(LocalDate.of(2026, 8, 31), preserved.recommendedFirst)
        assertEquals(LocalDate.of(2026, 9, 7), preserved.first)
        assertEquals(LocalDate.of(2027, 1, 4), preserved.last)

        // 当期但未确认（confirmed = false）的推算学期仍采用校历智能预选
        val unconfirmed = activeConfirmed.copy(confirmed = false)
        val refreshed = SemesterCalibrationPolicy.guess(LocalDate.of(2026, 10, 1), unconfirmed)
        assertEquals(LocalDate.of(2026, 8, 31), refreshed.first)
        assertEquals(LocalDate.of(2027, 1, 11), refreshed.last)
    }

    @Test fun lanternFestivalTableCovers2020To2050AccuratelyAndFallsBackOutsideRange() {
        val known = mapOf(
            2024 to LocalDate.of(2024, 2, 24),
            2025 to LocalDate.of(2025, 2, 12),
            2026 to LocalDate.of(2026, 3, 3),
            2027 to LocalDate.of(2027, 2, 20),
            2028 to LocalDate.of(2028, 2, 9),
            2029 to LocalDate.of(2029, 2, 27),
            2030 to LocalDate.of(2030, 2, 17),
        )
        known.forEach { (year, expected) ->
            assertEquals("Year $year", expected, SemesterCalibrationPolicy.lanternFestival(year))
        }

        for (year in 2020..2050) {
            val lantern = SemesterCalibrationPolicy.lanternFestival(year)
            assertNotNull("Missing lantern festival for $year", lantern)
            val springMonday = SemesterCalibrationPolicy.springStartMonday(year)
            assertEquals(DayOfWeek.MONDAY, springMonday.dayOfWeek)
            assertTrue("Spring start must be after lantern festival for $year", springMonday.isAfter(lantern))
            assertTrue("Spring start must be within 1..7 days after lantern festival for $year", ChronoUnit.DAYS.between(lantern, springMonday) in 1L..7L)

            val autumnMonday = SemesterCalibrationPolicy.autumnStartMonday(year)
            assertEquals(DayOfWeek.MONDAY, autumnMonday.dayOfWeek)
            val sept1 = LocalDate.of(year, 9, 1)
            assertFalse(autumnMonday.isAfter(sept1))
            assertTrue(ChronoUnit.DAYS.between(autumnMonday, sept1) in 0L..6L)
        }

        // 超出 2020–2050 表范围时返回 null，并回退到 2 月 24 日所在周周一
        assertNull(SemesterCalibrationPolicy.lanternFestival(2019))
        assertNull(SemesterCalibrationPolicy.lanternFestival(2051))
        val fallback2051 = SemesterCalibrationPolicy.springStartMonday(2051)
        assertEquals(DayOfWeek.MONDAY, fallback2051.dayOfWeek)
        assertEquals(LocalDate.of(2051, 2, 20), fallback2051)
    }
}
