package cn.yzu.timetable.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.yzu.timetable.data.AcademicSnapshot
import cn.yzu.timetable.ui.AppUiState
import cn.yzu.timetable.ui.components.*
import cn.yzu.timetable.ui.theme.LocalGlass
import cn.yzu.timetable.ui.theme.TabularNumbers
import cn.yzu.timetable.ui.theme.liquidGlass
import cn.yzu.timetable.widget.UpcomingClassesWidgetProvider
import cn.yzu.timetable.widget.UpcomingWidgetData
import cn.yzu.timetable.widget.UpcomingWidgetState
import cn.yzu.timetable.widget.WidgetLessonRow
import cn.yzu.timetable.widget.WidgetSize
import java.time.LocalDateTime

/** 桌面小组件引导与一键添加页：严格遵循液态玻璃视觉体系，提供 1×2、1×4、2×2、4×2 四种尺寸预览与快捷添加。 */
@Composable fun WidgetsScreen(state: AppUiState, onBack: () -> Unit) {
    val context = LocalContext.current
    val glass = LocalGlass.current
    val prefs = LocalDisplayPreferences.current
    val examTracker = rememberExamTrackerStore()
    val nowTime = rememberNow().value
    val now = state.today.atTime(nowTime)

    val previewState = remember(state.lessons, state.exams, state.semester, state.periods, state.scheduleUpdated, prefs.customLessons, prefs.seasonMode, examTracker.customExams, examTracker.examOverrides, now) {
        val snapshot = AcademicSnapshot(
            semester = state.semester,
            periods = state.periods,
            lessons = state.lessons,
            scheduleUpdated = state.scheduleUpdated,
            exams = state.exams,
        )
        val trackedExams = ExamScoreMatcher.mergeExams(state.exams, examTracker.customExams, examTracker.examOverrides)
        val live = UpcomingWidgetData.build(snapshot, prefs.customLessons, prefs.seasonMode, now, maxRows = 3, trackedExams = trackedExams)
        if (live.rows.isNotEmpty()) live
        else live.copy(
            badgeText = "待上 2 项",
            badgeHighlight = true,
            rows = listOf(
                WidgetLessonRow("高等数学", "进行中 · 剩25分", "08:00–09:40 · 文津楼 N104", ongoing = true, compactMeta = "08:00 · 文津楼N104"),
                WidgetLessonRow("大学物理", "第3–4节", "09:55–11:35 · 教3-201", ongoing = false, compactMeta = "09:55 · 教3-201"),
            ),
        )
    }

    fun pin(size: WidgetSize) {
        val requested = UpcomingClassesWidgetProvider.requestPin(context, size)
        val message = if (requested) "请在系统弹窗中确认添加「${size.gridLabel}」小组件到桌面"
        else "当前桌面不支持直接弹窗添加，请按页面下方步骤手动从桌面小组件列表添加「YZUA 待上课程 (${size.gridLabel})」"
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = LocalBottomBarSpace.current + 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SubPageHeader("桌面小组件", "在桌面一眼查看待上课程与当日考试", onBack)

        GlassCard(Modifier.fillMaxWidth(), tint = MaterialTheme.colorScheme.primary.copy(alpha = if (glass.dark) 0.14f else 0.08f), contentPadding = PaddingValues(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Widgets, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Text("如何添加到桌面", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(10.dp))
            GuideStep("1", "在下方挑选喜欢的尺寸，点击「添加到桌面」按钮尝试一键放置。")
            Spacer(Modifier.height(6.dp))
            GuideStep("2", "若手机桌面（如部分国产系统或鸿蒙桌面）未弹出确认窗，可返回桌面长按空白处 → 选择「小组件 / 窗口小工具 / 服务卡片」→ 找到 YZUA 并拖动到桌面。")
            Spacer(Modifier.height(6.dp))
            GuideStep("3", "小组件完全离线读取本机课表，会在上下课节点自动刷新，也可点小组件右上角图标手动刷新。")
        }

        SectionLabel("可选尺寸", trailing = "4 种规格")

        WidgetSize.entries.forEach { size ->
            WidgetOptionCard(size = size, preview = previewState, onAdd = { pin(size) })
        }
    }
}

@Composable private fun GuideStep(number: String, text: String) {
    val glass = LocalGlass.current
    Row(verticalAlignment = Alignment.Top) {
        Box(
            Modifier.padding(top = 2.dp).size(20.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(number, style = MaterialTheme.typography.labelSmall.merge(TabularNumbers), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = glass.textMuted, modifier = Modifier.weight(1f))
    }
}

@Composable private fun WidgetOptionCard(size: WidgetSize, preview: UpcomingWidgetState, onAdd: () -> Unit) {
    val glass = LocalGlass.current
    GlassCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(size.title, style = MaterialTheme.typography.titleMedium)
                    InfoChip(size.gridLabel)
                }
                Spacer(Modifier.height(3.dp))
                Text(size.description, style = MaterialTheme.typography.bodySmall, color = glass.textMuted)
            }
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            when (size) {
                WidgetSize.Compact1x2 -> Preview1x2(preview)
                WidgetSize.Banner1x4 -> Preview1x4(preview)
                WidgetSize.Square2x2 -> Preview2x2(preview)
                WidgetSize.Large4x2 -> Preview4x2(preview)
            }
        }
        Spacer(Modifier.height(14.dp))
        GlassCapsuleButton(
            text = "添加 ${size.gridLabel} 小组件到桌面",
            onClick = onAdd,
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Default.AddCircleOutline,
        )
    }
}

