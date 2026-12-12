package cn.yzu.timetable.ui.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.yzu.timetable.data.SemesterDates
import cn.yzu.timetable.ui.components.*
import cn.yzu.timetable.ui.theme.AmbientBackground
import cn.yzu.timetable.ui.theme.LocalGlass
import cn.yzu.timetable.ui.theme.TabularNumbers
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

private fun LocalDate.monday(): LocalDate = with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
private fun LocalDate.md() = "${monthValue}月${dayOfMonth}日"

internal data class CalibrationGuess(
    val firstTerm: Boolean,
    val termYear: Int,
    val recommendedFirst: LocalDate,
    val recommendedWeeks: Int,
    val lanternFestival: LocalDate?,
    val first: LocalDate,
    val last: LocalDate,
)

/**
 * 扬州大学校历智能预选策略（纯 JVM 函数，便于单元测试）：
 * - 下半年度（第一学期/秋季，7–12 月及次年 1 月）：包含 9 月 1 日的周作为首周，建议 20 周；
 * - 上半年度（第二学期/春季，2–6 月）：中国农历元宵节（正月十五）所在周的下一周作为首周，建议 19 周；
 * - 若已保存且已确认的学期日期仍覆盖今天，则沿用用户设置；否则自动预选当前学期建议范围。
 */
internal object SemesterCalibrationPolicy {
    const val AUTUMN_WEEKS = 20
    const val SPRING_WEEKS = 19

    /** 2020–2050 年中国农历元宵节（正月十五）精确公历日期表（按东八区 GB/T 33661-2017 校验）。 */
    private val LANTERN_FESTIVALS: Map<Int, LocalDate> = mapOf(
        2020 to LocalDate.of(2020, 2, 8),
        2021 to LocalDate.of(2021, 2, 26),
        2022 to LocalDate.of(2022, 2, 15),
        2023 to LocalDate.of(2023, 2, 5),
        2024 to LocalDate.of(2024, 2, 24),
        2025 to LocalDate.of(2025, 2, 12),
        2026 to LocalDate.of(2026, 3, 3),
        2027 to LocalDate.of(2027, 2, 20),
        2028 to LocalDate.of(2028, 2, 9),
        2029 to LocalDate.of(2029, 2, 27),
        2030 to LocalDate.of(2030, 2, 17),
        2031 to LocalDate.of(2031, 2, 6),
        2032 to LocalDate.of(2032, 2, 25),
        2033 to LocalDate.of(2033, 2, 14),
        2034 to LocalDate.of(2034, 3, 5),
        2035 to LocalDate.of(2035, 2, 22),
        2036 to LocalDate.of(2036, 2, 11),
        2037 to LocalDate.of(2037, 3, 1),
        2038 to LocalDate.of(2038, 2, 18),
        2039 to LocalDate.of(2039, 2, 7),
        2040 to LocalDate.of(2040, 2, 26),
        2041 to LocalDate.of(2041, 2, 15),
        2042 to LocalDate.of(2042, 2, 5),
        2043 to LocalDate.of(2043, 2, 24),
        2044 to LocalDate.of(2044, 2, 13),
        2045 to LocalDate.of(2045, 3, 3),
        2046 to LocalDate.of(2046, 2, 20),
        2047 to LocalDate.of(2047, 2, 9),
        2048 to LocalDate.of(2048, 2, 28),
        2049 to LocalDate.of(2049, 2, 16),
        2050 to LocalDate.of(2050, 2, 6),
    )

    fun lanternFestival(year: Int): LocalDate? = LANTERN_FESTIVALS[year]

    fun springStartMonday(year: Int): LocalDate {
        val lantern = lanternFestival(year)
        return if (lantern != null) {
            lantern.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(1)
        } else {
            LocalDate.of(year, 2, 24).monday()
        }
    }

