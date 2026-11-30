// SPDX-License-Identifier: GPL-3.0-or-later
// Viki Words：小测页（选择题 / 拼写听写）。
// 小测独立于日常复习（UI_SPEC §6）：只做练习与反馈，不写调度、不改卡片到期时间。
package com.ichi2.anki.viki.ui

import android.graphics.BitmapFactory
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ichi2.anki.CollectionManager
import com.ichi2.anki.CollectionManager.withCol
import com.ichi2.anki.viki.VikiWeak
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.random.Random

/**
 * 小测范围：只考**已经学过**的词（卡不再是新卡）。
 * @param scopeCodes null = 全部学过，否则只取这几册
 * @param learnedWords 已经学过的词（大小写不敏感匹配），null = 不限制
 */
private fun quizPool(
    library: VikiLibrary?,
    scopeCodes: Set<String>? = null,
    learnedWords: Set<String>? = null,
): List<VikiWord> {
    if (library == null) return emptyList()
    val imported =
        library.books
            .filter { it.imported && (scopeCodes == null || it.code in scopeCodes) }
            .map { it.code }
            .toSet()
    if (imported.isEmpty()) return emptyList()
    val words = library.words.filter { it.bookCode in imported }
    if (learnedWords == null) return words
    return words.filter { it.word.lowercase() in learnedWords }
}

/** 从集合里读「已经不是新卡」的单词（type != 0），失败就返回空集，不影响小测。 */
private suspend fun loadLearnedWords(): Set<String> =
    runCatching {
        val set = mutableSetOf<String>()
        withCol {
            db
                .query(
                    "select n.flds from notes n join cards c on c.nid = n.id where c.type != 0",
                ).use { cur ->
                    while (cur.moveToNext()) {
                        val word = (cur.getString(0) ?: "").split('\u001f').firstOrNull().orEmpty()
                        if (word.isNotBlank()) set.add(word.lowercase())
                    }
                }
        }
        set
    }.getOrDefault(emptySet())

internal data class QuizQuestion(
    val word: String,
    val cn: String,
    val pos: String,
    val options: List<String> = emptyList(),
    /** note 里的音节拆分（如 hel-lo），没有就空着 */
    val syllable: String = "",
    /** T5 看图选词：collection.media 里的图片文件名（如 school.jpg），没有就空着 */
    val image: String = "",
    /** T8 乱序拼词：已打乱的字母块 */
    val letters: List<Char> = emptyList(),
    /** T4 例句填空：挖空后的句子（Alice ____ a red pen.） */
    val exampleBlank: String = "",
    /** T4：原句，答完回显整句 */
    val exampleFull: String = "",
    /** T4：例句中文 */
    val exampleCn: String = "",
    /** T12 音节拼词：正确音节块（按顺序拼回整词） */
    val syllableBlocks: List<String> = emptyList(),
    /** T12：混淆用的音节候选 */
    val syllableChoices: List<String> = emptyList(),
)

internal fun buildQuestions(
    pool: List<VikiWord>,
    mode: QuizMode,
    syllables: Map<String, String> = emptyMap(),
    images: Map<String, String> = emptyMap(),
    examples: Map<String, Pair<String, String>> = emptyMap(),
    count: Int = 10,
    /** 选择题选项个数（含正确项，默认 4） */
    options: Int = 4,
    /** 干扰项兜底：小范围（如只考当前计划）词太少时，从全库借几个不像的词凑够选项 */
    fallbackPool: List<VikiWord> = emptyList(),
): List<QuizQuestion> {
    if (pool.isEmpty()) return emptyList()
    // 拼写/乱序只出「纯字母单词」：短语、句子、带连字符的词塞不进字母格
    // 看图只出有图的词
    val source =
        when (mode) {
            QuizMode.SPELL, QuizMode.UNSCRAMBLE, QuizMode.DICTATION -> pool.filter { w -> w.word.all { it.isLetter() } }
            // 音节拼词只出「真能拆成两个以上音节」的词
            QuizMode.SYLLABLE ->
                pool.filter { w ->
                    splitSyllableChunks(w.word, syllables[w.word].orEmpty()).size >= 2
                }
            QuizMode.IMAGE -> pool.filter { images.containsKey(it.word.lowercase()) }
            // 例句填空只出「例句里真的出现这个词」的词，否则挖不出空
            QuizMode.EXAMPLE -> pool.filter { blankExample(it.word, examples[it.word]?.first.orEmpty()) != null }
            else -> pool
        }
    if (source.isEmpty()) return emptyList()
    val picked = source.shuffled(Random(System.currentTimeMillis())).take(count)
    return picked.map { w ->
        val syllable = syllables[w.word].orEmpty()
        when (mode) {
            QuizMode.SPELL -> QuizQuestion(w.word, w.cn, w.pos, syllable = syllable)
            QuizMode.UNSCRAMBLE ->
                QuizQuestion(
                    w.word,
                    w.cn,
                    w.pos,
                    syllable = syllable,
                    letters = scrambleLetters(w.word),
                )
            QuizMode.SYLLABLE -> {
                val blocks = splitSyllableChunks(w.word, syllable)
                QuizQuestion(
                    w.word,
                    w.cn,
                    w.pos,
                    syllable = syllable,
                    syllableBlocks = blocks,
                    syllableChoices = buildSyllableChoices(blocks, syllableBank(syllables)),
                )
            }
            QuizMode.IMAGE ->
                QuizQuestion(
                    w.word,
                    w.cn,
                    w.pos,
                    (englishDistractors(w, pool, fallbackPool, options - 1) + w.word).distinct().shuffled(),
                    syllable,
                    image = images[w.word.lowercase()].orEmpty(),
                )
            QuizMode.DICTATION -> QuizQuestion(w.word, w.cn, w.pos, syllable = syllable)
            QuizMode.CN_EN ->
                QuizQuestion(
                    w.word,
                    w.cn,
                    w.pos,
                    (englishDistractors(w, pool, fallbackPool, options - 1) + w.word).distinct().shuffled(),
                    syllable,
                )
            QuizMode.EXAMPLE -> {
                val (full, cnEx) = examples[w.word] ?: ("" to "")
                QuizQuestion(
                    w.word,
                    w.cn,
                    w.pos,
                    (englishDistractors(w, pool, fallbackPool, options - 1) + w.word).distinct().shuffled(),
                    syllable,
                    exampleBlank = blankExample(w.word, full).orEmpty(),
                    exampleFull = full,
                    exampleCn = cnEx,
                )
            }
            else -> {
                // 干扰项：同册同词性优先 → 同册 → 同词性 → 全池 → 全库
                val sameBook = pool.filter { it.word != w.word && it.cn != w.cn && it.bookCode == w.bookCode }
                val candidates =
                    sameBook.filter { it.pos == w.pos }.ifEmpty {
                        sameBook.ifEmpty {
                            pool
                                .filter { it.word != w.word && it.cn != w.cn && it.pos == w.pos }
                                .ifEmpty { pool.filter { it.word != w.word && it.cn != w.cn } }
                        }
                    }
                val want = (options - 1).coerceAtLeast(2)
                val distractors =
                    candidates.shuffled().map { it.cn }.distinct().take(want).let { picked ->
                        if (picked.size >= want) {
                            picked
                        } else {
                            val extra =
                                fallbackPool
                                    .filter { it.word != w.word && it.cn != w.cn }
                                    .shuffled()
                                    .map { it.cn }
                                    .distinct()
                            (picked + extra).distinct().take(want)
                        }
                    }
                QuizQuestion(
                    w.word,
                    w.cn,
                    w.pos,
                    (distractors + w.cn).distinct().shuffled(),
                    syllable,
                )
            }
        }
    }
}

