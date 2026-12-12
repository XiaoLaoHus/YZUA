package cn.yzu.timetable.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cn.yzu.timetable.ui.theme.LocalGlass
import cn.yzu.timetable.ui.theme.TabularNumbers
import cn.yzu.timetable.ui.theme.liquidGlass
import cn.yzu.timetable.ui.theme.pressScale
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs

private val pickerWeekHeads = listOf("一", "二", "三", "四", "五", "六", "日")
private val pickerWeekNames = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
private val pickerTimeFmt = DateTimeFormatter.ofPattern("HH:mm")

private val examStartPresets = listOf(
    LocalTime.of(8, 0),
    LocalTime.of(8, 30),
    LocalTime.of(9, 0),
    LocalTime.of(14, 0),
    LocalTime.of(14, 30),
    LocalTime.of(19, 0),
)

private val examDurationPresets = listOf(
    "90 分钟" to 90L,
    "2 小时" to 120L,
    "2.5 小时" to 150L,
    "3 小时" to 180L,
)

/** 统一液态玻璃弹窗容器：在浅色/深色模式下保持高可读磨砂底色 + 玻璃光泽高光边。 */
@Composable
private fun GlassPickerDialogSurface(
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val glass = LocalGlass.current
    val shape = RoundedCornerShape(28.dp)
    val baseColor = if (glass.dark) Color(0xF21B1E27) else Color(0xF5F6F8FC)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 390.dp)
                    .fillMaxWidth()
                    .clip(shape)
                    .background(baseColor)
                    .liquidGlass(shape, strong = true, elevation = 18.dp)
                    .padding(horizontal = 18.dp, vertical = 18.dp),
                content = content,
            )
        }
    }
}

