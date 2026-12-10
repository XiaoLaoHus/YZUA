package cn.yzu.timetable.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import cn.yzu.timetable.data.model.ScheduleLesson
import cn.yzu.timetable.ui.components.*
import cn.yzu.timetable.ui.screens.*
import cn.yzu.timetable.ui.theme.*

private enum class MoreRoute { Hub, Assistant, Widgets, Classroom, About }

private const val TAB_TODAY = 0
private const val TAB_TIMETABLE = 1
private const val TAB_EXAMS = 2
private const val TAB_MORE = 3
private const val TAB_PROFILE = 4

private val tabs = listOf(
    TabItem("今日", Icons.Outlined.Today, Icons.Filled.Today),
    TabItem("课表", Icons.Outlined.CalendarMonth, Icons.Filled.CalendarMonth),
    TabItem("考试", Icons.Outlined.EventAvailable, Icons.Filled.EventAvailable),
    TabItem("更多", Icons.Outlined.Apps, Icons.Filled.Apps),
    TabItem("我的", Icons.Outlined.Person, Icons.Filled.Person),
)

private val pushSpring = spring<androidx.compose.ui.unit.IntOffset>(dampingRatio = 0.92f, stiffness = 380f)

@Composable fun AppRoot(viewModel: AppViewModel) {
    val state by viewModel.state.collectAsState()
    val prefs = rememberDisplayPreferences()
    var tab by rememberSaveable { mutableIntStateOf(TAB_TODAY) }
    var moreRoute by rememberSaveable { mutableStateOf(MoreRoute.Hub) }
    var detail by remember { mutableStateOf(false) }
    var calibrating by rememberSaveable { mutableStateOf(false) }
    var themeSheet by rememberSaveable { mutableStateOf(false) }
    var updateSheet by rememberSaveable { mutableStateOf(false) }
    fun profile() { tab = TAB_PROFILE; viewModel.dismissOnboarding() }
    fun login() { tab = TAB_PROFILE; viewModel.openLogin() }
    val onLesson: (ScheduleLesson) -> Unit = { viewModel.selectLesson(it); detail = true }
    val backdrop = rememberGlassBackdrop()
    val holder = rememberSaveableStateHolder()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val barSpace = 66.dp + 12.dp + navBottom

    val context = androidx.compose.ui.platform.LocalContext.current
    val focusManager = LocalFocusManager.current
    val closeLoginSafely: () -> Unit = {
        focusManager.clearFocus(force = true)
        viewModel.setPassword("")
        viewModel.closeLogin()
    }
    val examTracker = rememberExamTrackerStore()
    // 课表、自定义课表、考试安排、学期或提醒设置变化后重新安排离线提醒并同步桌面小组件（只读本机缓存，不联网）
    LaunchedEffect(state.lessons, state.exams, prefs.customLessons, examTracker.customExams, examTracker.examOverrides, state.semester, state.periods, state.today, prefs.reminderEnabled, prefs.reminderLead, prefs.autoMute, prefs.seasonMode) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { cn.yzu.timetable.reminder.ClassReminders.reschedule(context) }
            runCatching { cn.yzu.timetable.widget.UpcomingClassesWidgetProvider.refreshAll(context) }
        }
    }
    // 开屏：每日仅第一次打开时显示，约 0.45 秒后快速淡出
    var showSplash by remember {
        mutableStateOf(cn.yzu.timetable.ui.screens.SplashPolicy.shouldShow(
            cn.yzu.timetable.ui.screens.ColdStartGate.splashShown,
            prefs.lastSplashDate,
            java.time.LocalDate.now(),
        ))
    }
    LaunchedEffect(showSplash) {
        if (showSplash) {
            cn.yzu.timetable.ui.screens.ColdStartGate.splashShown = true
            prefs.markSplashShown(java.time.LocalDate.now())
            kotlinx.coroutines.delay(cn.yzu.timetable.ui.screens.SplashPolicy.DISPLAY_DURATION_MS)
            showSplash = false
        }
    }
    // 每次冷启动自动检查更新（可在“更多”中关闭）
    LaunchedEffect(Unit) {
        if (prefs.updateCheckEnabled && !UpdateCenter.checkedThisProcess) {
            UpdateCenter.checkedThisProcess = true
            val outcome = UpdateCenter.run()
            if (outcome is UpdateChecker.Result.Failed) android.widget.Toast.makeText(context, UpdateChecker.failureText(context, outcome), android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    val updateResult = UpdateCenter.result.value
    if (updateResult is UpdateChecker.Result.UpdateAvailable && !UpdateCenter.dismissed.value) {
        val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
        androidx.compose.material3.AlertDialog(onDismissRequest = { UpdateCenter.dismissed.value = true },
            icon = { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Default.SystemUpdate, null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("发现新版本 v${updateResult.version}") },
            text = { Text("本机版本 v${UpdateChecker.currentVersion()}。是否前往 GitHub Releases 下载更新？") },
            confirmButton = { TextButton({ UpdateCenter.dismissed.value = true; runCatching { uriHandler.openUri(updateResult.url) } }) { Text("去更新") } },
            dismissButton = { TextButton({ UpdateCenter.dismissed.value = true }) { Text("暂不") } })
    }
    val notificationPermission = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(prefs.disclaimerAccepted) {
        if (prefs.disclaimerAccepted && prefs.reminderEnabled && !prefs.notificationAsked && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
            !androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            prefs.markNotificationAsked()
            notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val mountedTabs = remember { mutableStateListOf(TAB_TODAY) }
    if (tab !in mountedTabs) mountedTabs.add(tab)
    // 首帧及开屏结束后空闲静默预挂载课表页并保活在组合树中，不依赖当天是否显示开屏，首次切换课表零卡顿。
    LaunchedEffect(showSplash) {
        if (!showSplash && TAB_TIMETABLE !in mountedTabs) {
            kotlinx.coroutines.delay(260)
            if (TAB_TIMETABLE !in mountedTabs) mountedTabs.add(TAB_TIMETABLE)
        }
    }
    CompositionLocalProvider(LocalDisplayPreferences provides prefs, LocalBottomBarSpace provides barSpace) {
        Box(Modifier.fillMaxSize()) {
            // 内容层：录制为玻璃底栏的采样源（背景也在其中，保证模糊后完整覆盖）
            AmbientBackground(Modifier.glassBackdropSource(backdrop)) {
                Box(Modifier.fillMaxSize()) {
                    mountedTabs.forEach { current ->
                        key(current) {
                            val active = current == tab
                            KeepAliveTabSlot(active = active, modifier = Modifier.zIndex(if (active) 1f else 0f)) {
                                holder.SaveableStateProvider("tab-$current") {
                                    when (current) {
                                        TAB_TODAY -> TodayScreen(state, ::profile, viewModel::dismissOnboarding, onLesson, onExams = { tab = TAB_EXAMS })
                                        TAB_TIMETABLE -> TimetableScreen(state, viewModel, onLessonClick = onLesson, onProfile = { tab = TAB_PROFILE }, onCalibrate = { calibrating = true })
                                        TAB_EXAMS -> ExamsHubScreen(state, viewModel::refresh, viewModel::setAllScoreTerms, ::login)
                                        TAB_MORE -> MoreTab(state, viewModel, moreRoute, { moreRoute = it }, holder, { themeSheet = true }, { updateSheet = true })
                                        else -> ProfileScreen(state, viewModel, onLogin = ::login, onCalibrate = { calibrating = true })
                                    }
                                }
                            }
                        }
                    }
                }
            }
            BackHandler(enabled = tab == TAB_MORE && moreRoute != MoreRoute.Hub) { moreRoute = MoreRoute.Hub }

            Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 12.dp).widthIn(max = 480.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AnimatedVisibility(state.cacheError != null, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
                    FloatingNotice(state.cacheError.orEmpty(), Icons.Default.ErrorOutline, backdrop, error = true)
                }
                AnimatedVisibility(state.needsLogin && tab != TAB_PROFILE, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
                    FloatingNotice("登录后可刷新，已保存的信息仍可离线查看。", Icons.Default.CloudOff, backdrop, action = "登录刷新", onAction = ::login)
                }
                LiquidTabBar(tabs, tab, { tab = it }, backdrop)
            }

            val selected = state.selectedLesson
            var shownLesson by remember { mutableStateOf<ScheduleLesson?>(null) }
            if (selected != null) shownLesson = selected
            BackHandler(enabled = detail && selected != null) { detail = false }
            AnimatedVisibility(detail && selected != null, enter = slideInHorizontally(pushSpring) { it } + fadeIn(), exit = slideOutHorizontally(pushSpring) { it } + fadeOut()) {
                Box(Modifier.fillMaxSize().blockPointerPassThrough()) {
                    shownLesson?.let { CourseDetailScreen(it, onBack = { detail = false }, periods = state.periods, currentWeek = state.semester?.weekOn(state.today), today = state.today) }
                }
            }
            AnimatedVisibility(calibrating, enter = slideInVertically(spring(0.9f, 340f)) { it / 5 } + fadeIn(), exit = fadeOut(tween(150))) {
                Box(Modifier.fillMaxSize().blockPointerPassThrough()) {
                    SemesterCalibrationScreen(state.today, state.semester, state.settingsError, onSave = viewModel::saveSemester, onDismiss = { calibrating = false })
                }
            }
            val loginVisible = state.screen == AppScreen.Login
            BackHandler(enabled = loginVisible) { closeLoginSafely() }
            AnimatedVisibility(
                visible = loginVisible,
                enter = slideInVertically(spring(0.9f, 340f)) { it / 6 } + fadeIn(tween(180)),
                exit = fadeOut(tween(120)),
            ) {
                AmbientBackground(if (loginVisible) Modifier.blockPointerPassThrough() else Modifier) {
                    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            GlassIconButton(Icons.AutoMirrored.Filled.ArrowBack, "返回我的", closeLoginSafely, enabled = loginVisible && !state.loading, size = 40.dp)
                            Spacer(Modifier.width(10.dp))
                            Text("返回我的", style = MaterialTheme.typography.titleMedium)
                        }
                        Box(Modifier.weight(1f)) { LoginScreen(state, viewModel) }
                    }
                }
            }
            AnimatedVisibility(showSplash, enter = fadeIn(tween(120)), exit = fadeOut(tween(cn.yzu.timetable.ui.screens.SplashPolicy.FADE_OUT_MS))) { SplashScreen() }
            if (themeSheet) ThemeModeSheet { themeSheet = false }
            if (updateSheet) UpdateSheet { updateSheet = false }
            AnimatedVisibility(!prefs.disclaimerAccepted, enter = fadeIn(), exit = fadeOut() + scaleOut(targetScale = 1.04f)) {
                Box(Modifier.fillMaxSize().blockPointerPassThrough()) {
                    DisclaimerScreen(onAccept = prefs::acceptDisclaimer)
                }
            }
        }
    }
}

/** “更多”栏目：智能助手、空教室与关于的二级页面，使用 iOS 式推入/返回动画。 */
@Composable private fun MoreTab(
    state: AppUiState, viewModel: AppViewModel, route: MoreRoute, onRoute: (MoreRoute) -> Unit,
    holder: androidx.compose.runtime.saveable.SaveableStateHolder,
    onTheme: () -> Unit, onUpdate: () -> Unit,
) {
    AnimatedContent(route, Modifier.fillMaxSize(), transitionSpec = {
        if (targetState != MoreRoute.Hub) (slideInHorizontally(pushSpring) { it } + fadeIn(tween(200))) togetherWith (slideOutHorizontally(pushSpring) { -it / 4 } + fadeOut(tween(200)))
        else (slideInHorizontally(pushSpring) { -it / 4 } + fadeIn(tween(200))) togetherWith (slideOutHorizontally(pushSpring) { it } + fadeOut(tween(200)))
    }, label = "more") { current ->
        holder.SaveableStateProvider("more-$current") {
            val back = { onRoute(MoreRoute.Hub) }
            when (current) {
                MoreRoute.Hub -> MoreScreen(state, onAssistant = { onRoute(MoreRoute.Assistant) }, onWidgets = { onRoute(MoreRoute.Widgets) },
                    onAbout = { onRoute(MoreRoute.About) }, onTheme = onTheme, onUpdate = onUpdate, onClassroom = { onRoute(MoreRoute.Classroom) })
                MoreRoute.Assistant -> AssistantScreen(state, viewModel, onBack = back)
                MoreRoute.Widgets -> WidgetsScreen(state, onBack = back)
                MoreRoute.Classroom -> ClassroomSearchScreen(viewModel, onBack = back)
                MoreRoute.About -> AboutScreen(onBack = back)
            }
        }
    }
}

/** 拦截全屏浮层空白处指针，避免穿透到底层页面或底栏。 */
private fun Modifier.blockPointerPassThrough(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent(PointerEventPass.Final).changes.forEach { it.consume() }
        }
    }
}

/** 保活底栏槽位：非激活页面停留在组合树中不销毁，并立即跳过 layout place 实现零绘制与零触摸拦截，切回瞬开。 */
@Composable private fun KeepAliveTabSlot(
    active: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val alpha by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = tween(durationMillis = if (active) 160 else 0),
        label = "tabAlpha",
    )
    Layout(
        content = {
            Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }) { content() }
        },
        modifier = modifier.fillMaxSize(),
    ) { measurables, constraints ->
        val placeable = measurables.first().measure(constraints)
        layout(constraints.maxWidth, constraints.maxHeight) {
            if (active) placeable.placeRelative(0, 0)
        }
    }
}

@Composable private fun FloatingNotice(text: String, icon: ImageVector, backdrop: GlassBackdrop, error: Boolean = false, action: String? = null, onAction: (() -> Unit)? = null) {
    val color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(22.dp)
    Row(Modifier.fillMaxWidth().liquidGlass(shape, backdrop = backdrop, cornerRadius = 22.dp, refraction = 8.dp, elevation = 12.dp,
        tint = color.copy(alpha = 0.08f)).padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
        if (action != null && onAction != null) TextButton(onAction) { Text(action, color = color) }
    }
}