/** 全库音节块池：从所有 note 的音节字段里拆出干净的音节块，给混淆项用。 */
private fun syllableBank(syllables: Map<String, String>): List<String> =
    syllables.values
        .flatMap { it.split('-') }
        .map { it.trim() }
        .filter { it.isNotEmpty() && it.all { c -> c.isLetter() } }
        .distinct()

/**
 * 候选音节 = 正确块 + 混淆块，打乱。
 * 混淆块优先挑长度相近的（让块宽接近，不靠长度猜），不够 3 个就不再凑。
 */
private fun buildSyllableChoices(
    blocks: List<String>,
    bank: List<String>,
): List<String> {
    val lower = blocks.map { it.lowercase() }.toSet()
    val sameLen = bank.filter { it.lowercase() !in lower && it.length in blocks.map { b -> b.length }.toSet() }
    val others = bank.filter { it.lowercase() !in lower && it !in sameLen }
    val extra = (sameLen.shuffled() + others.shuffled()).distinct().take(3)
    return (blocks + extra).shuffled()
}

/** 学习会话一次要用的三张表：音节 / 配图 / 例句 */
internal class QuizTables(
    val syllables: Map<String, String>,
    val images: Map<String, String>,
    val examples: Map<String, Pair<String, String>>,
)

internal suspend fun loadQuizTables(): QuizTables =
    QuizTables(loadSyllables(), loadImages(), loadExamples())

/** 学习会话里的一道检测题 */
internal data class StudyQuizItem(
    val word: com.ichi2.anki.viki.StudyWord,
    val mode: QuizMode,
    val question: QuizQuestion,
)

/**
 * 把一组学习词排成一组检测题：一个词一道题，题型按难度池随机抽、尽量不连着重复。
 * 规则：
 * - 新词第一次见也参与随机抽，但只从「入门」档的池子里抽；
 * - 词组/整句只出认知类（选择题 / 听音辨义）；
 * - 音效关掉时不抽「听音辨义 / 听写」这两种靠耳朵的题（否则题面一片空白、点喇叭也没声）；
 * - 某题型对某个词出不来（没图、例句里没这个词）就换下一种，全都不行才退回选择题。
 */
internal suspend fun buildStudyQuizPlan(
    words: List<com.ichi2.anki.viki.StudyWord>,
    level: QuizLevel,
    library: VikiLibrary?,
    soundOn: Boolean = true,
    options: Int = 4,
): List<StudyQuizItem> {
    if (words.isEmpty()) return emptyList()
    val tables = loadQuizTables()
    val full = library?.words.orEmpty()
    val out = mutableListOf<StudyQuizItem>()
    var last: QuizMode? = null
    words.forEach { w ->
        val vw =
            full.firstOrNull { it.word.equals(w.word, ignoreCase = true) }
                ?: VikiWord(w.word, w.cn, w.pos, w.bookCode)
        // 新词第一次见也参与随机抽，只是限定在「入门」档的池子里（词组仍只出认知类）
        val basePool =
            if (w.isNew) {
                VikiQuizLevel.weightedPoolFor(QuizLevel.EASY, w.word)
            } else {
                VikiQuizLevel.weightedPoolFor(level, w.word)
            }
        val pool =
            if (soundOn) {
                basePool
            } else {
                basePool.filter { it != QuizMode.LISTEN && it != QuizMode.DICTATION }.ifEmpty { listOf(QuizMode.CHOICE) }
            }
        var picked: Pair<QuizMode, QuizQuestion>? = null
        VikiQuizLevel.pick(pool, last).forEach { m ->
            if (picked == null) {
                val q =
                    buildQuestions(
                        listOf(vw),
                        m,
                        tables.syllables,
                        tables.images,
                        tables.examples,
                        1,
                        options,
                        full,
                    ).firstOrNull()
                if (q != null) picked = m to q
            }
        }
        val finalPair =
            picked ?: (
                QuizMode.CHOICE to
                    (
                        buildQuestions(listOf(vw), QuizMode.CHOICE, tables.syllables, tables.images, tables.examples, 1, options, full)
                            .firstOrNull()
                            ?: QuizQuestion(vw.word, vw.cn, vw.pos, listOf(vw.cn))
                    )
            )
        last = finalPair.first
        out += StudyQuizItem(w, finalPair.first, finalPair.second)
    }
    return out
}

/**
 * 看图选词的英文干扰项。
 * 优先同册同词性 → 同册 → 同词性 → 全池 → 全库；
 * 只取纯字母单词，且与正确项**长度差不超过 6 个字符**，否则光看选项长短就能猜答案。
 * 数量不够时才放宽长度限制。
 */
private fun englishDistractors(
    w: VikiWord,
    pool: List<VikiWord>,
    fallback: List<VikiWord>,
    want: Int = 3,
): List<String> {
    fun isCandidate(other: VikiWord): Boolean =
        !other.word.equals(w.word, ignoreCase = true) &&
            other.word.all { it.isLetter() }

    fun withinGap(list: List<VikiWord>): List<String> =
        list
            .filter { isCandidate(it) && kotlin.math.abs(it.word.length - w.word.length) <= 6 }
            .map { it.word }

    val ordered =
        withinGap(pool.filter { it.bookCode == w.bookCode && it.pos == w.pos }) +
            withinGap(pool.filter { it.bookCode == w.bookCode }) +
            withinGap(pool.filter { it.pos == w.pos }) +
            withinGap(pool + fallback)
    val picked = ordered.distinct().take(want)
    if (picked.size >= want) return picked
    // 放宽长度限制兜底
    val relaxed =
        (pool + fallback)
            .filter { isCandidate(it) }
            .map { it.word }
            .distinct()
            .filter { it !in picked }
    return (picked + relaxed).distinct().take(want)
}

/** 把单词字母打乱成块；保证至少和原顺序不同一次（单个字母的词原样返回） */
private fun scrambleLetters(word: String): List<Char> {
    // 字母块大小写与单词本身一致（用户要求：grandpa 就是小写，China 就带大写 C）
    val base = word.toList()
    if (base.size < 2) return base
    repeat(12) {
        val shuffled = base.shuffled(Random(System.nanoTime()))
        if (shuffled != base) return shuffled
    }
    return base.toMutableList().also {
        val t = it[0]
        it[0] = it[1]
        it[1] = t
    }
}

/** T4 例句填空：把例句里第一次出现的这个词挖成空；句子没出现该词返回 null（这类词不出题） */
private fun blankExample(
    word: String,
    example: String,
): String? {
    if (example.isBlank()) return null
    val match = Regex("\\b" + Regex.escape(word) + "\\b", RegexOption.IGNORE_CASE).find(example) ?: return null
    return example.replaceRange(match.range, "____")
}

enum class QuizMode(
    val label: String,
    val hint: String,
) {
    CHOICE("选择题", "看单词，选一个正确的意思"),
    LISTEN("听音辨义", "只听发音，选一个正确的意思"),
    IMAGE("看图选词", "看图，选出对应的英文单词"),
    EXAMPLE("例句填空", "读句子，选出合适的英文单词"),
    CN_EN("看中文选词", "看中文，选出对应的英文单词"),
    DICTATION("听写", "只听发音，把单词写出来"),
    SPELL("拼写", "看中文，把单词拼出来"),
    UNSCRAMBLE("乱序拼词", "把打乱的字母点成正确的单词"),
    SYLLABLE("音节拼词", "听读音，按顺序点音节拼出单词"),
}

