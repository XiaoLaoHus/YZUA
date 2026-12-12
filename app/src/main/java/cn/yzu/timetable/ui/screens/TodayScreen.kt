package cn.yzu.timetable.ui.screens

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.yzu.timetable.data.model.ScheduleLesson
import cn.yzu.timetable.ui.AppUiState
import cn.yzu.timetable.ui.components.*
import cn.yzu.timetable.ui.theme.LocalGlass
import cn.yzu.timetable.ui.theme.TabularNumbers
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private enum class LessonPhase { Ongoing, Upcoming, Finished }

private sealed interface TodayEntry {
    val key: String
    val phase: LessonPhase
    val sortTime: LocalTime
    val sortPeriod: Int

    data class Lesson(
        val lesson: ScheduleLesson,
        val start: PeriodSlot?,
        val end: PeriodSlot?,
        override val phase: LessonPhase,
    ) : TodayEntry {
        override val key: String get() = "l-${lesson.id}-${lesson.startPeriod}"
        override val sortTime: LocalTime get() = start?.start ?: LocalTime.MAX
        override val sortPeriod: Int get() = lesson.startPeriod
    }

    data class Exam(
        val exam: TrackedExam,
        val start: LocalTime?,
        val end: LocalTime?,
        override val phase: LessonPhase,
    ) : TodayEntry {
        override val key: String get() = "e-${exam.key}"
        override val sortTime: LocalTime get() = start ?: LocalTime.MAX
        override val sortPeriod: Int get() = 0
    }
}

private val examClockRegex = Regex("""\d{1,2}:\d{2}""")
private val hhmmFmt = DateTimeFormatter.ofPattern("HH:mm")

private fun classifyEntries(
    lessons: List<ScheduleLesson>,
    exams: List<TrackedExam>,
    today: LocalDate,
    season: ScheduleSeason,
    fallback: List<cn.yzu.timetable.data.model.PeriodTime>,
    now: LocalTime,
): List<TodayEntry> {
    val lessonEntries = lessons.map { lesson ->
        val range = YzuTimetable.lessonRange(lesson, season, fallback)
        val phase = when {
            range == null -> LessonPhase.Upcoming
            now.isBefore(range.first.start) -> LessonPhase.Upcoming
            now.isBefore(range.second.end) -> LessonPhase.Ongoing
            else -> LessonPhase.Finished
        }
        TodayEntry.Lesson(lesson, range?.first, range?.second, phase)
    }
    val examEntries = exams.mapNotNull { exam ->
        val parsedStart = parseExamTime(exam.startTime) ?: return@mapNotNull null
        if (parsedStart.toLocalDate() != today) return@mapNotNull null
        val hasStartClock = examClockRegex.containsMatchIn(exam.startTime)
        val startTime = if (hasStartClock) parsedStart.toLocalTime() else null
        val parsedEnd = parseExamTime(exam.endTime)?.takeIf { examClockRegex.containsMatchIn(exam.endTime) }
        val endTime = when {
            parsedEnd != null && (startTime == null || parsedEnd.toLocalTime().isAfter(startTime)) -> parsedEnd.toLocalTime()
            startTime != null -> startTime.plusHours(2).let { if (it.isBefore(startTime)) LocalTime.of(23, 59) else it }
            else -> null
        }
        val phase = when {
            startTime == null || endTime == null -> LessonPhase.Upcoming
            now.isBefore(startTime) -> LessonPhase.Upcoming
            now.isBefore(endTime) -> LessonPhase.Ongoing
            else -> LessonPhase.Finished
        }
        TodayEntry.Exam(exam, startTime, endTime, phase)
    }
    return (lessonEntries + examEntries).sortedWith(
        compareBy<TodayEntry> { it.phase.ordinal }
            .thenBy { it.sortTime }
            .thenBy { it.sortPeriod },
    )
}

