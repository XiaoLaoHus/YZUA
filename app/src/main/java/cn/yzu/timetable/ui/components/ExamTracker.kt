package cn.yzu.timetable.ui.components

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import cn.yzu.timetable.data.model.ExamSchedule
import cn.yzu.timetable.data.model.ScoreRecord
import cn.yzu.timetable.reminder.ClassReminders
import cn.yzu.timetable.ui.screens.parseExamTime
import com.google.gson.Gson
import java.time.LocalDateTime
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** 用户在“考试-待进行”中手动添加的考试日程，独立保存在界面偏好中，不改动教务缓存格式。 */
data class CustomExam(
    val id: String,
    val courseName: String,
    val startTime: String,
    val endTime: String,
    val location: String = "",
    val note: String = "",
)

/** 统一视图模型：同时承载教务系统考试与用户自建考试。 */
data class TrackedExam(
    val key: String,
    val courseName: String,
    val startTime: String,
    val endTime: String,
    val location: String,
    val note: String,
    val isCustom: Boolean,
    val isEdited: Boolean = false,
)

enum class GradeResolution { MatchedUrp, Manual, Declined }

/** 已结束考试的成绩关联记录（匹配教务成绩 / 手动输入 / 拒绝过的候选）。 */
data class ExamGradeLink(
    val examKey: String,
    val resolution: GradeResolution,
    val matchedScoreKey: String = "",
    val matchedCourseName: String = "",
    val matchedScoreValue: String = "",
    val matchedCredit: String = "",
    val manualScore: String = "",
    val manualCredit: String = "",
    val declinedScoreKeys: List<String> = emptyList(),
)

data class FuzzyScoreMatch(
    val score: ScoreRecord,
    val scoreKey: String,
    val similarity: Double,
)

object ExamScoreMatcher {
    const val MATCH_THRESHOLD = 0.55

    private val hasClockRegex = Regex("""\d{1,2}:\d{2}""")
    private val trailingParenRegex = Regex("""[（(][^()（）]{0,12}[）)]$""")
    private val trailingVolumeRegex = Regex("""[ⅠⅡⅢⅣⅤⅥⅰⅱⅲⅳⅴⅵa-z0-9上下]+$""")

    fun urpExamKey(exam: ExamSchedule): String = "urp|${exam.courseName.trim()}|${exam.startTime.trim()}"

    fun scoreRecordKey(record: ScoreRecord): String =
        listOf(record.courseCode.trim(), record.courseSequence.trim(), record.courseName.trim(), record.termLabel.trim()).joinToString("|")

    fun toTracked(exam: ExamSchedule, override: CustomExam? = null): TrackedExam {
        val key = urpExamKey(exam)
        return if (override != null) {
            TrackedExam(
                key = key,
                courseName = override.courseName,
                startTime = override.startTime,
                endTime = override.endTime,
                location = override.location,
                note = override.note,
                isCustom = false,
                isEdited = true,
            )
        } else {
            TrackedExam(
                key = key,
                courseName = exam.courseName,
                startTime = exam.startTime,
                endTime = exam.endTime,
                location = exam.location,
                note = exam.note,
                isCustom = false,
                isEdited = false,
            )
        }
    }

    fun toTracked(exam: CustomExam): TrackedExam = TrackedExam(
        key = exam.id,
        courseName = exam.courseName,
        startTime = exam.startTime,
        endTime = exam.endTime,
        location = exam.location,
        note = exam.note,
        isCustom = true,
        isEdited = false,
    )

    /** 合并教务考试（应用本地覆写）与用户手动添加的考试，按开始时间排序。 */
    fun mergeExams(
        urpExams: List<ExamSchedule>,
        customExams: List<CustomExam>,
        overrides: Map<String, CustomExam> = emptyMap(),
    ): List<TrackedExam> {
        val urp = urpExams.map { e -> toTracked(e, overrides[urpExamKey(e)]) }
        val custom = customExams.map(::toTracked)
        return (urp + custom).sortedBy { it.startTime }
    }

