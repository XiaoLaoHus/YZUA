package cn.yzu.timetable.hitokoto

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

class HitokotoClientTest {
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
    fun buildSentenceUrlUsesConfiguredAbcdhikCategories() {
        assertEquals(
            "https://v1.hitokoto.cn/?c=a&c=b&c=c&c=d&c=h&c=i&c=k&encode=json",
            HitokotoClient.buildSentenceUrl(),
        )
    }

    @Test
    fun parseResponseHandlesNullFromWhoAndAttributionVariants() {
        val nullWhoJson = """
            {
              "id": 6620,
              "hitokoto": "一件事物与其自身完全一致",
              "type": "k",
              "from": "逻辑哲学论",
              "from_who": null
            }
        """.trimIndent()
        val s1 = HitokotoClient.parseResponse(nullWhoJson, fetchedAtMillis = 100L)
        assertEquals(6620L, s1.id)
        assertEquals("一件事物与其自身完全一致", s1.hitokoto)
        assertEquals("哲学", s1.categoryLabel)
        assertEquals("《逻辑哲学论》", s1.attribution)

        val fullJson = """
            {
              "id": 6387,
              "hitokoto": "过去都是假的，回忆是一条没有归途的路。",
              "type": "d",
              "from": "百年孤独",
              "from_who": "加西亚·马尔克斯"
            }
        """.trimIndent()
        val s2 = HitokotoClient.parseResponse(fullJson, fetchedAtMillis = 200L)
        assertEquals("文学", s2.categoryLabel)
        assertEquals("加西亚·马尔克斯 · 《百年孤独》", s2.attribution)

        val onlyWho = HitokotoSentence(hitokoto = "知行合一", type = "i", from = "", fromWho = "王阳明")
        assertEquals("诗词", onlyWho.categoryLabel)
        assertEquals("王阳明", onlyWho.attribution)

        val bare = HitokotoSentence(hitokoto = "保持热爱", type = "a")
        assertEquals("动画", bare.categoryLabel)
        assertEquals("", bare.attribution)
    }

    @Test
    fun categoryLabelsCoverAllSelectedCategories() {
        assertEquals("动画", HitokotoClient.categoryLabel("a"))
        assertEquals("漫画", HitokotoClient.categoryLabel("b"))
        assertEquals("游戏", HitokotoClient.categoryLabel("c"))
        assertEquals("文学", HitokotoClient.categoryLabel("d"))
        assertEquals("影视", HitokotoClient.categoryLabel("h"))
        assertEquals("诗词", HitokotoClient.categoryLabel("i"))
        assertEquals("哲学", HitokotoClient.categoryLabel("k"))
    }

    @Test
    fun fetchSentenceRequestsExpectedQueryAndHandlesErrors() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"id":1,"hitokoto":"山重水复疑无路","type":"i","from":"游山西村","from_who":"陆游"}""",
            ),
        )
        val result = HitokotoClient.fetchSentence(baseUrl = server.url("/").toString(), fetchedAtMillis = 999L)
        val recorded = server.takeRequest()
        assertEquals("GET", recorded.method)
        assertEquals("/?c=a&c=b&c=c&c=d&c=h&c=i&c=k&encode=json", recorded.path)
        assertEquals("山重水复疑无路", result.hitokoto)
        assertEquals("陆游 · 《游山西村》", result.attribution)

        server.enqueue(MockResponse().setResponseCode(429).setBody("Too Many Requests"))
        val error = runCatching {
            HitokotoClient.fetchSentence(baseUrl = server.url("/").toString())
        }.exceptionOrNull()
        assertTrue(error is IOException)
        assertTrue(error!!.message!!.contains("429"))
    }
}
