package cn.yzu.timetable.widget

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import java.util.Locale

enum class DeviceRom {
    HyperOsMiui,
    ColorOs,
    OriginOs,
    HarmonyOs,
    MagicOs,
    StandardAndroid,
}

data class RomWidgetProfile(
    val rom: DeviceRom,
    val displayName: String,
    val shortLabel: String,
    val widgetTerm: String,
    val supportsDirectPin: Boolean,
    val steps: List<String>,
    val refreshTip: String,
)

/**
 * 国产安卓桌面小部件适配与系统识别器。
 * - 优先通过系统属性识别，回退到 manufacturer / brand / display 规则；
 * - 为主流国产桌面提供精准的小部件入口术语、手动添加路径与自启动/后台放行跳转。
 */
object RomWidgetAdapter {

    internal val DETECTION_PROP_KEYS = listOf(
        "ro.mi.os.version.name",
        "ro.miui.ui.version.name",
        "ro.miui.ui.version.code",
        "ro.build.version.oplusrom",
        "ro.build.version.opporom",
        "ro.oppo.version",
        "ro.build.version.realmeui",
        "ro.vivo.os.version",
        "ro.vivo.os.build.display.id",
        "ro.iqoo.os.version",
        "ro.build.version.magic",
        "msc.config.magic.version",
        "hw_sc.build.platform.version",
        "hw_sc.build.os.apiversion",
        "ro.build.ohos.version",
        "ro.build.harmony.version",
        "ro.build.version.emui",
        "ro.rom.version",
        "ro.build.display.id",
    )

    private val profiles: Map<DeviceRom, RomWidgetProfile> = linkedMapOf(
        DeviceRom.HyperOsMiui to RomWidgetProfile(
            rom = DeviceRom.HyperOsMiui,
            displayName = "小米 HyperOS / MIUI",
            shortLabel = "小米",
            widgetTerm = "安卓小部件",
            supportsDirectPin = false,
            steps = listOf(
                "在桌面双指捏合（或长按空白处），点击底部「添加小部件」。",
                "滑到页面底部或点右上角「全部」，进入「安卓小部件」分类（非顶部系统卡片）。",
                "找到「YZUA」，挑选 1×2 / 1×4 / 2×2 / 4×2 规格拖放到桌面。",
                "如需使用下方按钮直接添加，请先在「应用信息 → 权限管理」开启「桌面快捷方式」。",
            ),
            refreshTip = "HyperOS / MIUI 会限制后台广播刷新，建议开启「自启动」并将省电策略设为「无限制」，切回桌面曝光与上下课节点即可自动更新。",
        ),
        DeviceRom.ColorOs to RomWidgetProfile(
            rom = DeviceRom.ColorOs,
            displayName = "OPPO / 一加 / 真我 ColorOS",
            shortLabel = "OPPO",
            widgetTerm = "桌面插件",
            supportsDirectPin = true,
            steps = listOf(
                "可直接点击下方对应尺寸卡片的「添加到桌面」按钮一键放置。",
                "若未弹出确认窗，请在桌面双指捏合，点击「卡片 / 插件」。",
                "滑到最底部进入「更多插件 / 桌面插件」，找到「YZUA」选择目标尺寸添加。",
                "长按桌面小部件可拖拽调整大小，4×2 拉高后自动展示 3 门课程。",
            ),
            refreshTip = "ColorOS 建议在「应用信息 → 耗电管理」中允许自启动与完全后台行为，避免切换课程时小部件刷新延迟。",
        ),
        DeviceRom.OriginOs to RomWidgetProfile(
            rom = DeviceRom.OriginOs,
            displayName = "vivo / iQOO OriginOS",
            shortLabel = "vivo",
            widgetTerm = "原子组件 / 桌面挂件",
            supportsDirectPin = true,
            steps = listOf(
                "可先点击下方「添加到桌面」按钮尝试直接放置。",
                "若需手动添加，在桌面长按空白处（或经典桌面上滑）打开「原子组件」。",
                "进入「全部组件 / 桌面挂件」找到「YZUA」，按需拖动对应规格至桌面。",
                "适配 5 列网格与无字模式，长按小部件边框拖拽即可动态调节展示条数。",
            ),
            refreshTip = "OriginOS 建议开启「自启动」并在「耗电管理」中允许后台高耗电，锁屏与切回桌面均可及时同步下一节课。",
        ),
        DeviceRom.HarmonyOs to RomWidgetProfile(
            rom = DeviceRom.HarmonyOs,
            displayName = "华为 HarmonyOS / 卓易通",
            shortLabel = "华为鸿蒙",
            widgetTerm = "窗口小工具 / 桌面卡片",
            supportsDirectPin = false,
            steps = listOf(
                "在桌面双指捏合，点击底部「服务卡片」。",
                "滑到页面最底部，点击蓝字入口「窗口小工具」（经典安卓小部件均在此处）。",
                "在列表中找到「YZUA」，展开后选择 1×2 / 1×4 / 2×2 / 4×2 拖放至桌面。",
                "若在鸿蒙 NEXT 通过「卓易通」运行，请在卓易通桌面内长按添加或快捷放置到主屏。",
            ),
            refreshTip = "HarmonyOS / EMUI 建议在「手机管家 → 应用启动管理」中将 YZUA 改为「手动管理」，并勾选允许自启动与后台活动。",
        ),
        DeviceRom.MagicOs to RomWidgetProfile(
            rom = DeviceRom.MagicOs,
            displayName = "荣耀 MagicOS",
            shortLabel = "荣耀",
            widgetTerm = "经典小工具",
            supportsDirectPin = false,
            steps = listOf(
                "在桌面双指捏合，点击底部「桌面卡片」。",
                "滑到卡片库最底部，进入「经典小工具」（安卓小部件入口）。",
                "在列表中找到「YZUA」，选择对应规格点击或拖放至桌面。",
                "适配 4 列 / 5 列与无字排版，长按小工具边角可自由缩放以展示更多课程。",
            ),
            refreshTip = "MagicOS 建议在「系统管家 → 应用启动管理」中关闭自动管理并允许后台活动与自启动，亮屏及切回桌面可自动刷新。",
        ),
        DeviceRom.StandardAndroid to RomWidgetProfile(
            rom = DeviceRom.StandardAndroid,
            displayName = "原生 Android / 三星等",
            shortLabel = "原生",
            widgetTerm = "桌面小组件",
            supportsDirectPin = true,
            steps = listOf(
                "直接点击下方任意尺寸卡片的「添加到桌面」按钮，在系统弹窗中确认即可。",
                "也可长按桌面空白处，选择「小组件 / Widgets」，展开「YZUA」拖放至桌面。",
                "长按已放置的小组件可自由拖拽缩放，4×2 拖高可自动切换为 3 条课程视图。",
            ),
            refreshTip = "若开启了严格电池优化，建议在系统应用详情中将电池策略设为「无限制」，保障上下课节点自动刷新。",
        ),
    )