    /** 判断考试是否已过设定结束时间：有明确结束时钟按结束时间，否则按开始后 2 小时或当天结束。 */
    fun isEnded(exam: TrackedExam, now: LocalDateTime): Boolean {
        val start = parseExamTime(exam.startTime)
        val end = parseExamTime(exam.endTime)?.takeIf { hasClockRegex.containsMatchIn(exam.endTime) }
            ?: start?.let { if (hasClockRegex.containsMatchIn(exam.startTime)) it.plusHours(2) else it.toLocalDate().plusDays(1).atStartOfDay() }
        return end != null && now.isAfter(end)
    }

    /** 规范化课程名：去空白和标点、统一全半角与常见罗马数字。 */
    internal fun normalizeFull(raw: String): String {
        val mapped = buildString(raw.length) {
            raw.trim().lowercase().forEach { ch ->
                when (ch) {
                    'Ⅰ', 'ⅰ' -> append('1')
                    'Ⅱ', 'ⅱ' -> append('2')
                    'Ⅲ', 'ⅲ' -> append('3')
                    'Ⅳ', 'ⅳ' -> append('4')
                    'Ⅴ', 'ⅴ' -> append('5')
                    'Ⅵ', 'ⅵ' -> append('6')
                    in '\uFF01'..'\uFF5E' -> append((ch.code - 0xFEE0).toChar())
                    else -> append(ch)
                }
            }
        }
        return mapped.filter { it.isLetterOrDigit() || Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }
    }

    /** 提取课程核心词：去掉末尾括号说明与卷次后缀（如“(上)”、“A1”、“Ⅱ”）。 */
    internal fun normalizeCore(raw: String): String {
        val stripped = raw.trim().replace(trailingParenRegex, "").trim()
        val full = normalizeFull(stripped)
        val core = full.replace(trailingVolumeRegex, "")
        return if (core.length >= 2) core else full
    }

    /** 计算考试名称与教务成绩课程名的模糊相似度 [0.0, 1.0]。 */
    fun similarity(examName: String, scoreCourseName: String): Double {
        val a = normalizeFull(examName)
        val b = normalizeFull(scoreCourseName)
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0

        val coreA = normalizeCore(examName)
        val coreB = normalizeCore(scoreCourseName)
        if (coreA.length >= 2 && coreA == coreB) return 0.92

        val shorter = if (a.length <= b.length) a else b
        val longer = if (a.length <= b.length) b else a
        if (shorter.length >= 2 && longer.contains(shorter)) {
            return 0.78 + 0.14 * (shorter.length.toDouble() / longer.length.toDouble())
        }

        val coreShort = if (coreA.length <= coreB.length) coreA else coreB
        val coreLong = if (coreA.length <= coreB.length) coreB else coreA
        if (coreShort.length >= 2 && coreLong.contains(coreShort)) {
            return 0.74 + 0.14 * (coreShort.length.toDouble() / coreLong.length.toDouble())
        }

        // 支持常见中文简称按序子序列匹配（如“高数”匹配“高等数学”，“线代”匹配“线性代数”）
        if (coreShort.length >= 2 && isOrderedSubsequence(coreShort, coreLong)) {
            val anchored = coreShort.length >= 3 || coreLong.startsWith(coreShort.first())
            if (anchored) {
                return (0.62 + 0.24 * (coreShort.length.toDouble() / coreLong.length.toDouble())).coerceAtMost(0.86)
            }
        }

        val charDice = diceCoefficient(coreA.toList(), coreB.toList())
        val bigramDice = if (coreA.length >= 2 && coreB.length >= 2) diceCoefficient(bigrams(coreA), bigrams(coreB)) else charDice
        return 0.45 * charDice + 0.55 * bigramDice
    }

    /** 为已结束考试在教务成绩中查找最佳模糊匹配（跳过用户已拒绝的候选项）。 */
    fun findBestMatch(exam: TrackedExam, scores: List<ScoreRecord>, declinedKeys: Set<String> = emptySet()): FuzzyScoreMatch? {
        return scores.mapNotNull { record ->
            val key = scoreRecordKey(record)
            if (key in declinedKeys) return@mapNotNull null
            val sim = similarity(exam.courseName, record.courseName)
            if (sim >= MATCH_THRESHOLD) FuzzyScoreMatch(record, key, sim) else null
        }.maxWithOrNull(
            compareBy<FuzzyScoreMatch> { it.similarity }
                .thenBy { if (it.score.score.isNotBlank()) 1 else 0 },
        )
    }

