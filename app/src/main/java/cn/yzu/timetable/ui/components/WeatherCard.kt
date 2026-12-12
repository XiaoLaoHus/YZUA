package cn.yzu.timetable.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.TipsAndUpdates
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.yzu.timetable.R
import cn.yzu.timetable.ui.theme.LocalGlass
import cn.yzu.timetable.ui.theme.TabularNumbers
import cn.yzu.timetable.weather.CurrentWeather
import cn.yzu.timetable.weather.QWeatherClient
import cn.yzu.timetable.weather.WeatherIconType
import cn.yzu.timetable.weather.WeatherVisualKind
import kotlinx.coroutines.launch

/**
 * 「今日」页面紧凑液态玻璃实时天气条目。
 * 每次重启软件自动拉取最新天气；展示 20 套精细天气图标、温湿度、出行建议与获取时间。
 */
@Composable
fun TodayWeatherStrip(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val configured = remember { QWeatherClient.isConfigured() }
    var weather by remember { mutableStateOf<CurrentWeather?>(null) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    suspend fun performLoad(forceRefresh: Boolean) {
        if (loading) return
        loading = true
        failed = false
        try {
            when (val result = QWeatherClient.loadWeather(context, forceRefresh = forceRefresh)) {
                is QWeatherClient.LoadResult.Success -> {
                    weather = result.weather
                    failed = false
                }
                is QWeatherClient.LoadResult.Unconfigured -> {
                    weather = result.cached
                    failed = false
                }
                is QWeatherClient.LoadResult.Failed -> {
                    weather = result.cached
                    failed = result.cached == null
                }
            }
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        val cached = QWeatherClient.readCached(context)
        if (cached != null) weather = cached
        if (configured && (cached == null || !QWeatherClient.hasFetchedInSession() || !QWeatherClient.isCacheFresh(cached))) {
            performLoad(forceRefresh = false)
        }
    }

    val retryOnError: () -> Unit = {
        if (configured && !loading) {
            scope.launch { performLoad(forceRefresh = true) }
        }
    }

    val current = weather
    when {
        !configured && current == null -> WeatherUnconfiguredStrip(modifier)
        current != null -> WeatherDataStrip(
            weather = current,
            modifier = modifier,
        )
        failed -> WeatherErrorStrip(onRetry = retryOnError, modifier = modifier)
        else -> WeatherLoadingStrip(modifier)
    }
}

@Composable
private fun WeatherDataStrip(
    weather: CurrentWeather,
    modifier: Modifier = Modifier,
) {
    val glass = LocalGlass.current
    val kind = weather.visualKind
    val accent = weatherAccent(kind, glass.dark)
    GlassCard(
        modifier = modifier.fillMaxWidth().heightIn(min = 74.dp),
        shape = RoundedCornerShape(20.dp),
        tint = accent.copy(alpha = if (glass.dark) 0.11f else 0.06f),
        contentPadding = PaddingValues(horizontal = 13.dp, vertical = 9.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(accent.copy(alpha = if (glass.dark) 0.22f else 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(weatherIconRes(weather.iconType)),
                    contentDescription = weather.conditionText,
                    tint = accent,
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = "${weather.temperatureC}°",
                style = MaterialTheme.typography.headlineSmall.merge(TabularNumbers),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "${weather.locationName} · ${weather.conditionText}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    weather.humidityPercent?.let { humidity ->
                        InfoChip("湿度 $humidity%", color = accent)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.TipsAndUpdates,
                        contentDescription = null,
                        tint = accent.copy(alpha = 0.85f),
                        modifier = Modifier.size(12.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = weather.advice,
                        style = MaterialTheme.typography.labelSmall,
                        color = glass.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        val fetchedText = remember(weather.fetchedAtMillis, weather.validTime) {
            QWeatherClient.formatFetchedTime(weather)
        }
        Spacer(Modifier.height(5.dp))
        Text(
            text = if (fetchedText != null) "获取于 $fetchedText · 重启软件更新天气" else "重启软件更新天气",
            style = MaterialTheme.typography.labelSmall.merge(TabularNumbers),
            fontSize = 10.sp,
            color = glass.textFaint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun WeatherUnconfiguredStrip(modifier: Modifier = Modifier) {
    val glass = LocalGlass.current
    val primary = MaterialTheme.colorScheme.primary
    GlassCard(
        modifier = modifier.fillMaxWidth().heightIn(min = 74.dp),
        shape = RoundedCornerShape(20.dp),
        contentPadding = PaddingValues(horizontal = 13.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_weather_cloudy),
                    contentDescription = null,
                    tint = primary,
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "扬州大学天气",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "待配置和风天气凭据（Host / kid / sub / iss）",
                    style = MaterialTheme.typography.labelSmall,
                    color = glass.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun WeatherLoadingStrip(modifier: Modifier = Modifier) {
    val glass = LocalGlass.current
    val primary = MaterialTheme.colorScheme.primary
    GlassCard(
        modifier = modifier.fillMaxWidth().heightIn(min = 74.dp),
        shape = RoundedCornerShape(20.dp),
        contentPadding = PaddingValues(horizontal = 13.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_weather_cloudy),
                    contentDescription = null,
                    tint = primary,
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "扬州大学实时天气",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "正在获取实时天气与出行建议…",
                    style = MaterialTheme.typography.labelSmall,
                    color = glass.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                strokeCap = StrokeCap.Round,
                color = primary,
            )
        }
    }
}

@Composable
private fun WeatherErrorStrip(
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val glass = LocalGlass.current
    GlassCard(
        modifier = modifier.fillMaxWidth().heightIn(min = 74.dp),
        shape = RoundedCornerShape(20.dp),
        onClick = onRetry,
        contentPadding = PaddingValues(horizontal = 13.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(glass.textMuted.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_weather_unknown),
                    contentDescription = null,
                    tint = glass.textMuted,
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "扬州大学天气暂不可用",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "轻触重试获取实时天气",
                    style = MaterialTheme.typography.labelSmall,
                    color = glass.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@DrawableRes
private fun weatherIconRes(type: WeatherIconType): Int = when (type) {
    WeatherIconType.Sunny -> R.drawable.ic_weather_sunny
    WeatherIconType.Cloudy -> R.drawable.ic_weather_cloudy
    WeatherIconType.Overcast -> R.drawable.ic_weather_overcast
    WeatherIconType.Fog -> R.drawable.ic_weather_fog
    WeatherIconType.LightRain -> R.drawable.ic_weather_light_rain
    WeatherIconType.ModerateRain -> R.drawable.ic_weather_moderate_rain
    WeatherIconType.HeavyRain -> R.drawable.ic_weather_heavy_rain
    WeatherIconType.Lightning -> R.drawable.ic_weather_lightning
    WeatherIconType.Thundershower -> R.drawable.ic_weather_thundershower
    WeatherIconType.ThundershowerHail -> R.drawable.ic_weather_thundershower_hail
    WeatherIconType.Sleet -> R.drawable.ic_weather_sleet
    WeatherIconType.LightSnow -> R.drawable.ic_weather_light_snow
    WeatherIconType.ModerateSnow -> R.drawable.ic_weather_moderate_snow
    WeatherIconType.HeavySnow -> R.drawable.ic_weather_heavy_snow
    WeatherIconType.FreezingRain -> R.drawable.ic_weather_freezing_rain
    WeatherIconType.Sandstorm -> R.drawable.ic_weather_sandstorm
    WeatherIconType.Hail -> R.drawable.ic_weather_hail
    WeatherIconType.Haze -> R.drawable.ic_weather_haze
    WeatherIconType.Wind -> R.drawable.ic_weather_wind
    WeatherIconType.Unknown -> R.drawable.ic_weather_unknown
}

private fun weatherAccent(kind: WeatherVisualKind, dark: Boolean): Color = when (kind) {
    WeatherVisualKind.Sunny -> if (dark) Color(0xFFFFC25C) else Color(0xFFD97706)
    WeatherVisualKind.PartlyCloudy -> if (dark) Color(0xFF6BB1FF) else Color(0xFF0A6CFF)
    WeatherVisualKind.Overcast -> if (dark) Color(0xFF9EB0C7) else Color(0xFF5A6B82)
    WeatherVisualKind.Rain -> if (dark) Color(0xFF56CCF2) else Color(0xFF0284C7)
    WeatherVisualKind.Storm -> if (dark) Color(0xFFA9A6FF) else Color(0xFF5E5CE6)
    WeatherVisualKind.Snow -> if (dark) Color(0xFF67E8F9) else Color(0xFF0891B2)
    WeatherVisualKind.FogHaze -> if (dark) Color(0xFFB8B2AB) else Color(0xFF78716C)
    WeatherVisualKind.Windy -> if (dark) Color(0xFF5EEAD4) else Color(0xFF0D9488)
}
