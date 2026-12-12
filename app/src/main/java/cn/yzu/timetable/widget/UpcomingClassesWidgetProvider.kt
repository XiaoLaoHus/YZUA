package cn.yzu.timetable.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import cn.yzu.timetable.MainActivity
import cn.yzu.timetable.R
import cn.yzu.timetable.data.AcademicCache
import cn.yzu.timetable.reminder.ClassReminders
import cn.yzu.timetable.ui.components.ExamTrackerStore
import cn.yzu.timetable.ui.components.loadSavedCustomLessons
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicLong

enum class WidgetSize(
    val title: String,
    val gridLabel: String,
    val description: String,
    val providerClass: Class<out AppWidgetProvider>,
) {
    Compact1x2("迷你横条", "1×2", "极简占位，一眼看清最近一节待上课程与时间地点", CompactUpcomingWidgetProvider::class.java),
    Banner1x4("单行横幅", "1×4", "横跨桌面一行，展示下一节课名、时间、地点与倒计时", BannerUpcomingWidgetProvider::class.java),
    Square2x2("方形卡片", "2×2", "小巧方卡，突出当前或下一节课程并预告再下一节", SquareUpcomingWidgetProvider::class.java),
    Large4x2("标准列表", "4×2", "完整展示日期、教学周与今日多门待上课程", UpcomingClassesWidgetProvider::class.java),
}

internal data class WidgetLayoutPlan(
    val maxRows: Int,
    val showSecondSquareCard: Boolean = false,
    val showSquareFooter: Boolean = true,
)

/** 共享基类：支持 1×2、1×4、2×2、4×2 四种液态玻璃桌面小组件统一刷新与国产桌面曝光广播适配。 */
abstract class BaseUpcomingWidgetProvider(private val size: WidgetSize) : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            UpcomingClassesWidgetProvider.ACTION_REFRESH ->
                UpcomingClassesWidgetProvider.refreshAll(context)
            UpcomingClassesWidgetProvider.ACTION_MIUI_UPDATE,
            UpcomingClassesWidgetProvider.ACTION_HONOR_UPDATE,
            UpcomingClassesWidgetProvider.ACTION_HUAWEI_UPDATE,
            Intent.ACTION_USER_PRESENT,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_DATE_CHANGED,
            Intent.ACTION_BOOT_COMPLETED ->
                UpcomingClassesWidgetProvider.refreshAllDebounced(context)
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        UpcomingClassesWidgetProvider.updateForSize(context.applicationContext, appWidgetManager, size, appWidgetIds)
    }

    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) {
        UpcomingClassesWidgetProvider.updateForSize(
            app = context.applicationContext,
            manager = appWidgetManager,
            size = size,
            ids = intArrayOf(appWidgetId),
            overrideOptions = newOptions,
        )
    }

    override fun onDisabled(context: Context) {
        UpcomingClassesWidgetProvider.checkCancelRefreshIfNoneActive(context.applicationContext)
    }
}

class CompactUpcomingWidgetProvider : BaseUpcomingWidgetProvider(WidgetSize.Compact1x2)
class BannerUpcomingWidgetProvider : BaseUpcomingWidgetProvider(WidgetSize.Banner1x4)
class SquareUpcomingWidgetProvider : BaseUpcomingWidgetProvider(WidgetSize.Square2x2)

/** 4×2 标准桌面小组件与统一的小组件管理/刷新入口。 */
class UpcomingClassesWidgetProvider : BaseUpcomingWidgetProvider(WidgetSize.Large4x2) {

