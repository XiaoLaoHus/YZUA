package cn.yzu.timetable.weather

import java.util.Locale

/** 天气视觉分类，用于柔色点缀与出行建议映射。 */
enum class WeatherVisualKind {
    Sunny,
    PartlyCloudy,
    Overcast,
    Rain,
    Storm,
    Snow,
    FogHaze,
    Windy,
}

/** 20 种精细天气图标类型，对应自定义矢量天气图标套件。 */
enum class WeatherIconType {
    Sunny,
    Cloudy,
    Overcast,
    Fog,
    LightRain,
    ModerateRain,
    HeavyRain,
    Lightning,
    Thundershower,
    ThundershowerHail,
    Sleet,
    LightSnow,
    ModerateSnow,
    HeavySnow,
    FreezingRain,
    Sandstorm,
    Hail,
    Haze,
    Wind,
    Unknown,
}

/** 扬州大学实时天气快照，支持 Gson 本地缓存序列化。 */
data class CurrentWeather(
    val locationName: String = QWeatherClient.LOCATION_NAME,
    val conditionText: String,
    val conditionCode: String = "",
    val temperatureC: Int,
    val feelsLikeC: Int? = null,
    val humidityPercent: Int? = null,
    val windSpeedMs: Double? = null,
    val windDirection: String? = null,
    val validTime: String? = null,
    val fetchedAtMillis: Long = 0L,
) {
    val visualKind: WeatherVisualKind
        get() = WeatherAdvisor.classify(conditionCode, conditionText, windSpeedMs)

    val iconType: WeatherIconType
        get() = WeatherAdvisor.resolveIcon(conditionCode, conditionText, windSpeedMs)

    val advice: String
        get() = WeatherAdvisor.advise(this)
}

/** 根据和风天气代码、中文天气现象、温度、湿度与风速生成视觉分类、精细图标与校园出行建议。 */
object WeatherAdvisor {
    fun resolveIcon(
        conditionCode: String,
        conditionText: String,
        windSpeedMs: Double? = null,
    ): WeatherIconType {
        val text = conditionText.trim()
        val lower = text.lowercase(Locale.ROOT)
        val code = conditionCode.trim().toIntOrNull()

        // 优先匹配精确的和风天气状态码（兼容 v1 与 v7 完整码表）
        if (code != null) {
            when (code) {
                100, 150 -> return if (text.contains("风")) WeatherIconType.Wind else WeatherIconType.Sunny
                101, 102, 103, 151, 152, 153 -> return WeatherIconType.Cloudy
                104 -> return WeatherIconType.Overcast
                300, 305, 309, 350, 399 -> return WeatherIconType.LightRain
                306, 314, 315 -> return WeatherIconType.ModerateRain
                301, 307, 308, 310, 311, 312, 316, 317, 318, 351 -> return WeatherIconType.HeavyRain
                302, 303 -> return WeatherIconType.Thundershower
                304 -> return WeatherIconType.ThundershowerHail
                313 -> return WeatherIconType.FreezingRain
                400, 407, 457, 499 -> return WeatherIconType.LightSnow
                401, 408 -> return WeatherIconType.ModerateSnow
                402, 403, 409, 410 -> return WeatherIconType.HeavySnow
                404, 405, 406, 456 -> return WeatherIconType.Sleet
                500, 501, 509, 510, 514, 515 -> return WeatherIconType.Fog
                502, 511, 512, 513 -> return WeatherIconType.Haze
                503, 504, 507, 508 -> return WeatherIconType.Sandstorm
                in 2000..2399 -> return WeatherIconType.Wind
                999 -> return WeatherIconType.Unknown
            }
        }

        // 其次按天气现象中英文关键词由具体到宽泛匹配
        return when {
            (text.contains("雷") && text.contains("雹")) || (lower.contains("thunder") && lower.contains("hail")) ->
                WeatherIconType.ThundershowerHail
            text.contains("雹") || lower.contains("hail") -> WeatherIconType.Hail
            (text.contains("雷") && text.contains("雨")) || lower.contains("thunderstorm") || lower.contains("thundershower") ->
                WeatherIconType.Thundershower
            text.contains("雷") || text.contains("闪电") || lower.contains("lightning") || lower.contains("thunder") ->
                WeatherIconType.Lightning
            text.contains("冻雨") || lower.contains("freezing rain") -> WeatherIconType.FreezingRain
            text.contains("雨夹雪") || text.contains("雨雪") || lower.contains("sleet") -> WeatherIconType.Sleet
            text.contains("暴雪") || text.contains("大雪") || lower.contains("heavy snow") || lower.contains("blizzard") ->
                WeatherIconType.HeavySnow
            text.contains("中雪") || lower.contains("moderate snow") -> WeatherIconType.ModerateSnow
            text.contains("雪") || lower.contains("snow") -> WeatherIconType.LightSnow
            text.contains("暴雨") || text.contains("大雨") || text.contains("强阵雨") || text.contains("极端降雨") ||
                lower.contains("heavy rain") || lower.contains("storm rain") -> WeatherIconType.HeavyRain
            text.contains("中雨") || lower.contains("moderate rain") -> WeatherIconType.ModerateRain
            text.contains("雨") || lower.contains("rain") || lower.contains("drizzle") || lower.contains("shower") ->
                WeatherIconType.LightRain
            text.contains("沙") || text.contains("尘") || lower.contains("sand") || lower.contains("dust") ->
                WeatherIconType.Sandstorm
            text.contains("霾") || lower.contains("haze") -> WeatherIconType.Haze
            text.contains("雾") || lower.contains("fog") || lower.contains("mist") -> WeatherIconType.Fog
            text.contains("风") || lower.contains("wind") || lower.contains("gale") -> WeatherIconType.Wind
            text.contains("多云") || text.contains("少云") || text.contains("云") || lower.contains("cloud") ->
                WeatherIconType.Cloudy
            text.contains("阴") || lower.contains("overcast") -> WeatherIconType.Overcast
            text.contains("晴") || lower.contains("sunny") || lower.contains("clear") -> WeatherIconType.Sunny
            windSpeedMs != null && windSpeedMs >= 8.0 -> WeatherIconType.Wind
            else -> WeatherIconType.Unknown
        }
    }

