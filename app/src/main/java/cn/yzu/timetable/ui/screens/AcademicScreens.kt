package cn.yzu.timetable.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
import cn.yzu.timetable.data.model.ExamSchedule
import cn.yzu.timetable.data.model.ScoreRecord
import cn.yzu.timetable.ui.AppUiState
import cn.yzu.timetable.ui.components.*
import cn.yzu.timetable.ui.theme.LocalGlass
import cn.yzu.timetable.ui.theme.TabularNumbers
import cn.yzu.timetable.ui.theme.liquidGlass
import cn.yzu.timetable.ui.theme.pressScale
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** 二级页面顶部：返回按钮 + 标题 + 刷新。 */
@Composable fun SubPageHeader(title: String, subtitle: String?, onBack: (() -> Unit)?, onRefresh: (() -> Unit)? = null, refreshEnabled: Boolean = true) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) { GlassIconButton(Icons.AutoMirrored.Filled.ArrowBack, "返回更多", onBack, size = 40.dp); Spacer(Modifier.width(12.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineMedium)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = LocalGlass.current.textMuted)
        }
        if (onRefresh != null) GlassIconButton(Icons.Default.Refresh, "刷新查询", onRefresh, enabled = refreshEnabled, size = 40.dp)
    }
}

private fun LazyListScope.refreshNotice(state: AppUiState, updated: String?, onLogin: () -> Unit) {
    item("notice") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(updated?.let { "本地信息 · 更新于 $it" } ?: "尚未保存此范围的信息", style = MaterialTheme.typography.labelMedium, color = LocalGlass.current.textFaint)
            if (state.session == null) StatusBanner("需要最新信息时，请登录一次进行刷新。", Icons.AutoMirrored.Filled.Login, action = "去登录", onAction = { if (!state.loading) onLogin() })
            LoadingStrip(state.loading)
        }
    }
}

private fun numeric(score: String) = score.trim().toDoubleOrNull()
private val failWords = listOf("不及格", "不合格", "未通过")

@Composable private fun scoreColorForText(score: String, unpassedReason: String = ""): Color {
    val glass = LocalGlass.current
    val n = numeric(score)
    return when {
        score.isBlank() -> glass.textFaint
        unpassedReason.isNotBlank() || (n != null && n < 60) || failWords.any { score.contains(it) } -> MaterialTheme.colorScheme.error
        (n != null && n >= 90) || score.contains("优") -> glass.success
        else -> MaterialTheme.colorScheme.primary
    }
}

@Composable private fun scoreColor(record: ScoreRecord): Color = scoreColorForText(record.score, record.unpassedReason)

/**
 * 底部主导航「考试」页面：
 * - 最上方切换「待进行」与「已完成」；
 * - 顶部以液态玻璃提示条引导未登录用户登录刷新最新教务数据；
 * - 「待进行」合并展示教务考试与手动添加的考试，支持添加/编辑/删除；时间结束后自动移入「已完成」；
 * - 「已完成」包含已结束考试（自动与教务成绩模糊匹配并弹窗确认；未匹配则在成绩位置提供手动录入按钮）与教务系统成绩列表（保留本学期/全部学期查询逻辑）。
 */