    val allProfiles: List<RomWidgetProfile> = DeviceRom.entries.map(::profileFor)

    fun profileFor(rom: DeviceRom): RomWidgetProfile =
        profiles[rom] ?: profiles.getValue(DeviceRom.StandardAndroid)

    /**
     * 纯函数识别当前设备 ROM：系统属性优先，其次 display 标识，再次 manufacturer / brand。
     */
    fun detectRom(
        manufacturer: String,
        brand: String,
        display: String,
        props: Map<String, String> = emptyMap(),
    ): DeviceRom {
        fun prop(key: String): String = props[key]?.trim().orEmpty()

        // 1. 系统属性优先
        if (prop("ro.mi.os.version.name").isNotEmpty() ||
            prop("ro.miui.ui.version.name").isNotEmpty() ||
            prop("ro.miui.ui.version.code").isNotEmpty()
        ) {
            return DeviceRom.HyperOsMiui
        }
        if (prop("ro.build.version.oplusrom").isNotEmpty() ||
            prop("ro.build.version.opporom").isNotEmpty() ||
            prop("ro.oppo.version").isNotEmpty() ||
            prop("ro.build.version.realmeui").isNotEmpty()
        ) {
            return DeviceRom.ColorOs
        }
        if (prop("ro.vivo.os.version").isNotEmpty() ||
            prop("ro.vivo.os.build.display.id").isNotEmpty() ||
            prop("ro.iqoo.os.version").isNotEmpty()
        ) {
            return DeviceRom.OriginOs
        }
        if (prop("ro.build.version.magic").isNotEmpty() ||
            prop("msc.config.magic.version").isNotEmpty()
        ) {
            return DeviceRom.MagicOs
        }
        if (prop("hw_sc.build.platform.version").isNotEmpty() ||
            prop("hw_sc.build.os.apiversion").isNotEmpty() ||
            prop("ro.build.ohos.version").isNotEmpty() ||
            prop("ro.build.harmony.version").isNotEmpty()
        ) {
            return DeviceRom.HarmonyOs
        }
        val emui = prop("ro.build.version.emui")
        if (emui.isNotEmpty()) {
            return if (emui.lowercase(Locale.ROOT).contains("magic")) {
                DeviceRom.MagicOs
            } else {
                DeviceRom.HarmonyOs
            }
        }

        // 2. ROM 展示字符串与通用属性（兼容鸿蒙 NEXT / 卓易通等容器环境）
        val romBanner = listOf(
            prop("ro.rom.version"),
            prop("ro.build.display.id"),
            display.trim(),
        ).filter { it.isNotEmpty() }.joinToString(" ").lowercase(Locale.ROOT)
        detectByDisplayBanner(romBanner)?.let { return it }

        // 3. 厂商与品牌回退
        val vendor = "${manufacturer.trim()} ${brand.trim()}".lowercase(Locale.ROOT)
        return when {
            vendor.containsAny("xiaomi", "redmi", "poco", "blackshark") -> DeviceRom.HyperOsMiui
            vendor.containsAny("oppo", "oneplus", "realme", "oplus") -> DeviceRom.ColorOs
            vendor.containsAny("vivo", "iqoo") -> DeviceRom.OriginOs
            vendor.contains("honor") -> DeviceRom.MagicOs
            vendor.containsAny("huawei", "zhuoyitong", "droitong", "卓易通") -> DeviceRom.HarmonyOs
            else -> DeviceRom.StandardAndroid
        }
    }

