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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.ichi2.anki.viki.BatchOrder
import com.ichi2.anki.viki.StudyWord
import com.ichi2.anki.viki.VikiStudy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.random.Random

/**
 * @param order 取词顺序：新词格 NEW_FIRST / 复习格 QUEUE_AS_IS / 开始学习 DUE_FIRST
 * @param title 顶部显示的一行说明
 */
@Composable
fun VikiStudyScreen(
    library: VikiLibrary?,
    order: BatchOrder,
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
    var quizPlan by remember { mutableStateOf<List<StudyQuizItem>>(emptyList()) }
    // 只有新词走「看卡」阶段；复习词直接进检测，避免开卷
    var learnIndex by remember { mutableStateOf(0) }
    // 退出要确认：小孩很容易蹭到左上角，别一碰就把学了一半的一组丢掉
    var confirmExit by remember { mutableStateOf(false) }

    val learnWords = remember(batch) { batch.filter { it.isNew } }

    suspend fun beginQuiz() {
        val plan =
            withContext(Dispatchers.IO) {
                buildStudyQuizPlan(
                    batch,
                    VikiQuizLevel.current(ctx),
                    library,
                    options = VikiQuizLevel.optionCount(ctx),
                    soundOn =
                        androidx.preference.PreferenceManager
                            .getDefaultSharedPreferences(ctx)
                            .getBoolean("viki_sound_enabled", true),
                )
            }
        quizPlan = plan
        index = 0
        phase = StudyPhase.QUIZ
    }

    suspend fun load() {
        val next = withContext(Dispatchers.IO) { VikiStudy.nextBatch(order, VikiStudy.batchSize(ctx)) }
        batch = next
        index = 0
        correct = 0
        wrongWords = emptyList()
        remaining = withContext(Dispatchers.IO) { VikiStudy.remaining(ctx) }
        quizPlan = emptyList()
        learnIndex = 0
        // 一组里没有新词（纯复习）就直接进检测，不给看卡
        phase =
            when {
                next.isEmpty() -> StudyPhase.DONE
                next.any { it.isNew } -> StudyPhase.LEARN
                else -> StudyPhase.PREP
            }
    }

    // 学完一组给一声完成音（音效开关关掉就不响）
    LaunchedEffect(phase) {
        if (phase == StudyPhase.DONE) VikiBeep.play(ctx, true)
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
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(dims.cardGap),
        ) {
            Spacer(Modifier.height(dims.space12))
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 退出放顶栏左侧，做成轻量小按钮（不做底部大按钮）
                VikiQuitChip(text = "退出", onClick = { confirmExit = true })
                Spacer(Modifier.width(dims.space8))
                VikiPillProgress(
                    progress =
                        when (phase) {
                            StudyPhase.QUIZ -> (index.toFloat() + 1f) / quizPlan.size.coerceAtLeast(1)
                            StudyPhase.LEARN -> (learnIndex.toFloat() + 1f) / learnWords.size.coerceAtLeast(1)
                            else -> (index.toFloat() + 1f) / batch.size.coerceAtLeast(1)
                        },
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(dims.space12))
                Text(
                    when (phase) {
                        StudyPhase.DONE -> "完成"
                        StudyPhase.LEARN -> "${learnIndex + 1}/${learnWords.size.coerceAtLeast(1)}"
                        StudyPhase.QUIZ -> "${index + 1}/${quizPlan.size.coerceAtLeast(1)}"
                        else -> "${index + 1}/${batch.size.coerceAtLeast(1)}"
                    },
                    style = MaterialTheme.vikiType.caption,
                    color = colors.textSecondary,
                )
            }

            // 内容区占满剩余高度：滚动交给内部，底部按钮因此固定不动
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (phase) {
                StudyPhase.LOADING ->
                    Text(
                        "正在取今天的词…",
                        style = MaterialTheme.vikiType.exampleCn,
                        color = colors.textSecondary,
                    )

                // 学习卡只给新词（第一次见）；复习词不看卡，直接进检测，避免开卷
                StudyPhase.LEARN -> {
                    val word = learnWords.getOrNull(learnIndex)
                    if (word == null) {
                        phase = StudyPhase.PREP
                    } else {
                        LearnPanel(
                            word = word,
                            title = title,
                            onSpeak = { speaker.speakWordThenSyllables(word.word, word.syllable, force = true) },
                            onAutoSpeak = { speaker.speakWordThenSyllables(word.word, word.syllable) },
                            onNext = {
                                if (learnIndex + 1 >= learnWords.size) {
                                    phase = StudyPhase.PREP
                                } else {
                                    learnIndex += 1
                                }
                            },
                        )
                    }
                }

                // 看卡阶段结束（或整组都是复习词）→ 组内检测
                StudyPhase.PREP -> {
                    LaunchedEffect(Unit) { beginQuiz() }
                    Text(
                        "准备检测…",
                        style = MaterialTheme.vikiType.exampleCn,
                        color = colors.textSecondary,
                    )
                }

                StudyPhase.QUIZ -> {
                    val item = quizPlan.getOrNull(index)
                    if (item == null) {
                        phase = StudyPhase.DONE
                    } else {
                        QuizRunner(
                            question = item.question,
                            mode = item.mode,
                            index = index,
                            total = quizPlan.size,
                            speaker = speaker,
                            showProgress = false,
                            quitLabel = "退出",
                            onAnswer =
                                { ok ->
                                    val word = item.word
                                    WordReport.onAnswer(ctx, isNew = word.isNew, isCorrect = ok)
                                    if (ok) correct += 1 else wrongWords = wrongWords + word.word
                                    scope.launch {
                                        withContext(Dispatchers.IO) { VikiStudy.settle(ctx, word, ok) }
                                        index += 1
                                        if (index >= quizPlan.size) {
                                            remaining = withContext(Dispatchers.IO) { VikiStudy.remaining(ctx) }
                                            phase = StudyPhase.DONE
                                        }
                                    }
                                },
                            onQuit = { confirmExit = true },
                        )
                    }
                }

                StudyPhase.DONE -> {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(dims.cardGap),
                    ) {
                        Column(
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(dims.cardGap),
                        ) {
                            Text(
                                if (batch.isEmpty()) "今天没有要学的卡了" else "这一组过完啦",
                                style = MaterialTheme.vikiType.wordMedium.copy(fontSize = 34.sp),
                                color = colors.textPrimary,
                            )
                            if (batch.isNotEmpty()) {
                                Text(
                                    "这一组 ${batch.size} 个词（新词 ${learnWords.size} 个），检测通过 $correct 个" +
                                        if (wrongWords.isEmpty()) "，全对！" else "，错了 ${wrongWords.size} 个",
                                    style = MaterialTheme.vikiType.exampleCn,
                                    color = colors.textSecondary,
                                )
                                if (wrongWords.isNotEmpty()) {
                                    VikiCard {
                                        Text(
                                            "错的已进错题本",
                                            style = MaterialTheme.vikiType.caption,
                                            color = colors.textTertiary,
                                        )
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
                            }
                        }
                        if (batch.isNotEmpty()) {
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
            }
            }
        }
    }

    // 退出确认：已经学过的部分照常结账，只是别一蹭就走
    if (confirmExit) {
        val doneWords = if (phase == StudyPhase.QUIZ) index else learnIndex
        AlertDialog(
            onDismissRequest = { confirmExit = false },
            title = { Text("还没学完，要走吗？") },
            text = {
                Text(
                    if (doneWords > 0) "已经学了 $doneWords 个词，走了下次接着来。" else "走了下次接着来。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmExit = false
                        exitStudy()
                    },
                ) { Text("退出") }
            },
            dismissButton = {
                TextButton(onClick = { confirmExit = false }) { Text("接着学") }
            },
        )
    }
}