@Composable fun ExamsHubScreen(
    state: AppUiState,
    onRefresh: () -> Unit,
    onScopeChange: (Boolean) -> Unit,
    onLogin: () -> Unit,
) {
    val glass = LocalGlass.current
    val tracker = rememberExamTrackerStore()
    val today = state.today
    val nowTime = rememberNow().value
    val now = today.atTime(nowTime)

    var section by rememberSaveable { mutableIntStateOf(0) } // 0 = 待进行, 1 = 已完成
    var editingExam by remember { mutableStateOf<TrackedExam?>(null) }
    var editorOpen by remember { mutableStateOf(false) }
    var manualInputTarget by remember { mutableStateOf<TrackedExam?>(null) }
    var activePrompt by remember { mutableStateOf<Pair<TrackedExam, FuzzyScoreMatch>?>(null) }
    val deferredPromptKeys = remember { mutableStateListOf<String>() }
    var completedBannerHiddenOnce by rememberSaveable { mutableStateOf(false) }
    var confirmDismissCompletedBanner by remember { mutableStateOf(false) }

    val mergedExams = remember(state.exams, tracker.customExams, tracker.examOverrides) {
        ExamScoreMatcher.mergeExams(state.exams, tracker.customExams, tracker.examOverrides)
            .map { it to parseExamTime(it.startTime) }
    }
    val upcoming = remember(mergedExams, now) { mergedExams.filter { (e, _) -> !ExamScoreMatcher.isEnded(e, now) } }
    val ended = remember(mergedExams, now) { mergedExams.filter { (e, _) -> ExamScoreMatcher.isEnded(e, now) }.sortedByDescending { it.first.startTime } }
    val scoresByKey = remember(state.scores) { state.scores.associateBy(ExamScoreMatcher::scoreRecordKey) }

    // 计算已结束考试中尚未确认且可与教务系统成绩模糊匹配的候选项
    val pendingMatches = remember(ended, state.scores, tracker.gradeLinks) {
        ended.mapNotNull { (exam, _) ->
            val link = tracker.gradeLinks[exam.key]
            if (link != null && (link.resolution == GradeResolution.MatchedUrp || link.resolution == GradeResolution.Manual)) return@mapNotNull null
            val declined = link?.declinedScoreKeys.orEmpty().toSet()
            val match = ExamScoreMatcher.findBestMatch(exam, state.scores, declined) ?: return@mapNotNull null
            exam to match
        }
    }

    // 切到“已完成”且没有其他弹窗时，自动弹出模糊匹配确认提示让用户选择是否使用教务成绩
    LaunchedEffect(section, pendingMatches, deferredPromptKeys.size, activePrompt, manualInputTarget, editorOpen, confirmDismissCompletedBanner) {
        if (section == 1 && activePrompt == null && manualInputTarget == null && !editorOpen && !confirmDismissCompletedBanner) {
            val next = pendingMatches.firstOrNull { (exam, match) ->
                "${exam.key}|${match.scoreKey}" !in deferredPromptKeys
            }
            if (next != null) activePrompt = next
        }
    }

    val subtitle = if (section == 0) {
        if (upcoming.isNotEmpty()) "${upcoming.size} 场待进行" else "暂无待进行考试"
    } else {
        if (state.scores.isNotEmpty()) (if (state.allScoreTerms) "全部学期" else "本学期") + " · ${state.scores.size} 门成绩"
        else if (ended.isNotEmpty()) "${ended.size} 场已结束考试" else "成绩与已结束考试"
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PageHeader("考试", subtitle) {
                GlassIconButton(Icons.Default.Add, "添加考试", { editingExam = null; editorOpen = true }, size = 40.dp)
                GlassIconButton(Icons.Default.Refresh, "刷新考试与成绩", onRefresh, enabled = !state.loading, size = 40.dp)
            }
            GlassSegmented(
                options = listOf(
                    if (upcoming.isNotEmpty()) "待进行 (${upcoming.size})" else "待进行",
                    "已完成",
                ),
                selected = section,
                onSelect = { section = it },
                modifier = Modifier.fillMaxWidth(),
            )
            val showLoginBanner = state.session == null && if (section == 0) {
                !tracker.upcomingBannerDismissed
            } else {
                !tracker.completedBannerNeverShow && !completedBannerHiddenOnce
            }
            if (showLoginBanner) {
                StatusBanner(
                    text = "请登录刷新最新考试安排与成绩数据，已保存数据仍可离线查看。",
                    icon = Icons.AutoMirrored.Filled.Login,
                    action = "去登录",
                    onAction = { if (!state.loading) onLogin() },
                    onDismiss = {
                        if (section == 0) tracker.dismissUpcomingBannerForever()
                        else confirmDismissCompletedBanner = true
                    },
                )
            }
            LoadingStrip(state.loading)
        }

        AnimatedContent(section, Modifier.weight(1f).fillMaxWidth(), transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "examSection") { tab ->
            if (tab == 0) {
                val next = upcoming.firstOrNull { (_, s) -> s != null }
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 2.dp, bottom = LocalBottomBarSpace.current + 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item("meta-up") {
                        Text(
                            state.examsUpdated?.let { "教务考试 · 更新于 $it（到点自动移入已完成）" } ?: "尚未从教务系统导入考试，可登录刷新或手动添加",
                            style = MaterialTheme.typography.labelMedium,
                            color = glass.textFaint,
                        )
                    }
                    state.examError?.let { item("exam-err") { StatusBanner(it, Icons.Default.ErrorOutline, BannerTone.Error) } }
                    if (pendingMatches.isNotEmpty()) {
                        item("pending-match-hint") {
                            StatusBanner(
                                text = "有 ${pendingMatches.size} 场已结束考试匹配到教务成绩，可前往确认是否采用。",
                                icon = Icons.Default.AutoAwesome,
                                tone = BannerTone.Success,
                                action = "去确认",
                                onAction = { section = 1 },
                            )
                        }
                    }
                    next?.let { (exam, start) ->
                        item("next-exam") {
                            NextTrackedExamCard(exam, start!!, today)
                        }
                    }
                    if (upcoming.isEmpty() && state.examError == null && !state.loading) {
                        item("empty-up") {
                            EmptyState(
                                icon = if (state.examsLoaded) Icons.Default.EventAvailable else Icons.Default.CloudDownload,
                                title = if (state.examsLoaded) "暂无待进行考试" else "尚未导入教务考试",
                                body = if (state.examsLoaded) "当前没有未结束的考试；你可以点击右上角 + 手动设定考试时间，到点会自动移入“已完成”。"
                                else "登录后刷新可同步教务考试，也可以点击下方按钮手动添加一场考试。",
                                action = "添加考试",
                                onAction = { editingExam = null; editorOpen = true },
                            )
                        }
                    }
                    if (upcoming.isNotEmpty()) {
                        item("up-label") { SectionLabel("待进行列表", trailing = "${upcoming.size} 场") }
                        items(upcoming, key = { it.first.key }) { (exam, start) ->
                            TrackedExamRow(
                                exam = exam,
                                start = start,
                                onEdit = { editingExam = exam; editorOpen = true },
                                onDelete = if (exam.isCustom) {{ tracker.removeCustomExam(exam.key) }} else null,
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 2.dp, bottom = LocalBottomBarSpace.current + 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item("scope") {
                        GlassSegmented(
                            options = listOf("本学期", "全部学期"),
                            selected = if (state.allScoreTerms) 1 else 0,
                            onSelect = { onScopeChange(it == 1) },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !state.loading,
                        )
                    }
                    item("meta-done") {
                        Text(
                            state.scoresUpdated?.let { "教务成绩 · 更新于 $it" } ?: "尚未保存此范围的教务成绩",
                            style = MaterialTheme.typography.labelMedium,
                            color = glass.textFaint,
                        )
                    }
                    state.scoreError?.let { item("score-err") { StatusBanner(it, Icons.Default.ErrorOutline, BannerTone.Error) } }

                    if (ended.isNotEmpty()) {
                        item("ended-label") { SectionLabel("已结束考试", trailing = "${ended.size} 场") }
                        items(ended, key = { "ended-" + it.first.key }) { (exam, start) ->
                            val link = tracker.gradeLinks[exam.key]
                            val matchedScore = if (link?.resolution == GradeResolution.MatchedUrp) scoresByKey[link.matchedScoreKey] else null
                            val candidate = pendingMatches.firstOrNull { it.first.key == exam.key }?.second
                            CompletedExamGradeCard(
                                exam = exam,
                                start = start,
                                link = link,
                                liveMatchedScore = matchedScore,
                                pendingCandidate = candidate,
                                onReviewMatch = { cand -> activePrompt = exam to cand },
                                onManualInput = { manualInputTarget = exam },
                                onEdit = { editingExam = exam; editorOpen = true },
                                onDelete = if (exam.isCustom) {{ tracker.removeCustomExam(exam.key) }} else null,
                            )
                        }
                    }

                    item("urp-score-label") {
                        SectionLabel(
                            if (state.allScoreTerms) "教务成绩 · 全部学期" else "教务成绩 · 本学期",
                            trailing = if (state.scores.isNotEmpty()) "${state.scores.size} 门" else null,
                        )
                    }
                    if (state.scores.isNotEmpty()) item("summary") { ScoreSummary(state.scores) }
                    if (state.scoresLoaded && state.scores.isEmpty() && state.scoreError == null && !state.loading) {
                        item("empty-scores") {
                            EmptyState(Icons.Default.Assessment, "暂无成绩记录", "查询范围内暂无成绩记录，成绩公布后登录刷新即可看到。")
                        }
                    }
                    if (!state.scoresLoaded && state.scores.isEmpty() && state.scoreError == null && !state.loading) {
                        item("never-scores") {
                            EmptyState(Icons.Default.CloudDownload, "尚未查询这个范围", "登录后点击右上角刷新，教务成绩结果会保存在本机。", action = "前往登录", onAction = onLogin)
                        }
                    }
                    val groups = if (state.allScoreTerms) state.scores.groupBy { it.termLabel } else mapOf("" to state.scores)
                    groups.forEach { (term, records) ->
                        if (term.isNotBlank()) item("term-$term") { SectionLabel(term, trailing = "${records.size} 门") }
                        items(records, key = null) { ScoreCard(it) }
                    }
                }
            }
        }
    }

    if (editorOpen) {
        val currentEditing = editingExam
        ExamEditorSheet(
            initial = currentEditing,
            defaultDate = today,
            onDismiss = { editorOpen = false; editingExam = null },
            onSave = { name, start, end, location ->
                if (currentEditing == null) {
                    tracker.addOrUpdateCustomExam(null, name, start, end, location)
                } else {
                    tracker.saveEditedExam(currentEditing, name, start, end, location)
                }
                editorOpen = false
                editingExam = null
            },
            onResetOverride = if (currentEditing != null && !currentEditing.isCustom && currentEditing.isEdited) {{
                tracker.resetUrpOverride(currentEditing.key)
                editorOpen = false
                editingExam = null
            }} else null,
        )
    }

    activePrompt?.let { (exam, match) ->
        FuzzyMatchPromptDialog(
            exam = exam,
            match = match,
            onUseScore = {
                tracker.acceptUrpMatch(exam.key, match)
                activePrompt = null
            },
            onDeclineAndManual = {
                tracker.declineUrpMatch(exam.key, match.scoreKey)
                activePrompt = null
                manualInputTarget = exam
            },
            onLater = {
                deferredPromptKeys.add("${exam.key}|${match.scoreKey}")
                activePrompt = null
            },
        )
    }

    manualInputTarget?.let { exam ->
        val currentLink = tracker.gradeLinks[exam.key]
        ManualScoreDialog(
            exam = exam,
            initialScore = currentLink?.manualScore.orEmpty(),
            initialCredit = currentLink?.manualCredit.orEmpty(),
            hasExisting = currentLink != null && (currentLink.resolution == GradeResolution.Manual || currentLink.resolution == GradeResolution.MatchedUrp),
            onDismiss = { manualInputTarget = null },
            onSave = { score, credit ->
                tracker.setManualScore(exam.key, score, credit)
                manualInputTarget = null
            },
            onClear = {
                tracker.clearGradeLink(exam.key)
                manualInputTarget = null
            },
        )
    }

    if (confirmDismissCompletedBanner) {
        AlertDialog(
            onDismissRequest = { confirmDismissCompletedBanner = false },
            shape = RoundedCornerShape(26.dp),
            containerColor = if (glass.dark) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface,
            title = { Text("关闭登录刷新提示") },
            text = {
                Text(
                    "是否下次打开“已完成”页面时也不再提示登录刷新？",
                    style = MaterialTheme.typography.bodyMedium,
                    color = glass.textMuted,
                )
            },
            confirmButton = {
                TextButton({
                    tracker.dismissCompletedBannerForever()
                    confirmDismissCompletedBanner = false
                }) {
                    Text("下次不再提示", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                Row {
                    TextButton({ confirmDismissCompletedBanner = false }) {
                        Text("取消", color = glass.textMuted)
                    }
                    TextButton({
                        completedBannerHiddenOnce = true
                        confirmDismissCompletedBanner = false
                    }) {
                        Text("仅本次关闭")
                    }
                }
            },
        )
    }
}

@Composable fun ScoresScreen(state: AppUiState, onRefresh: () -> Unit, onScopeChange: (Boolean) -> Unit, onLogin: () -> Unit, onBack: (() -> Unit)? = null) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = LocalBottomBarSpace.current + 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item("header") { SubPageHeader("成绩", "扬大 URP 成绩查询", onBack, onRefresh, !state.loading) }
        item("scope") {
            GlassSegmented(listOf("本学期", "全部学期"), if (state.allScoreTerms) 1 else 0, { onScopeChange(it == 1) }, Modifier.fillMaxWidth(), enabled = !state.loading)
        }
        refreshNotice(state, state.scoresUpdated, onLogin)
        state.scoreError?.let { item("error") { StatusBanner(it, Icons.Default.ErrorOutline, BannerTone.Error) } }
        if (state.scores.isNotEmpty()) item("summary") { ScoreSummary(state.scores) }
        if (state.scoresLoaded && state.scores.isEmpty() && state.scoreError == null && !state.loading) item("empty") {
            EmptyState(Icons.Default.Assessment, "暂无成绩记录", "查询范围内暂无成绩记录，成绩公布后登录刷新即可看到。")
        }
        if (!state.scoresLoaded && state.scores.isEmpty() && state.scoreError == null && !state.loading) item("never") {
            EmptyState(Icons.Default.CloudDownload, "尚未查询这个范围", "在“我的”中登录后点刷新，查询结果会保存在本机。", action = "前往登录", onAction = onLogin)
        }
        val groups = if (state.allScoreTerms) state.scores.groupBy { it.termLabel } else mapOf("" to state.scores)
        groups.forEach { (term, records) ->
            if (term.isNotBlank()) item("term-$term") { SectionLabel(term, trailing = "${records.size} 门") }
            items(records, key = null) { ScoreCard(it) }
        }
    }
}

@Composable private fun ScoreSummary(scores: List<ScoreRecord>) {
    val glass = LocalGlass.current
    val credits = scores.mapNotNull { it.credit.trim().toDoubleOrNull() }.sum()
    val failed = scores.count { r -> r.unpassedReason.isNotBlank() || numeric(r.score)?.let { it < 60 } == true || failWords.any { r.score.contains(it) } }
    val pending = scores.count { it.score.isBlank() }
    GlassCard(Modifier.fillMaxWidth(), strong = true, contentPadding = PaddingValues(vertical = 16.dp, horizontal = 8.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Stat("课程", "${scores.size}", MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
            Stat("学分合计", if (credits % 1.0 == 0.0) "${credits.toInt()}" else "%.1f".format(credits), MaterialTheme.colorScheme.primary, Modifier.weight(1f))
            Stat("未通过", "$failed", if (failed > 0) MaterialTheme.colorScheme.error else glass.success, Modifier.weight(1f))
            if (pending > 0) Stat("未公布", "$pending", glass.textMuted, Modifier.weight(1f))
        }
    }
}

@Composable private fun Stat(label: String, value: String, color: Color, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.headlineSmall.merge(TabularNumbers), color = color, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = LocalGlass.current.textFaint)
    }
}