    fun autumnStartMonday(year: Int): LocalDate =
        LocalDate.of(year, 9, 1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    fun guess(today: LocalDate, semester: SemesterDates?): CalibrationGuess {
        val firstTerm = today.monthValue >= 7 || today.monthValue == 1
        val termYear = if (firstTerm && today.monthValue == 1) today.year - 1 else today.year
        val lantern = if (firstTerm) null else lanternFestival(termYear)
        val recommendedFirst = if (firstTerm) autumnStartMonday(termYear) else springStartMonday(termYear)
        val recommendedWeeks = if (firstTerm) AUTUMN_WEEKS else SPRING_WEEKS

        val existing = runCatching { semester?.let { it.start() to it.end() } }.getOrNull()
        val validExisting = existing?.takeIf {
            semester?.confirmed == true && !today.isBefore(it.first) && !today.isAfter(it.second)
        }

        val first = validExisting?.first ?: recommendedFirst
        val last = validExisting?.second?.monday()
            ?: recommendedFirst.plusWeeks((recommendedWeeks - 1).toLong())
        return CalibrationGuess(
            firstTerm = firstTerm,
            termYear = termYear,
            recommendedFirst = recommendedFirst,
            recommendedWeeks = recommendedWeeks,
            lanternFestival = lantern,
            first = first,
            last = last,
        )
    }
}

/** 全屏日历标定页，作为 AppRoot 的覆盖层显示。 */
@Composable fun SemesterCalibrationScreen(today: LocalDate, semester: SemesterDates?, error: String?, onSave: (String, String) -> Boolean, onDismiss: () -> Unit) {
    val initial = remember(today, semester) { SemesterCalibrationPolicy.guess(today, semester) }
    var step by remember { mutableIntStateOf(0) }
    var first by remember { mutableStateOf(initial.first) }
    var last by remember { mutableStateOf(initial.last) }
    androidx.activity.compose.BackHandler(onBack = onDismiss)
    run {
        AmbientBackground {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("第 ${step + 1} 步 / 共 2 步", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Text(if (step == 0) "标定开学第一周" else "标定最后一周", style = MaterialTheme.typography.headlineMedium)
                    }
                    GlassIconButton(Icons.Default.Close, "关闭", onDismiss, size = 40.dp)
                }
                Row(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(2) { i -> Box(Modifier.height(4.dp).width(if (i == step) 28.dp else 12.dp).clip(CircleShape)
                        .background(if (i <= step) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))) }
                }
                val hint = when {
                    step == 1 -> "已按校历建议 ${initial.recommendedWeeks} 周给出预选。请对照学校校历，点选本学期最后一周（通常是考试周）。"
                    initial.firstTerm -> "检测到当前处于下半年度（秋季学期），已参考校历预选包含 9 月 1 日的周作为首周；如有差异可直接点选其他周。"
                    initial.lanternFestival != null -> "检测到当前处于上半年度（春季学期），已参考校历预选元宵节（${initial.lanternFestival.md()}）的下一周作为首周；如有差异可直接点选其他周。"
                    else -> "检测到当前处于上半年度（春季学期），已参考校历预选 2 月下旬的周作为首周；如有差异可直接点选其他周。"
                }
                StatusBanner(hint, Icons.Default.Lightbulb, modifier = Modifier.padding(horizontal = 16.dp))
                AnimatedContent(step, Modifier.weight(1f), transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (slideInHorizontally(spring(dampingRatio = 0.85f, stiffness = 320f)) { it * dir } + fadeIn()) togetherWith
                        (slideOutHorizontally(spring(dampingRatio = 0.85f, stiffness = 320f)) { -it * dir / 3 } + fadeOut())
                }, label = "calibrationStep") { s ->
                    if (s == 0) {
                        val anchor = YearMonth.from(initial.recommendedFirst)
                        val months = (-1..3).map { anchor.plusMonths(it.toLong()) }
                        MonthList(months, initialIndex = 1) { month ->
                            CalendarMonth(
                                month = month,
                                today = today,
                                selectStart = first,
                                selectEnd = null,
                                rangeStart = null,
                                candidate = initial.recommendedFirst,
                                onPick = {
                                    first = it
                                    last = it.plusWeeks((initial.recommendedWeeks - 1).toLong())
                                },
                            )
                        }
                    } else {
                        val start = first
                        val months = (0..7).map { YearMonth.from(start).plusMonths(it.toLong()) }
                        val target = months.indexOfFirst { it == YearMonth.from(last) }.coerceAtLeast(0)
                        MonthList(months, initialIndex = (target - 1).coerceAtLeast(0)) { month ->
                            CalendarMonth(
                                month = month,
                                today = today,
                                selectStart = last,
                                selectEnd = null,
                                rangeStart = start,
                                candidate = null,
                                onPick = { picked -> last = if (picked.isBefore(start)) start else picked },
                            )
                        }
                    }
                }
                CalibrationFooter(step, first, last, error, onBack = { step = 0 }, onNext = { step = 1 }, onSave = {
                    if (onSave(first.toString(), last.plusDays(6).toString())) onDismiss()
                })
            }
        }
    }
}

@Composable private fun MonthList(months: List<YearMonth>, initialIndex: Int, item: @Composable (YearMonth) -> Unit) {
    val list = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex.coerceIn(0, months.lastIndex))
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(months, key = { it.toString() }) { item(it) }
    }
}

private val weekHeads = listOf("一", "二", "三", "四", "五", "六", "日")