private enum class StudyPhase { LOADING, LEARN, PREP, QUIZ, DONE }

/** 学习卡：正面词 + 音标 + 发音，点「看释义」翻出中文/词性/例句/图。 */
@Composable
private fun LearnPanel(
    word: StudyWord,
    title: String,
    onSpeak: () -> Unit,
    onAutoSpeak: () -> Unit,
    onNext: () -> Unit,
) {
    val colors = MaterialTheme.vikiColors
    val dims = MaterialTheme.vikiDimens
    var revealed by remember(word) { mutableStateOf(false) }
    var bitmap by remember(word) { mutableStateOf<ImageBitmap?>(null) }

    // 应读尽读：进卡就自动读一遍这个词（音效开关关掉时不读，点喇叭仍然出声）
    LaunchedEffect(word) { onAutoSpeak() }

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

    // 卡片内容可滚，按钮固定底部：翻出释义后内容变长也不会把按钮顶跑
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(dims.cardGap)) {
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
        ) {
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
        // 音节：能拆才显示（Mon · day），点一下重走「整词→音节→整词」
        val chunkList = splitSyllableChunks(word.word, word.syllable)
        if (chunkList.size >= 2) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier
                        .padding(top = dims.space4)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSpeak() }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text("🔊", style = MaterialTheme.vikiType.caption.copy(fontSize = 14.sp))
                Spacer(Modifier.width(6.dp))
                Text(
                    "音节 " + chunkList.joinToString(" · "),
                    style = MaterialTheme.vikiType.caption.copy(fontSize = 18.sp),
                    color = colors.primaryDark,
                )
            }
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
        }
        if (!revealed) {
            VikiPrimaryButton(text = "看释义", onClick = { revealed = true })
        } else {
            VikiPrimaryButton(text = "记住了，下一个", onClick = onNext)
        }
    }
}