@Composable fun TodayScreen(
    state: AppUiState,
    onProfile: () -> Unit,
    onDismissGuide: () -> Unit,
    onLesson: (ScheduleLesson) -> Unit,
    onExams: () -> Unit = {},
    previewTime: LocalTime? = null,
) {
    val prefs = LocalDisplayPreferences.current
    val glass = LocalGlass.current
    val examTracker = rememberExamTrackerStore()
    val clock by rememberNow()
    val now = previewTime ?: clock
    var settingsOpen by remember { mutableStateOf(false) }
    var hitokotoHiddenOnce by rememberSaveable { mutableStateOf(false) }
    var confirmDismissHitokoto by remember { mutableStateOf(false) }
    if (settingsOpen) TodaySettingsSheet { settingsOpen = false }
    if (confirmDismissHitokoto) {
        DismissHitokotoDialog(
            onNeverShowAgain = {
                prefs.dismissHitokotoForever()
                confirmDismissHitokoto = false
            },
            onDismissOnce = {
                hitokotoHiddenOnce = true
                confirmDismissHitokoto = false
            },
            onCancel = { confirmDismissHitokoto = false },
        )
    }
    val showHitokoto = !prefs.hitokotoNeverShow && !hitokotoHiddenOnce
    val season = YzuTimetable.season(state.today, prefs.seasonMode)
    val week = state.semester?.weekOn(state.today)
    val mergedLessons = remember(state.lessons, prefs.customLessons) { state.lessons + prefs.customLessons }
    val todayLessons = remember(mergedLessons, state.today, state.semester) {
        cn.yzu.timetable.data.AcademicCalendar.todayLessons(state.today, state.semester, mergedLessons)
    }
    val allExams = remember(state.exams, examTracker.customExams, examTracker.examOverrides) {
        ExamScoreMatcher.mergeExams(state.exams, examTracker.customExams, examTracker.examOverrides)
    }
    val entries = remember(todayLessons, allExams, state.today, season, state.periods, now) {
        classifyEntries(todayLessons, allExams, state.today, season, state.periods, now)
    }
    val todayExamCount = remember(entries) { entries.count { it is TodayEntry.Exam } }
    val todayLessonCount = remember(entries) { entries.count { it is TodayEntry.Lesson } }
    val finishedLessonCount = remember(entries) { entries.count { it is TodayEntry.Lesson && it.phase == LessonPhase.Finished } }
    val outOfRange = remember(state.semester, state.today) {
        runCatching { state.semester?.let { state.today.isBefore(it.start()) || state.today.isAfter(it.end()) } }.getOrNull() == true
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = LocalBottomBarSpace.current + 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item("header") {
            Column(Modifier.statusBarsPadding().padding(top = 8.dp, bottom = 4.dp)) {
                Text(
                    state.today.format(DateTimeFormatter.ofPattern("EEEE", Locale.SIMPLIFIED_CHINESE)) + (week?.let { " · 第 $it 周" } ?: ""),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(state.today.format(DateTimeFormatter.ofPattern("M月d日", Locale.SIMPLIFIED_CHINESE)), style = MaterialTheme.typography.headlineLarge, modifier = Modifier.weight(1f))
                    GlassIconButton(if (prefs.reminderEnabled) Icons.Default.NotificationsActive else Icons.Default.Tune, "今日设置", { settingsOpen = true }, size = 40.dp)
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    InfoChip("${season.label}作息", color = glass.textMuted, icon = Icons.Default.Schedule)
                    if (todayLessonCount > 0) InfoChip("$todayLessonCount 门课 · 已上 $finishedLessonCount", icon = Icons.Default.AutoStories)
                    if (todayExamCount > 0) InfoChip("$todayExamCount 场考试", color = glass.warning, icon = Icons.Default.EventAvailable)
                }
            }
        }
        if (!state.onboarded) item("guide") {
            GlassCard(Modifier.fillMaxWidth(), tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f), contentPadding = PaddingValues(20.dp)) {
                Box(Modifier.size(46.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.School, null, tint = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.height(12.dp))
                Text("欢迎使用 YZUA", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(6.dp))
                Text("先到“我的”完成学校统一认证。导入一次后，课表、成绩和考试安排保存在本机，下次打开即可查看。", style = MaterialTheme.typography.bodyMedium, color = glass.textMuted)
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PrimaryCapsuleButton("去我的完成登录", onProfile)
                    Spacer(Modifier.width(8.dp))
                    TextButton(onDismissGuide) { Text("稍后设置") }
                }
            }
        }
        if (outOfRange) item("calibrate") {
            StatusBanner("当前日期不在已保存的学期范围内，请重新校准学期日期。", Icons.Default.EditCalendar, BannerTone.Warning, action = "校准", onAction = onProfile)
        }
        state.semesterReminder?.let { message -> item("reminder") {
            StatusBanner(message, Icons.AutoMirrored.Filled.EventNote, BannerTone.Warning, action = "前往", onAction = onProfile)
        } }
        if (showHitokoto) {
            item("hitokoto") { TodayHitokotoCard(onRequestDismiss = { confirmDismissHitokoto = true }) }
        }
        item("weather") { TodayWeatherStrip() }
        if (state.loading) item("loading") { LoadingStrip(true) }
        when {
            state.scheduleUpdated == null && entries.isEmpty() -> item("empty") {
                EmptyState(Icons.Default.CalendarMonth, "还没有导入课表", "连接校园网或手机 VPN 后，在“我的”中登录导入。", action = "前往我的", onAction = onProfile)
            }
            state.semester == null && entries.isEmpty() -> item("nosemester") {
                EmptyState(Icons.Default.EditCalendar, "请先校准学期日期", "课表已保存。在“我的”中标定开学第一周后，就能按日期显示今日课程。", action = "去校准", onAction = onProfile)
            }
            week == null && state.semester != null && entries.isEmpty() -> item("outside") {
                EmptyState(Icons.Default.BeachAccess, "今天不在学期内", "今天不在保存的学期日期范围内，暂不套用旧课表。")
            }
            entries.isEmpty() -> item("free") {
                EmptyState(Icons.Default.WbSunny, "今天没有课程", "按已保存的本学期课表筛选，好好安排这一天。")
            }
        }
        val ongoing = entries.filter { it.phase == LessonPhase.Ongoing }
        val upcoming = entries.filter { it.phase == LessonPhase.Upcoming }
        val done = entries.filter { it.phase == LessonPhase.Finished }

        if (ongoing.isNotEmpty()) {
            val ongoingLabel = if (ongoing.all { it is TodayEntry.Exam }) "正在考试" else "正在进行"
            item("l-ongoing") { SectionLabel(ongoingLabel) }
        }
        items(ongoing, key = { "o-" + it.key }) { entry ->
            when (entry) {
                is TodayEntry.Lesson -> OngoingLessonCard(entry, now, onLesson, Modifier.animateItem())
                is TodayEntry.Exam -> OngoingExamCard(entry, now, onExams, Modifier.animateItem())
            }
        }

        if (upcoming.isNotEmpty()) item("l-up") { SectionLabel("待上", trailing = "${upcoming.size} 项") }
        items(upcoming, key = { "u-" + it.key }) { entry ->
            val highlight = entry === upcoming.first()
            when (entry) {
                is TodayEntry.Lesson -> LessonRow(entry, now, onLesson, Modifier.animateItem(), highlight = highlight)
                is TodayEntry.Exam -> ExamTodayRow(entry, now, onExams, Modifier.animateItem(), highlight = highlight)
            }
        }

        if (done.isNotEmpty()) item("l-done") { SectionLabel("已上", trailing = "${done.size} 项") }
        items(done, key = { "d-" + it.key }) { entry ->
            when (entry) {
                is TodayEntry.Lesson -> LessonRow(entry, now, onLesson, Modifier.animateItem())
                is TodayEntry.Exam -> ExamTodayRow(entry, now, onExams, Modifier.animateItem())
            }
        }

        state.error?.let { item("error") { StatusBanner(it, Icons.Default.ErrorOutline, BannerTone.Error) } }
        state.scheduleUpdated?.let { item("footer") {
            Text("课表更新于 $it · 数据保存在本机", style = MaterialTheme.typography.labelSmall, color = glass.textFaint, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
        } }
    }
}

