package cn.yzu.timetable.ui.screens

import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.yzu.timetable.data.AcademicSnapshot
import cn.yzu.timetable.ui.AppUiState
import cn.yzu.timetable.ui.components.*
import cn.yzu.timetable.ui.theme.LocalGlass
import cn.yzu.timetable.ui.theme.TabularNumbers
import cn.yzu.timetable.ui.theme.liquidGlass
import cn.yzu.timetable.ui.theme.pressScale
import cn.yzu.timetable.widget.RomWidgetAdapter
import cn.yzu.timetable.widget.RomWidgetProfile
import cn.yzu.timetable.widget.UpcomingClassesWidgetProvider
import cn.yzu.timetable.widget.UpcomingWidgetData
import cn.yzu.timetable.widget.UpcomingWidgetState
import cn.yzu.timetable.widget.WidgetLessonRow
import cn.yzu.timetable.widget.WidgetSize

/** 桌面小组件引导与一键添加页：适配主流国产桌面，提供系统专属引导、自启动放行及 1×2 / 1×4 / 2×2 / 4×2 实时液态玻璃预览。 */
@Composable fun WidgetsScreen(state: AppUiState, onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = LocalDisplayPreferences.current
    val examTracker = rememberExamTrackerStore()
    val nowTime = rememberNow().value
    val now = state.today.atTime(nowTime)

    val detectedProfile = remember { RomWidgetAdapter.currentProfile() }
    var selectedRom by remember { mutableStateOf(detectedProfile.rom) }
    val activeProfile = remember(selectedRom) { RomWidgetAdapter.profileFor(selectedRom) }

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
        val message = when {
            requested && detectedProfile.supportsDirectPin ->
                "请在系统弹窗中确认添加「${size.gridLabel}」小组件到桌面"
            requested ->
                "已发起添加「${size.gridLabel}」请求；若未弹窗，请在桌面通过「${detectedProfile.widgetTerm}」找到 YZUA 添加"
            else ->
                "${detectedProfile.displayName}不支持直接弹窗添加，请按上方引导从桌面「${detectedProfile.widgetTerm}」添加「YZUA 待上课程 (${size.gridLabel})」"
        }
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = LocalBottomBarSpace.current + 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SubPageHeader("桌面小组件", "在桌面一眼查看待上课程与当日考试", onBack)

        RomAdaptationCard(
            detectedProfile = detectedProfile,
            activeProfile = activeProfile,
            onSelectRom = { selectedRom = it.rom },
            onRefreshNow = {
                UpcomingClassesWidgetProvider.refreshAll(context)
                val count = UpcomingClassesWidgetProvider.activeWidgetCount(context)
                val feedback = if (count > 0) "已立即刷新 $count 个桌面小部件"
                else "已触发刷新（若桌面尚未放置，可在下方挑选尺寸添加）"
                Toast.makeText(context, feedback, Toast.LENGTH_SHORT).show()
            },
            onOpenAutoStart = {
                val opened = RomWidgetAdapter.openAutoStartOrAppSettings(context)
                if (!opened) {
                    Toast.makeText(context, "未能自动打开系统设置，请手动前往应用信息放行自启动与省电策略", Toast.LENGTH_LONG).show()
                }
            },
        )

        if (!detectedProfile.supportsDirectPin) {
            StatusBanner(
                text = "当前为 ${detectedProfile.displayName}，系统通常限制应用内弹窗添加；建议按上方步骤从「${detectedProfile.widgetTerm}」手动拖放到桌面。",
                icon = Icons.Default.Info,
                tone = BannerTone.Info,
            )
        }

        SectionLabel("可选尺寸", trailing = "4 种规格")

        WidgetSize.entries.forEach { size ->
            WidgetOptionCard(size = size, preview = previewState, onAdd = { pin(size) })
        }
    }
}

@Composable private fun RomAdaptationCard(
    detectedProfile: RomWidgetProfile,
    activeProfile: RomWidgetProfile,
    onSelectRom: (RomWidgetProfile) -> Unit,
    onRefreshNow: () -> Unit,
    onOpenAutoStart: () -> Unit,
) {
    val glass = LocalGlass.current
    val primary = MaterialTheme.colorScheme.primary

    GlassCard(
        Modifier.fillMaxWidth(),
        tint = primary.copy(alpha = if (glass.dark) 0.14f else 0.08f),
        contentPadding = PaddingValues(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(primary.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.Widgets, null, tint = primary, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "已识别当前系统：${detectedProfile.displayName}（${detectedProfile.widgetTerm}）",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "已适配圆角防裁切与多网格缩放，可切换查看各品牌添加路径",
                    style = MaterialTheme.typography.labelSmall,
                    color = glass.textMuted,
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RomWidgetAdapter.allProfiles.forEach { profile ->
                RomSelectorChip(
                    label = if (profile.rom == detectedProfile.rom) "${profile.shortLabel}·本机" else profile.shortLabel,
                    selected = profile.rom == activeProfile.rom,
                    onClick = { onSelectRom(profile) },
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                activeProfile.displayName,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            InfoChip(activeProfile.widgetTerm)
        }

        Spacer(Modifier.height(10.dp))

        activeProfile.steps.forEachIndexed { index, step ->
            if (index > 0) Spacer(Modifier.height(6.dp))
            GuideStep((index + 1).toString(), step)
        }

        Spacer(Modifier.height(12.dp))

        Row(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(primary.copy(alpha = if (glass.dark) 0.14f else 0.08f))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(Icons.Default.Bolt, null, tint = primary, modifier = Modifier.padding(top = 1.dp).size(16.dp))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text("后台刷新建议", style = MaterialTheme.typography.labelMedium, color = primary, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text(activeProfile.refreshTip, style = MaterialTheme.typography.bodySmall, color = glass.textMuted)
            }
        }

        Spacer(Modifier.height(14.dp))

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CompactGlassActionButton(
                text = "立即刷新已添加小部件",
                icon = Icons.Default.Refresh,
                onClick = onRefreshNow,
                modifier = Modifier.weight(1f),
            )
            CompactGlassActionButton(
                text = "放行自启动 / 省电",
                icon = Icons.Default.Tune,
                onClick = onOpenAutoStart,
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable private fun RomSelectorChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val glass = LocalGlass.current
    val primary = MaterialTheme.colorScheme.primary
    val interaction = remember { MutableInteractionSource() }
    val textColor by animateColorAsState(
        if (selected) primary else glass.textMuted,
        label = "romChipText",
    )
    val baseModifier = Modifier
        .pressScale(interaction, 0.95f)
        .clip(CircleShape)
    val surfaceModifier = if (selected) {
        baseModifier.liquidGlass(
            CircleShape,
            strong = true,
            cornerRadius = 18.dp,
            tint = primary.copy(alpha = if (glass.dark) 0.24f else 0.12f),
        )
    } else {
        baseModifier.background(glass.fill)
    }

    Box(
        surfaceModifier
            .clickable(interaction, ripple(color = primary), role = Role.Tab, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = textColor,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable private fun CompactGlassActionButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier
            .heightIn(min = 56.dp)
            .pressScale(interaction)
            .clip(shape)
            .liquidGlass(shape, strong = true, cornerRadius = 18.dp)
            .clickable(interaction, ripple(color = color), role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
        Spacer(Modifier.height(4.dp))
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = color,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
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
