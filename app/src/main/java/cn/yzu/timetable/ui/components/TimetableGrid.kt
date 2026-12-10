package cn.yzu.timetable.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.yzu.timetable.data.model.PeriodTime
import cn.yzu.timetable.data.model.ScheduleLesson
import cn.yzu.timetable.ui.theme.LocalGlass
import cn.yzu.timetable.ui.theme.TabularNumbers
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

private val dayNames = listOf("一", "二", "三", "四", "五", "六", "日")
private val blockEndPeriods = YzuTimetable.blocks.map { it.periods.last }.toSet()

/** 课表纵向尺寸：节次高度随字体放大而增高，午休与晚饭留出分隔带。 */
@Immutable
private class GridMetrics(val period: Dp, val gap: Dp) {
    fun top(p: Int): Dp = period * (p - 1) + (if (p > 5) gap else 0.dp) + (if (p > 10) gap else 0.dp)
    fun bottom(p: Int): Dp = top(p) + period
    val total: Dp get() = bottom(YzuTimetable.PERIOD_COUNT)
}

/** 当天课程互相重叠时并排显示，不丢弃任何一门。 */
@Immutable
private data class Placed(val lesson: ScheduleLesson, val lane: Int, val lanes: Int)

@Immutable
private data class GridPlacement(
    val lesson: ScheduleLesson,
    val column: Int,
    val lane: Int,
    val lanes: Int,
    val startPeriod: Int,
    val endPeriod: Int,
)

private fun layoutDay(lessons: List<ScheduleLesson>): List<Placed> {
    if (lessons.isEmpty()) return emptyList()
    if (lessons.size == 1) return listOf(Placed(lessons[0], 0, 1))
    val sorted = lessons.sortedWith(compareBy<ScheduleLesson> { it.startPeriod }.thenByDescending { it.endPeriod })
    val result = ArrayList<Placed>(sorted.size)
    var cluster = ArrayList<Pair<ScheduleLesson, Int>>()
    var clusterEnd = -1
    val laneEnds = ArrayList<Int>()
    fun flush() {
        val lanes = (cluster.maxOfOrNull { it.second } ?: -1) + 1
        cluster.forEach { (l, lane) -> result += Placed(l, lane, lanes) }
        cluster = ArrayList(); laneEnds.clear()
    }
    sorted.forEach { lesson ->
        if (lesson.startPeriod > clusterEnd && cluster.isNotEmpty()) flush()
        val lane = laneEnds.indexOfFirst { it < lesson.startPeriod }.let {
            if (it == -1) { laneEnds += lesson.endPeriod; laneEnds.lastIndex } else { laneEnds[it] = lesson.endPeriod; it }
        }
        cluster += lesson to lane
        clusterEnd = maxOf(clusterEnd, lesson.endPeriod)
    }
    if (cluster.isNotEmpty()) flush()
    return result
}

private fun buildWeekPlacements(lessons: List<ScheduleLesson>, week: Int, days: List<Int>): List<GridPlacement> {
    if (lessons.isEmpty() || days.isEmpty()) return emptyList()
    val byDay = Array(8) { ArrayList<ScheduleLesson>() }
    for (lesson in lessons) {
        val d = lesson.dayOfWeek
        if (d in 1..7 && lesson.occursInWeek(week)) byDay[d].add(lesson)
    }
    val out = ArrayList<GridPlacement>()
    days.forEachIndexed { column, day ->
        layoutDay(byDay[day]).forEach { placed ->
            val start = placed.lesson.startPeriod.coerceIn(1, YzuTimetable.PERIOD_COUNT)
            val end = placed.lesson.endPeriod.coerceIn(start, YzuTimetable.PERIOD_COUNT)
            out += GridPlacement(placed.lesson, column, placed.lane, placed.lanes, start, end)
        }
    }
    return out
}

@Composable fun TimetableDayHeader(weekStart: LocalDate?, today: LocalDate, days: List<Int>, timeColumn: Dp = 40.dp) {
    val glass = LocalGlass.current
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(timeColumn), contentAlignment = Alignment.Center) {
            Text(weekStart?.let { "${it.monthValue}月" } ?: "节次", style = MaterialTheme.typography.labelMedium, color = glass.textMuted, fontWeight = FontWeight.SemiBold)
        }
        days.forEach { day ->
            val date = weekStart?.plusDays((day - 1).toLong())
            val isToday = date == today
            Column(Modifier.weight(1f).padding(horizontal = 2.dp).clip(RoundedCornerShape(12.dp))
                .background(if (isToday) MaterialTheme.colorScheme.primary else Color.Transparent).padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text("周${dayNames[day - 1]}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    color = if (isToday) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                Text(date?.let { if (it.dayOfMonth == 1) "${it.monthValue}月" else "${it.dayOfMonth}" } ?: "", fontSize = 10.sp, style = TabularNumbers,
                    color = if (isToday) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f) else glass.textFaint)
            }
        }
    }
}