private fun minutesText(minutes: Long): String = when {
    minutes < 1 -> "不到 1 分钟"
    minutes < 60 -> "$minutes 分钟"
    else -> "${minutes / 60} 小时" + if (minutes % 60 != 0L) " ${minutes % 60} 分" else ""
}

@Composable private fun OngoingLessonCard(item: TodayEntry.Lesson, now: LocalTime, onLesson: (ScheduleLesson) -> Unit, modifier: Modifier = Modifier) {
    val glass = LocalGlass.current
    val primary = MaterialTheme.colorScheme.primary
    val start = item.start ?: return
    val end = item.end ?: return
    val totalSec = ChronoUnit.SECONDS.between(start.start, end.end).coerceAtLeast(1)
    val progressTarget = ChronoUnit.SECONDS.between(start.start, now).toFloat() / totalSec
    val progress by animateFloatAsState(progressTarget, tween(900, easing = FastOutSlowInEasing), label = "lessonProgress")
    val pulse = rememberInfiniteTransition(label = "pulse").animateFloat(0.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "dot")
    GlassCard(modifier.fillMaxWidth(), onClick = { onLesson(item.lesson) }, tint = primary.copy(alpha = if (glass.dark) 0.16f else 0.09f), strong = true, contentPadding = PaddingValues(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).alpha(pulse.value).clip(CircleShape).background(primary))
            Spacer(Modifier.width(8.dp))
            Text("进行中 · 第 ${item.lesson.startPeriod}–${item.lesson.endPeriod} 节", style = MaterialTheme.typography.labelLarge, color = primary, modifier = Modifier.weight(1f))
            Text("还剩 " + minutesText(ChronoUnit.MINUTES.between(now, end.end) + 1), style = MaterialTheme.typography.labelLarge.merge(TabularNumbers), color = primary)
        }
        Spacer(Modifier.height(12.dp))
        Text(item.lesson.courseName, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Place, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(item.lesson.classroom.ifBlank { "未提供地点" }, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (item.lesson.teacher.isNotBlank()) Text(item.lesson.teacher, style = MaterialTheme.typography.bodySmall, color = glass.textFaint, maxLines = 1)
        }
        Spacer(Modifier.height(16.dp))
        GlassProgress(progress, Modifier.fillMaxWidth())
        Spacer(Modifier.height(6.dp))
        Row {
            Text(start.startText, style = MaterialTheme.typography.labelMedium.merge(TabularNumbers), color = glass.textMuted, modifier = Modifier.weight(1f))
            Text("${(progressTarget.coerceIn(0f, 1f) * 100).toInt()}%", style = MaterialTheme.typography.labelMedium.merge(TabularNumbers), color = glass.textFaint)
            Text(end.endText, style = MaterialTheme.typography.labelMedium.merge(TabularNumbers), color = glass.textMuted, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.End)
        }
    }
}