@Composable private fun ScoreCard(score: ScoreRecord) {
    val glass = LocalGlass.current
    val color = scoreColor(score)
    GlassCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(score.courseName, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (score.property.isNotBlank()) InfoChip(score.property, color = glass.textMuted)
                    InfoChip("学分 ${score.credit.ifBlank { "—" }}", color = glass.textMuted)
                }
            }
            Spacer(Modifier.width(12.dp))
            Box(Modifier.widthIn(min = 64.dp).clip(RoundedCornerShape(18.dp)).background(color.copy(alpha = 0.10f)).padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                Text(score.score.ifBlank { "未公布" }, style = (if (score.score.length <= 4 && score.score.isNotBlank()) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleSmall).merge(TabularNumbers),
                    color = color, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            }
        }
        val stats = listOf("最高" to score.maxScore, "最低" to score.minScore, "平均" to score.averageScore).filter { it.second.isNotBlank() }
        if (stats.isNotEmpty() || score.courseCode.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Spacer(Modifier.height(8.dp))
            Row {
                Text(score.courseCode, style = MaterialTheme.typography.labelSmall, color = glass.textFaint, modifier = Modifier.weight(1f))
                Text(stats.joinToString("   ") { "${it.first} ${it.second}" }, style = MaterialTheme.typography.labelSmall.merge(TabularNumbers), color = glass.textMuted)
            }
        }
        if (score.unpassedReason.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            InfoChip(score.unpassedReason, color = MaterialTheme.colorScheme.error, icon = Icons.Default.Info)
        }
    }
}