/** 液态玻璃日期选择器，用于替代系统原生 DatePickerDialog。 */
@Composable
fun GlassDatePickerDialog(
    initialDate: LocalDate,
    today: LocalDate = LocalDate.now(),
    title: String = "选择考试日期",
    onDismiss: () -> Unit,
    onConfirm: (LocalDate) -> Unit,
) {
    val glass = LocalGlass.current
    val primary = MaterialTheme.colorScheme.primary
    var selected by remember(initialDate) { mutableStateOf(initialDate) }
    var displayedMonth by remember(initialDate) { mutableStateOf(YearMonth.from(initialDate)) }

    val firstMonday = remember(displayedMonth) {
        displayedMonth.atDay(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    }
    val weeks = remember(displayedMonth, firstMonday) {
        generateSequence(firstMonday) { it.plusWeeks(1) }
            .takeWhile { !it.isAfter(displayedMonth.atEndOfMonth()) }
            .toList()
    }

    GlassPickerDialogSurface(onDismiss = onDismiss) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.labelLarge, color = primary)
                Spacer(Modifier.height(2.dp))
                Text(
                    "${selected.year}年${selected.monthValue}月${selected.dayOfMonth}日 · ${pickerWeekNames[selected.dayOfWeek.value - 1]}",
                    style = MaterialTheme.typography.titleLarge.merge(TabularNumbers),
                    fontWeight = FontWeight.Bold,
                )
            }
            GlassIconButton(Icons.Default.Close, "关闭", onDismiss, size = 36.dp)
        }

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val quickDates = listOf(
                "今天" to today,
                "明天" to today.plusDays(1),
                "下周" to today.plusDays(7),
            )
            quickDates.forEach { (label, target) ->
                val isCurrent = selected == target
                PickerChip(
                    text = label,
                    selected = isCurrent,
                    onClick = {
                        selected = target
                        displayedMonth = YearMonth.from(target)
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(CircleShape)
                .liquidGlass(CircleShape, strong = true)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = { displayedMonth = displayedMonth.minusYears(1) },
                modifier = Modifier.size(32.dp),
            ) {
                Icon(Icons.Default.KeyboardDoubleArrowLeft, "上一年", tint = glass.textMuted, modifier = Modifier.size(18.dp))
            }
            IconButton(
                onClick = { displayedMonth = displayedMonth.minusMonths(1) },
                modifier = Modifier.size(32.dp),
            ) {
                Icon(Icons.Default.ChevronLeft, "上个月", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
            }
            Text(
                "${displayedMonth.year}年 ${displayedMonth.monthValue}月",
                style = MaterialTheme.typography.titleMedium.merge(TabularNumbers),
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = { displayedMonth = displayedMonth.plusMonths(1) },
                modifier = Modifier.size(32.dp),
            ) {
                Icon(Icons.Default.ChevronRight, "下个月", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
            }
            IconButton(
                onClick = { displayedMonth = displayedMonth.plusYears(1) },
                modifier = Modifier.size(32.dp),
            ) {
                Icon(Icons.Default.KeyboardDoubleArrowRight, "下一年", tint = glass.textMuted, modifier = Modifier.size(18.dp))
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(Modifier.fillMaxWidth()) {
            pickerWeekHeads.forEach { head ->
                Text(
                    head,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = glass.textFaint,
                    textAlign = TextAlign.Center,
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            weeks.forEach { monday ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    for (offset in 0..6) {
                        val day = monday.plusDays(offset.toLong())
                        val inMonth = YearMonth.from(day) == displayedMonth
                        val isSelected = day == selected
                        val isToday = day == today
                        val interaction = remember(day) { MutableInteractionSource() }
                        val cellShape = RoundedCornerShape(12.dp)
                        val bg = when {
                            isSelected -> primary
                            isToday -> primary.copy(alpha = if (glass.dark) 0.18f else 0.11f)
                            else -> Color.Transparent
                        }
                        val fg = when {
                            isSelected -> MaterialTheme.colorScheme.onPrimary
                            !inMonth -> glass.textFaint.copy(alpha = 0.42f)
                            isToday -> primary
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .pressScale(interaction, 0.90f)
                                .clip(cellShape)
                                .background(bg)
                                .then(
                                    if (isToday && !isSelected) {
                                        Modifier.border(1.dp, primary.copy(alpha = 0.55f), cellShape)
                                    } else {
                                        Modifier
                                    },
                                )
                                .clickable(interaction, ripple(color = primary), role = Role.Button) {
                                    selected = day
                                    if (!inMonth) displayedMonth = YearMonth.from(day)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "${day.dayOfMonth}",
                                style = MaterialTheme.typography.bodyMedium.merge(TabularNumbers),
                                fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Normal,
                                color = fg,
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassCapsuleButton("取消", onDismiss, Modifier.weight(1f), color = glass.textMuted)
            PrimaryCapsuleButton("确定", { onConfirm(selected) }, Modifier.weight(1f), icon = Icons.Default.Check)
        }
    }
}

/** 液态玻璃 24 小时滚轮时间选择器（支持滑动吸附 + 点击微调 + 考试常用时段快捷预设），替代原生 TimePickerDialog。 */
@Composable
fun GlassTimePickerDialog(
    initialTime: LocalTime,
    title: String = "选择时间",
    referenceStartTime: LocalTime? = null,
    onDismiss: () -> Unit,
    onConfirm: (LocalTime) -> Unit,
) {
    val glass = LocalGlass.current
    val primary = MaterialTheme.colorScheme.primary
    val scope = rememberCoroutineScope()

    var hour by remember(initialTime) { mutableIntStateOf(initialTime.hour) }
    var minute by remember(initialTime) { mutableIntStateOf(initialTime.minute) }

    val hourListState = rememberLazyListState(initialFirstVisibleItemIndex = initialTime.hour)
    val minuteListState = rememberLazyListState(initialFirstVisibleItemIndex = initialTime.minute)
    var hourJumping by remember { mutableStateOf(false) }
    var minuteJumping by remember { mutableStateOf(false) }

    fun jumpTo(target: LocalTime) {
        hour = target.hour
        minute = target.minute
        scope.launch {
            hourJumping = true
            try {
                hourListState.animateScrollToItem(target.hour)
            } finally {
                hourJumping = false
            }
        }
        scope.launch {
            minuteJumping = true
            try {
                minuteListState.animateScrollToItem(target.minute)
            } finally {
                minuteJumping = false
            }
        }
    }

    val selectedTime = LocalTime.of(hour, minute)
    val invalidEnd = referenceStartTime != null && !selectedTime.isAfter(referenceStartTime)

    GlassPickerDialogSurface(onDismiss = onDismiss) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.labelLarge, color = primary)
                if (referenceStartTime != null) {
                    Text(
                        "开始时间 ${referenceStartTime.format(pickerTimeFmt)}",
                        style = MaterialTheme.typography.labelSmall.merge(TabularNumbers),
                        color = glass.textMuted,
                    )
                }
            }
            GlassIconButton(Icons.Default.Close, "关闭", onDismiss, size = 36.dp)
        }

        Spacer(Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .liquidGlass(RoundedCornerShape(20.dp), strong = true, tint = primary.copy(alpha = if (glass.dark) 0.14f else 0.07f))
                .padding(vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                selectedTime.format(pickerTimeFmt),
                style = MaterialTheme.typography.displaySmall.merge(TabularNumbers),
                color = if (invalidEnd) MaterialTheme.colorScheme.error else primary,
                fontWeight = FontWeight.Bold,
            )
        }

        Spacer(Modifier.height(12.dp))

        // 常用快捷时段 / 考试时长预设
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (referenceStartTime == null) {
                items(examStartPresets) { preset ->
                    PickerChip(
                        text = preset.format(pickerTimeFmt),
                        selected = selectedTime == preset,
                        onClick = { jumpTo(preset) },
                    )
                }
            } else {
                items(examDurationPresets) { (label, mins) ->
                    val candidate = referenceStartTime.plusMinutes(mins).let {
                        if (it.isBefore(referenceStartTime) || it == LocalTime.MIDNIGHT) LocalTime.of(23, 59) else it
                    }
                    PickerChip(
                        text = "+$label",
                        selected = selectedTime == candidate,
                        onClick = { jumpTo(candidate) },
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // 双列滚轮（时 / 分），中间浮现液态玻璃选中带
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(200.dp)
                .clip(RoundedCornerShape(22.dp))
                .liquidGlass(RoundedCornerShape(22.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .height(40.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .liquidGlass(
                        RoundedCornerShape(14.dp),
                        strong = true,
                        tint = primary.copy(alpha = if (glass.dark) 0.18f else 0.10f),
                    ),
            )
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassWheelColumn(
                    values = (0..23).toList(),
                    suffix = "时",
                    listState = hourListState,
                    suppressSync = hourJumping,
                    onSelected = { hour = it },
                    modifier = Modifier.weight(1f),
                )
                Text(
                    ":",
                    style = MaterialTheme.typography.headlineSmall.merge(TabularNumbers),
                    fontWeight = FontWeight.Bold,
                    color = primary,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
                GlassWheelColumn(
                    values = (0..59).toList(),
                    suffix = "分",
                    listState = minuteListState,
                    suppressSync = minuteJumping,
                    onSelected = { minute = it },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (invalidEnd) {
            Spacer(Modifier.height(8.dp))
            Text(
                "结束时间需晚于开始时间（${referenceStartTime?.format(pickerTimeFmt)}）",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
        }

        Spacer(Modifier.height(16.dp))

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassCapsuleButton("取消", onDismiss, Modifier.weight(1f), color = glass.textMuted)
            PrimaryCapsuleButton(
                text = "确定",
                onClick = { onConfirm(selectedTime) },
                modifier = Modifier.weight(1f),
                enabled = !invalidEnd,
                icon = Icons.Default.Check,
            )
        }
    }
}

@Composable
private fun GlassWheelColumn(
    values: List<Int>,
    suffix: String,
    listState: androidx.compose.foundation.lazy.LazyListState,
    suppressSync: Boolean,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val glass = LocalGlass.current
    val primary = MaterialTheme.colorScheme.primary
    val scope = rememberCoroutineScope()
    val fling = rememberSnapFlingBehavior(lazyListState = listState)
    val itemHeight = 40.dp

    val centeredIndex by remember(values) {
        derivedStateOf {
            val info = listState.layoutInfo
            val visible = info.visibleItemsInfo
            if (visible.isEmpty()) {
                listState.firstVisibleItemIndex.coerceIn(0, values.lastIndex)
            } else {
                val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
                visible.minByOrNull { abs((it.offset + it.size / 2) - center) }?.index
                    ?.coerceIn(0, values.lastIndex)
                    ?: 0
            }
        }
    }

    LaunchedEffect(centeredIndex, suppressSync) {
        if (!suppressSync) {
            onSelected(values[centeredIndex])
        }
    }

    LazyColumn(
        state = listState,
        flingBehavior = fling,
        contentPadding = PaddingValues(vertical = itemHeight * 2),
        modifier = modifier.fillMaxHeight(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        items(values.size, key = { values[it] }) { index ->
            val v = values[index]
            val distance = abs(index - centeredIndex)
            val isCenter = distance == 0
            val textAlpha = when (distance) {
                0 -> 1f
                1 -> 0.56f
                else -> 0.28f
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(itemHeight)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        scope.launch { listState.animateScrollToItem(index) }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "%02d %s".format(v, suffix),
                    style = (if (isCenter) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium)
                        .merge(TabularNumbers),
                    fontWeight = if (isCenter) FontWeight.Bold else FontWeight.Normal,
                    color = (if (isCenter) primary else glass.textMuted).copy(alpha = textAlpha),
                )
            }
        }
    }
}

/** 液态玻璃选项弹窗，用于替代查找空教室中的系统 DropdownMenu（校区 / 教学楼等）。 */
@Composable
fun GlassOptionPickerDialog(
    title: String,
    options: List<String>,
    selected: String?,
    subtitle: String? = null,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    val glass = LocalGlass.current
    val primary = MaterialTheme.colorScheme.primary
    val selectedIndex = remember(options, selected) { options.indexOf(selected).coerceAtLeast(0) }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (selectedIndex - 2).coerceAtLeast(0))

    GlassPickerDialogSurface(onDismiss = onDismiss) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(title, style = MaterialTheme.typography.titleLarge)
                    if (options.isNotEmpty()) InfoChip("${options.size} 项")
                }
                if (!subtitle.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = glass.textMuted)
                }
            }
            GlassIconButton(Icons.Default.Close, "关闭", onDismiss, size = 36.dp)
        }

        Spacer(Modifier.height(14.dp))

        if (options.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("暂无可选项", style = MaterialTheme.typography.bodyMedium, color = glass.textFaint)
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(options, key = { it }) { option ->
                    val isSelected = option == selected
                    val interaction = remember(option) { MutableInteractionSource() }
                    val itemShape = RoundedCornerShape(16.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .pressScale(interaction, 0.97f)
                            .clip(itemShape)
                            .liquidGlass(
                                itemShape,
                                strong = isSelected,
                                tint = if (isSelected) primary.copy(alpha = if (glass.dark) 0.22f else 0.11f) else null,
                            )
                            .then(
                                if (isSelected) Modifier.border(1.2.dp, primary.copy(alpha = 0.6f), itemShape)
                                else Modifier
                            )
                            .clickable(interaction, ripple(color = primary), role = Role.RadioButton) {
                                onSelect(option)
                                onDismiss()
                            }
                            .padding(horizontal = 16.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = option,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSelected) primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (isSelected) {
                            Spacer(Modifier.width(10.dp))
                            Icon(
                                Icons.Default.CheckCircle,
                                contentDescription = "已选中",
                                tint = primary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 液态玻璃节次网格选择器（显示扬大对应节次时间），用于替代查找空教室与自定义课程的节次下拉框。 */
@Composable
fun GlassPeriodPickerDialog(
    title: String,
    selected: Int,
    minPeriod: Int = 1,
    season: ScheduleSeason = YzuTimetable.seasonOn(LocalDate.now()),
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit,
) {
    val glass = LocalGlass.current
    val primary = MaterialTheme.colorScheme.primary
    val slots = remember(season) { YzuTimetable.slots(season) }

    GlassPickerDialogSurface(onDismiss = onDismiss) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(title, style = MaterialTheme.typography.titleLarge)
                    InfoChip(season.label, color = glass.textMuted)
                }
                if (minPeriod > 1) {
                    Spacer(Modifier.height(2.dp))
                    Text("结束节次需不早于第 $minPeriod 节", style = MaterialTheme.typography.labelSmall, color = glass.textMuted)
                }
            }
            GlassIconButton(Icons.Default.Close, "关闭", onDismiss, size = 36.dp)
        }

        Spacer(Modifier.height(14.dp))

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            slots.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { slot ->
                        val enabled = slot.number >= minPeriod
                        val isSelected = slot.number == selected
                        val interaction = remember(slot.number) { MutableInteractionSource() }
                        val tileShape = RoundedCornerShape(16.dp)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .alpha(if (enabled) 1f else 0.36f)
                                .pressScale(interaction, 0.94f)
                                .clip(tileShape)
                                .then(
                                    if (isSelected) {
                                        Modifier.background(primary)
                                    } else {
                                        Modifier.liquidGlass(tileShape, strong = true)
                                    },
                                )
                                .clickable(
                                    interactionSource = interaction,
                                    indication = ripple(color = primary),
                                    enabled = enabled,
                                    role = Role.RadioButton,
                                ) {
                                    onSelect(slot.number)
                                    onDismiss()
                                }
                                .padding(horizontal = 6.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                "第 ${slot.number} 节",
                                style = MaterialTheme.typography.titleSmall.merge(TabularNumbers),
                                fontWeight = FontWeight.Bold,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                            )
                            Text(
                                "${slot.startText}-${slot.endText}",
                                style = MaterialTheme.typography.labelSmall.merge(TabularNumbers),
                                fontSize = 10.sp,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f) else glass.textFaint,
                                maxLines = 1,
                            )
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun PickerChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val glass = LocalGlass.current
    val primary = MaterialTheme.colorScheme.primary
    val interaction = remember { MutableInteractionSource() }
    val bg by animateColorAsState(
        if (selected) primary else Color.Transparent,
        label = "pickerChipBg",
    )
    val fg by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.onPrimary else glass.textMuted,
        label = "pickerChipFg",
    )
    Box(
        modifier = modifier
            .height(34.dp)
            .pressScale(interaction, 0.94f)
            .clip(CircleShape)
            .liquidGlass(CircleShape, strong = !selected)
            .background(bg)
            .clickable(interaction, ripple(color = primary), role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.merge(TabularNumbers),
            color = fg,
            maxLines = 1,
        )
    }
}