/**
 * 从集合里读 note 的图片字段（Word → Image 文件名），没有图的词不进这张表。
 * 失败返回空表：看图选词那档就自动没有题可出，不影响别的题型。
 */
internal suspend fun loadImages(): Map<String, String> =
    runCatching {
        val map = mutableMapOf<String, String>()
        withCol {
            db.query("select flds from notes").use { cur ->
                while (cur.moveToNext()) {
                    val f = (cur.getString(0) ?: "").split('\u001f')
                    // 字段序：Word / IPA / POS / CN / ExampleEn / ExampleCn / Image / ...
                    if (f.size > 6 && f[0].isNotBlank() && f[6].isNotBlank()) {
                        map[f[0].lowercase()] = f[6].trim()
                    }
                }
            }
        }
        map
    }.getOrDefault(emptyMap())

/** 从集合里读 note 的音节字段（Word → Syllable），失败就返回空表，不影响小测。 */
internal suspend fun loadSyllables(): Map<String, String> =
    runCatching {
        val map = mutableMapOf<String, String>()
        withCol {
            db.query("select flds from notes").use { cur ->
                while (cur.moveToNext()) {
                    val f = (cur.getString(0) ?: "").split('\u001f')
                    if (f.size > 9 && f[0].isNotBlank() && f[9].isNotBlank()) map[f[0]] = f[9]
                }
            }
        }
        map
    }.getOrDefault(emptyMap())

/** 从集合里读例句中英（Word → (ExampleEn, ExampleCn)），失败返回空表。 */
internal suspend fun loadExamples(): Map<String, Pair<String, String>> =
    runCatching {
        val map = mutableMapOf<String, Pair<String, String>>()
        withCol {
            db.query("select flds from notes").use { cur ->
                while (cur.moveToNext()) {
                    val f = (cur.getString(0) ?: "").split('\u001f')
                    if (f.size > 5 && f[0].isNotBlank() && f[4].isNotBlank()) {
                        map[f[0]] = f[4].trim() to f[5].trim()
                    }
                }
            }
        }
        map
    }.getOrDefault(emptyMap())

@Composable
fun VikiQuizScreen(
    library: VikiLibrary?,
    planCodes: Set<String> = emptySet(),
    onExit: () -> Unit,
    /** 错题本「拼一拼」：直接带这批词进指定题型，不走选型页 */
    startWords: List<String> = emptyList(),
    startMode: QuizMode? = null,
) {
    val colors = MaterialTheme.vikiColors
    val dims = MaterialTheme.vikiDimens
    var mode by remember { mutableStateOf<QuizMode?>(null) }
    var questions by remember { mutableStateOf<List<QuizQuestion>>(emptyList()) }
    var index by remember { mutableStateOf(0) }
    var correct by remember { mutableStateOf(0) }
    var finished by remember { mutableStateOf(false) }
    // 小测中途退出也要确认（和学一样，别一蹭就走）
    var confirmQuit by remember { mutableStateOf(false) }
    var syllables by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var images by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var examples by remember { mutableStateOf<Map<String, Pair<String, String>>>(emptyMap()) }
    // 小测范围：默认只考「当前计划」里的册；计划为空时退到全部已学
    var scopeAll by remember { mutableStateOf(planCodes.isEmpty()) }
    var learnedWords by remember { mutableStateOf<Set<String>?>(null) }

    /** 本轮答错的词，结果页给「再练这几个」用 */
    var wrongWords by remember { mutableStateOf<List<String>>(emptyList()) }
    /** 刚毕业的词：拼一拼里跨天拼对第 2 次时轻提示一次 */
    var graduatedWord by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val fullPool =
        remember(library, planCodes, scopeAll, learnedWords) {
            quizPool(library, if (scopeAll) null else planCodes, learnedWords)
        }
    // 错题本「只练这几个」：池子收到这批词，但仍旧先展示选型页，让用户挑题型
    val pool =
        remember(fullPool, startWords) {
            if (startWords.isEmpty()) {
                fullPool
            } else {
                startWords.mapNotNull { raw -> library?.words?.firstOrNull { it.word.equals(raw, ignoreCase = true) } }
            }
        }
    val speaker = rememberVikiSpeaker()

    LaunchedEffect(Unit) {
        if (syllables.isEmpty()) syllables = loadSyllables()
        if (images.isEmpty()) images = loadImages()
        if (examples.isEmpty()) examples = loadExamples()
        learnedWords = loadLearnedWords()
    }

    fun start(
        next: QuizMode,
        only: List<String>? = null,
    ) {
        val source =
            if (only.isNullOrEmpty()) {
                pool
            } else {
                // 只练指定词：词库里有条目的才出题，顺序沿用传入顺序
                only.mapNotNull { raw -> library?.words?.firstOrNull { it.word.equals(raw, ignoreCase = true) } }
            }
        val qs =
            buildQuestions(
                source,
                next,
                syllables,
                images,
                examples,
                count = VikiQuizLevel.quizCount(ctx),
                options = VikiQuizLevel.optionCount(ctx),
                fallbackPool = library?.words.orEmpty(),
            )
        wrongWords = emptyList()
        mode = next
        questions = qs
        index = 0
        correct = 0
        finished = qs.isEmpty()
    }

    // 错题本「拼一拼」上来就开考，不必先选题型；library 还没加载好时等它
    LaunchedEffect(library, startMode, startWords) {
        if (library != null && startMode != null && startWords.isNotEmpty() && mode == null && questions.isEmpty()) {
            start(startMode, startWords)
        }
    }

    /** 只练本轮答错的词：词库里有对应条目才练 */
    fun restartWrong() {
        val words = wrongWords.mapNotNull { raw -> library?.words?.firstOrNull { it.word.equals(raw, ignoreCase = true) } }
        if (words.isEmpty()) return
        val qs =
            buildQuestions(
                words,
                mode ?: QuizMode.CHOICE,
                syllables,
                images,
                examples,
                count = words.size,
                options = VikiQuizLevel.optionCount(ctx),
                fallbackPool = library?.words.orEmpty(),
            )
        questions = qs
        index = 0
        correct = 0
        wrongWords = emptyList()
        finished = qs.isEmpty()
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(colors.background)
                // 小测没有 Scaffold，必须自己让开状态栏与手势条，否则进度条会跑到状态栏后面
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = dims.screenEdge),
    ) {
        when {
            mode == null ->
                QuizChooser(
                    poolSize = pool.size,
                    hasPlan = planCodes.isNotEmpty() && startWords.isEmpty(),
                    scopeAll = scopeAll,
                    onScopeAll = { scopeAll = it },
                    onPick = ::start,
                    onBack = onExit,
                )
            finished ->
                QuizResult(
                    correct = correct,
                    total = questions.size,
                    wrongWords = wrongWords,
                    onRetry = { mode?.let { start(it) } },
                    onRetryWrong = ::restartWrong,
                    onExit = onExit,
                )
            else ->
                QuizRunner(
                    question = questions[index],
                    mode = mode!!,
                    index = index,
                    total = questions.size,
                    speaker = speaker,
                    onAnswer = { ok ->
                        val word = questions[index].word
                        val output =
                            mode == QuizMode.SPELL ||
                                mode == QuizMode.UNSCRAMBLE ||
                                mode == QuizMode.DICTATION ||
                                mode == QuizMode.SYLLABLE
                        if (ok) {
                            correct++
                            scope.launch {
                                if (output) {
                                    if (VikiWeak.markOutputRight(ctx, word)) graduatedWord = word
                                } else {
                                    VikiWeak.markRecognized(ctx, word)
                                }
                            }
                        } else {
                            wrongWords = (wrongWords + word).distinct()
                            scope.launch {
                                if (output) VikiWeak.markOutputWrong(ctx, word) else VikiWeak.markRecognizedWrong(ctx, word)
                            }
                        }
                        if (index + 1 >= questions.size) {
                            finished = true
                        } else {
                            index++
                        }
                    },
                    onQuit = { confirmQuit = true },
                )
        }
        if (confirmQuit) {
            AlertDialog(
                onDismissRequest = { confirmQuit = false },
                title = { Text("还没考完，要走吗？") },
                text = { Text(if (index > 0) "已经做了 $index 题，走了这次成绩就不算了。" else "走了这次就不算了。") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            confirmQuit = false
                            onExit()
                        },
                    ) { Text("退出") }
                },
                dismissButton = { TextButton(onClick = { confirmQuit = false }) { Text("接着做") } },
            )
        }

        // 毕业提示（§3.2 第 5 条）：拼一拼里跨天拼对第 2 次时轻提示
        graduatedWord?.let { word ->
            LaunchedEffect(word) {
                kotlinx.coroutines.delay(2200)
                graduatedWord = null
            }
            Box(
                modifier =
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = dims.space24)
                        .clip(RoundedCornerShape(dims.tagCorner))
                        .background(colors.accentGreen)
                        .padding(horizontal = dims.space16, vertical = dims.space8),
            ) {
                Text("「$word」毕业啦", style = MaterialTheme.vikiType.caption.copy(fontSize = 16.sp), color = Color.White)
            }
        }
    }
}