    companion object {
        const val ACTION_REFRESH = "cn.yzu.timetable.widget.REFRESH"
        const val ACTION_MIUI_UPDATE = "miui.appwidget.action.APPWIDGET_UPDATE"
        const val ACTION_HONOR_UPDATE = "com.hihonor.appwidget.action.APPWIDGET_UPDATE"
        const val ACTION_HUAWEI_UPDATE = "com.huawei.android.launcher.action.UPDATE_WIDGET"

        private const val REFRESH_ALARM_CODE = 20269
        internal const val BROADCAST_DEBOUNCE_MS = 2_000L

        private val lastRefreshElapsedMs = AtomicLong(Long.MIN_VALUE)

        private data class RowIds(val root: Int, val bar: Int, val title: Int, val status: Int, val meta: Int)

        private val rowSlots = listOf(
            RowIds(R.id.widget_row_1, R.id.widget_bar_1, R.id.widget_title_1, R.id.widget_status_1, R.id.widget_meta_1),
            RowIds(R.id.widget_row_2, R.id.widget_bar_2, R.id.widget_title_2, R.id.widget_status_2, R.id.widget_meta_2),
            RowIds(R.id.widget_row_3, R.id.widget_bar_3, R.id.widget_title_3, R.id.widget_status_3, R.id.widget_meta_3),
        )

        private fun nowElapsedMs(): Long = System.nanoTime() / 1_000_000L

        internal fun shouldRunDebouncedRefresh(
            nowMs: Long,
            windowMs: Long = BROADCAST_DEBOUNCE_MS,
        ): Boolean {
            while (true) {
                val prev = lastRefreshElapsedMs.get()
                if (prev != Long.MIN_VALUE && nowMs - prev in 0L until windowMs) {
                    return false
                }
                if (lastRefreshElapsedMs.compareAndSet(prev, nowMs)) {
                    return true
                }
            }
        }

        internal fun resetDebounceForTest() {
            lastRefreshElapsedMs.set(Long.MIN_VALUE)
        }

        /** 根据当前小部件容器高度动态决定展示条数，兼容 4 列/5 列/无字模式及拖大变形。 */
        internal fun resolveLayoutPlan(
            size: WidgetSize,
            minHeightDp: Int,
            maxHeightDp: Int,
        ): WidgetLayoutPlan {
            val effectiveHeight = when {
                maxHeightDp > 0 && minHeightDp > 0 -> maxOf(minHeightDp, maxHeightDp)
                maxHeightDp > 0 -> maxHeightDp
                minHeightDp > 0 -> minHeightDp
                else -> 0
            }
            return when (size) {
                WidgetSize.Large4x2 -> {
                    val rows = when {
                        minHeightDp >= 210 || effectiveHeight >= 225 -> 3
                        effectiveHeight in 1..115 -> 1
                        else -> 2
                    }
                    WidgetLayoutPlan(maxRows = rows)
                }
                WidgetSize.Square2x2 -> when {
                    minHeightDp >= 200 || effectiveHeight >= 215 ->
                        WidgetLayoutPlan(maxRows = 3, showSecondSquareCard = true, showSquareFooter = true)
                    effectiveHeight in 1..104 ->
                        WidgetLayoutPlan(maxRows = 1, showSecondSquareCard = false, showSquareFooter = false)
                    else ->
                        WidgetLayoutPlan(maxRows = 2, showSecondSquareCard = false, showSquareFooter = true)
                }
                WidgetSize.Banner1x4, WidgetSize.Compact1x2 -> WidgetLayoutPlan(maxRows = 1)
            }
        }

        internal fun refreshAllDebounced(context: Context) {
            if (shouldRunDebouncedRefresh(nowElapsedMs())) {
                refreshAll(context)
            }
        }

        fun refreshAll(context: Context) {
            lastRefreshElapsedMs.set(nowElapsedMs())
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app) ?: return
            var anyActive = false
            var earliestNext: LocalDateTime? = null
            for (size in WidgetSize.entries) {
                val ids = manager.getAppWidgetIds(ComponentName(app, size.providerClass))
                if (ids.isNotEmpty()) {
                    anyActive = true
                    val next = updateForSize(app, manager, size, ids, scheduleAlarm = false)
                    if (next != null && (earliestNext == null || next.isBefore(earliestNext))) {
                        earliestNext = next
                    }
                }
            }
            if (anyActive) scheduleNextRefresh(app, earliestNext) else cancelScheduledRefresh(app)
        }