/**
 * 月历：每一行就是一个教学周，点任意一天即选中所在周（以周一为准）。
 * rangeStart 不为空时（第二步）在左侧标出教学周序号，并淡色填充第一周到所选最后一周的区间。
 */
@Composable private fun CalendarMonth(month: YearMonth, today: LocalDate, selectStart: LocalDate?, selectEnd: LocalDate?, rangeStart: LocalDate?, candidate: LocalDate?, onPick: (LocalDate) -> Unit) {
    val glass = LocalGlass.current
    val primary = MaterialTheme.colorScheme.primary
    val firstRow = month.atDay(1).monday()
    val rows = generateSequence(firstRow) { it.plusWeeks(1) }.takeWhile { !it.isAfter(month.atEndOfMonth()) }.toList()
    GlassCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 14.dp, bottom = 10.dp)) {
        Text("${month.year}年${month.monthValue}月", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 8.dp, bottom = 8.dp))
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.width(44.dp))
            weekHeads.forEach { Text(it, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = glass.textFaint, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
        }
        rows.forEach { monday ->
            val selected = monday == selectStart
            val inRange = rangeStart != null && selectStart != null && !monday.isBefore(rangeStart) && !monday.isAfter(selectStart)
            val isCandidate = candidate != null && monday == candidate
            val weekNo = rangeStart?.let { ChronoUnit.WEEKS.between(it, monday).toInt() + 1 }?.takeIf { it >= 1 }
            val bg = when { selected -> primary; inRange -> primary.copy(alpha = 0.10f); else -> Color.Transparent }
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(14.dp)).background(bg)
                .then(if (isCandidate && !selected) Modifier.border(1.5.dp, primary.copy(alpha = 0.6f), RoundedCornerShape(14.dp)) else Modifier)
                .clickable { onPick(monday) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(44.dp), contentAlignment = Alignment.Center) {
                    val label = when { weekNo != null -> "${weekNo}周"; isCandidate -> "推荐"; else -> "" }
                    Text(label, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, style = TabularNumbers,
                        color = if (selected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.9f) else primary.copy(alpha = 0.8f))
                }
                (0..6).forEach { offset ->
                    val day = monday.plusDays(offset.toLong())
                    val inMonth = YearMonth.from(day) == month
                    val isSeptFirst = day.monthValue == 9 && day.dayOfMonth == 1
                    val isLantern = day == SemesterCalibrationPolicy.lanternFestival(day.year)
                    val isMilestone = isSeptFirst || isLantern
                    val color = when {
                        selected -> MaterialTheme.colorScheme.onPrimary.copy(alpha = if (inMonth) 1f else 0.55f)
                        !inMonth -> glass.textFaint.copy(alpha = 0.5f)
                        day == today -> primary
                        isMilestone -> glass.warning
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text(
                            "${day.dayOfMonth}",
                            color = color,
                            style = MaterialTheme.typography.bodyMedium.merge(TabularNumbers),
                            fontWeight = if (day == today || isMilestone) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                }
            }
        }
    }
}

@Composable private fun CalibrationFooter(step: Int, first: LocalDate?, last: LocalDate?, error: String?, onBack: () -> Unit, onNext: () -> Unit, onSave: () -> Unit) {
    val glass = LocalGlass.current
    val weeks = if (first != null && last != null) ChronoUnit.WEEKS.between(first, last).toInt() + 1 else null
    val valid = weeks != null && weeks in 1..30
    GlassCard(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), strong = true, contentPadding = PaddingValues(18.dp)) {
        if (step == 0) {
            Text("开学第一周", style = MaterialTheme.typography.labelMedium, color = glass.textFaint)
            Text(first?.let { "${it.md()}（周一） – ${it.plusDays(6).md()}" } ?: "请在日历中点选一周", style = MaterialTheme.typography.titleMedium)
        } else {
            Text("最后一周 · 共 ${weeks ?: "—"} 周", style = MaterialTheme.typography.labelMedium, color = glass.textFaint)
            Text(last?.let { "${it.md()} – ${it.plusDays(6).md()}（学期结束日）" } ?: "请在日历中点选一周", style = MaterialTheme.typography.titleMedium)
            if (weeks != null && weeks > 30) Text("学期最长 30 周，请重新选择", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp)) }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (step == 1) GlassCapsuleButton("上一步", onBack, Modifier.weight(1f))
            if (step == 0) PrimaryCapsuleButton("下一步：选择最后一周", onNext, Modifier.weight(1f), enabled = first != null)
            else PrimaryCapsuleButton("保存", onSave, Modifier.weight(1f), enabled = valid)
        }
    }
}