@Composable
private fun QuizChooser(
    poolSize: Int,
    hasPlan: Boolean,
    scopeAll: Boolean,
    onScopeAll: (Boolean) -> Unit,
    onPick: (QuizMode) -> Unit,
    onBack: () -> Unit,
) {
    val colors = MaterialTheme.vikiColors
    val dims = MaterialTheme.vikiDimens
    val ctx = LocalContext.current
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(dims.cardGap),
    ) {
        Spacer(Modifier.height(dims.space24))
        Text("小测", style = MaterialTheme.vikiType.pageTitle, color = colors.primary)
        if (hasPlan) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                ScopeChip("当前计划", selected = !scopeAll, modifier = Modifier.weight(1f)) { onScopeAll(false) }
                ScopeChip("全部已学", selected = scopeAll, modifier = Modifier.weight(1f)) { onScopeAll(true) }
            }
        }
        Text(
            if (poolSize == 0) "词书还没导入，先去词书页看看" else "共 $poolSize 个词可以练，一次 ${VikiQuizLevel.quizCount(ctx)} 题",
            style = MaterialTheme.vikiType.caption,
            color = colors.textSecondary,
        )
        Text(
            "小测只练习：不计学习时长，也不改复习时间",
            style = MaterialTheme.vikiType.caption,
            color = colors.textTertiary,
        )
        // 题型改成两列，八种题型一屏能看全，不用滚半天才找到底部的按钮
        QuizMode.entries.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(dims.cardGap), modifier = Modifier.fillMaxWidth()) {
                pair.forEach { m ->
                    VikiCard(modifier = Modifier.weight(1f).clickable(enabled = poolSize > 0) { onPick(m) }) {
                        Text(m.label, style = MaterialTheme.vikiType.definition.copy(fontSize = 21.sp), color = colors.textPrimary)
                        Text(m.hint, style = MaterialTheme.vikiType.caption.copy(fontSize = 14.sp), color = colors.textSecondary)
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        VikiSecondaryButton(text = "回首页", onClick = onBack)
        Spacer(Modifier.height(dims.space24))
    }
}

@Composable
private fun ScopeChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.vikiColors
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            modifier
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(if (selected) colors.primary else colors.surface)
                .border(1.dp, colors.outline, RoundedCornerShape(16.dp))
                .clickable { onClick() },
    ) {
        Text(
            label,
            style = MaterialTheme.vikiType.caption.copy(fontSize = 17.sp),
            color = if (selected) Color.White else colors.textPrimary,
        )
    }
}

