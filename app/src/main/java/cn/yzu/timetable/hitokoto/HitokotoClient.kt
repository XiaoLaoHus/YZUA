package cn.yzu.timetable.hitokoto

import android.content.Context
import com.google.gson.Gson
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 一言句子模型，支持 Gson 本地兜底缓存序列化。 */
data class HitokotoSentence(
    val id: Long = 0L,
    val hitokoto: String,
    val type: String = "",
    val from: String = "",
    val fromWho: String = "",
    val fetchedAtMillis: Long = 0L,
) {
    /** 分类中文名称（覆盖 a / b / c / d / h / i / k）。 */
    val categoryLabel: String
        get() = HitokotoClient.categoryLabel(type)

    /** 格式化出处文案（兼容 from / from_who 缺失或为 null 的情况）。 */
    val attribution: String
        get() {
            val cleanFrom = from.trim()
            val cleanWho = fromWho.trim()
            return when {
                cleanWho.isNotEmpty() && cleanFrom.isNotEmpty() -> "$cleanWho · 《$cleanFrom》"
                cleanFrom.isNotEmpty() -> "《$cleanFrom》"
                cleanWho.isNotEmpty() -> cleanWho
                else -> ""
            }
        }
}

/**
 * 一言语句接口客户端（https://developer.hitokoto.cn/sentence/）。
 *
 * 固定请求分类：a(动画)、b(漫画)、c(游戏)、d(文学)、h(影视)、i(诗词)、k(哲学)。
 * 每次冷启动/应用打开拉取一条新语录，同一次打开内切换底部 Tab 复用内存结果，避免频繁触发限流；
 * 断网时自动回退到本机最近一条语录。
 */
object HitokotoClient {
    const val BASE_URL = "https://v1.hitokoto.cn/"
    val CATEGORIES: List<String> = listOf("a", "b", "c", "d", "h", "i", "k")

    private const val CACHE_PREFS_NAME = "yzua_hitokoto_cache_v1"
    private const val CACHE_KEY_LAST = "last_sentence_json"

    private val gson = Gson()
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    /** 本次应用进程生命周期内的已拉取语录（冷启动时为 null，保证每次打开都重新请求）。 */
    @Volatile
    private var sessionSentence: HitokotoSentence? = null

    sealed interface LoadResult {
        data class Success(val sentence: HitokotoSentence, val fromOfflineFallback: Boolean = false) : LoadResult
        data class Failed(val reason: String) : LoadResult
    }

    fun categoryLabel(type: String): String = when (type.trim().lowercase()) {
        "a" -> "动画"
        "b" -> "漫画"
        "c" -> "游戏"
        "d" -> "文学"
        "h" -> "影视"
        "i" -> "诗词"
        "k" -> "哲学"
        else -> "一言"
    }

    fun buildSentenceUrl(
        baseUrl: String = BASE_URL,
        categories: List<String> = CATEGORIES,
    ): String {
        val normalized = baseUrl.trim().trimEnd('/')
        val query = buildList {
            categories.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.forEach { add("c=$it") }
            add("encode=json")
        }.joinToString("&")
        return "$normalized/?$query"
    }

    suspend fun fetchSentence(
        baseUrl: String = BASE_URL,
        categories: List<String> = CATEGORIES,
        fetchedAtMillis: Long = System.currentTimeMillis(),
        client: OkHttpClient = httpClient,
    ): HitokotoSentence = withContext(Dispatchers.IO) {
        val url = buildSentenceUrl(baseUrl = baseUrl, categories = categories)
        val request = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")
            .build()

        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("一言接口返回 HTTP ${response.code}")
            }
            if (body.isBlank()) {
                throw IOException("一言接口返回空响应")
            }
            parseResponse(body, fetchedAtMillis = fetchedAtMillis)
        }
    }

    fun parseResponse(
        json: String,
        fetchedAtMillis: Long = System.currentTimeMillis(),
    ): HitokotoSentence {
        val element = try {
            JsonParser.parseString(json)
        } catch (error: Exception) {
            throw IllegalArgumentException("一言响应 JSON 解析失败", error)
        }
        if (!element.isJsonObject) {
            throw IllegalArgumentException("一言响应不是有效的 JSON 对象")
        }
        val obj = element.asJsonObject
        val text = obj.optString("hitokoto")?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("一言响应缺少 hitokoto 字段")
        val id = obj.optLong("id") ?: 0L
        val type = obj.optString("type").orEmpty()
        val from = obj.optString("from").orEmpty()
        val fromWho = obj.optString("from_who").orEmpty()
        return HitokotoSentence(
            id = id,
            hitokoto = text,
            type = type,
            from = from,
            fromWho = fromWho,
            fetchedAtMillis = fetchedAtMillis,
        )
    }

    fun readSession(): HitokotoSentence? = sessionSentence

    fun readLastCached(context: Context): HitokotoSentence? {
        val raw = context.applicationContext
            .getSharedPreferences(CACHE_PREFS_NAME, Context.MODE_PRIVATE)
            .getString(CACHE_KEY_LAST, null)
            ?.takeIf { it.isNotBlank() }
            ?: return null
        return runCatching {
            gson.fromJson(raw, HitokotoSentence::class.java)?.takeIf { it.hitokoto.isNotBlank() }
        }.getOrNull()
    }

    private fun writeLastCached(context: Context, sentence: HitokotoSentence) {
        context.applicationContext
            .getSharedPreferences(CACHE_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(CACHE_KEY_LAST, gson.toJson(sentence))
            .apply()
    }

    /**
     * 拉取一言：
     * - 同一次应用打开内且非强制刷新时复用 [sessionSentence]；
     * - 每次重新打开应用或点击刷新时向一言接口请求一条新语录；
     * - 请求失败时若有本机缓存则回退展示，否则返回 [LoadResult.Failed]。
     */
    suspend fun loadForSession(
        context: Context,
        forceRefresh: Boolean = false,
    ): LoadResult {
        if (!forceRefresh) {
            sessionSentence?.let { return LoadResult.Success(it, fromOfflineFallback = false) }
        }
        return try {
            val fresh = fetchSentence()
            sessionSentence = fresh
            writeLastCached(context, fresh)
            LoadResult.Success(fresh, fromOfflineFallback = false)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            val fallback = sessionSentence ?: readLastCached(context)
            if (fallback != null) {
                LoadResult.Success(fallback, fromOfflineFallback = true)
            } else {
                LoadResult.Failed(error.message ?: "一言服务暂不可用")
            }
        }
    }

    private fun com.google.gson.JsonObject.optString(key: String): String? {
        val el = get(key) ?: return null
        if (el.isJsonNull || !el.isJsonPrimitive) return null
        return runCatching { el.asString.trim() }.getOrNull()
    }

    private fun com.google.gson.JsonObject.optLong(key: String): Long? {
        val el = get(key) ?: return null
        if (el.isJsonNull || !el.isJsonPrimitive) return null
        return runCatching { el.asLong }.getOrNull()
    }
}
