// SPDX-License-Identifier: GPL-3.0-or-later
// Viki Words：学习会话（看词 → 释义 → 组内检测）。
//
// 这是「学习」这条线第一次带上题型层：不再只是把 Anki 复习卡翻来翻去，
// 而是一组 7 个词先各看一遍，再组内做一遍 4 选 1；检测通过的卡按 GOOD 结账，
// 没通过的按 AGAIN 结账（今天还会再来一次）并进错题本。
// 题面/样式沿用 UI_SPEC 与小测页已有构件，不新造视觉。
package com.ichi2.anki.viki.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ichi2.anki.CollectionManager
import com.ichi2.anki.CollectionManager.withCol
import com.ichi2.anki.report.WordReport
import com.ichi2.anki.viki.StudyWord
import com.ichi2.anki.viki.VikiStudy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.random.Random

/**
 * @param preferNew 首页「新词」格进来时 true（新卡排前面），「复习」格 false（按队列原顺序）
 * @param title 顶部显示的一行说明
 */
@Composable
fun VikiStudyScreen(
    library: VikiLibrary?,
    preferNew: Boolean,
    title: String,
    onExit: () -> Unit,
) {
    val colors = MaterialTheme.vikiColors
    val dims = MaterialTheme.vikiDimens
    val speaker = rememberVikiSpeaker()
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current

    var batch by remember { mutableStateOf<List<StudyWord>>(emptyList()) }
    var phase by remember { mutableStateOf(StudyPhase.LOADING) }
    var index by remember { mutableStateOf(0) }
    var correct by remember { mutableStateOf(0) }
    var wrongWords by remember { mutableStateOf<List<String>>(emptyList()) }
    var remaining by remember { mutableStateOf(0) }
    var loadedOnce by remember { mutableStateOf(false) }

    suspend fun load() {
        val next = withContext(Dispatchers.IO) { VikiStudy.nextBatch(preferNew) }
        batch = next
        index = 0
        correct = 0
        wrongWords = emptyList()
        remaining = withContext(Dispatchers.IO) { VikiStudy.remaining(ctx) }
        phase = if (next.isEmpty()) StudyPhase.DONE else StudyPhase.LEARN
    }

    LaunchedEffect(Unit) {
        if (!loadedOnce) {
            loadedOnce = true
            // 会话计时：时长用于报告页「学习时长」与家长每日限额
            WordReport.begin(ctx, "study")
            load()
        }
    }

    // 兜底：任何原因离开本页都结束会话（end 幂等，重复调用无副作用）
    DisposableEffect(Unit) {
        onDispose { WordReport.end(ctx, "back") }
    }

    val exitStudy = {
        WordReport.end(ctx, "back")
        onExit()
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(colors.background)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = dims.screenEdge),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(dims.cardGap),
        ) {
            Spacer(Modifier.height(dims.space12))
            Row(verticalAlignment = Alignment.CenterVertically) {
                VikiPillProgress(
                    progress =
                        if (phase == StudyPhase.QUIZ) {
                            (index.toFloat() + 1f) / batch.size.coerceAtLeast(1)
                        } else {
                            (index.toFloat() + 1f) / batch.size.coerceAtLeast(1)
                        },
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(dims.space12))
                Text(
                    if (phase == StudyPhase.DONE) "完成" else "${index + 1}/${batch.size}",
                    style = MaterialTheme.vikiType.caption,
                    color = colors.textSecondary,
                )
            }

            when (phase) {
                StudyPhase.LOADING ->
                    Text(
                        "正在取今天的词…",
                        style = MaterialTheme.vikiType.exampleCn,
                        color = colors.textSecondary,
                    )

                StudyPhase.LEARN -> {
                    val word = batch.getOrNull(index)
                    if (word == null) {
                        phase = StudyPhase.DONE
                    } else {
                        LearnPanel(
                            word = word,
                            title = title,
                            onSpeak = { speaker.speak(word.word) },
                            onNext = {
                                if (index + 1 >= batch.size) {
                                    index = 0
                                    phase = StudyPhase.QUIZ
                                } else {
                                    index += 1
                                }
                            },
                        )
                    }
                }

                StudyPhase.QUIZ -> {
                    val word = batch.getOrNull(index)
                    if (word == null) {
                        phase = StudyPhase.DONE
                    } else {
                        QuizPanel(
                            word = word,
                            options = remember(word) { buildCnOptions(word, library) },
                            onSpeak = { speaker.speak(word.word) },
                            onAnswered =
                                { ok ->
                                    WordReport.onAnswer(ctx, isNew = word.isNew, isCorrect = ok)
                                    if (ok) correct += 1 else wrongWords = wrongWords + word.word
                                    scope.launch {
                                        withContext(Dispatchers.IO) { VikiStudy.settle(ctx, word, ok) }
                                        index += 1
                                        if (index >= batch.size) {
                                            remaining = withContext(Dispatchers.IO) { VikiStudy.remaining(ctx) }
                                            phase = StudyPhase.DONE
                                        }
                                    }
                                },
                        )
                    }
                }

                StudyPhase.DONE -> {
                    Text(
                        if (batch.isEmpty()) "今天没有要学的卡了" else "这一组过完啦",
                        style = MaterialTheme.vikiType.wordMedium.copy(fontSize = 34.sp),
                        color = colors.textPrimary,
                    )
                    if (batch.isNotEmpty()) {
                        Text(
                            "看了 ${batch.size} 个词，检测通过 $correct 个" +
                                if (wrongWords.isEmpty()) "，全对！" else "，错了 ${wrongWords.size} 个",
                            style = MaterialTheme.vikiType.exampleCn,
                            color = colors.textSecondary,
                        )
                        if (wrongWords.isNotEmpty()) {
                            VikiCard {
                                Text("错的已进错题本", style = MaterialTheme.vikiType.caption, color = colors.textTertiary)
                                Text(
                                    wrongWords.joinToString(" · "),
                                    style = MaterialTheme.vikiType.exampleEn.copy(fontSize = 22.sp),
                                    color = colors.textPrimary,
                                )
                            }
                        }
                        Text(
                            if (remaining > 0) "今天还剩 $remaining 张" else "今天的队列清空了",
                            style = MaterialTheme.vikiType.caption.copy(fontSize = 18.sp),
                            color = colors.textTertiary,
                        )
                        VikiPrimaryButton(
                            text = if (remaining > 0) "再来一组" else "回首页",
                            onClick = {
                                if (remaining > 0) {
                                    scope.launch { load() }
                                } else {
                                    onExit()
                                }
                            },
                        )
                    }
                }
            }

            Spacer(Modifier.height(dims.space8))
            VikiSecondaryButton(text = "退出学习", onClick = exitStudy)
            Spacer(Modifier.height(dims.space24))
        }
    }
}

