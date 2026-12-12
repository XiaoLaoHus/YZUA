package cn.yzu.timetable.weather

import android.content.Context
import cn.yzu.timetable.BuildConfig
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * 和风天气实时天气客户端（扬州大学固定坐标，JWT Ed25519 认证 + SharedPreferences 20 分钟缓存）。
 */
object QWeatherClient {
    const val LOCATION_NAME = "扬州大学"
    const val LATITUDE = "32.33"
    const val LONGITUDE = "119.40"

    const val CACHE_PREFS_NAME = "yzua_weather_cache_v1"
    const val CACHE_TTL_MS = 20 * 60_000L
    private const val CACHE_KEY_CURRENT = "current_weather_json"

    private val SCHEME_PREFIX_REGEX = Regex("^https?://", RegexOption.IGNORE_CASE)
    private val FETCH_TIME_FORMATTER = DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.SIMPLIFIED_CHINESE)
    private val gson = Gson()

    /** 本次应用进程内是否已成功向和风天气拉取过最新数据（重启软件后自动重新拉取一次）。 */
    @Volatile
    private var sessionFetched = false

    // OkHttp 默认自动添加 Accept-Encoding: gzip 并透明解压，无需手动覆盖该请求头。
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    data class Config(
        val host: String,
        val kid: String,
        val sub: String,
        val iss: String = "",
        val privateKeyPem: String,
    ) {
        val cleanHost: String get() = cleanHost(host)

        val isConfigured: Boolean
            get() = cleanHost.isNotBlank() &&
                kid.isNotBlank() &&
                sub.isNotBlank() &&
                privateKeyPem.isNotBlank()
    }

    sealed interface LoadResult {
        data class Success(val weather: CurrentWeather, val fromCache: Boolean) : LoadResult
        data class Unconfigured(val cached: CurrentWeather? = null) : LoadResult
        data class Failed(val reason: String, val cached: CurrentWeather?) : LoadResult
    }

    fun defaultConfig(): Config = Config(
        host = BuildConfig.QWEATHER_HOST,
        kid = BuildConfig.QWEATHER_KID,
        sub = BuildConfig.QWEATHER_SUB,
        iss = BuildConfig.QWEATHER_ISS,
        privateKeyPem = BuildConfig.QWEATHER_PRIVATE_KEY,
    )

    fun isConfigured(config: Config = defaultConfig()): Boolean = config.isConfigured

    fun cleanHost(rawHost: String): String =
        rawHost.trim().replace(SCHEME_PREFIX_REGEX, "").trimEnd('/')

    fun buildCurrentWeatherUrl(
        host: String,
        latitude: String = LATITUDE,
        longitude: String = LONGITUDE,
        scheme: String = "https",
    ): String {
        val cleaned = cleanHost(host)
        require(cleaned.isNotBlank()) { "和风天气 Host 不能为空" }
        return "$scheme://$cleaned/weather/v1/current/$latitude/$longitude?lang=zh"
    }

    suspend fun fetchCurrentWeather(
        config: Config = defaultConfig(),
        latitude: String = LATITUDE,
        longitude: String = LONGITUDE,
        scheme: String = "https",
        nowEpochSec: Long = System.currentTimeMillis() / 1000L,
        fetchedAtMillis: Long = System.currentTimeMillis(),
        client: OkHttpClient = httpClient,
    ): CurrentWeather = withContext(Dispatchers.IO) {
        require(config.isConfigured) { "和风天气凭据尚未配置" }
        val jwt = Ed25519Signer.buildQWeatherJwt(
            kid = config.kid,
            sub = config.sub,
            privateKeyPem = config.privateKeyPem,
            iss = config.iss,
            nowEpochSec = nowEpochSec,
        )
        val url = buildCurrentWeatherUrl(
            host = config.host,
            latitude = latitude,
            longitude = longitude,
            scheme = scheme,
        )
        val request = Request.Builder()
            .url(url)
            .get()
            .header("Authorization", "Bearer $jwt")
            .header("Accept", "application/json")
            .build()

        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("和风天气接口返回 HTTP ${response.code}")
            }
            if (body.isBlank()) {
                throw IOException("和风天气接口返回空响应")
            }
            parseResponse(body, fetchedAtMillis = fetchedAtMillis)
        }
    }

    /**
     * 解析和风天气实时天气 JSON：
     * - 优先解析 Weather API v1 结构（condition / temperature / feelsLike / relativeHumidity 或 humidity / wind / validTime）；
     * - 兼容旧版 now 结构（now.text / now.icon / now.temp / now.humidity / now.feelsLike）。
     */
    fun parseResponse(
        json: String,
        fetchedAtMillis: Long = System.currentTimeMillis(),
    ): CurrentWeather {
        val rootElement = try {
            JsonParser.parseString(json)
        } catch (error: Exception) {
            throw IllegalArgumentException("和风天气响应 JSON 解析失败", error)
        }
        if (!rootElement.isJsonObject) {
            throw IllegalArgumentException("和风天气响应不是有效的 JSON 对象")
        }
        val root = rootElement.asJsonObject
        root.optObject("error")?.let { errorObj ->
            val title = errorObj.optString("title") ?: errorObj.optString("detail") ?: "接口返回错误"
            throw IllegalArgumentException("和风天气接口错误：$title")
        }

        val v1 = root.optObject("current") ?: root
        if (v1.optObject("condition") != null || v1.hasNonNull("temperature") || v1.hasNonNull("temp")) {
            return parseV1(v1, root, fetchedAtMillis)
        }

        val now = root.optObject("now")
        if (now != null) {
            val code = root.optString("code")
            if (!code.isNullOrBlank() && code != "200") {
                throw IllegalArgumentException("和风天气返回错误码：$code")
            }
            return parseLegacyNow(now, root, fetchedAtMillis)
        }

        throw IllegalArgumentException("无法识别的和风天气响应结构")
    }

    fun readCached(context: Context): CurrentWeather? {
        val raw = context.applicationContext
            .getSharedPreferences(CACHE_PREFS_NAME, Context.MODE_PRIVATE)
            .getString(CACHE_KEY_CURRENT, null)
            ?.takeIf { it.isNotBlank() }
            ?: return null
        return runCatching {
            gson.fromJson(raw, CurrentWeather::class.java)?.takeIf {
                it.locationName.isNotBlank() && it.conditionText.isNotBlank()
            }
        }.getOrNull()
    }

    fun writeCache(context: Context, weather: CurrentWeather) {
        context.applicationContext
            .getSharedPreferences(CACHE_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(CACHE_KEY_CURRENT, gson.toJson(weather))
            .apply()
    }

    fun isCacheFresh(
        weather: CurrentWeather,
        nowMillis: Long = System.currentTimeMillis(),
    ): Boolean {
        val age = nowMillis - weather.fetchedAtMillis
        return age in 0L until CACHE_TTL_MS
    }

    fun hasFetchedInSession(): Boolean = sessionFetched

    /** 格式化天气获取时间（优先使用本机成功请求时间，回退解析接口返回的 validTime）。 */
    fun formatFetchedTime(
        weather: CurrentWeather,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String? {
        if (weather.fetchedAtMillis > 0L) {
            return Instant.ofEpochMilli(weather.fetchedAtMillis).atZone(zone).format(FETCH_TIME_FORMATTER)
        }
        val raw = weather.validTime?.takeIf { it.isNotBlank() } ?: return null
        return runCatching {
            OffsetDateTime.parse(raw).atZoneSameInstant(zone).format(FETCH_TIME_FORMATTER)
        }.getOrNull()
    }

    /**
     * 读取缓存并按需拉取最新天气：
     * - 未配置凭据时直接返回 [LoadResult.Unconfigured]；
     * - 同一次应用打开内且 20 分钟内非强制刷新时复用缓存，重启软件后必定重新请求一次；
     * - 断网或请求失败时保留既有缓存不清空。
     */
    suspend fun loadWeather(
        context: Context,
        forceRefresh: Boolean = false,
        config: Config = defaultConfig(),
    ): LoadResult {
        val cached = readCached(context)
        if (!config.isConfigured) {
            return LoadResult.Unconfigured(cached)
        }
        if (!forceRefresh && sessionFetched && cached != null && isCacheFresh(cached)) {
            return LoadResult.Success(cached, fromCache = true)
        }
        return try {
            val fresh = fetchCurrentWeather(config = config)
            sessionFetched = true
            writeCache(context, fresh)
            LoadResult.Success(fresh, fromCache = false)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            LoadResult.Failed(error.message ?: "天气服务暂不可用", cached)
        }
    }

    private fun parseV1(
        v1: JsonObject,
        root: JsonObject,
        fetchedAtMillis: Long,
    ): CurrentWeather {
        val condition = v1.optObject("condition")
        val conditionText = condition?.optString("text")?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("和风天气 v1 响应缺少 condition.text")
        val conditionCode = condition.optString("code").orEmpty()
        val tempValue = v1.optValueDouble("temperature")
            ?: v1.optValueDouble("temp")
            ?: throw IllegalArgumentException("和风天气 v1 响应缺少 temperature.value")
        val feelsLikeValue = v1.optValueDouble("feelsLike")
        val humidityRaw = v1.optValueDouble("relativeHumidity") ?: v1.optValueDouble("humidity")
        val humidityPercent = humidityRaw?.let(::normalizeHumidityPercent)

        val wind = v1.optObject("wind")
        val windSpeedObj = wind?.optObject("speed")
        val windSpeedRaw = wind?.optValueDouble("speed")
        val windSpeedUnit = windSpeedObj?.optString("unit")?.lowercase(Locale.ROOT)
        val windSpeedMs = windSpeedRaw?.let { speed ->
            if (windSpeedUnit == "km/h" || windSpeedUnit == "kph") speed / 3.6 else speed
        }
        val windDirObj = wind?.optObject("direction")
        val windDirection = windDirObj?.optString("text")?.takeIf { it.isNotBlank() }
            ?: windDirObj?.optString("compass")?.takeIf { it.isNotBlank() }
            ?: wind?.optString("direction")?.takeIf { it.isNotBlank() }
        val validTime = v1.optString("validTime")
            ?: v1.optString("obsTime")
            ?: root.optString("validTime")
            ?: root.optString("obsTime")
            ?: root.optString("updateTime")

        return CurrentWeather(
            locationName = LOCATION_NAME,
            conditionText = conditionText,
            conditionCode = conditionCode,
            temperatureC = tempValue.roundToInt(),
            feelsLikeC = feelsLikeValue?.roundToInt(),
            humidityPercent = humidityPercent,
            windSpeedMs = windSpeedMs,
            windDirection = windDirection,
            validTime = validTime,
            fetchedAtMillis = fetchedAtMillis,
        )
    }

    private fun parseLegacyNow(
        now: JsonObject,
        root: JsonObject,
        fetchedAtMillis: Long,
    ): CurrentWeather {
        val conditionText = now.optString("text")?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("和风天气 now 响应缺少 text")
        val conditionCode = now.optString("icon").orEmpty()
        val tempValue = now.optDouble("temp")
            ?: throw IllegalArgumentException("和风天气 now 响应缺少 temp")
        val feelsLikeValue = now.optDouble("feelsLike")
        val humidityPercent = now.optDouble("humidity")?.let(::normalizeHumidityPercent)
        val windSpeedMs = now.optDouble("windSpeed")?.let { it / 3.6 }
        val windDirection = now.optString("windDir")?.takeIf { it.isNotBlank() }
        val validTime = now.optString("obsTime") ?: root.optString("updateTime")

        return CurrentWeather(
            locationName = LOCATION_NAME,
            conditionText = conditionText,
            conditionCode = conditionCode,
            temperatureC = tempValue.roundToInt(),
            feelsLikeC = feelsLikeValue?.roundToInt(),
            humidityPercent = humidityPercent,
            windSpeedMs = windSpeedMs,
            windDirection = windDirection,
            validTime = validTime,
            fetchedAtMillis = fetchedAtMillis,
        )
    }

    private fun normalizeHumidityPercent(raw: Double): Int {
        val percent = if (raw in 0.0..1.0) raw * 100.0 else raw
        return percent.roundToInt().coerceIn(0, 100)
    }

    private fun JsonObject.hasNonNull(key: String): Boolean =
        has(key) && !get(key).isJsonNull

    private fun JsonObject.optObject(key: String): JsonObject? {
        val element = get(key) ?: return null
        return if (element.isJsonObject) element.asJsonObject else null
    }

    private fun JsonObject.optString(key: String): String? {
        val element = get(key) ?: return null
        if (!element.isJsonPrimitive) return null
        return runCatching { element.asString.trim() }.getOrNull()
    }

    private fun JsonObject.optDouble(key: String): Double? {
        val element = get(key) ?: return null
        if (!element.isJsonPrimitive) return null
        val primitive = element.asJsonPrimitive
        return when {
            primitive.isNumber -> runCatching { primitive.asDouble }.getOrNull()
            primitive.isString -> primitive.asString.trim().toDoubleOrNull()
            else -> null
        }
    }

    private fun JsonObject.optValueDouble(key: String): Double? {
        val element = get(key) ?: return null
        return when {
            element.isJsonObject -> element.asJsonObject.optDouble("value")
            else -> optDouble(key)
        }
    }
}
