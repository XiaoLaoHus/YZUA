package cn.yzu.timetable.ui.screens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SplashPolicyTest {
    @Test fun showsOncePerDayAcrossColdRestarts() {
        val day1 = LocalDate.of(2026, 12, 10)
        val day2 = LocalDate.of(2026, 12, 11)

        assertTrue(SplashPolicy.shouldShow(shownThisProcess = false, lastShownDate = null, today = day1))
        assertFalse(SplashPolicy.shouldShow(shownThisProcess = true, lastShownDate = null, today = day1))
        // 杀后台重新冷启动（shownThisProcess = false），但当天已展示过，不再弹出
        assertFalse(SplashPolicy.shouldShow(shownThisProcess = false, lastShownDate = "2026-12-10", today = day1))
        // 次日首次打开恢复弹出
        assertTrue(SplashPolicy.shouldShow(shownThisProcess = false, lastShownDate = "2026-12-10", today = day2))
    }

    @Test fun splashDurationIsShortenedBelowOneSecond() {
        assertTrue(SplashPolicy.DISPLAY_DURATION_MS in 250L..650L)
        assertTrue(SplashPolicy.FADE_OUT_MS <= 300)
    }
}