private enum class StudyPhase { LOADING, LEARN, QUIZ, DONE }

/** 学习卡：正面词 + 音标 + 发音，点「看释义」翻出中文/词性/例句/图。 */
@Composable
private fun LearnPanel(
    word: StudyWord,
    title: String,
    onSpeak: () -> Unit,
    onNext: () -> Unit,
) {
    val colors = MaterialTheme.vikiColors
    val dims = MaterialTheme.vikiDimens
    var revealed by remember(word) { mutableStateOf(false) }
    var bitmap by remember(word) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(word) {
        if (word.image.isNotBlank()) {
            bitmap =
                runCatching {
                    val dir = CollectionManager.withCol { media.dir }
                    val file = File(dir, word.image)
                    withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() }
                }.getOrNull()
        }
    }

    VikiCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.vikiType.caption, color = colors.textTertiary)
            Spacer(Modifier.weight(1f))
            if (word.isNew) {
                Text("新词", style = MaterialTheme.vikiType.caption, color = colors.primaryDark)
            }
        }
        Spacer(Modifier.height(dims.space12))
        Text(
            word.word,
            style = MaterialTheme.vikiType.wordMedium.copy(fontSize = 52.sp, fontWeight = FontWeight.Bold),
            color = colors.textPrimary,
        )
        val ipaText =
            listOfNotNull(
                word.ipa.takeIf { it.isNotBlank() }?.let { "英 $it" },
                word.ipaUs.takeIf { it.isNotBlank() }?.let { "美 $it" },
            ).joinToString("  ")
        if (ipaText.isNotBlank()) {
            Text(ipaText, style = MaterialTheme.vikiType.caption.copy(fontSize = 18.sp), color = colors.textSecondary)
        }
        Spacer(Modifier.height(dims.space12))
        Row(horizontalArrangement = Arrangement.spacedBy(dims.space12), verticalAlignment = Alignment.CenterVertically) {
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(colors.primarySoft)
                        .clickable(onClick = onSpeak),
            ) {
                Text("🔊", style = MaterialTheme.vikiType.caption.copy(fontSize = 24.sp))
            }
            if (!revealed) {
                Text("点下面按钮看意思", style = MaterialTheme.vikiType.caption, color = colors.textTertiary)
            }
        }
        if (revealed) {
            Spacer(Modifier.height(dims.space12))
            if (word.pos.isNotBlank() || word.cn.isNotBlank()) {
                Text(
                    listOf(word.pos, word.cn).filter { it.isNotBlank() }.joinToString("  "),
                    style = MaterialTheme.vikiType.exampleCn.copy(fontSize = 24.sp),
                    color = colors.textPrimary,
                )
            }
            bitmap?.let { bmp ->
                Spacer(Modifier.height(dims.space12))
                Image(
                    bitmap = bmp,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp),
                )
            }
            if (word.exampleEn.isNotBlank()) {
                Spacer(Modifier.height(dims.space12))
                Text(
                    word.exampleEn,
                    style = MaterialTheme.vikiType.exampleEn.copy(fontSize = 20.sp),
                    color = colors.textPrimary,
                )
                if (word.exampleCn.isNotBlank()) {
                    Text(
                        word.exampleCn,
                        style = MaterialTheme.vikiType.exampleCn.copy(fontSize = 18.sp),
                        color = colors.textSecondary,
                    )
                }
            }
        }
    }
    if (!revealed) {
        VikiPrimaryButton(text = "看释义", onClick = { revealed = true })
    } else {
        VikiPrimaryButton(text = "记住了，下一个", onClick = onNext)
    }
}