        fun activeWidgetCount(context: Context): Int {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app) ?: return 0
            return WidgetSize.entries.sumOf { size ->
                runCatching { manager.getAppWidgetIds(ComponentName(app, size.providerClass)).size }.getOrDefault(0)
            }
        }

        internal fun checkCancelRefreshIfNoneActive(app: Context) {
            val manager = AppWidgetManager.getInstance(app) ?: return
            val hasAny = WidgetSize.entries.any { size ->
                manager.getAppWidgetIds(ComponentName(app, size.providerClass)).isNotEmpty()
            }
            if (!hasAny) cancelScheduledRefresh(app)
        }

        fun canRequestPin(context: Context): Boolean =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                runCatching { AppWidgetManager.getInstance(context).isRequestPinAppWidgetSupported }.getOrDefault(false)

        fun requestPin(context: Context, size: WidgetSize = WidgetSize.Large4x2): Boolean {
            if (!canRequestPin(context)) return false
            val manager = AppWidgetManager.getInstance(context)
            val provider = ComponentName(context, size.providerClass)
            return runCatching { manager.requestPinAppWidget(provider, null, null) }.getOrDefault(false)
        }

        internal fun updateForSize(
            app: Context,
            manager: AppWidgetManager,
            size: WidgetSize,
            ids: IntArray,
            scheduleAlarm: Boolean = true,
            overrideOptions: Bundle? = null,
        ): LocalDateTime? {
            if (ids.isEmpty()) return null
            val snapshot = runCatching { AcademicCache(File(app.noBackupFilesDir, "academic-v1.json")).read().snapshot }.getOrNull()
            val custom = loadSavedCustomLessons(app)
            val exams = ExamTrackerStore.loadTrackedExams(app, snapshot?.exams.orEmpty())
            val settings = ClassReminders.settings(app)
            val now = LocalDateTime.now()
            var earliestNext: LocalDateTime? = null

            for (id in ids) {
                val options = overrideOptions?.takeIf {
                    ids.size == 1 && (
                        it.containsKey(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT) ||
                            it.containsKey(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
                        )
                } ?: runCatching { manager.getAppWidgetOptions(id) }.getOrNull()
                val minH = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) ?: 0
                val maxH = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0) ?: 0
                val plan = resolveLayoutPlan(size, minH, maxH)

                val state = UpcomingWidgetData.build(snapshot, custom, settings.season, now, maxRows = plan.maxRows, trackedExams = exams)
                if (state.nextRefreshAt != null && (earliestNext == null || state.nextRefreshAt.isBefore(earliestNext))) {
                    earliestNext = state.nextRefreshAt
                }
                val views = when (size) {
                    WidgetSize.Large4x2 -> buildLarge4x2(app, state)
                    WidgetSize.Square2x2 -> buildSquare2x2(app, state, plan)
                    WidgetSize.Banner1x4 -> buildBanner1x4(app, state)
                    WidgetSize.Compact1x2 -> buildCompact1x2(app, state)
                }
                manager.updateAppWidget(id, views)
            }
            if (scheduleAlarm) scheduleNextRefresh(app, earliestNext)
            return earliestNext
        }

        private fun openIntent(context: Context) = PendingIntent.getActivity(
            context, 20268,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        private fun refreshPending(app: Context) = PendingIntent.getBroadcast(
            app, REFRESH_ALARM_CODE,
            Intent(app, UpcomingClassesWidgetProvider::class.java).setAction(ACTION_REFRESH),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        private fun buildCompact1x2(context: Context, state: UpcomingWidgetState): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_upcoming_1x2)
            views.setOnClickPendingIntent(R.id.widget_root, openIntent(context))
            val first = state.rows.firstOrNull()
            if (first != null) {
                views.setImageViewResource(R.id.widget_bar_1, if (first.ongoing) R.drawable.widget_bar_primary else R.drawable.widget_bar_upcoming)
                views.setTextViewText(R.id.widget_status_1, first.statusLabel)
                views.setTextColor(R.id.widget_status_1, ContextCompat.getColor(context, if (first.ongoing) R.color.widget_primary else R.color.widget_text_muted))
                views.setTextViewText(R.id.widget_title_1, first.courseName)
                views.setTextViewText(R.id.widget_meta_1, first.compactMeta)
            } else {
                views.setImageViewResource(R.id.widget_bar_1, R.drawable.widget_bar_upcoming)
                views.setTextViewText(R.id.widget_status_1, state.shortDate)
                views.setTextColor(R.id.widget_status_1, ContextCompat.getColor(context, R.color.widget_text_muted))
                views.setTextViewText(R.id.widget_title_1, state.emptyTitle ?: "暂无课程")
                views.setTextViewText(R.id.widget_meta_1, state.emptySubtitle.orEmpty())
            }
            return views
        }

        private fun buildBanner1x4(context: Context, state: UpcomingWidgetState): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_upcoming_1x4)
            views.setOnClickPendingIntent(R.id.widget_root, openIntent(context))
            views.setOnClickPendingIntent(R.id.widget_refresh, refreshPending(context))
            val first = state.rows.firstOrNull()
            if (first != null) {
                views.setImageViewResource(R.id.widget_bar_1, if (first.ongoing) R.drawable.widget_bar_primary else R.drawable.widget_bar_upcoming)
                views.setTextViewText(R.id.widget_title_1, first.courseName)
                views.setTextViewText(R.id.widget_meta_1, first.metaLine)
                views.setTextViewText(R.id.widget_badge, first.statusLabel)
                views.setInt(R.id.widget_badge, "setBackgroundResource", if (first.ongoing) R.drawable.widget_chip_bg else R.drawable.widget_chip_muted_bg)
                views.setTextColor(R.id.widget_badge, ContextCompat.getColor(context, if (first.ongoing) R.color.widget_primary else R.color.widget_text_muted))
            } else {
                views.setImageViewResource(R.id.widget_bar_1, R.drawable.widget_bar_upcoming)
                views.setTextViewText(R.id.widget_title_1, state.emptyTitle ?: "今天没有课程")
                views.setTextViewText(R.id.widget_meta_1, state.emptySubtitle.orEmpty())
                views.setTextViewText(R.id.widget_badge, state.badgeText)
                views.setInt(R.id.widget_badge, "setBackgroundResource", R.drawable.widget_chip_muted_bg)
                views.setTextColor(R.id.widget_badge, ContextCompat.getColor(context, R.color.widget_text_muted))
            }
            return views
        }

        private fun buildSquare2x2(context: Context, state: UpcomingWidgetState, plan: WidgetLayoutPlan): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_upcoming_2x2)
            views.setOnClickPendingIntent(R.id.widget_root, openIntent(context))
            views.setOnClickPendingIntent(R.id.widget_refresh, refreshPending(context))
            views.setTextViewText(R.id.widget_date, state.shortDate)
            views.setTextViewText(R.id.widget_badge, state.badgeText)
            views.setInt(R.id.widget_badge, "setBackgroundResource", if (state.badgeHighlight) R.drawable.widget_chip_bg else R.drawable.widget_chip_muted_bg)
            views.setTextColor(R.id.widget_badge, ContextCompat.getColor(context, if (state.badgeHighlight) R.color.widget_primary else R.color.widget_text_muted))

            val first = state.rows.firstOrNull()
            val second = state.rows.getOrNull(1)
            val third = state.rows.getOrNull(2)
            if (first != null) {
                views.setInt(R.id.widget_row_1, "setBackgroundResource", if (first.ongoing) R.drawable.widget_item_ongoing_bg else R.drawable.widget_item_glass_bg)
                views.setTextViewText(R.id.widget_status_1, first.statusLabel)
                views.setTextColor(R.id.widget_status_1, ContextCompat.getColor(context, if (first.ongoing) R.color.widget_primary else R.color.widget_text_muted))
                views.setTextViewText(R.id.widget_title_1, first.courseName)
                views.setTextViewText(R.id.widget_meta_1, first.metaLine)

                val footer = if (plan.showSecondSquareCard && second != null) {
                    views.setViewVisibility(R.id.widget_row_2, View.VISIBLE)
                    views.setInt(R.id.widget_row_2, "setBackgroundResource", if (second.ongoing) R.drawable.widget_item_ongoing_bg else R.drawable.widget_item_glass_bg)
                    views.setTextViewText(R.id.widget_status_2, second.statusLabel)
                    views.setTextColor(R.id.widget_status_2, ContextCompat.getColor(context, if (second.ongoing) R.color.widget_primary else R.color.widget_text_muted))
                    views.setTextViewText(R.id.widget_title_2, second.courseName)
                    views.setTextViewText(R.id.widget_meta_2, second.metaLine)
                    when {
                        third != null -> "随后：${third.courseName}"
                        state.moreCount > 0 -> "今日还有 ${state.moreCount} 项待上"
                        else -> state.headerWeek
                    }
                } else {
                    views.setViewVisibility(R.id.widget_row_2, View.GONE)
                    when {
                        second != null -> "随后：${second.courseName}"
                        state.moreCount > 0 -> "今日还有 ${state.moreCount} 项待上"
                        else -> state.headerWeek
                    }
                }
                views.setViewVisibility(R.id.widget_more, if (plan.showSquareFooter) View.VISIBLE else View.GONE)
                if (plan.showSquareFooter) {
                    views.setTextViewText(R.id.widget_more, footer)
                }
            } else {
                views.setViewVisibility(R.id.widget_row_2, View.GONE)
                views.setInt(R.id.widget_row_1, "setBackgroundResource", R.drawable.widget_item_glass_bg)
                views.setTextViewText(R.id.widget_status_1, state.headerWeek)
                views.setTextColor(R.id.widget_status_1, ContextCompat.getColor(context, R.color.widget_text_muted))
                views.setTextViewText(R.id.widget_title_1, state.emptyTitle ?: "今天没有课程")
                views.setTextViewText(R.id.widget_meta_1, state.emptySubtitle.orEmpty())
                views.setViewVisibility(R.id.widget_more, if (plan.showSquareFooter) View.VISIBLE else View.GONE)
                if (plan.showSquareFooter) {
                    views.setTextViewText(R.id.widget_more, "点击打开 YZUA")
                }
            }
            return views
        }

        private fun buildLarge4x2(context: Context, state: UpcomingWidgetState): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_upcoming_classes)
            views.setTextViewText(R.id.widget_date, state.headerDate)
            views.setTextViewText(R.id.widget_week, state.headerWeek)
            views.setTextViewText(R.id.widget_badge, state.badgeText)
            views.setInt(R.id.widget_badge, "setBackgroundResource", if (state.badgeHighlight) R.drawable.widget_chip_bg else R.drawable.widget_chip_muted_bg)
            views.setTextColor(R.id.widget_badge, ContextCompat.getColor(context, if (state.badgeHighlight) R.color.widget_primary else R.color.widget_text_muted))
            views.setOnClickPendingIntent(R.id.widget_root, openIntent(context))
            views.setOnClickPendingIntent(R.id.widget_refresh, refreshPending(context))

            if (state.rows.isEmpty()) {
                views.setViewVisibility(R.id.widget_list_container, View.GONE)
                views.setViewVisibility(R.id.widget_empty_container, View.VISIBLE)
                views.setTextViewText(R.id.widget_empty_title, state.emptyTitle.orEmpty())
                views.setTextViewText(R.id.widget_empty_subtitle, state.emptySubtitle.orEmpty())
            } else {
                views.setViewVisibility(R.id.widget_list_container, View.VISIBLE)
                views.setViewVisibility(R.id.widget_empty_container, View.GONE)
                rowSlots.forEachIndexed { index, slot ->
                    val row = state.rows.getOrNull(index)
                    if (row == null) {
                        views.setViewVisibility(slot.root, View.GONE)
                    } else {
                        views.setViewVisibility(slot.root, View.VISIBLE)
                        views.setInt(slot.root, "setBackgroundResource", if (row.ongoing) R.drawable.widget_item_ongoing_bg else R.drawable.widget_item_glass_bg)
                        views.setImageViewResource(slot.bar, if (row.ongoing) R.drawable.widget_bar_primary else R.drawable.widget_bar_upcoming)
                        views.setTextViewText(slot.title, row.courseName)
                        views.setTextViewText(slot.status, row.statusLabel)
                        views.setTextColor(slot.status, ContextCompat.getColor(context, if (row.ongoing) R.color.widget_primary else R.color.widget_text_muted))
                        views.setTextViewText(slot.meta, row.metaLine)
                    }
                }
                if (state.moreCount > 0) {
                    views.setViewVisibility(R.id.widget_more, View.VISIBLE)
                    views.setTextViewText(R.id.widget_more, "还有 ${state.moreCount} 项待上 · 点击查看")
                } else {
                    views.setViewVisibility(R.id.widget_more, View.GONE)
                }
            }
            return views
        }

        private fun scheduleNextRefresh(app: Context, nextAt: LocalDateTime?) {
            val alarm = app.getSystemService(AlarmManager::class.java) ?: return
            val pi = refreshPending(app)
            alarm.cancel(pi)
            if (nextAt == null) return
            val millis = nextAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            runCatching {
                alarm.setWindow(AlarmManager.RTC, millis, 60_000L, pi)
            }
        }

        private fun cancelScheduledRefresh(app: Context) {
            val alarm = app.getSystemService(AlarmManager::class.java) ?: return
            alarm.cancel(refreshPending(app))
        }
    }
}