@Composable private fun Preview1x2(state: UpcomingWidgetState) {
    val glass = LocalGlass.current
    val first = state.rows.first()
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.width(184.dp).liquidGlass(shape, strong = true, cornerRadius = 20.dp).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(3.dp).height(38.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(first.statusLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(first.courseName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(first.compactMeta, style = MaterialTheme.typography.labelSmall.merge(TabularNumbers), color = glass.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable private fun Preview1x4(state: UpcomingWidgetState) {
    val glass = LocalGlass.current
    val first = state.rows.first()
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier.fillMaxWidth().liquidGlass(shape, strong = true, cornerRadius = 22.dp).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(3.dp).height(34.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(first.courseName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(first.metaLine, style = MaterialTheme.typography.labelSmall.merge(TabularNumbers), color = glass.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        InfoChip(first.statusLabel)
    }
}

@Composable private fun Preview2x2(state: UpcomingWidgetState) {
    val glass = LocalGlass.current
    val first = state.rows.first()
    val second = state.rows.getOrNull(1)
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier.width(196.dp).liquidGlass(shape, strong = true, cornerRadius = 22.dp).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(state.shortDate, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            InfoChip(state.badgeText)
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = if (glass.dark) 0.18f else 0.10f))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(first.statusLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1)
            Text(first.courseName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(first.metaLine, style = MaterialTheme.typography.labelSmall.merge(TabularNumbers), color = glass.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text(second?.let { "随后：${it.courseName}" } ?: state.headerWeek, style = MaterialTheme.typography.labelSmall, color = glass.textFaint, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable private fun Preview4x2(state: UpcomingWidgetState) {
    val glass = LocalGlass.current
    val shape = RoundedCornerShape(24.dp)
    Column(
        Modifier.fillMaxWidth().liquidGlass(shape, strong = true, cornerRadius = 24.dp).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(state.headerDate, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(state.headerWeek, style = MaterialTheme.typography.labelSmall, color = glass.textMuted)
            }
            InfoChip(state.badgeText)
        }
        state.rows.take(2).forEach { row ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(if (row.ongoing) MaterialTheme.colorScheme.primary.copy(alpha = if (glass.dark) 0.18f else 0.10f) else glass.fill)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(3.dp).height(28.dp).clip(CircleShape).background(if (row.ongoing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(row.courseName, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(row.statusLabel, style = MaterialTheme.typography.labelSmall, color = if (row.ongoing) MaterialTheme.colorScheme.primary else glass.textMuted)
                    }
                    Text(row.metaLine, style = MaterialTheme.typography.labelSmall.merge(TabularNumbers), color = glass.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