@Composable
internal fun QuizRunner(
    question: QuizQuestion,
    mode: QuizMode,
    index: Int,
    total: Int,
    speaker: VikiSpeaker,
    onAnswer: (Boolean) -> Unit,
    onQuit: () -> Unit,
    /** 一律用「退出」，不再区分小测/学习（更短更轻） */
    quitLabel: String = "退出",
    /** 学习会话自己画了进度条，这里关掉避免两行 */
    showProgress: Boolean = true,
) {
    val colors = MaterialTheme.vikiColors
    val dims = MaterialTheme.vikiDimens
    var chosen by remember(question) { mutableStateOf(-1) }
    var revealed by remember(question) { mutableStateOf(false) }
    val shake = remember(question) { Animatable(0f) }
    var spelled by remember(question) { mutableStateOf("") }
    var spellChecked by remember(question) { mutableStateOf(false) }
    // 乱序拼词：已点选的字母块下标（按点选顺序）与是否已判过
    var picked by remember(question) { mutableStateOf<List<Int>>(emptyList()) }
    var unscrambleChecked by remember(question) { mutableStateOf(false) }
    // 看图选词：图片解码结果
    var bitmap by remember(question) { mutableStateOf<ImageBitmap?>(null) }
    val coroutineScope = rememberCoroutineScope()

    // 答对/答错给一声短音效（音效开关关掉就不响）
    val beepCtx = LocalContext.current
    val answer: (Boolean) -> Unit = { ok ->
        VikiBeep.play(beepCtx, ok)
        VikiStars.bump(beepCtx, ok)
        onAnswer(ok)
    }

    // 拼写提示：入门/标准给「首字母已填」，挑战不给（听写本来也不给）
    val spellHintFirst =
        mode == QuizMode.SPELL && VikiQuizLevel.current(beepCtx) != QuizLevel.HARD
    val spellTypedTarget = if (spellHintFirst) question.word.drop(1) else question.word

    // 应读尽读：进题自动读一遍（音效开关关掉时 speak 自己会静音）
    // 听音/听写这类靠耳朵的题必须读；选择题（题面就是单词）、拼写题（听到读音再动手拼）
    // 也按「读和写是两回事」默认读。看图/例句/看中文选英文不自动读——会直接把英文答案念出来。
    LaunchedEffect(question) {
        if (mode == QuizMode.LISTEN ||
            mode == QuizMode.DICTATION ||
            mode == QuizMode.CHOICE ||
            mode == QuizMode.SPELL ||
            mode == QuizMode.SYLLABLE
        ) {
            speaker.speak(question.word)
        }
    }

    // 看图选词：只解一次图，失败保持空图不崩溃
    LaunchedEffect(question, mode) {
        if (mode == QuizMode.IMAGE && question.image.isNotBlank()) {
            bitmap =
                runCatching {
                    val dir = CollectionManager.withCol { media.dir }
                    val file = File(dir, question.image)
                    withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() }
                }.getOrNull()
        }
    }

    // 顶栏与底部操作区钉住，只有中间的题面/作答区滚动：按钮位置不随题目长短乱跳
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(dims.cardGap)) {
        if (showProgress) {
            Spacer(Modifier.height(dims.space12))
            // 顶栏：左侧轻量退出 + 中间进度胶囊 + 右侧 7/10（退出不做成大按钮）
            Row(verticalAlignment = Alignment.CenterVertically) {
                VikiQuitChip(text = quitLabel, onClick = onQuit)
                Spacer(Modifier.width(dims.space8))
                VikiPillProgress(
                    progress = (index.toFloat() + 1f) / total,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(dims.space12))
                Text("${index + 1}/$total", style = MaterialTheme.vikiType.caption, color = colors.textSecondary)
            }
        }

        // 中间区：只有这里随内容滚动
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(dims.cardGap),
        ) {
        VikiCard {
            when (mode) {
                QuizMode.CHOICE -> {
                    Text(
                        question.word,
                        style = MaterialTheme.vikiType.wordMedium.copy(fontSize = 40.sp),
                        color = colors.textPrimary,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                    )
                    // 题面就是这个词，读出来不泄题：给个小喇叭，方便听音记形
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = dims.space8),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier =
                                Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(colors.primarySoft)
                                    .clickable { speaker.speak(question.word, force = true) },
                        ) {
                            Text("🔊", style = MaterialTheme.vikiType.caption.copy(fontSize = 26.sp))
                        }
                        Spacer(Modifier.width(dims.space12))
                        Text("听一听", style = MaterialTheme.vikiType.exampleCn, color = colors.primary)
                    }
                    Text(
                        question.pos.ifBlank { " " },
                        style = MaterialTheme.vikiType.caption,
                        color = colors.textTertiary,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                    )
                }
                QuizMode.LISTEN -> {
                    // 只给声音：大喇叭按钮，点一下再听一遍；答完才揭晓是哪个词
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier =
                                Modifier
                                    .size(96.dp)
                                    .clip(CircleShape)
                                    .background(colors.primarySoft)
                                    .clickable { speaker.speak(question.word, force = true) },
                        ) {
                            Text("🔊", style = MaterialTheme.vikiType.wordMedium.copy(fontSize = 40.sp))
                        }
                    }
                    Text(
                        if (revealed) question.word else "点喇叭再听一遍",
                        style = MaterialTheme.vikiType.caption.copy(fontSize = if (revealed) 26.sp else 15.sp),
                        color = if (revealed) colors.primary else colors.textSecondary,
                        modifier = Modifier.fillMaxWidth().padding(top = dims.space8),
                        textAlign = TextAlign.Center,
                    )
                }
                QuizMode.IMAGE -> {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        val bmp = bitmap
                        if (bmp != null) {
                            Image(
                                bitmap = bmp,
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier =
                                    Modifier
                                        .heightIn(max = 240.dp)
                                        .clip(RoundedCornerShape(dims.innerCorner)),
                            )
                        } else {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier =
                                    Modifier
                                        .size(200.dp)
                                        .clip(RoundedCornerShape(dims.innerCorner))
                                        .background(colors.primarySoft),
                            ) {
                                Text("图片加载中…", style = MaterialTheme.vikiType.caption, color = colors.textTertiary)
                            }
                        }
                    }
                    Text(
                        "看图，选出对应的英文单词",
                        style = MaterialTheme.vikiType.caption,
                        color = colors.textSecondary,
                        modifier = Modifier.fillMaxWidth().padding(top = dims.space8),
                        textAlign = TextAlign.Center,
                    )
                }
                QuizMode.CN_EN -> {
                    Text(
                        question.cn,
                        style = MaterialTheme.vikiType.definition.copy(fontSize = 30.sp),
                        color = colors.textPrimary,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        question.pos.ifBlank { " " },
                        style = MaterialTheme.vikiType.caption,
                        color = colors.textTertiary,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        "选出对应的英文单词",
                        style = MaterialTheme.vikiType.caption,
                        color = colors.textSecondary,
                        modifier = Modifier.fillMaxWidth().padding(top = dims.space8),
                        textAlign = TextAlign.Center,
                    )
                }
                QuizMode.DICTATION -> {
                    // 只给声音，不给中文、不给首字母：听出来再拼，比「拼写」难一档
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier =
                                Modifier
                                    .size(96.dp)
                                    .clip(CircleShape)
                                    .background(colors.primarySoft)
                                    .clickable { speaker.speak(question.word, force = true) },
                        ) {
                            Text("🔊", style = MaterialTheme.vikiType.wordMedium.copy(fontSize = 40.sp))
                        }
                    }
                    Text(
                        if (revealed) question.word else "点喇叭，把听到的单词写出来",
                        style = MaterialTheme.vikiType.caption.copy(fontSize = if (revealed) 26.sp else 15.sp),
                        color = if (revealed) colors.primary else colors.textSecondary,
                        modifier = Modifier.fillMaxWidth().padding(top = dims.space8),
                        textAlign = TextAlign.Center,
                    )
                }
                QuizMode.SPELL -> {
                    Text(
                        question.cn,
                        style = MaterialTheme.vikiType.definition.copy(fontSize = 28.sp),
                        color = colors.textPrimary,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        question.pos.ifBlank { " " },
                        style = MaterialTheme.vikiType.caption,
                        color = colors.textTertiary,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = dims.space8),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier =
                                Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(colors.primarySoft)
                                    .clickable { speaker.speak(question.word, force = true) },
                        ) {
                            Text("🔊", style = MaterialTheme.vikiType.caption.copy(fontSize = 26.sp))
                        }
                        Spacer(Modifier.width(dims.space12))
                        Text(
                            "听一听",
                            style = MaterialTheme.vikiType.exampleCn,
                            color = colors.primary,
                        )
                    }
                    Text(
                        "首字母 ${question.word.first()} · ${question.word.length} 个字母" +
                            syllableChunks(question.word, question.syllable)
                                .takeIf { it.size > 1 }
                                ?.let { " · ${it.size} 个音节" }
                                .orEmpty(),
                        style = MaterialTheme.vikiType.caption,
                        color = colors.textSecondary,
                        modifier = Modifier.fillMaxWidth().padding(top = dims.space8),
                        textAlign = TextAlign.Center,
                    )
                }
                QuizMode.EXAMPLE -> {
                    Text(
                        question.exampleBlank,
                        style = MaterialTheme.vikiType.exampleEn.copy(fontSize = 24.sp),
                        color = colors.textPrimary,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                    )
                    if (revealed) {
                        // 答完回显整句 + 中文，把这一句完整读一遍
                        Text(
                            question.exampleFull,
                            style = MaterialTheme.vikiType.exampleEn.copy(fontSize = 18.sp),
                            color = colors.textSecondary,
                            modifier = Modifier.fillMaxWidth().padding(top = dims.space8),
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            question.exampleCn,
                            style = MaterialTheme.vikiType.exampleCn,
                            color = colors.textTertiary,
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            textAlign = TextAlign.Center,
                        )
                        // 已经揭晓，读整句不再泄题：给个喇叭，跟着读一遍
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = dims.space8),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier =
                                    Modifier
                                        .size(56.dp)
                                        .clip(CircleShape)
                                        .background(colors.primarySoft)
                                        .clickable {
                                            speaker.speak(
                                                question.exampleFull.ifBlank { question.word },
                                                force = true,
                                            )
                                        },
                            ) {
                                Text("🔊", style = MaterialTheme.vikiType.caption.copy(fontSize = 26.sp))
                            }
                            Spacer(Modifier.width(dims.space12))
                            Text("读整句", style = MaterialTheme.vikiType.exampleCn, color = colors.primary)
                        }
                    }
                }
                // 音节拼词的中文题面、喇叭、答案槽都画在作答区，题面这一层不重复
                QuizMode.SYLLABLE -> Unit
                QuizMode.UNSCRAMBLE -> {
                    Text(
                        question.cn,
                        style = MaterialTheme.vikiType.definition.copy(fontSize = 28.sp),
                        color = colors.textPrimary,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        question.pos.ifBlank { " " },
                        style = MaterialTheme.vikiType.caption,
                        color = colors.textTertiary,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = dims.space8),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier =
                                Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(colors.primarySoft)
                                    .clickable { speaker.speak(question.word, force = true) },
                        ) {
                            Text("🔊", style = MaterialTheme.vikiType.caption.copy(fontSize = 26.sp))
                        }
                        Spacer(Modifier.width(dims.space12))
                        Text("听一听，再点字母", style = MaterialTheme.vikiType.exampleCn, color = colors.primary)
                    }
                }
            }
        }

        when (mode) {
            QuizMode.SPELL, QuizMode.DICTATION -> {
                SpellBoxes(
                    word = question.word,
                    syllable = question.syllable,
                    value = spelled,
                    enabled = !spellChecked,
                    speaker = speaker,
                    givenFirst = spellHintFirst,
                )
                if (!spellChecked) {
                    // 自绘键盘：只收单词里可能出现的字符，长度不超过待填位数；点字母念字母音
                    VikiKeyboard(
                        enabled = true,
                        onKey = { key ->
                            val next = spelled + key
                            if (next.length <= spellTypedTarget.length) spelled = next
                        },
                        onBackspace = { spelled = spelled.dropLast(1) },
                        speaker = speaker,
                    )
                }
            }
            QuizMode.UNSCRAMBLE -> {
                val letters = question.letters
                val slots = question.word.length
                // 答案格：点已填的格子可以退回到那一格
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    repeat(slots) { i ->
                        val letter = picked.getOrNull(i)?.let { letters[it].toString() } ?: ""
                        val isCurrent = !unscrambleChecked && i == picked.size
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .heightIn(min = 52.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colors.surface)
                                    .border(
                                        width = if (isCurrent) 2.dp else 1.dp,
                                        color = if (isCurrent) colors.primary else colors.outline,
                                        shape = RoundedCornerShape(12.dp),
                                    ).clickable(enabled = !unscrambleChecked && picked.size > i) {
                                        picked = picked.take(i)
                                    },
                        ) {
                            Text(
                                letter,
                                style =
                                    MaterialTheme.vikiType.definition.copy(
                                        fontSize = 26.sp,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                color = colors.textPrimary,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(dims.space12))
                // 字母块：一行 7 个，点一个进一格
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    letters.indices.chunked(7).forEach { rowIdx ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            rowIdx.forEach { idx ->
                                val used = picked.contains(idx)
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier =
                                        Modifier
                                            .weight(1f)
                                            .heightIn(min = 52.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (used) colors.background else colors.primarySoft)
                                            .border(1.dp, colors.outline, RoundedCornerShape(12.dp))
                                            .clickable(enabled = !unscrambleChecked && !used) { picked = picked + idx },
                                ) {
                                    Text(
                                        letters[idx].toString(),
                                        style =
                                            MaterialTheme.vikiType.definition.copy(
                                                fontSize = 24.sp,
                                                fontWeight = FontWeight.Bold,
                                            ),
                                        color = if (used) colors.textTertiary else colors.textPrimary,
                                    )
                                }
                            }
                            repeat(7 - rowIdx.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            QuizMode.SYLLABLE -> {
                val blocks = question.syllableBlocks
                val choices = question.syllableChoices
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        question.cn,
                        style = MaterialTheme.vikiType.exampleEn.copy(fontSize = 22.sp),
                        color = colors.textPrimary,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier =
                                Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(colors.primarySoft)
                                    .clickable { speaker.speak(question.word, force = true) },
                        ) {
                            Text("🔊", style = MaterialTheme.vikiType.caption.copy(fontSize = 22.sp))
                        }
                        Spacer(Modifier.width(dims.space8))
                        Text("听一听，再按顺序点音节", style = MaterialTheme.vikiType.exampleCn, color = colors.primary)
                    }
                    // 答案槽：一个音节一格，按顺序填
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        repeat(blocks.size) { i ->
                            val filled = picked.getOrNull(i)?.let { choices.getOrElse(it) { "" } }.orEmpty()
                            val isCurrent = !unscrambleChecked && i == picked.size
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .heightIn(min = 52.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(colors.surface)
                                        .border(
                                            width = if (isCurrent) 2.dp else 1.dp,
                                            color = if (isCurrent) colors.primary else colors.outline,
                                            shape = RoundedCornerShape(12.dp),
                                        ).clickable(enabled = !unscrambleChecked && picked.size > i) { picked = picked.take(i) },
                            ) {
                                Text(
                                    filled,
                                    style =
                                        MaterialTheme.vikiType.definition.copy(
                                            fontSize = 24.sp,
                                            fontWeight = FontWeight.Bold,
                                        ),
                                    color = colors.textPrimary,
                                )
                            }
                        }
                    }
                    // 候选音节：正确块 + 混淆块，一行 4 个
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        choices.indices.chunked(4).forEach { rowIdx ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                rowIdx.forEach { idx ->
                                    val used = picked.contains(idx)
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier =
                                            Modifier
                                                .weight(1f)
                                                .heightIn(min = 52.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(if (used) colors.background else colors.primarySoft)
                                                .border(1.dp, colors.outline, RoundedCornerShape(12.dp))
                                                .clickable(enabled = !unscrambleChecked && !used) { picked = picked + idx },
                                    ) {
                                        Text(
                                            choices[idx],
                                            style =
                                                MaterialTheme.vikiType.definition.copy(
                                                    fontSize = 20.sp,
                                                    fontWeight = FontWeight.Bold,
                                                ),
                                            color = if (used) colors.textTertiary else colors.textPrimary,
                                        )
                                    }
                                }
                                repeat(4 - rowIdx.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
            else -> {
                // 选择题 / 听音辨义选的是中文意思；看图选词选的是英文单词
                val englishOptions = mode == QuizMode.IMAGE || mode == QuizMode.EXAMPLE || mode == QuizMode.CN_EN
                val rightAnswer = if (englishOptions) question.word else question.cn
                question.options.forEachIndexed { i, option ->
                    val isRight = option == rightAnswer
                    val isChosen = revealed && i == chosen
                    val marked = revealed && (isRight || isChosen)
                    val bg =
                        when {
                            !revealed -> colors.surface
                            isRight -> colors.ratingGood
                            isChosen -> colors.ratingAgain
                            else -> colors.surface
                        }
                    // 选项卡和喇叭是两个框：喇叭在卡片外面，点喇叭不会顺带选中这一项
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().offset(x = shake.value.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .heightIn(min = 64.dp)
                                    .clip(RoundedCornerShape(dims.innerCorner))
                                    .background(bg)
                                    .border(1.dp, colors.outline, RoundedCornerShape(dims.innerCorner))
                                    .clickable(enabled = !revealed) {
                                        chosen = i
                                        revealed = true
                                        if (!isRight) {
                                            // 答错：柔红 + 抖动 120ms，不出现「错」字
                                            coroutineScope.launch {
                                                shake.animateTo(8f, tween(60))
                                                shake.animateTo(-8f, tween(60))
                                                shake.animateTo(0f, tween(60))
                                            }
                                        }
                                    }.padding(horizontal = dims.space16, vertical = dims.space12),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier =
                                    Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(colors.primarySoft),
                            ) {
                                Text("${i + 1}", style = MaterialTheme.vikiType.caption, color = colors.primaryDark)
                            }
                            Spacer(Modifier.width(dims.space12))
                            Text(
                                option,
                                style =
                                    if (englishOptions) {
                                        MaterialTheme.vikiType.wordMedium.copy(fontSize = 24.sp)
                                    } else {
                                        MaterialTheme.vikiType.exampleEn.copy(fontSize = 22.sp)
                                    },
                                color = colors.textPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            // 不写提示语，直接把对错打在选项右侧（勾/叉）
                            if (marked) {
                                Spacer(Modifier.width(dims.space8))
                                Text(
                                    if (isRight) "✓" else "✗",
                                    style = MaterialTheme.vikiType.definition.copy(fontSize = 24.sp),
                                    color = if (isRight) colors.accentGreen else colors.errorSoft,
                                )
                            }
                        }
                        // 中文选项给个喇叭：一年级不认字也能点着听；英文选项不读，念出来等于送读音
                        if (!englishOptions) {
                            Spacer(Modifier.width(dims.space8))
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier =
                                    Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(dims.innerCorner))
                                        .background(colors.surface)
                                        .border(1.dp, colors.outline, RoundedCornerShape(dims.innerCorner))
                                        .clickable { speaker.speak(option, force = true) },
                            ) {
                                Text("🔊", style = MaterialTheme.vikiType.caption.copy(fontSize = 22.sp))
                            }
                        }
                    }
                }
            }
            }
            Spacer(Modifier.height(dims.space8))
        }

        // 底部固定操作区：不论题面多长，按钮始终在同一高度
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(dims.space8),
        ) {
            when (mode) {
                QuizMode.SPELL, QuizMode.DICTATION -> {
                    if (!spellChecked) {
                        VikiPrimaryButton(
                            text = "检查",
                            enabled = spelled.length >= spellTypedTarget.length,
                            onClick = { spellChecked = true },
                        )
                    } else if ((if (spellHintFirst) question.word.take(1) + spelled else spelled)
                            .equals(question.word, ignoreCase = true)
                    ) {
                        Text("写对啦", style = MaterialTheme.vikiType.exampleCn, color = colors.accentGreen)
                        VikiPrimaryButton(text = "下一题", onClick = { answer(true) })
                    } else {
                        Text(
                            "再试一次，正确是 ${question.word}",
                            style = MaterialTheme.vikiType.exampleCn,
                            color = colors.errorSoft,
                        )
                        // 单音节词（bus）不显示，只有真能拆（Mon-day）才有帮助
                        if (question.syllable.contains('-')) {
                            Text(
                                "分音节：${question.syllable.replace("-", " · ")}",
                                style = MaterialTheme.vikiType.caption.copy(fontSize = 18.sp),
                                color = colors.textSecondary,
                            )
                        }
                        VikiPrimaryButton(
                            text = "再拼一次",
                            onClick = {
                                spelled = ""
                                spellChecked = false
                            },
                        )
                        VikiSecondaryButton(text = "算了，下一题", onClick = { answer(false) })
                    }
                }

                QuizMode.SYLLABLE -> {
                    val built = picked.joinToString("") { question.syllableChoices.getOrElse(it) { "" } }
                    val target = question.syllableBlocks.joinToString("")
                    if (!unscrambleChecked) {
                        VikiPrimaryButton(
                            text = "检查",
                            enabled = picked.size == question.syllableBlocks.size,
                            onClick = { unscrambleChecked = true },
                        )
                    } else if (built.equals(target, ignoreCase = true)) {
                        Text("拼对啦", style = MaterialTheme.vikiType.exampleCn, color = colors.accentGreen)
                        VikiPrimaryButton(text = "下一题", onClick = { answer(true) })
                    } else {
                        Text(
                            "再试试，正确是 ${question.syllableBlocks.joinToString("-")}",
                            style = MaterialTheme.vikiType.exampleCn,
                            color = colors.errorSoft,
                        )
                        VikiPrimaryButton(
                            text = "再拼一次",
                            onClick = {
                                picked = emptyList()
                                unscrambleChecked = false
                            },
                        )
                        VikiSecondaryButton(text = "算了，下一题", onClick = { answer(false) })
                    }
                }

                QuizMode.UNSCRAMBLE -> {
                    val built = picked.map { question.letters.getOrElse(it) { ' ' } }.joinToString("")
                    if (!unscrambleChecked) {
                        VikiPrimaryButton(
                            text = "检查",
                            enabled = picked.size == question.word.length,
                            onClick = { unscrambleChecked = true },
                        )
                    } else if (built.equals(question.word, ignoreCase = true)) {
                        Text("拼对啦", style = MaterialTheme.vikiType.exampleCn, color = colors.accentGreen)
                        VikiPrimaryButton(text = "下一题", onClick = { answer(true) })
                    } else {
                        Text(
                            "再试试，正确是 ${question.word}",
                            style = MaterialTheme.vikiType.exampleCn,
                            color = colors.errorSoft,
                        )
                        VikiPrimaryButton(
                            text = "再拼一次",
                            onClick = {
                                picked = emptyList()
                                unscrambleChecked = false
                            },
                        )
                        VikiSecondaryButton(text = "算了，下一题", onClick = { answer(false) })
                    }
                }

                else -> {
                    if (revealed) {
                        val rightAnswer =
                            if (mode == QuizMode.IMAGE || mode == QuizMode.EXAMPLE || mode == QuizMode.CN_EN) {
                                question.word
                            } else {
                                question.cn
                            }
                        val isRight = question.options.getOrNull(chosen) == rightAnswer
                        if (isRight) {
                            Text("答对啦", style = MaterialTheme.vikiType.exampleCn, color = colors.accentGreen)
                            if (mode == QuizMode.IMAGE || mode == QuizMode.EXAMPLE || mode == QuizMode.CN_EN) {
                                // 看图答对后补上中文释义与英文，形成一次完整记忆
                                Text(
                                    "${question.word} · ${question.cn}",
                                    style = MaterialTheme.vikiType.caption.copy(fontSize = 18.sp),
                                    color = colors.textSecondary,
                                )
                            }
                        }
                        // 答错不写字、不要求重选：只看选项上的红叉与绿勾
                        VikiPrimaryButton(text = "下一题", onClick = { answer(isRight) })
                    }
                }
            }
        }
    }
}