/** 已结束考试卡片：右侧原本显示成绩的位置支持展示匹配成绩、确认采用按钮或手动输入成绩按钮。 */
@Composable private fun CompletedExamGradeCard(
    exam: TrackedExam,
    start: LocalDateTime?,
    link: ExamGradeLink?,
    liveMatchedScore: ScoreRecord?,
    pendingCandidate: FuzzyScoreMatch?,
    onReviewMatch: (FuzzyScoreMatch) -> Unit,
    onManualInput: () -> Unit,
    onEdit: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    val glass = LocalGlass.current
    val resolvedScore = when (link?.resolution) {
        GradeResolution.MatchedUrp -> liveMatchedScore?.score ?: link.matchedScoreValue
        GradeResolution.Manual -> link.manualScore
        else -> ""
    }
    val resolvedCredit = when (link?.resolution) {
        GradeResolution.MatchedUrp -> liveMatchedScore?.credit ?: link.matchedCredit
        GradeResolution.Manual -> link.manualCredit
        else -> ""
    }
    val hasResolved = link?.resolution == GradeResolution.MatchedUrp || (link?.resolution == GradeResolution.Manual && resolvedScore.isNotBlank())

    GlassCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(exam.courseName, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    val dateLabel = start?.let { "${it.monthValue}月${it.dayOfMonth}日" } ?: "已结束"
                    InfoChip(dateLabel, color = glass.textMuted)
                    when (link?.resolution) {
                        GradeResolution.MatchedUrp -> InfoChip("教务同步", color = glass.success)
                        GradeResolution.Manual -> InfoChip("手动录入", color = MaterialTheme.colorScheme.primary)
                        else -> if (exam.isCustom) InfoChip("自建考试", color = glass.textMuted)
                    }
                    if (resolvedCredit.isNotBlank()) InfoChip("学分 $resolvedCredit", color = glass.textMuted)
                }
                if (exam.location.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(exam.location, style = MaterialTheme.typography.bodySmall, color = glass.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(12.dp))
            when {
                hasResolved -> {
                    val display = resolvedScore.ifBlank { "未公布" }
                    val color = scoreColorForText(resolvedScore, liveMatchedScore?.unpassedReason.orEmpty())
                    val interaction = remember { MutableInteractionSource() }
                    Box(
                        Modifier.widthIn(min = 68.dp).pressScale(interaction, 0.94f).clip(RoundedCornerShape(18.dp))
                            .background(color.copy(alpha = 0.11f))
                            .clickable(interaction, ripple(color = color), role = Role.Button, onClick = onManualInput)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            display,
                            style = (if (display.length <= 4 && resolvedScore.isNotBlank()) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleSmall).merge(TabularNumbers),
                            color = color,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                pendingCandidate != null -> {
                    GlassCapsuleButton(
                        text = "采用成绩",
                        onClick = { onReviewMatch(pendingCandidate) },
                        icon = Icons.Default.AutoAwesome,
                    )
                }
                else -> {
                    GlassCapsuleButton(
                        text = "输入成绩",
                        onClick = onManualInput,
                        icon = Icons.Default.Edit,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (link?.resolution == GradeResolution.MatchedUrp && link.matchedCourseName.isNotBlank() && link.matchedCourseName != exam.courseName) {
                Text("已匹配：${link.matchedCourseName}", style = MaterialTheme.typography.labelSmall, color = glass.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            } else {
                val from = clock(exam.startTime); val to = clock(exam.endTime)
                val rangeText = if (from != null) listOfNotNull(from, to).joinToString(" – ") else exam.startTime.replace('T', ' ')
                Text(rangeText, style = MaterialTheme.typography.labelSmall.merge(TabularNumbers), color = glass.textFaint, modifier = Modifier.weight(1f))
            }
            TextButton(onEdit, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                Icon(Icons.Default.Edit, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("编辑", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            if (onDelete != null) {
                TextButton(onDelete, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                    Icon(Icons.Default.DeleteOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("删除", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

/** 解析学校返回的考试时间；无法识别时返回 null，界面原样显示文本。 */
internal fun parseExamTime(text: String): LocalDateTime? {
    val m = Regex("""(\d{4})[-/年](\d{1,2})[-/月](\d{1,2})日?(?:[T\s]+(\d{1,2}):(\d{2}))?""").find(text) ?: return null
    return runCatching {
        val (y, mo, d) = m.destructured
        val date = LocalDate.of(y.toInt(), mo.toInt(), d.toInt())
        val h = m.groupValues[4].toIntOrNull(); val mi = m.groupValues[5].toIntOrNull()
        if (h != null && mi != null) date.atTime(h, mi) else date.atStartOfDay()
    }.getOrNull()
}
private fun hasClock(text: String) = Regex("""\d{1,2}:\d{2}""").containsMatchIn(text)
private fun clock(text: String) = Regex("""\d{1,2}:\d{2}""").find(text)?.value
private val weekNames = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

@Composable fun ExamsScreen(state: AppUiState, onRefresh: () -> Unit, onLogin: () -> Unit, onBack: (() -> Unit)? = null) {
    val today = state.today
    val nowTime = rememberNow().value
    val now = today.atTime(nowTime)
    val sorted = remember(state.exams) { state.exams.sortedBy(ExamSchedule::startTime).map { it to parseExamTime(it.startTime) } }
    fun ended(exam: ExamSchedule, start: LocalDateTime?): Boolean {
        val end = parseExamTime(exam.endTime)?.takeIf { hasClock(exam.endTime) } ?: start?.let { if (hasClock(exam.startTime)) it.plusHours(2) else it.toLocalDate().plusDays(1).atStartOfDay() }
        return end != null && now.isAfter(end)
    }
    val next = sorted.firstOrNull { (e, s) -> s != null && !ended(e, s) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = LocalBottomBarSpace.current + 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item("header") { SubPageHeader("考试", "查询当前日期前后约三个月", onBack, onRefresh, !state.loading) }
        refreshNotice(state, state.examsUpdated, onLogin)
        state.examError?.let { item("error") { StatusBanner(it, Icons.Default.ErrorOutline, BannerTone.Error) } }
        if (state.examsLoaded && state.exams.isEmpty() && state.examError == null && !state.loading) item("empty") {
            EmptyState(Icons.Default.EventAvailable, "近期没有考试", "查询时间内没有和你相关的考试信息。")
        }
        if (!state.examsLoaded && state.exams.isEmpty() && state.examError == null && !state.loading) item("never") {
            EmptyState(Icons.Default.CloudDownload, "尚未查询考试安排", "在“我的”中登录后刷新，考试安排会保存在本机。", action = "前往登录", onAction = onLogin)
        }
        next?.let { (exam, start) -> item("next") { NextExamCard(exam, start!!, today) } }
        if (sorted.isNotEmpty()) item("all") { SectionLabel("全部考试", trailing = "${sorted.size} 场") }
        items(sorted) { (exam, start) -> ExamRow(exam, start, ended(exam, start)) }
    }
}

@Composable private fun NextTrackedExamCard(exam: TrackedExam, start: LocalDateTime, today: LocalDate) {
    NextExamCard(ExamSchedule(exam.courseName, exam.startTime, exam.endTime, exam.location, exam.note), start, today)
}

@Composable private fun NextExamCard(exam: ExamSchedule, start: LocalDateTime, today: LocalDate) {
    val glass = LocalGlass.current
    val days = ChronoUnit.DAYS.between(today, start.toLocalDate())
    val accent = if (days <= 3) glass.warning else MaterialTheme.colorScheme.primary
    GlassCard(Modifier.fillMaxWidth(), strong = true, tint = accent.copy(alpha = if (glass.dark) 0.16f else 0.09f), contentPadding = PaddingValues(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("下一场考试", style = MaterialTheme.typography.labelLarge, color = accent, modifier = Modifier.weight(1f))
            InfoChip(when (days) { 0L -> "今天"; 1L -> "明天"; else -> "还有 $days 天" }, color = accent, icon = Icons.Default.HourglassTop)
        }
        Spacer(Modifier.height(10.dp))
        Text(exam.courseName, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(10.dp))
        ExamLine(Icons.Default.Schedule, examTimeText(exam, start))
        if (exam.location.isNotBlank()) ExamLine(Icons.Default.Place, exam.location)
    }
}

@Composable private fun ExamLine(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = LocalGlass.current.textMuted, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge.merge(TabularNumbers), fontWeight = FontWeight.Medium)
    }
}

private fun examTimeText(exam: ExamSchedule, start: LocalDateTime?): String {
    if (start == null) return exam.startTime.replace('T', ' ')
    val date = "${start.monthValue}月${start.dayOfMonth}日 ${weekNames[start.dayOfWeek.value - 1]}"
    val from = clock(exam.startTime); val to = clock(exam.endTime)
    return listOfNotNull(date, from?.let { f -> to?.let { "$f – $it" } ?: f }).joinToString("  ")
}

@Composable private fun TrackedExamRow(exam: TrackedExam, start: LocalDateTime?, onEdit: (() -> Unit)?, onDelete: (() -> Unit)?) {
    val glass = LocalGlass.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Column(Modifier.width(54.dp).padding(top = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (start != null) {
                Text("${start.monthValue}月", style = MaterialTheme.typography.labelSmall, color = glass.textFaint)
                Text("${start.dayOfMonth}", style = MaterialTheme.typography.headlineSmall.merge(TabularNumbers), fontWeight = FontWeight.Bold)
                Text(weekNames[start.dayOfWeek.value - 1], style = MaterialTheme.typography.labelSmall, color = glass.textMuted)
            } else Icon(Icons.Default.Event, null, tint = glass.textFaint)
        }
        Spacer(Modifier.width(8.dp))
        GlassCard(Modifier.weight(1f), onClick = onEdit, contentPadding = PaddingValues(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(exam.courseName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                when {
                    exam.isCustom -> InfoChip("自建", color = MaterialTheme.colorScheme.primary)
                    exam.isEdited -> InfoChip("已编辑", color = MaterialTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.height(6.dp))
            val from = clock(exam.startTime); val to = clock(exam.endTime)
            Text(
                if (from != null) listOfNotNull(from, to).joinToString(" – ") else exam.startTime.replace('T', ' '),
                style = MaterialTheme.typography.bodyLarge.merge(TabularNumbers),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            if (exam.location.isNotBlank()) Text(exam.location, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            if (exam.note.isNotBlank()) { Spacer(Modifier.height(4.dp)); Text(exam.note, style = MaterialTheme.typography.bodySmall, color = glass.textMuted) }
            if (onEdit != null || onDelete != null) {
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    if (onEdit != null) GlassIconButton(Icons.Default.Edit, "编辑考试", onEdit, size = 34.dp)
                    if (onDelete != null) GlassIconButton(Icons.Default.DeleteOutline, "删除考试", onDelete, size = 34.dp, tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable private fun ExamRow(exam: ExamSchedule, start: LocalDateTime?, ended: Boolean) {
    val glass = LocalGlass.current
    Row(Modifier.fillMaxWidth().alpha(if (ended) 0.55f else 1f), verticalAlignment = Alignment.Top) {
        Column(Modifier.width(54.dp).padding(top = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (start != null) {
                Text("${start.monthValue}月", style = MaterialTheme.typography.labelSmall, color = glass.textFaint)
                Text("${start.dayOfMonth}", style = MaterialTheme.typography.headlineSmall.merge(TabularNumbers), fontWeight = FontWeight.Bold)
                Text(weekNames[start.dayOfWeek.value - 1], style = MaterialTheme.typography.labelSmall, color = glass.textMuted)
            } else Icon(Icons.Default.Event, null, tint = glass.textFaint)
        }
        Spacer(Modifier.width(8.dp))
        GlassCard(Modifier.weight(1f), contentPadding = PaddingValues(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(exam.courseName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (ended) InfoChip("已结束", color = glass.textMuted)
            }
            Spacer(Modifier.height(6.dp))
            val from = clock(exam.startTime); val to = clock(exam.endTime)
            Text(if (from != null) listOfNotNull(from, to).joinToString(" – ") else exam.startTime.replace('T', ' '),
                style = MaterialTheme.typography.bodyLarge.merge(TabularNumbers), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
            if (exam.location.isNotBlank()) Text(exam.location, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            if (exam.note.isNotBlank()) { Spacer(Modifier.height(4.dp)); Text(exam.note, style = MaterialTheme.typography.bodySmall, color = glass.textMuted) }
        }
    }
}

@Composable private fun FuzzyMatchPromptDialog(
    exam: TrackedExam,
    match: FuzzyScoreMatch,
    onUseScore: () -> Unit,
    onDeclineAndManual: () -> Unit,
    onLater: () -> Unit,
) {
    val glass = LocalGlass.current
    val scoreText = match.score.score.ifBlank { "未公布" }
    AlertDialog(
        onDismissRequest = onLater,
        shape = RoundedCornerShape(26.dp),
        containerColor = if (glass.dark) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface,
        icon = { Icon(Icons.Default.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text("匹配到教务系统成绩") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("已结束考试「${exam.courseName}」与教务系统中的以下成绩高度匹配，是否使用该成绩？", style = MaterialTheme.typography.bodyMedium, color = glass.textMuted)
                GlassCard(Modifier.fillMaxWidth(), strong = true, contentPadding = PaddingValues(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(match.score.courseName, style = MaterialTheme.typography.titleSmall)
                            if (match.score.termLabel.isNotBlank() || match.score.credit.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    listOfNotNull(
                                        match.score.termLabel.takeIf { it.isNotBlank() },
                                        match.score.credit.takeIf { it.isNotBlank() }?.let { "学分 $it" },
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = glass.textMuted,
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(scoreText, style = MaterialTheme.typography.headlineSmall.merge(TabularNumbers), color = scoreColor(match.score), fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onUseScore) { Text("使用该成绩", fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = {
            Row {
                TextButton(onLater) { Text("稍后", color = glass.textMuted) }
                TextButton(onDeclineAndManual) { Text("手动输入") }
            }
        },
    )
}

@Composable private fun ManualScoreDialog(
    exam: TrackedExam,
    initialScore: String,
    initialCredit: String,
    hasExisting: Boolean,
    onDismiss: () -> Unit,
    onSave: (score: String, credit: String) -> Unit,
    onClear: () -> Unit,
) {
    val glass = LocalGlass.current
    var score by remember(exam.key, initialScore) { mutableStateOf(initialScore) }
    var credit by remember(exam.key, initialCredit) { mutableStateOf(initialCredit) }
    val fieldShape = RoundedCornerShape(18.dp)
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = if (glass.dark) 0.35f else 0.65f),
        unfocusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = if (glass.dark) 0.25f else 0.45f),
        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(26.dp),
        containerColor = if (glass.dark) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface,
        icon = { Icon(Icons.Default.Edit, null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text("输入考试成绩") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(exam.courseName, style = MaterialTheme.typography.titleSmall, color = glass.textMuted)
                OutlinedTextField(
                    value = score,
                    onValueChange = { score = it },
                    label = { Text("成绩（如 92、优秀、通过）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = fieldShape,
                    colors = fieldColors,
                )
                OutlinedTextField(
                    value = credit,
                    onValueChange = { credit = it },
                    label = { Text("学分（可选，如 3.5）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = fieldShape,
                    colors = fieldColors,
                )
            }
        },
        confirmButton = {
            TextButton({ onSave(score, credit) }, enabled = score.isNotBlank()) { Text("保存", fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = {
            Row {
                if (hasExisting) TextButton(onClear) { Text("重置", color = MaterialTheme.colorScheme.error) }
                TextButton(onDismiss) { Text("取消", color = glass.textMuted) }
            }
        },
    )
}

private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun ExamEditorSheet(
    initial: TrackedExam?,
    defaultDate: LocalDate,
    onDismiss: () -> Unit,
    onSave: (name: String, startTime: String, endTime: String, location: String) -> Unit,
    onResetOverride: (() -> Unit)? = null,
) {
    val glass = LocalGlass.current
    val initStart = initial?.let { parseExamTime(it.startTime) }
    val initEnd = initial?.let { parseExamTime(it.endTime) }
    val hasInitStartClock = initial != null && hasClock(initial.startTime)
    val hasInitEndClock = initial != null && hasClock(initial.endTime)

    var name by remember(initial?.key) { mutableStateOf(initial?.courseName.orEmpty()) }
    var date by remember(initial?.key) { mutableStateOf(initStart?.toLocalDate() ?: defaultDate) }
    var startTime by remember(initial?.key) { mutableStateOf(if (hasInitStartClock && initStart != null) initStart.toLocalTime() else LocalTime.of(9, 0)) }
    var endTime by remember(initial?.key) {
        mutableStateOf(
            when {
                hasInitEndClock && initEnd != null -> initEnd.toLocalTime()
                hasInitStartClock && initStart != null -> initStart.toLocalTime().plusHours(2).let { if (it.isBefore(initStart.toLocalTime())) LocalTime.of(23, 55) else it }
                else -> LocalTime.of(11, 0)
            },
        )
    }
    var location by remember(initial?.key) { mutableStateOf(initial?.location.orEmpty()) }
    var datePickerOpen by remember { mutableStateOf(false) }
    var startPickerOpen by remember { mutableStateOf(false) }
    var endPickerOpen by remember { mutableStateOf(false) }

    val validTime = endTime.isAfter(startTime)
    val fieldShape = RoundedCornerShape(18.dp)
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = if (glass.dark) 0.35f else 0.65f),
        unfocusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = if (glass.dark) 0.25f else 0.45f),
        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
        containerColor = if (glass.dark) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(if (initial == null) "添加待进行考试" else "重新编辑考试", style = MaterialTheme.typography.headlineSmall)
            Text("考试会同步作为通知显示在“今日”页并按时提醒；超过设定结束时间后自动移入“已完成”。", style = MaterialTheme.typography.bodySmall, color = glass.textMuted)
            OutlinedTextField(name, { name = it }, label = { Text("考试科目") }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = fieldShape, colors = fieldColors)

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("考试时间", style = MaterialTheme.typography.titleSmall, color = glass.textMuted)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    GlassPickerCapsule(
                        label = "日期",
                        value = "${date.year}-${"%02d".format(date.monthValue)}-${"%02d".format(date.dayOfMonth)}",
                        icon = Icons.Default.CalendarMonth,
                        onClick = { datePickerOpen = true },
                        modifier = Modifier.weight(1f),
                    )
                    GlassCapsuleButton("今天", { date = defaultDate })
                    GlassCapsuleButton("明天", { date = defaultDate.plusDays(1) })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassPickerCapsule(
                        label = "开始",
                        value = startTime.format(timeFmt),
                        icon = Icons.Default.Schedule,
                        onClick = { startPickerOpen = true },
                        modifier = Modifier.weight(1f),
                    )
                    GlassPickerCapsule(
                        label = "结束",
                        value = endTime.format(timeFmt),
                        icon = Icons.Default.Schedule,
                        onClick = { endPickerOpen = true },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (!validTime) Text("结束时间需晚于开始时间", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }

            OutlinedTextField(location, { location = it }, label = { Text("考试地点（选填，如 教1-203）") }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = fieldShape, colors = fieldColors)

            Spacer(Modifier.height(4.dp))
            PrimaryCapsuleButton(
                text = if (initial == null) "添加考试" else "保存修改",
                onClick = {
                    val startStr = "$date ${startTime.format(timeFmt)}"
                    val endStr = "$date ${endTime.format(timeFmt)}"
                    onSave(name.trim(), startStr, endStr, location.trim())
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = name.isNotBlank() && validTime,
                icon = Icons.Default.Check,
            )
            if (onResetOverride != null) {
                TextButton(onResetOverride, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text("恢复教务原始信息", color = glass.textMuted)
                }
            }
        }
    }

    if (datePickerOpen) {
        GlassDatePickerDialog(
            initialDate = date,
            today = defaultDate,
            title = "选择考试日期",
            onDismiss = { datePickerOpen = false },
            onConfirm = { picked ->
                date = picked
                datePickerOpen = false
            },
        )
    }

    if (startPickerOpen) {
        GlassTimePickerDialog(
            initialTime = startTime,
            title = "选择开始时间",
            onDismiss = { startPickerOpen = false },
            onConfirm = { picked ->
                startTime = picked
                if (!endTime.isAfter(picked)) {
                    endTime = picked.plusHours(2).let { if (it.isBefore(picked)) LocalTime.of(23, 59) else it }
                }
                startPickerOpen = false
            },
        )
    }

    if (endPickerOpen) {
        GlassTimePickerDialog(
            initialTime = endTime,
            title = "选择结束时间",
            referenceStartTime = startTime,
            onDismiss = { endPickerOpen = false },
            onConfirm = { picked ->
                endTime = picked
                endPickerOpen = false
            },
        )
    }
}

@Composable private fun GlassPickerCapsule(
    label: String,
    value: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier.height(48.dp).pressScale(interaction, 0.96f).clip(CircleShape).liquidGlass(CircleShape, strong = true)
            .clickable(interaction, ripple(color = MaterialTheme.colorScheme.primary), role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = LocalGlass.current.textMuted)
        Text(value, style = MaterialTheme.typography.titleSmall.merge(TabularNumbers), maxLines = 1)
    }
}