@Composable private fun OngoingExamCard(item: TodayEntry.Exam, now: LocalTime, onExams: () -> Unit, modifier: Modifier = Modifier) {
    val glass = LocalGlass.current
    val accent = glass.warning
    val start = item.start ?: return
    val end = item.end ?: return
    val totalSec = ChronoUnit.SECONDS.between(start, end).coerceAtLeast(1)
    val progressTarget = ChronoUnit.SECONDS.between(start, now).toFloat() / totalSec
    val progress by animateFloatAsState(progressTarget, tween(900, easing = FastOutSlowInEasing), label = "examProgress")
    val pulse = rememberInfiniteTransition(label = "examPulse").animateFloat(0.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "examDot")
    GlassCard(modifier.fillMaxWidth(), onClick = onExams, tint = accent.copy(alpha = if (glass.dark) 0.16f else 0.10f), strong = true, contentPadding = PaddingValues(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).alpha(pulse.value).clip(CircleShape).background(accent))
            Spacer(Modifier.width(8.dp))
            Text("正在考试", style = MaterialTheme.typography.labelLarge, color = accent, modifier = Modifier.weight(1f))
            Text("还剩 " + minutesText(ChronoUnit.MINUTES.between(now, end) + 1), style = MaterialTheme.typography.labelLarge.merge(TabularNumbers), color = accent)
        }
        Spacer(Modifier.height(12.dp))
        Text(item.exam.courseName, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Place, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(item.exam.location.ifBlank { "未填写地点" }, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            InfoChip("考试", color = accent)
        }
        Spacer(Modifier.height(16.dp))
        GlassProgress(progress, Modifier.fillMaxWidth(), color = accent)
        Spacer(Modifier.height(6.dp))
        Row {
            Text(start.format(hhmmFmt), style = MaterialTheme.typography.labelMedium.merge(TabularNumbers), color = glass.textMuted, modifier = Modifier.weight(1f))
            Text("${(progressTarget.coerceIn(0f, 1f) * 100).toInt()}%", style = MaterialTheme.typography.labelMedium.merge(TabularNumbers), color = glass.textFaint)
            Text(end.format(hhmmFmt), style = MaterialTheme.typography.labelMedium.merge(TabularNumbers), color = glass.textMuted, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.End)
        }
    }
}