/**
 * 把音节串拆成可用的分块（Mon-day → [Mon, day]）。
 * 只有「含连字符、且去掉连字符后与单词完全一致」才认，避免音节表与词对不上时错位。
 */
private fun syllableChunks(
    word: String,
    syllable: String,
): List<String> {
    if (!syllable.contains('-')) return emptyList()
    val parts = syllable.split('-').filter { it.isNotBlank() }
    if (parts.size < 2) return emptyList()
    if (!parts.joinToString("").equals(word, ignoreCase = true)) return emptyList()
    return parts
}

/** 字母格：每位 48×56dp，当前格描边主色，已填字 32sp（UI_SPEC §5.5） */
@Composable
private fun SpellBoxes(
    word: String,
    syllable: String,
    value: String,
    enabled: Boolean,
    speaker: VikiSpeaker,
    /** 首字母已给（只读，灰字），输入从第 2 位开始 */
    givenFirst: Boolean = false,
) {
    // 输入位与「词里的第几个字母」错开一位
    fun letterAt(i: Int): String =
        if (givenFirst && i == 0) {
            word.getOrNull(0)?.toString().orEmpty()
        } else {
            value.getOrNull(if (givenFirst) i - 1 else i)?.toString().orEmpty()
        }

    fun isCurrentAt(i: Int): Boolean {
        if (!enabled) return false
        if (givenFirst && i == 0) return false
        return i == value.length + (if (givenFirst) 1 else 0)
    }

    val colors = MaterialTheme.vikiColors
    val chunks = syllableChunks(word, syllable)
    Box {
        if (chunks.size >= 2) {
            // 多音节：按音节分区，一块一块拼；每块上方一个小喇叭只读这个音节
            Row(
                horizontalArrangement = Arrangement.spacedBy(26.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                var offset = 0
                chunks.forEach { chunk ->
                    val start = offset
                    offset += chunk.length
                    Column(modifier = Modifier.weight(chunk.length.toFloat())) {
                        Row(
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(CircleShape)
                                    .clickable(enabled = enabled) { speaker.speak(chunk, force = true) }
                                    .padding(vertical = 2.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.size(30.dp).clip(CircleShape).background(colors.primarySoft),
                            ) {
                                Text("🔊", style = MaterialTheme.vikiType.caption.copy(fontSize = 14.sp))
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            chunk.indices.forEach { j ->
                                val i = start + j
                                val letter = letterAt(i)
                                val isCurrent = isCurrentAt(i)
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier =
                                        Modifier
                                            .weight(1f)
                                            .heightIn(min = 56.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(colors.surface)
                                            .border(
                                                width = if (isCurrent) 2.dp else 1.dp,
                                                color = if (isCurrent) colors.primary else colors.outline,
                                                shape = RoundedCornerShape(12.dp),
                                            ),
                                ) {
                                    if (letter.isEmpty()) {
                                        // 空位给一条淡灰短线（灰影占位），比纯空白更像「待填」
                                        Box(Modifier.width(18.dp).height(2.dp).background(colors.outline))
                                    } else {
                                        Text(
                                            letter,
                                            style =
                                                MaterialTheme.vikiType.definition.copy(
                                                    fontSize = 28.sp,
                                                    fontWeight = FontWeight.Bold,
                                                ),
                                            color = if (givenFirst && i == 0) colors.textTertiary else colors.textPrimary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                word.indices.forEach { i ->
                    val letter = letterAt(i)
                    val isCurrent = isCurrentAt(i)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier =
                            Modifier
                                .weight(1f)
                                .heightIn(min = 56.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.surface)
                                .border(
                                    width = if (isCurrent) 2.dp else 1.dp,
                                    color = if (isCurrent) colors.primary else colors.outline,
                                    shape = RoundedCornerShape(12.dp),
                                ),
                    ) {
                        if (letter.isEmpty()) {
                            Box(Modifier.width(20.dp).height(2.dp).background(colors.outline))
                        } else {
                            Text(
                                letter,
                                style = MaterialTheme.vikiType.definition.copy(fontSize = 32.sp, fontWeight = FontWeight.Bold),
                                color = if (givenFirst && i == 0) colors.textTertiary else colors.textPrimary,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 自绘 QWERTY 键盘（FEATURE_SPEC §8.5）：拼写/听写一律不用系统输入法——
 * 系统联想、候选词、语音输入都由输入法 App 控制，应用层关不掉，换机即失效。
 * 只做小写字母，不给 Shift；退格 / 空格 / - / ' 同层。
 */
@Composable
private fun VikiKeyboard(
    enabled: Boolean,
    onKey: (String) -> Unit,
    onBackspace: () -> Unit,
    /** 点字母时念一遍字母音（辅助不认字母的低龄用户），可空 */
    speaker: VikiSpeaker? = null,
) {
    val haptic = LocalHapticFeedback.current
    val tap: (() -> Unit) -> Unit = { action ->
        if (enabled) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            action()
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        listOf("qwertyuiop", "asdfghjkl", "zxcvbnm").forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                val pad = (10 - row.length) / 2f
                if (pad > 0f) Spacer(Modifier.weight(pad))
                row.forEach { c ->
                    KeyCap(c.toString(), enabled) {
                        tap {
                            speaker?.speak(c.toString(), force = true)
                            onKey(c.toString())
                        }
                    }
                }
                if (pad > 0f) Spacer(Modifier.weight(pad))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            KeyCap("空格", enabled, Modifier.weight(3f)) { tap { onKey(" ") } }
            KeyCap("-", enabled) { tap { onKey("-") } }
            KeyCap("'", enabled) { tap { onKey("'") } }
            KeyCap("⌫", enabled, Modifier.weight(1.4f)) { tap { onBackspace() } }
        }
    }
}

@Composable
private fun RowScope.KeyCap(
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier.weight(1f),
    action: () -> Unit,
) {
    val colors = MaterialTheme.vikiColors
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            modifier
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (enabled) colors.primarySoft else colors.surface)
                .border(1.dp, colors.outline, RoundedCornerShape(10.dp))
                .clickable(enabled = enabled) { action() },
    ) {
        Text(
            label,
            style = MaterialTheme.vikiType.exampleCn.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold),
            color = if (enabled) colors.textPrimary else colors.textTertiary,
        )
    }
}

@Composable
private fun QuizResult(
    correct: Int,
    total: Int,
    wrongWords: List<String> = emptyList(),
    onRetry: () -> Unit,
    onRetryWrong: () -> Unit,
    onExit: () -> Unit,
) {
    val colors = MaterialTheme.vikiColors
    val dims = MaterialTheme.vikiDimens
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(dims.cardGap),
    ) {
        Spacer(Modifier.height(dims.space24))
        VikiCard {
            Text("小测完成", style = MaterialTheme.vikiType.pageTitle, color = colors.textPrimary)
            Text(
                "答对 $correct / $total",
                style = MaterialTheme.vikiType.wordMedium.copy(fontSize = 40.sp),
                color = colors.primary,
                modifier = Modifier.padding(top = dims.space8),
            )
            Text(
                when {
                    total == 0 -> "还没有可以练的词"
                    correct == total -> "全对，太棒了"
                    correct * 2 >= total -> "不错，再练一遍会更熟"
                    else -> "慢慢来，多练几次就好"
                },
                style = MaterialTheme.vikiType.exampleCn,
                color = colors.textSecondary,
                modifier = Modifier.padding(top = dims.space8),
            )
        }
        if (wrongWords.isNotEmpty()) {
            VikiCard {
                Text(
                    "这几题错了：",
                    style = MaterialTheme.vikiType.exampleCn,
                    color = colors.textSecondary,
                )
                Text(
                    wrongWords.joinToString("、"),
                    style = MaterialTheme.vikiType.definition.copy(fontSize = 20.sp),
                    color = colors.textPrimary,
                    modifier = Modifier.padding(top = dims.space8),
                )
                Text(
                    "已经记进错题本，下次学习会安排复习；连对两次就自动划掉",
                    style = MaterialTheme.vikiType.caption,
                    color = colors.textTertiary,
                    modifier = Modifier.padding(top = dims.space8),
                )
            }
        }
        if (wrongWords.isNotEmpty()) {
            VikiPrimaryButton(text = "只练这几个", onClick = onRetryWrong)
        }
        Text(
            "小测不影响复习安排：考对的词也会按计划回来复习",
            style = MaterialTheme.vikiType.caption,
            color = colors.textTertiary,
        )
        VikiSecondaryButton(text = "再测一次", onClick = onRetry, enabled = total > 0)
        VikiSecondaryButton(text = "回首页", onClick = onExit)
        Spacer(Modifier.height(dims.space24))
    }
}