    fun currentProfile(): RomWidgetProfile {
        val props = readSystemProperties()
        val manufacturer = runCatching { Build.MANUFACTURER }.getOrNull().orEmpty()
        val brand = runCatching { Build.BRAND }.getOrNull().orEmpty()
        val display = runCatching { Build.DISPLAY }.getOrNull().orEmpty()
        return profileFor(detectRom(manufacturer, brand, display, props))
    }

    /**
     * 按当前 ROM 安全跳转自启动 / 后台管理页面，全部失败时平滑回退到系统应用详情页。
     */
    fun openAutoStartOrAppSettings(context: Context): Boolean {
        val rom = currentProfile().rom
        val pkg = context.packageName
        val candidates = buildSettingsIntents(rom, pkg)
        for (intent in candidates) {
            val started = runCatching {
                context.startActivity(Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.isSuccess
            if (started) return true
        }
        return false
    }

    private fun detectByDisplayBanner(banner: String): DeviceRom? {
        if (banner.isEmpty()) return null
        return when {
            banner.containsAny("hyperos", "miui") -> DeviceRom.HyperOsMiui
            banner.containsAny("coloros", "realmeui", "realme ui") -> DeviceRom.ColorOs
            banner.containsAny("originos", "funtouch") -> DeviceRom.OriginOs
            banner.containsAny("magicos", "magicui", "magic os", "magic ui") -> DeviceRom.MagicOs
            banner.containsAny("harmony", "emui", "ohos", "zhuoyitong", "droitong", "卓易通") -> DeviceRom.HarmonyOs
            else -> null
        }
    }

    private fun String.containsAny(vararg tokens: String): Boolean = tokens.any { this.contains(it) }

    @SuppressLint("PrivateApi")
    private fun readSystemProperties(): Map<String, String> = runCatching {
        val clazz = Class.forName("android.os.SystemProperties")
        val getter = clazz.getMethod("get", String::class.java, String::class.java)
        buildMap {
            for (key in DETECTION_PROP_KEYS) {
                val value = runCatching { getter.invoke(null, key, "") as? String }.getOrNull()?.trim().orEmpty()
                if (value.isNotEmpty()) put(key, value)
            }
        }
    }.getOrDefault(emptyMap())

    private fun buildSettingsIntents(rom: DeviceRom, packageName: String): List<Intent> {
        fun comp(pkg: String, cls: String): Intent = Intent().setComponent(ComponentName(pkg, cls))

        val romIntents = when (rom) {
            DeviceRom.HyperOsMiui -> listOf(
                comp("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
                Intent("miui.intent.action.APP_PERM_EDITOR").putExtra("extra_pkgname", packageName),
                comp("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity")
                    .putExtra("package_name", packageName)
                    .putExtra("package_label", "YZUA"),
            )
            DeviceRom.ColorOs -> listOf(
                comp("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
                comp("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
                comp("com.oplus.safecenter", "com.oplus.safecenter.permission.startup.StartupAppListActivity"),
                comp("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"),
            )
            DeviceRom.OriginOs -> listOf(
                comp("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
                comp("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"),
                comp("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
                comp("com.vivo.abe", "com.vivo.applicationbehaviorengine.ui.ExcessivePowerManagerActivity"),
            )
            DeviceRom.HarmonyOs -> listOf(
                comp("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
                comp("com.huawei.systemmanager", "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"),
                comp("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"),
            )
            DeviceRom.MagicOs -> listOf(
                comp("com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
                comp("com.hihonor.systemmanager", "com.hihonor.systemmanager.appcontrol.activity.StartupAppControlActivity"),
                comp("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            )
            DeviceRom.StandardAndroid -> emptyList()
        }

        val appDetails = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", packageName, null),
        )
        return romIntents + appDetails
    }
}
