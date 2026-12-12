package cn.yzu.timetable.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.yzu.timetable.hitokoto.HitokotoClient
import cn.yzu.timetable.ui.theme.LocalGlass
import kotlinx.coroutines.launch

/**
 * 「今日」页面顶部紧凑液态玻璃一言条：
 * - 每次冷启动自动向一言接口（a/b/c/d/h/i/k）拉取一条新语录；
 * - 轻触卡片可换一句；
 * - 右侧叉号弹出关闭确认窗（逻辑与考试“已完成”页关闭提示一致）。
 */
@Composable
fun TodayHitokotoCard(
    onRequestDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val glass = LocalGlass.current
    val scope = rememberCoroutineScope()
    val accent = MaterialTheme.colorScheme.secondary

    var sentence by remember { mutableStateOf(HitokotoClient.readSession()) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    suspend fun performLoad(forceRefresh: Boolean) {
        if (loading) return
        loading = true
        failed = false
        try {
            when (val result = HitokotoClient.loadForSession(context, forceRefresh = forceRefresh)) {
                is HitokotoClient.LoadResult.Success -> {
                    sentence = result.sentence
                    failed = false
                }
                is HitokotoClient.LoadResult.Failed -> {
                    failed = sentence == null
                }
            }
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        if (sentence == null) {
            performLoad(forceRefresh = false)
        }
    }

    val refresh: () -> Unit = {
        if (!loading) {
            scope.launch { performLoad(forceRefresh = true) }
        }
    }

    val current = sentence
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        onClick = refresh,
        shape = RoundedCornerShape(18.dp),
        tint = accent.copy(alpha = if (glass.dark) 0.09f else 0.045f),
        contentPadding = PaddingValues(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(accent.copy(alpha = if (glass.dark) 0.20f else 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.FormatQuote,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(14.dp),
                )
            }
            Spacer(Modifier.width(9.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                when {
                    current != null -> {
                        Text(
                            text = current.hitokoto,
                            style = MaterialTheme.typography.bodySmall,
                            lineHeight = 17.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val meta = buildString {
                            append(current.categoryLabel)
                            if (current.attribution.isNotBlank()) {
                                append(" · ")
                                append(current.attribution)
                            }
                        }
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.5.sp,
                            color = glass.textFaint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    failed -> {
                        Text(
                            text = "一言暂不可用，轻触重试",
                            style = MaterialTheme.typography.bodySmall,
                            color = glass.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    else -> {
                        Text(
                            text = "正在获取今日一言…",
                            style = MaterialTheme.typography.bodySmall,
                            color = glass.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Spacer(Modifier.width(4.dp))
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(13.dp),
                    strokeWidth = 1.8.dp,
                    strokeCap = StrokeCap.Round,
                    color = accent,
                )
                Spacer(Modifier.width(4.dp))
            }
            IconButton(onClick = onRequestDismiss, modifier = Modifier.size(26.dp)) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "关闭一言",
                    tint = glass.textFaint,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

/** 关闭一言确认弹窗，交互逻辑与考试“已完成”页关闭提示完全一致。 */
@Composable
fun DismissHitokotoDialog(
    onNeverShowAgain: () -> Unit,
    onDismissOnce: () -> Unit,
    onCancel: () -> Unit,
) {
    val glass = LocalGlass.current
    AlertDialog(
        onDismissRequest = onCancel,
        shape = RoundedCornerShape(26.dp),
        containerColor = if (glass.dark) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface,
        title = { Text("关闭今日一言") },
        text = {
            Text(
                "是否下次打开“今日”页面时也不再显示一言？后续也可在右上角“今日设置”中重新开启。",
                style = MaterialTheme.typography.bodyMedium,
                color = glass.textMuted,
            )
        },
        confirmButton = {
            TextButton(onNeverShowAgain) {
                Text("下次不再提示", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            Row {
                TextButton(onCancel) {
                    Text("取消", color = glass.textMuted)
                }
                TextButton(onDismissOnce) {
                    Text("仅本次关闭")
                }
            }
        },
    )
}