    private fun isOrderedSubsequence(needle: String, haystack: String): Boolean {
        var i = 0
        for (ch in haystack) {
            if (i < needle.length && ch == needle[i]) i++
        }
        return i == needle.length
    }

    private fun bigrams(s: String): List<String> = (0 until s.length - 1).map { s.substring(it, it + 2) }

    private fun <T> diceCoefficient(a: List<T>, b: List<T>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val counts = mutableMapOf<T, Int>()
        a.forEach { counts[it] = (counts[it] ?: 0) + 1 }
        var overlap = 0
        b.forEach { item ->
            val left = counts[item] ?: 0
            if (left > 0) {
                overlap++
                counts[item] = left - 1
            }
        }
        return (2.0 * overlap) / (a.size + b.size)
    }
}

/** 本地考试与成绩关联状态仓库：持久化到 yzua_display_prefs，不修改受保护教务缓存。 */
@Stable
class ExamTrackerStore internal constructor(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(ClassReminders.PREFS, Context.MODE_PRIVATE)
    private val gson = Gson()

    var customExams by mutableStateOf(loadCustomExams())
        private set
    var examOverrides by mutableStateOf(loadExamOverrides())
        private set
    var gradeLinks by mutableStateOf(loadGradeLinks())
        private set
    var upcomingBannerDismissed by mutableStateOf(prefs.getBoolean(KEY_UPCOMING_BANNER_DISMISSED, false))
        private set
    var completedBannerNeverShow by mutableStateOf(prefs.getBoolean(KEY_COMPLETED_BANNER_NEVER, false))
        private set

    fun dismissUpcomingBannerForever() {
        upcomingBannerDismissed = true
        prefs.edit().putBoolean(KEY_UPCOMING_BANNER_DISMISSED, true).apply()
    }

    fun dismissCompletedBannerForever() {
        completedBannerNeverShow = true
        prefs.edit().putBoolean(KEY_COMPLETED_BANNER_NEVER, true).apply()
    }

    fun addOrUpdateCustomExam(
        id: String? = null,
        courseName: String,
        startTime: String,
        endTime: String,
        location: String,
        note: String = "",
    ): CustomExam {
        val targetId = id ?: ("cexam-" + UUID.randomUUID().toString().take(8))
        val item = CustomExam(targetId, courseName.trim(), startTime.trim(), endTime.trim(), location.trim(), note.trim())
        val exists = customExams.any { it.id == targetId }
        customExams = if (exists) customExams.map { if (it.id == targetId) item else it } else customExams + item
        saveCustomExams()
        return item
    }

    /** 编辑任意已有考试：自建考试直接更新，教务考试保存本地覆写（不修改受保护教务缓存）。 */
    fun saveEditedExam(
        target: TrackedExam,
        courseName: String,
        startTime: String,
        endTime: String,
        location: String,
        note: String = target.note,
    ) {
        if (target.isCustom) {
            addOrUpdateCustomExam(target.key, courseName, startTime, endTime, location, note)
        } else {
            val item = CustomExam(target.key, courseName.trim(), startTime.trim(), endTime.trim(), location.trim(), note.trim())
            examOverrides = examOverrides + (target.key to item)
            saveExamOverrides()
        }
    }

    fun resetUrpOverride(examKey: String) {
        if (examKey !in examOverrides) return
        examOverrides = examOverrides - examKey
        saveExamOverrides()
    }

    fun removeCustomExam(id: String) {
        customExams = customExams.filterNot { it.id == id }
        gradeLinks = gradeLinks - id
        saveCustomExams()
        saveGradeLinks()
    }

    fun acceptUrpMatch(examKey: String, match: FuzzyScoreMatch) {
        val existing = gradeLinks[examKey]
        gradeLinks = gradeLinks + (examKey to ExamGradeLink(
            examKey = examKey,
            resolution = GradeResolution.MatchedUrp,
            matchedScoreKey = match.scoreKey,
            matchedCourseName = match.score.courseName,
            matchedScoreValue = match.score.score,
            matchedCredit = match.score.credit,
            declinedScoreKeys = existing?.declinedScoreKeys.orEmpty(),
        ))
        saveGradeLinks()
    }

    fun declineUrpMatch(examKey: String, scoreKey: String) {
        val existing = gradeLinks[examKey]
        val declined = (existing?.declinedScoreKeys.orEmpty() + scoreKey).distinct()
        gradeLinks = gradeLinks + (examKey to ExamGradeLink(
            examKey = examKey,
            resolution = if (existing?.resolution == GradeResolution.Manual) GradeResolution.Manual else GradeResolution.Declined,
            manualScore = existing?.manualScore.orEmpty(),
            manualCredit = existing?.manualCredit.orEmpty(),
            declinedScoreKeys = declined,
        ))
        saveGradeLinks()
    }

    fun setManualScore(examKey: String, score: String, credit: String) {
        val existing = gradeLinks[examKey]
        gradeLinks = gradeLinks + (examKey to ExamGradeLink(
            examKey = examKey,
            resolution = GradeResolution.Manual,
            manualScore = score.trim(),
            manualCredit = credit.trim(),
            declinedScoreKeys = existing?.declinedScoreKeys.orEmpty(),
        ))
        saveGradeLinks()
    }

    fun clearGradeLink(examKey: String) {
        gradeLinks = gradeLinks - examKey
        saveGradeLinks()
    }

    private fun loadCustomExams(): List<CustomExam> = loadSavedCustomExams(prefs, gson)

    private fun saveCustomExams() {
        prefs.edit().putString(KEY_CUSTOM_EXAMS, gson.toJson(customExams)).apply()
    }

    private fun loadExamOverrides(): Map<String, CustomExam> = loadSavedExamOverrides(prefs, gson)

    private fun saveExamOverrides() {
        prefs.edit().putString(KEY_EXAM_OVERRIDES, gson.toJson(examOverrides.values.toList())).apply()
    }

    private fun loadGradeLinks(): Map<String, ExamGradeLink> = runCatching {
        val json = prefs.getString(KEY_GRADE_LINKS, null) ?: return@runCatching emptyMap<String, ExamGradeLink>()
        gson.fromJson(json, Array<ExamGradeLink>::class.java).associateBy { it.examKey }
    }.getOrDefault(emptyMap())

    private fun saveGradeLinks() {
        prefs.edit().putString(KEY_GRADE_LINKS, gson.toJson(gradeLinks.values.toList())).apply()
    }

    companion object {
        private const val KEY_CUSTOM_EXAMS = "custom_exams_v1"
        private const val KEY_EXAM_OVERRIDES = "exam_overrides_v1"
        private const val KEY_GRADE_LINKS = "exam_grade_links_v1"
        private const val KEY_UPCOMING_BANNER_DISMISSED = "exam_upcoming_banner_dismissed"
        private const val KEY_COMPLETED_BANNER_NEVER = "exam_completed_banner_never"
        private val instances = ConcurrentHashMap<Context, ExamTrackerStore>()

        fun get(context: Context): ExamTrackerStore =
            instances.getOrPut(context.applicationContext) { ExamTrackerStore(context) }

        internal fun loadSavedCustomExams(prefs: android.content.SharedPreferences, gson: Gson = Gson()): List<CustomExam> = runCatching {
            val json = prefs.getString(KEY_CUSTOM_EXAMS, null) ?: return@runCatching emptyList<CustomExam>()
            gson.fromJson(json, Array<CustomExam>::class.java).toList()
        }.getOrDefault(emptyList())

        internal fun loadSavedExamOverrides(prefs: android.content.SharedPreferences, gson: Gson = Gson()): Map<String, CustomExam> = runCatching {
            val json = prefs.getString(KEY_EXAM_OVERRIDES, null) ?: return@runCatching emptyMap<String, CustomExam>()
            gson.fromJson(json, Array<CustomExam>::class.java).associateBy { it.id }
        }.getOrDefault(emptyMap())

        /** 供离线提醒等非 Compose 场景直接读取全部已合并的考试安排。 */
        fun loadTrackedExams(context: Context, urpExams: List<ExamSchedule>): List<TrackedExam> {
            val prefs = context.applicationContext.getSharedPreferences(ClassReminders.PREFS, Context.MODE_PRIVATE)
            val gson = Gson()
            return ExamScoreMatcher.mergeExams(urpExams, loadSavedCustomExams(prefs, gson), loadSavedExamOverrides(prefs, gson))
        }
    }
}

@Composable fun rememberExamTrackerStore(): ExamTrackerStore {
    val context = LocalContext.current.applicationContext
    return remember(context) { ExamTrackerStore.get(context) }
}