/**
 * 一周课表主体（高性能单遍 Layout 渲染）：
 * - 摒弃 BoxWithConstraints 二次子组合与每卡并行协程弹簧动画，首次切入无掉帧；
 * - 20 秒时钟仅驱动当前周的细红线叠层，避免触发全网格重组；
 * - 节次时间取扬大春夏/秋冬时间表，周次与单双周只使用 occursInWeek。
 */
@Composable fun TimetableGrid(
    week: Int,
    lessons: List<ScheduleLesson>,
    periods: List<PeriodTime>,
    weekStart: LocalDate?,
    today: LocalDate,
    now: LocalTime? = null,
    days: List<Int>,
    season: ScheduleSeason,
    onLessonClick: (ScheduleLesson) -> Unit,
    modifier: Modifier = Modifier,
    timeColumn: Dp = 40.dp,
) {
    val glass = LocalGlass.current
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val fontScale = density.fontScale.coerceIn(1f, 1.5f)
    val metrics = remember(fontScale) { GridMetrics(66.dp * fontScale, 22.dp) }
    val slots = remember(season) { YzuTimetable.slots(season) }
    val todayIndex = remember(weekStart, today, days) {
        val col = weekStart?.let { ChronoUnit.DAYS.between(it, today).toInt() + 1 }
        if (col != null && col in 1..7) days.indexOf(col).takeIf { it >= 0 } else null
    }
    val placements = remember(lessons, week, days) { buildWeekPlacements(lessons, week, days) }
    val lineColor = scheme.outlineVariant.copy(alpha = if (glass.dark) 0.5f else 0.8f)
    val dividerBandColor = scheme.primary.copy(alpha = 0.04f)
    val todayHighlightColor = scheme.primary.copy(alpha = if (glass.dark) 0.08f else 0.05f)
    val dayCount = days.size.coerceAtLeast(1)

    Box(
        modifier.fillMaxWidth().height(metrics.total).drawWithCache {
            val timeColPx = timeColumn.toPx()
            val dayWidthPx = ((size.width - timeColPx) / dayCount).coerceAtLeast(1f)
            val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
            val radius = CornerRadius(12.dp.toPx())
            val periodBottoms = (1..YzuTimetable.PERIOD_COUNT).map { p -> p to metrics.bottom(p).toPx() }
            val breakBands = listOf(5, 10).map { p -> metrics.bottom(p).toPx() to metrics.gap.toPx() }
            val todayX = todayIndex?.let { timeColPx + dayWidthPx * it }
            onDrawBehind {
                for ((p, y) in periodBottoms) {
                    val blockEnd = p in blockEndPeriods
                    drawLine(lineColor, Offset(timeColPx, y), Offset(size.width, y), strokeWidth = if (blockEnd) 1.2f else 0.8f,
                        pathEffect = if (blockEnd) null else dash)
                }
                for ((topY, h) in breakBands) {
                    drawRect(dividerBandColor, Offset(0f, topY), Size(size.width, h))
                }
                if (todayX != null) {
                    drawRoundRect(todayHighlightColor, Offset(todayX, 0f), Size(dayWidthPx, size.height), radius)
                }
            }
        },
    ) {
        Layout(
            content = {
                slots.forEach { slot ->
                    Column(
                        Modifier.layoutId("slot-${slot.number}"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text("${slot.number}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface, style = TabularNumbers)
                        Text(slot.startText, fontSize = 9.5.sp, color = glass.textMuted, style = TabularNumbers, lineHeight = 11.sp)
                        Text(slot.endText, fontSize = 9.5.sp, color = glass.textFaint, style = TabularNumbers, lineHeight = 11.sp)
                    }
                }
                Box(Modifier.layoutId("break-5"), contentAlignment = Alignment.Center) {
                    Text("午休", fontSize = 10.sp, color = glass.textFaint, letterSpacing = 6.sp)
                }
                Box(Modifier.layoutId("break-10"), contentAlignment = Alignment.Center) {
                    Text("晚饭", fontSize = 10.sp, color = glass.textFaint, letterSpacing = 6.sp)
                }
                placements.forEachIndexed { idx, item ->
                    val blockHeight = metrics.bottom(item.endPeriod) - metrics.top(item.startPeriod)
                    LessonBlock(
                        lesson = item.lesson,
                        height = blockHeight,
                        modifier = Modifier.layoutId("lesson-$idx"),
                        onClick = onLessonClick,
                    )
                }
            },
            modifier = Modifier.fillMaxSize(),
        ) { measurables, constraints ->
            val width = constraints.maxWidth
            val height = metrics.total.roundToPx()
            val timeColPx = timeColumn.roundToPx()
            val dayWidthF = ((width - timeColPx).coerceAtLeast(1)).toFloat() / dayCount
            val periodPx = metrics.period.roundToPx()
            val gapPx = metrics.gap.roundToPx()

            val slotCount = slots.size
            val breakStart = slotCount
            val lessonStart = slotCount + 2

            val slotPlaceables = Array(slotCount) { i ->
                measurables[i].measure(Constraints.fixed(timeColPx, periodPx))
            }
            val break5 = measurables[breakStart].measure(Constraints.fixed(width, gapPx))
            val break10 = measurables[breakStart + 1].measure(Constraints.fixed(width, gapPx))

            val lessonPlaceables = Array(placements.size) { i ->
                val p = placements[i]
                val laneW = (dayWidthF / p.lanes).roundToInt().coerceAtLeast(1)
                val blockH = (metrics.bottom(p.endPeriod) - metrics.top(p.startPeriod)).roundToPx().coerceAtLeast(1)
                measurables[lessonStart + i].measure(Constraints.fixed(laneW, blockH))
            }

            layout(width, height) {
                for (i in 0 until slotCount) {
                    slotPlaceables[i].placeRelative(0, metrics.top(i + 1).roundToPx())
                }
                break5.placeRelative(0, metrics.bottom(5).roundToPx())
                break10.placeRelative(0, metrics.bottom(10).roundToPx())
                for (i in placements.indices) {
                    val p = placements[i]
                    val laneW = dayWidthF / p.lanes
                    val x = (timeColPx + dayWidthF * p.column + laneW * p.lane).roundToInt()
                    val y = metrics.top(p.startPeriod).roundToPx()
                    lessonPlaceables[i].placeRelative(x, y)
                }
            }
        }

        if (todayIndex != null) {
            CurrentTimeOverlay(
                todayIndex = todayIndex,
                dayCount = dayCount,
                timeColumn = timeColumn,
                slots = slots,
                metrics = metrics,
                overrideNow = now,
                color = scheme.error,
            )
        }
    }
}

/** 独立隔离的当前时间线叠层：仅在包含今日的周订阅时钟，20 秒刷新不影响课程网格重组。 */
@Composable private fun CurrentTimeOverlay(
    todayIndex: Int,
    dayCount: Int,
    timeColumn: Dp,
    slots: List<PeriodSlot>,
    metrics: GridMetrics,
    overrideNow: LocalTime?,
    color: Color,
) {
    val liveNow = if (overrideNow == null) rememberNow().value else overrideNow
    val yDp = nowOffset(liveNow, slots, metrics) ?: return
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
        val timeColPx = timeColumn.toPx()
        val dayWidthPx = ((size.width - timeColPx) / dayCount).coerceAtLeast(1f)
        val x = timeColPx + dayWidthPx * todayIndex
        val y = yDp.toPx()
        drawCircle(color, radius = 3.dp.toPx(), center = Offset(x, y))
        drawLine(color.copy(alpha = 0.85f), Offset(x, y), Offset(x + dayWidthPx, y), strokeWidth = 1.5.dp.toPx())
    }
}

private fun nowOffset(now: LocalTime, slots: List<PeriodSlot>, m: GridMetrics): Dp? {
    if (now.isBefore(slots.first().start) || !now.isBefore(slots.last().end)) return null
    slots.forEachIndexed { i, slot ->
        if (!now.isBefore(slot.start) && now.isBefore(slot.end)) {
            val f = ChronoUnit.SECONDS.between(slot.start, now).toFloat() / ChronoUnit.SECONDS.between(slot.start, slot.end)
            return m.top(slot.number) + m.period * f
        }
        val next = slots.getOrNull(i + 1) ?: return null
        if (!now.isBefore(slot.end) && now.isBefore(next.start)) {
            val f = ChronoUnit.SECONDS.between(slot.end, now).toFloat() / ChronoUnit.SECONDS.between(slot.end, next.start)
            return m.bottom(slot.number) + (m.top(next.number) - m.bottom(slot.number)) * f
        }
    }
    return null
}

private val blockShape = RoundedCornerShape(10.dp)

@Composable private fun LessonBlock(lesson: ScheduleLesson, height: Dp, modifier: Modifier, onClick: (ScheduleLesson) -> Unit) {
    val glass = LocalGlass.current
    val colors = courseColors(lesson.colorIndex, glass.dark)
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier.padding(1.5.dp)
            .clip(blockShape)
            .background(colors.container)
            .clickable(interaction, ripple(color = colors.accent), role = Role.Button) { onClick(lesson) },
    ) {
        Box(Modifier.padding(start = 3.dp, top = 6.dp).width(3.dp).height((height - 15.dp).coerceAtLeast(8.dp)).clip(CircleShape).background(colors.accent))
        Column(Modifier.fillMaxSize().padding(start = 8.dp, end = 3.dp, top = 5.dp, bottom = 4.dp)) {
            Text(lesson.courseName, fontSize = 11.5.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.content,
                maxLines = if (height > 120.dp) 4 else 3, overflow = TextOverflow.Ellipsis)
            if (lesson.classroom.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Text("@" + lesson.classroom, fontSize = 9.5.sp, lineHeight = 11.sp, fontWeight = FontWeight.Medium,
                    color = colors.content.copy(alpha = 0.86f), maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
            if (lesson.teacher.isNotBlank() && height > 110.dp) {
                Spacer(Modifier.weight(1f))
                Text(lesson.teacher, fontSize = 9.sp, lineHeight = 11.sp, color = colors.content.copy(alpha = 0.55f), maxLines = 1,
                    overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Start)
            }
        }
    }
}