    fun classify(
        conditionCode: String,
        conditionText: String,
        windSpeedMs: Double? = null,
    ): WeatherVisualKind {
        val text = conditionText.trim()
        val lower = text.lowercase(Locale.ROOT)
        val code = conditionCode.trim().toIntOrNull()

        if (text.contains("雷") || text.contains("冰雹") || lower.contains("thunder") || lower.contains("storm")) {
            return WeatherVisualKind.Storm
        }

        if (code != null) {
            when (code) {
                302, 303, 304 -> return WeatherVisualKind.Storm
                in 400..499 -> return WeatherVisualKind.Snow
                in 300..399 -> return WeatherVisualKind.Rain
                in 500..515 -> return WeatherVisualKind.FogHaze
                in 2000..2399 -> return WeatherVisualKind.Windy
                100, 150 -> return if (text.contains("风")) WeatherVisualKind.Windy else WeatherVisualKind.Sunny
                101, 102, 103, 151, 152, 153 -> return WeatherVisualKind.PartlyCloudy
                104 -> return WeatherVisualKind.Overcast
            }
        }

        return when {
            text.contains("雪") || lower.contains("snow") || lower.contains("sleet") -> WeatherVisualKind.Snow
            text.contains("雨") || lower.contains("rain") || lower.contains("drizzle") || lower.contains("shower") ->
                WeatherVisualKind.Rain
            text.contains("雾") || text.contains("霾") || text.contains("沙") || text.contains("尘") ||
                lower.contains("fog") || lower.contains("haze") || lower.contains("mist") || lower.contains("dust") ->
                WeatherVisualKind.FogHaze
            text.contains("风") || lower.contains("wind") || lower.contains("gale") -> WeatherVisualKind.Windy
            text.contains("云") || lower.contains("cloud") -> WeatherVisualKind.PartlyCloudy
            text.contains("阴") || lower.contains("overcast") -> WeatherVisualKind.Overcast
            text.contains("晴") || lower.contains("sunny") || lower.contains("clear") -> WeatherVisualKind.Sunny
            windSpeedMs != null && windSpeedMs >= 8.0 -> WeatherVisualKind.Windy
            else -> WeatherVisualKind.PartlyCloudy
        }
    }

    fun advise(weather: CurrentWeather): String {
        val kind = weather.visualKind
        val temp = weather.temperatureC
        val humidity = weather.humidityPercent
        val wind = weather.windSpeedMs
        return when {
            kind == WeatherVisualKind.Storm -> "雷雨天气，尽量减少外出并注意防雷带伞"
            kind == WeatherVisualKind.Snow -> "雨雪天气路滑，出门注意保暖防滑"
            kind == WeatherVisualKind.Rain -> "下雨天出门上课记得带伞，注意路面湿滑"
            kind == WeatherVisualKind.FogHaze -> "空气能见度偏低，户外活动建议佩戴口罩"
            kind == WeatherVisualKind.Windy || (wind != null && wind >= 8.0) || weather.conditionText.contains("风") ->
                "风力较大，出行注意防风保暖"
            temp >= 32 -> "气温较高，外出注意防晒并及时补水"
            temp <= 5 -> "气温偏低，早晚课记得多添衣物保暖"
            temp in 6..12 -> "体感偏凉，出门可备一件外套"
            humidity != null && humidity <= 30 -> "空气较干燥，注意多喝水保湿"
            humidity != null && humidity >= 85 -> "空气湿度偏高，注意室内通风防潮"
            kind == WeatherVisualKind.Sunny -> "天气晴朗舒适，祝今天上课好心情"
            kind == WeatherVisualKind.PartlyCloudy -> "天气舒适宜人，祝今天上课好心情"
            else -> "天空偏阴但气温适宜，祝今天上课好心情"
        }
    }
}