@Composable private fun LessonRow(item: TodayEntry.Lesson, now: LocalTime, onLesson: (ScheduleLesson) -> Unit, modifier: Modifier = Modifier, highlight: Boolean = false) {
    val glass = LocalGlass.current
    val colors = courseColors(item.lesson.colorIndex, glass.dark)
    val finished = item.phase == LessonPhase.Finished
    GlassCard(modifier.fillMaxWidth().alpha(if (finished) 0.6f else 1f), onClick = { onLesson(item.lesson) }, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(58.dp)) {
                Text(item.start?.startText ?: "第${item.lesson.startPeriod}节", style = MaterialTheme.typography.titleLarge.merge(TabularNumbers), fontWeight = FontWeight.Bold)
                Text(item.end?.endText ?: "", style = MaterialTheme.typography.labelMedium.merge(TabularNumbers), color = glass.textFaint)
            }
            Box(Modifier.padding(horizontal = 10.dp).width(4.dp).height(46.dp).clip(CircleShape).background(colors.accent))
            Column(Modifier.weight(1f)) {
                Text(item.lesson.courseName, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Place, null, tint = glass.textMuted, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(3.dp))
                    Text(item.lesson.classroom.ifBlank { "未提供地点" }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Text(listOf("第 ${item.lesson.startPeriod}–${item.lesson.endPeriod} 节", item.lesson.teacher).filter(String::isNotBlank).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall, color = glass.textFaint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            when {
                finished -> Icon(Icons.Default.CheckCircle, "已上", tint = glass.success.copy(alpha = 0.8f), modifier = Modifier.size(20.dp))
                highlight && item.start != null -> {
                    val wait = ChronoUnit.MINUTES.between(now, item.start.start) + 1
                    if (wait <= 180) InfoChip(minutesText(wait) + "后")
                }
            }
        }
    }
}

@Composable private fun ExamTodayRow(item: TodayEntry.Exam, now: LocalTime, onExams: () -> Unit, modifier: Modifier = Modifier, highlight: Boolean = false) {
    val glass = LocalGlass.current
    val accent = glass.warning
    val finished = item.phase == LessonPhase.Finished
    GlassCard(
        modifier.fillMaxWidth().alpha(if (finished) 0.6f else 1f),
        onClick = onExams,
        tint = if (finished) null else accent.copy(alpha = if (glass.dark) 0.12f else 0.06f),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(58.dp)) {
                Text(item.start?.format(hhmmFmt) ?: "今日", style = MaterialTheme.typography.titleLarge.merge(TabularNumbers), fontWeight = FontWeight.Bold)
                Text(item.end?.format(hhmmFmt) ?: "考试", style = MaterialTheme.typography.labelMedium.merge(TabularNumbers), color = glass.textFaint)
            }
            Box(Modifier.padding(horizontal = 10.dp).width(4.dp).height(46.dp).clip(CircleShape).background(accent))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(item.exam.courseName, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    InfoChip("考试", color = accent)
                }
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Place, null, tint = glass.textMuted, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(3.dp))
                    Text(item.exam.location.ifBlank { "未填写地点" }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            when {
                finished -> Icon(Icons.Default.CheckCircle, "已结束", tint = glass.success.copy(alpha = 0.8f), modifier = Modifier.size(20.dp))
                highlight && item.start != null -> {
                    val wait = ChronoUnit.MINUTES.between(now, item.start) + 1
                    if (wait <= 180) InfoChip(minutesText(wait) + "后", color = accent)
                }
            }
        }
    }
}