/** 组内检测：看英文选中文，答完立刻揭晓并回显中文。 */
@Composable
private fun QuizPanel(
    word: StudyWord,
    options: List<String>,
    onSpeak: () -> Unit,
    onAnswered: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.vikiColors
    val dims = MaterialTheme.vikiDimens
    var chosen by remember(word) { mutableStateOf<Int?>(null) }

    VikiCard {
        Text("还记得它什么意思吗", style = MaterialTheme.vikiType.caption, color = colors.textTertiary)
        Spacer(Modifier.height(dims.space8))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                word.word,
                style = MaterialTheme.vikiType.wordMedium.copy(fontSize = 40.sp, fontWeight = FontWeight.Bold),
                color = colors.textPrimary,
            )
            Spacer(Modifier.width(dims.space12))
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(colors.primarySoft)
                        .clickable(onClick = onSpeak),
            ) {
                Text("🔊", style = MaterialTheme.vikiType.caption.copy(fontSize = 20.sp))
            }
        }
    }

    options.forEachIndexed { i, option ->
        val isRight = option == word.cn
        val revealed = chosen != null
        val bg =
            when {
                revealed && isRight -> colors.ratingGood
                revealed && i == chosen -> colors.ratingAgain
                else -> colors.surface
            }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .clip(RoundedCornerShape(dims.innerCorner))
                    .background(bg)
                    .border(1.dp, colors.outline, RoundedCornerShape(dims.innerCorner))
                    .clickable(enabled = chosen == null) { chosen = i }
                    .padding(horizontal = dims.space16, vertical = dims.space12),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(32.dp).clip(CircleShape).background(colors.primarySoft),
            ) {
                Text("${i + 1}", style = MaterialTheme.vikiType.caption, color = colors.primaryDark)
            }
            Spacer(Modifier.width(dims.space12))
            Text(
                option,
                style = MaterialTheme.vikiType.exampleEn.copy(fontSize = 22.sp),
                color = colors.textPrimary,
                modifier = Modifier.weight(1f),
            )
        }
    }

    if (chosen != null) {
        val ok = options.getOrNull(chosen!!) == word.cn
        Text(
            if (ok) "答对啦" else "正确答案是：${word.cn}",
            style = MaterialTheme.vikiType.exampleCn,
            color = if (ok) colors.accentGreen else colors.errorSoft,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        VikiPrimaryButton(text = "下一个", onClick = { onAnswered(ok) })
    }
}

/** 4 个中文选项：正确项 + 同词性优先、字数相近的干扰项，每次进题重新打乱。 */
private fun buildCnOptions(
    word: StudyWord,
    library: VikiLibrary?,
): List<String> {
    val right = word.cn.ifBlank { return listOf(word.word) }
    val all = library?.words.orEmpty().filter { it.cn.isNotBlank() && it.cn != right }
    // 干扰项按规格 §8.2 的优先级取：同册同词性 → 同册 → 同词性 → 全库
    val sameBookPos = all.filter { it.bookCode == word.bookCode && it.pos == word.pos }
    val sameBook = all.filter { it.bookCode == word.bookCode }
    val samePos = all.filter { it.pos == word.pos }
    val candidates =
        (sameBookPos.shuffled(Random) + sameBook.shuffled(Random) + samePos.shuffled(Random) + all.shuffled(Random))
            .distinctBy { it.cn }
            .take(3)
            .map { it.cn }
    val filled = (listOf(right) + candidates).distinct().toMutableList()
    while (filled.size < 4) filled.add("（暂无选项）")
    return filled.shuffled(Random)
}
