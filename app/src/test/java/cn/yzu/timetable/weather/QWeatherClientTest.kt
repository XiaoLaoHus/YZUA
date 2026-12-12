package cn.yzu.timetable.weather

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64

class QWeatherClientTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun fetchCurrentWeatherSendsExpectedPathAndValidBearerJwt() = runBlocking {
        val keyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val pem = "-----BEGIN PRIVATE KEY-----\n${Base64.getEncoder().encodeToString(keyPair.private.encoded)}\n-----END PRIVATE KEY-----"
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "validTime": "2026-04-12T08:00+08:00",
                  "condition": { "text": "多云", "code": "101" },
                  "temperature": { "value": 16.4, "unit": "°C" },
                  "feelsLike": { "value": 15.8, "unit": "°C" },
                  "relativeHumidity": 0.65,
                  "wind": {
                    "speed": { "value": 3.2, "unit": "m/s" },
                    "direction": { "text": "东南风" }
                  }
                }
                """.trimIndent(),
            ),
        )

        val config = QWeatherClient.Config(
            host = server.url("/").toString(),
            kid = "TEST-KID",
            sub = "TEST-SUB",
            iss = "QTESTDEV01",
            privateKeyPem = pem,
        )
        val weather = QWeatherClient.fetchCurrentWeather(
            config = config,
            scheme = "http",
            nowEpochSec = 1_750_000_000L,
            fetchedAtMillis = 123_456L,
        )

        val recorded = server.takeRequest()
        assertEquals("GET", recorded.method)
        assertEquals("/weather/v1/current/32.33/119.40?lang=zh", recorded.path)
        val auth = recorded.getHeader("Authorization")
        assertNotNull(auth)
        assertTrue(auth!!.startsWith("Bearer "))
        val jwt = auth.removePrefix("Bearer ")
        val parts = jwt.split('.')
        assertEquals(3, parts.size)
        val verifier = Signature.getInstance("Ed25519").apply {
            initVerify(keyPair.public)
            update("${parts[0]}.${parts[1]}".toByteArray(Charsets.UTF_8))
        }
        assertTrue(verifier.verify(Base64.getUrlDecoder().decode(parts[2])))

        assertEquals(QWeatherClient.LOCATION_NAME, weather.locationName)
        assertEquals("多云", weather.conditionText)
        assertEquals("101", weather.conditionCode)
        assertEquals(16, weather.temperatureC)
        assertEquals(16, weather.feelsLikeC)
        assertEquals(65, weather.humidityPercent)
        assertEquals(3.2, weather.windSpeedMs!!, 0.001)
        assertEquals("东南风", weather.windDirection)
        assertEquals("2026-04-12T08:00+08:00", weather.validTime)
        assertEquals(123_456L, weather.fetchedAtMillis)
        assertEquals(WeatherVisualKind.PartlyCloudy, weather.visualKind)
    }

    @Test
    fun parseResponseHandlesV1DecimalAndPercentHumidityAndCompassDirection() {
        val decimalHumidityJson = """
            {
              "validTime": "2026-04-12T09:15Z",
              "condition": { "text": "少云", "code": "102" },
              "temperature": { "value": 21.7, "unit": "°C" },
              "feelsLike": { "value": 22.1, "unit": "°C" },
              "humidity": 0.69,
              "wind": {
                "speed": { "value": 4.74, "unit": "m/s" },
                "direction": { "degree": 226, "compass": "sw" }
              }
            }
        """.trimIndent()
        val v1Decimal = QWeatherClient.parseResponse(decimalHumidityJson, fetchedAtMillis = 1000L)
        assertEquals(22, v1Decimal.temperatureC)
        assertEquals(69, v1Decimal.humidityPercent)
        assertEquals("sw", v1Decimal.windDirection)
        assertEquals(WeatherVisualKind.PartlyCloudy, v1Decimal.visualKind)

        val percentHumidityJson = """
            {
              "condition": { "text": "晴", "code": "100" },
              "temperature": { "value": 24.2 },
              "relativeHumidity": 58
            }
        """.trimIndent()
        val v1Percent = QWeatherClient.parseResponse(percentHumidityJson, fetchedAtMillis = 2000L)
        assertEquals(24, v1Percent.temperatureC)
        assertEquals(58, v1Percent.humidityPercent)
        assertEquals(WeatherVisualKind.Sunny, v1Percent.visualKind)
    }

    @Test
    fun parseResponseSupportsLegacyNowSchema() {
        val legacyJson = """
            {
              "code": "200",
              "updateTime": "2026-04-12T10:00+08:00",
              "now": {
                "obsTime": "2026-04-12T09:50+08:00",
                "temp": "18",
                "feelsLike": "17",
                "icon": "305",
                "text": "小雨",
                "windDir": "东风",
                "windSpeed": "18",
                "humidity": "82"
              }
            }
        """.trimIndent()
        val weather = QWeatherClient.parseResponse(legacyJson, fetchedAtMillis = 3000L)
        assertEquals("扬州大学", weather.locationName)
        assertEquals("小雨", weather.conditionText)
        assertEquals("305", weather.conditionCode)
        assertEquals(18, weather.temperatureC)
        assertEquals(17, weather.feelsLikeC)
        assertEquals(82, weather.humidityPercent)
        assertEquals(5.0, weather.windSpeedMs!!, 0.001)
        assertEquals("东风", weather.windDirection)
        assertEquals("2026-04-12T09:50+08:00", weather.validTime)
        assertEquals(WeatherVisualKind.Rain, weather.visualKind)
        assertTrue(weather.advice.contains("带伞"))
    }

    @Test
    fun fetchCurrentWeatherThrowsOnNon2xxWithoutLeakingJwt() = runBlocking {
        val keyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val pem = Base64.getEncoder().encodeToString(keyPair.private.encoded)
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":{"status":401,"title":"Unauthorized"}}"""))
        val config = QWeatherClient.Config(
            host = server.url("/").toString(),
            kid = "KID-SECRET-CHECK",
            sub = "SUB-SECRET-CHECK",
            privateKeyPem = pem,
        )
        val error = runCatching {
            QWeatherClient.fetchCurrentWeather(config = config, scheme = "http")
        }.exceptionOrNull()
        assertTrue(error is IOException)
        assertTrue(error!!.message!!.contains("401"))
        assertFalse(error.message!!.contains("Bearer"))
    }

    @Test
    fun weatherAdvisorCoversPhenomenaTemperatureAndHumidityRules() {
        val storm = CurrentWeather(conditionText = "雷阵雨", conditionCode = "302", temperatureC = 25, humidityPercent = 80)
        assertEquals(WeatherVisualKind.Storm, storm.visualKind)
        assertEquals("雷雨天气，尽量减少外出并注意防雷带伞", storm.advice)

        val rain = CurrentWeather(conditionText = "中雨", conditionCode = "306", temperatureC = 19, humidityPercent = 78)
        assertEquals(WeatherVisualKind.Rain, rain.visualKind)
        assertEquals("下雨天出门上课记得带伞，注意路面湿滑", rain.advice)

        val snow = CurrentWeather(conditionText = "雨夹雪", conditionCode = "404", temperatureC = 1, humidityPercent = 70)
        assertEquals(WeatherVisualKind.Snow, snow.visualKind)
        assertEquals("雨雪天气路滑，出门注意保暖防滑", snow.advice)

        val haze = CurrentWeather(conditionText = "霾", conditionCode = "502", temperatureC = 15, humidityPercent = 50)
        assertEquals(WeatherVisualKind.FogHaze, haze.visualKind)
        assertEquals("空气能见度偏低，户外活动建议佩戴口罩", haze.advice)

        val windyBySpeed = CurrentWeather(conditionText = "多云", conditionCode = "101", temperatureC = 18, windSpeedMs = 8.5)
        assertEquals("风力较大，出行注意防风保暖", windyBySpeed.advice)

        val windyByText = CurrentWeather(conditionText = "大风", conditionCode = "", temperatureC = 18)
        assertEquals(WeatherVisualKind.Windy, windyByText.visualKind)
        assertEquals("风力较大，出行注意防风保暖", windyByText.advice)

        val hot = CurrentWeather(conditionText = "晴", conditionCode = "100", temperatureC = 34, humidityPercent = 55)
        assertEquals(WeatherVisualKind.Sunny, hot.visualKind)
        assertEquals("气温较高，外出注意防晒并及时补水", hot.advice)

        val cold = CurrentWeather(conditionText = "晴", conditionCode = "100", temperatureC = 3, humidityPercent = 45)
        assertEquals("气温偏低，早晚课记得多添衣物保暖", cold.advice)

        val cool = CurrentWeather(conditionText = "阴", conditionCode = "104", temperatureC = 10, humidityPercent = 55)
        assertEquals(WeatherVisualKind.Overcast, cool.visualKind)
        assertEquals("体感偏凉，出门可备一件外套", cool.advice)

        val dry = CurrentWeather(conditionText = "晴", conditionCode = "100", temperatureC = 22, humidityPercent = 25)
        assertEquals("空气较干燥，注意多喝水保湿", dry.advice)

        val humid = CurrentWeather(conditionText = "多云", conditionCode = "101", temperatureC = 24, humidityPercent = 88)
        assertEquals("空气湿度偏高，注意室内通风防潮", humid.advice)

        val pleasant = CurrentWeather(conditionText = "多云", conditionCode = "101", temperatureC = 21, humidityPercent = 55)
        assertEquals("天气舒适宜人，祝今天上课好心情", pleasant.advice)
    }

    @Test
    fun urlBuildingAndCacheFreshnessBehaveAsExpected() {
        assertEquals(
            "https://demo.re.qweatherapi.com/weather/v1/current/32.33/119.40?lang=zh",
            QWeatherClient.buildCurrentWeatherUrl("https://demo.re.qweatherapi.com/"),
        )
        assertEquals(
            "https://demo.re.qweatherapi.com/weather/v1/current/32.33/119.40?lang=zh",
            QWeatherClient.buildCurrentWeatherUrl("  demo.re.qweatherapi.com  "),
        )

        val sample = CurrentWeather(conditionText = "晴", conditionCode = "100", temperatureC = 20, fetchedAtMillis = 1_000_000L)
        assertTrue(QWeatherClient.isCacheFresh(sample, nowMillis = 1_000_000L + 19 * 60_000L))
        assertFalse(QWeatherClient.isCacheFresh(sample, nowMillis = 1_000_000L + 20 * 60_000L))
        assertFalse(QWeatherClient.isCacheFresh(sample, nowMillis = 999_000L))
    }

    @Test
    fun resolveIconCoversAllTwentyCustomWeatherIcons() {
        assertEquals(WeatherIconType.Sunny, WeatherAdvisor.resolveIcon("100", "晴"))
        assertEquals(WeatherIconType.Cloudy, WeatherAdvisor.resolveIcon("101", "多云"))
        assertEquals(WeatherIconType.Overcast, WeatherAdvisor.resolveIcon("104", "阴"))
        assertEquals(WeatherIconType.Fog, WeatherAdvisor.resolveIcon("501", "雾"))
        assertEquals(WeatherIconType.LightRain, WeatherAdvisor.resolveIcon("305", "小雨"))
        assertEquals(WeatherIconType.ModerateRain, WeatherAdvisor.resolveIcon("306", "中雨"))
        assertEquals(WeatherIconType.HeavyRain, WeatherAdvisor.resolveIcon("310", "暴雨"))
        assertEquals(WeatherIconType.Lightning, WeatherAdvisor.resolveIcon("", "雷电"))
        assertEquals(WeatherIconType.Thundershower, WeatherAdvisor.resolveIcon("302", "雷阵雨"))
        assertEquals(WeatherIconType.ThundershowerHail, WeatherAdvisor.resolveIcon("304", "雷阵雨伴有冰雹"))
        assertEquals(WeatherIconType.Sleet, WeatherAdvisor.resolveIcon("404", "雨夹雪"))
        assertEquals(WeatherIconType.LightSnow, WeatherAdvisor.resolveIcon("400", "小雪"))
        assertEquals(WeatherIconType.ModerateSnow, WeatherAdvisor.resolveIcon("401", "中雪"))
        assertEquals(WeatherIconType.HeavySnow, WeatherAdvisor.resolveIcon("402", "大雪"))
        assertEquals(WeatherIconType.FreezingRain, WeatherAdvisor.resolveIcon("313", "冻雨"))
        assertEquals(WeatherIconType.Sandstorm, WeatherAdvisor.resolveIcon("507", "沙尘暴"))
        assertEquals(WeatherIconType.Hail, WeatherAdvisor.resolveIcon("", "冰雹"))
        assertEquals(WeatherIconType.Haze, WeatherAdvisor.resolveIcon("502", "霾"))
        assertEquals(WeatherIconType.Wind, WeatherAdvisor.resolveIcon("2005", "大风"))
        assertEquals(WeatherIconType.Unknown, WeatherAdvisor.resolveIcon("999", "未知"))
    }

    @Test
    fun formatFetchedTimeFormatsLocalTimestampAndFallsBackToValidTime() {
        val shanghai = java.time.ZoneId.of("Asia/Shanghai")
        val millis = java.time.OffsetDateTime.parse("2026-12-12T16:30:00+08:00").toInstant().toEpochMilli()
        val withMillis = CurrentWeather(conditionText = "晴", temperatureC = 12, fetchedAtMillis = millis)
        assertEquals("12月12日 16:30", QWeatherClient.formatFetchedTime(withMillis, zone = shanghai))

        val withValidTime = CurrentWeather(
            conditionText = "小雨",
            temperatureC = 7,
            validTime = "2026-12-12T07:45Z",
            fetchedAtMillis = 0L,
        )
        assertEquals("12月12日 15:45", QWeatherClient.formatFetchedTime(withValidTime, zone = shanghai))
    }
}
