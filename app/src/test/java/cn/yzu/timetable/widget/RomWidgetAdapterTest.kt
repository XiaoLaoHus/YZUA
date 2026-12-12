package cn.yzu.timetable.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RomWidgetAdapterTest {

    @Test fun detectsHyperOsAndMiuiByPropsAndBrands() {
        assertEquals(
            DeviceRom.HyperOsMiui,
            RomWidgetAdapter.detectRom(
                manufacturer = "Xiaomi",
                brand = "Xiaomi",
                display = "OS2.0.100.0",
                props = mapOf("ro.mi.os.version.name" to "OS2.0"),
            ),
        )
        assertEquals(
            DeviceRom.HyperOsMiui,
            RomWidgetAdapter.detectRom(
                manufacturer = "Xiaomi",
                brand = "Redmi",
                display = "TKQ1.221114.001",
                props = mapOf("ro.miui.ui.version.name" to "V140"),
            ),
        )
        assertEquals(
            DeviceRom.HyperOsMiui,
            RomWidgetAdapter.detectRom(manufacturer = "Xiaomi", brand = "Redmi", display = ""),
        )
        assertEquals(
            DeviceRom.HyperOsMiui,
            RomWidgetAdapter.detectRom(manufacturer = "Xiaomi", brand = "POCO", display = ""),
        )
    }

    @Test fun detectsColorOsForOppoOnePlusAndRealme() {
        assertEquals(
            DeviceRom.ColorOs,
            RomWidgetAdapter.detectRom(
                manufacturer = "OPPO",
                brand = "OPPO",
                display = "PKB110_15.0.0",
                props = mapOf("ro.build.version.oplusrom" to "V15.0.0"),
            ),
        )
        assertEquals(
            DeviceRom.ColorOs,
            RomWidgetAdapter.detectRom(
                manufacturer = "OnePlus",
                brand = "OnePlus",
                display = "PJZ110_15.0.0",
                props = mapOf("ro.build.version.opporom" to "V15.0"),
            ),
        )
        assertEquals(
            DeviceRom.ColorOs,
            RomWidgetAdapter.detectRom(manufacturer = "realme", brand = "realme", display = ""),
        )
    }

    @Test fun detectsOriginOsForVivoAndIqoo() {
        assertEquals(
            DeviceRom.OriginOs,
            RomWidgetAdapter.detectRom(
                manufacturer = "vivo",
                brand = "vivo",
                display = "PD2405_A_15.0",
                props = mapOf("ro.vivo.os.version" to "15.0"),
            ),
        )
        assertEquals(
            DeviceRom.OriginOs,
            RomWidgetAdapter.detectRom(manufacturer = "vivo", brand = "iQOO", display = ""),
        )
        assertEquals(
            DeviceRom.OriginOs,
            RomWidgetAdapter.detectRom(
                manufacturer = "iQOO",
                brand = "iQOO",
                display = "OriginOS 5",
                props = mapOf("ro.vivo.os.build.display.id" to "OriginOS 5"),
            ),
        )
    }

    @Test fun detectsHarmonyOsEmuiAndZhuoYiTong() {
        assertEquals(
            DeviceRom.HarmonyOs,
            RomWidgetAdapter.detectRom(
                manufacturer = "HUAWEI",
                brand = "HUAWEI",
                display = "ALN-AL00 4.2.0.150",
                props = mapOf("hw_sc.build.platform.version" to "4.2.0"),
            ),
        )
        assertEquals(
            DeviceRom.HarmonyOs,
            RomWidgetAdapter.detectRom(
                manufacturer = "HUAWEI",
                brand = "HUAWEI",
                display = "NOH-AN00 11.0.0",
                props = mapOf("ro.build.version.emui" to "EmotionUI_11.0.0"),
            ),
        )
        assertEquals(
            DeviceRom.HarmonyOs,
            RomWidgetAdapter.detectRom(
                manufacturer = "HUAWEI",
                brand = "HUAWEI",
                display = "HarmonyOS NEXT 卓易通",
            ),
        )
        assertEquals(
            DeviceRom.HarmonyOs,
            RomWidgetAdapter.detectRom(
                manufacturer = "ZhuoYiTong",
                brand = "DroiTong",
                display = "14.0",
            ),
        )
        // 老款荣耀升级 HarmonyOS 时，系统属性优先于品牌回退
        assertEquals(
            DeviceRom.HarmonyOs,
            RomWidgetAdapter.detectRom(
                manufacturer = "HUAWEI",
                brand = "HONOR",
                display = "OXF-AN00 4.0.0",
                props = mapOf("hw_sc.build.platform.version" to "4.0.0"),
            ),
        )
    }

    @Test fun detectsMagicOsAndPrioritizesMagicPropOverLegacyEmui() {
        assertEquals(
            DeviceRom.MagicOs,
            RomWidgetAdapter.detectRom(
                manufacturer = "HONOR",
                brand = "HONOR",
                display = "BVL-AN16 9.0.0",
                props = mapOf("ro.build.version.magic" to "9.0.0"),
            ),
        )
        assertEquals(
            DeviceRom.MagicOs,
            RomWidgetAdapter.detectRom(
                manufacturer = "HONOR",
                brand = "HONOR",
                display = "PGT-AN10",
                props = mapOf(
                    "ro.build.version.magic" to "8.0.0",
                    "ro.build.version.emui" to "EmotionUI_14.0",
                ),
            ),
        )
        assertEquals(
            DeviceRom.MagicOs,
            RomWidgetAdapter.detectRom(manufacturer = "HONOR", brand = "HONOR", display = ""),
        )
    }

    @Test fun fallsBackToStandardAndroidForPixelSamsungAndBlankProps() {
        assertEquals(
            DeviceRom.StandardAndroid,
            RomWidgetAdapter.detectRom(
                manufacturer = "Google",
                brand = "google",
                display = "AP2A.240905.003",
                props = mapOf(
                    "ro.miui.ui.version.name" to "   ",
                    "ro.build.version.oplusrom" to "",
                ),
            ),
        )
        assertEquals(
            DeviceRom.StandardAndroid,
            RomWidgetAdapter.detectRom(
                manufacturer = "samsung",
                brand = "samsung",
                display = "UP1A.231005.007.S9280ZCU2AXG1",
            ),
        )
        assertEquals(
            DeviceRom.StandardAndroid,
            RomWidgetAdapter.detectRom(manufacturer = "", brand = "", display = ""),
        )
    }

    @Test fun everyRomProfileHasCompleteNonBlankGuidance() {
        assertEquals(DeviceRom.entries.size, RomWidgetAdapter.allProfiles.size)
        assertEquals(DeviceRom.entries.toSet(), RomWidgetAdapter.allProfiles.map { it.rom }.toSet())

        for (rom in DeviceRom.entries) {
            val profile = RomWidgetAdapter.profileFor(rom)
            assertEquals(rom, profile.rom)
            assertTrue("displayName blank for $rom", profile.displayName.isNotBlank())
            assertTrue("shortLabel blank for $rom", profile.shortLabel.isNotBlank())
            assertTrue("widgetTerm blank for $rom", profile.widgetTerm.isNotBlank())
            assertTrue("steps empty for $rom", profile.steps.isNotEmpty())
            assertTrue("step blank for $rom", profile.steps.all { it.isNotBlank() })
            assertTrue("refreshTip blank for $rom", profile.refreshTip.isNotBlank())
        }
    }

    @Test fun currentProfileSafelyFallsBackOnJvmWithoutSystemProperties() {
        val profile = RomWidgetAdapter.currentProfile()
        assertTrue(profile.displayName.isNotBlank())
        assertTrue(profile.steps.isNotEmpty())
    }

    @Test fun resolvesDynamicLayoutPlansAndBroadcastDebounce() {
        // 4×2 默认紧凑展示 2 条，拖高后展示 3 条
        assertEquals(2, UpcomingClassesWidgetProvider.resolveLayoutPlan(WidgetSize.Large4x2, 0, 0).maxRows)
        assertEquals(2, UpcomingClassesWidgetProvider.resolveLayoutPlan(WidgetSize.Large4x2, 150, 185).maxRows)
        assertEquals(3, UpcomingClassesWidgetProvider.resolveLayoutPlan(WidgetSize.Large4x2, 215, 260).maxRows)
        assertEquals(3, UpcomingClassesWidgetProvider.resolveLayoutPlan(WidgetSize.Large4x2, 180, 240).maxRows)

        // 2×2 默认展示 1 卡 + 底部预告，拖高后展示 2 卡 + 底部预告，极紧凑隐藏底栏防裁切
        val compactSquare = UpcomingClassesWidgetProvider.resolveLayoutPlan(WidgetSize.Square2x2, 92, 96)
        assertEquals(1, compactSquare.maxRows)
        assertFalse(compactSquare.showSecondSquareCard)
        assertFalse(compactSquare.showSquareFooter)

        val defaultSquare = UpcomingClassesWidgetProvider.resolveLayoutPlan(WidgetSize.Square2x2, 140, 175)
        assertEquals(2, defaultSquare.maxRows)
        assertFalse(defaultSquare.showSecondSquareCard)
        assertTrue(defaultSquare.showSquareFooter)

        val tallSquare = UpcomingClassesWidgetProvider.resolveLayoutPlan(WidgetSize.Square2x2, 210, 255)
        assertEquals(3, tallSquare.maxRows)
        assertTrue(tallSquare.showSecondSquareCard)
        assertTrue(tallSquare.showSquareFooter)

        // 2 秒轻量防抖
        UpcomingClassesWidgetProvider.resetDebounceForTest()
        assertTrue(UpcomingClassesWidgetProvider.shouldRunDebouncedRefresh(10_000L))
        assertFalse(UpcomingClassesWidgetProvider.shouldRunDebouncedRefresh(10_500L))
        assertFalse(UpcomingClassesWidgetProvider.shouldRunDebouncedRefresh(11_999L))
        assertTrue(UpcomingClassesWidgetProvider.shouldRunDebouncedRefresh(12_000L))
        UpcomingClassesWidgetProvider.resetDebounceForTest()
    }
}
