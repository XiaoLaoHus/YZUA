package cn.yzu.timetable.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cn.yzu.timetable.assistant.AssistantSettings
import cn.yzu.timetable.ui.AppUiState
import cn.yzu.timetable.ui.components.*
import cn.yzu.timetable.ui.theme.LocalGlass

@Composable fun MoreScreen(
    state: AppUiState,
    onAssistant: () -> Unit,
    onWidgets: () -> Unit = {},
    onAbout: () -> Unit = {},
    onTheme: () -> Unit = {},
    onUpdate: () -> Unit = {},
    onClassroom: () -> Unit = {},
) {
    val glass = LocalGlass.current
    val prefs = LocalDisplayPreferences.current
    val context = LocalContext.current
    val assistantSettings = remember { AssistantSettings.get(context) }
    val assistantSubtitle = if (assistantSettings.configured) "已配置：${assistantSettings.model} · 查询课表、成绩、空教室"
    else "自配 OpenAI 兼容模型，辅助查询课表、成绩与空教室"

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding()
        .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = LocalBottomBarSpace.current + 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        PageHeader("更多", "智能助手、小组件、空教室与设置")
        Spacer(Modifier.height(2.dp))
        FeatureRow("智能助手", assistantSubtitle, Icons.Default.AutoAwesome,
            listOf(Color(0xFF0A6CFF), Color(0xFF5E5CE6)), onClick = onAssistant)
        FeatureRow("桌面小组件", "1×2、1×4、2×2、4×2 四种尺寸，一键引导添加到桌面", Icons.Default.Widgets,
            listOf(Color(0xFFFF9500), Color(0xFFFF5E3A)), onClick = onWidgets)
        FeatureRow("查找空教室", "按校区、教学楼、日期与节次查询", Icons.Default.MeetingRoom,
            listOf(Color(0xFF34C3A0), Color(0xFF3D9BFF)), onClick = onClassroom)
        FeatureRow("显示模式", prefsThemeLabel(), Icons.Default.DarkMode,
            listOf(Color(0xFF5E5CE6), Color(0xFF8E7CFF)), onClick = onTheme)
        FeatureRow("检查更新", "当前 v" + UpdateChecker.currentVersion() + if (prefs.updateCheckEnabled) " · 自动检查开" else " · 自动检查关",
            Icons.Default.SystemUpdate, listOf(Color(0xFF0A84FF), Color(0xFF45C6D6)), onClick = onUpdate)
        FeatureRow("关于 YZUA", "开发者、联系方式与开源地址", Icons.Default.Info,
            listOf(Color(0xFF0B5E3F), Color(0xFF2A8B64)), onClick = onAbout)
        Text(
            state.scheduleUpdated?.let { "课表、成绩与考试保存在本机（课表更新于 $it），可离线查看；需要最新信息时在“我的”中登录刷新。" }
                ?: "课表、成绩与考试保存在本机，可离线查看；需要最新信息时在“我的”中登录刷新。",
            style = MaterialTheme.typography.bodySmall,
            color = glass.textFaint,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
    }
}

/** 功能入口行；onClick 为空表示功能尚未上线，只展示“即将上线”标记，不可点击。 */
@Composable private fun FeatureRow(title: String, subtitle: String, icon: ImageVector, gradient: List<Color>, onClick: (() -> Unit)?) {
    val glass = LocalGlass.current
    GlassCard(Modifier.fillMaxWidth(), onClick = onClick, contentPadding = PaddingValues(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(Brush.linearGradient(gradient)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = Color.White)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = glass.textMuted)
            }
            if (onClick != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = glass.textFaint)
            else InfoChip("即将上线", color = glass.textMuted)
        }
    }
}

@Composable private fun prefsThemeLabel(): String = "当前：" + LocalDisplayPreferences.current.themeMode.label
