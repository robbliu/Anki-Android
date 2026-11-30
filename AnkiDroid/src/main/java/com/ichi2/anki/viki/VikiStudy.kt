// SPDX-License-Identifier: GPL-3.0-or-later
// Viki Words：「学习会话」的数据层——取一组今日队列的卡、读字段、按检测结果结账。
//
// 与「小测」不同，学习会话**会写调度**：一组词先逐个看卡（看词→释义→例句），
// 组内做一遍 4 选 1 检测，检测通过按 GOOD 结账、没通过按 AGAIN 结账并进错题本。
// 队列来自「今日学习」筛牌组（VikiPlan.prepareStudyDeck 已经把该牌组选中）。
package com.ichi2.anki.viki

import anki.scheduler.CardAnswer.Rating
import anki.scheduler.QueuedCards
import com.ichi2.anki.CollectionManager.withCol
import com.ichi2.anki.libanki.Card

/** 一张待学/待复习的卡，字段已按 note 布局解好（0 Word / 1 IPA / 2 POS / 3 CN / 4-5 例句 / 6 Image / 7-8 音频 / 12 IPAUS） */
data class StudyWord(
    val cardId: Long,
    val word: String,
    val ipa: String,
    val ipaUs: String,
    /** note 第 10 字段：音节拆分（Mon-day），没有就空 */
    val syllable: String,
    val pos: String,
    val cn: String,
    val exampleEn: String,
    val exampleCn: String,
    val image: String,
    val bookCode: String,
    val isNew: Boolean,
)

/** 首页三个入口：新词优先 / 复习优先 / 正常（正常＝到期复习先清，余下的名额补新词） */
enum class StudyMode { NORMAL, NEW_FIRST, REVIEW_FIRST }

/** 一组词的取词顺序 */
enum class BatchOrder {
    /** 新卡排前面（「新词」入口） */
    NEW_FIRST,

    /** 按队列原顺序，不重排（「复习」入口） */
    QUEUE_AS_IS,

    /** 到期/学习中排前面，新卡放最后（「开始学习」入口：先清复习，再补新词） */
    DUE_FIRST,
}

object VikiStudy {
    /** 一组多少词：默认 7（和小测的 10 题错开，节奏像百词斩的「一组过一遍」）；设置里可改成 5/7/10/15/20 */
    const val BATCH_SIZE = 7

    /** 设置项 key：一组取几个词 */
    const val BATCH_SIZE_KEY = "viki_batch_size"

    /** 读设置里「一组几个词」，缺省 / 非法值回落默认 7 */
    fun batchSize(ctx: android.content.Context): Int =
        androidx.preference.PreferenceManager
            .getDefaultSharedPreferences(ctx)
            .getString(BATCH_SIZE_KEY, BATCH_SIZE.toString())
            ?.toIntOrNull()
            ?.coerceIn(3, 30)
            ?: BATCH_SIZE

    /**
     * 取下一组词。
     *
     * @param order 取词顺序：新词优先 / 原队列 / 到期优先（「开始学习」默认）
     */
    suspend fun nextBatch(
        order: BatchOrder = BatchOrder.NEW_FIRST,
        size: Int = BATCH_SIZE,
    ): List<StudyWord> =
        runCatching {
            withCol {
                val queued = backend.getQueuedCards(fetchLimit = size * 4, intradayLearningOnly = false).cardsList
                val ordered =
                    when (order) {
                        // 新卡排最前
                        BatchOrder.NEW_FIRST -> queued.sortedBy { q -> if (q.queue == QueuedCards.Queue.NEW) 0 else 1 }
                        // 不动队列顺序（Anki 自己按期排的那套）
                        BatchOrder.QUEUE_AS_IS -> queued
                        // 到期卡（含学习中）排前，新卡垫底：一组里先把该复习的还掉，名额不够才补新词
                        BatchOrder.DUE_FIRST -> queued.sortedBy { q -> if (q.queue == QueuedCards.Queue.NEW) 1 else 0 }
                    }
                val seenNotes = HashSet<Long>()
                val out = mutableListOf<StudyWord>()
                for (qc in ordered) {
                    if (out.size >= size) break
                    if (!seenNotes.add(qc.card.noteId)) continue
                    val card = Card(qc.card)
                    val f = card.note(this).fields
                    val word = f.getOrNull(0).orEmpty().trim()
                    if (word.isBlank()) continue
                    // 整句词条（如「Hi My name is Lingling.」）没有中文释义，组内检测出不了 4 个选项，
                    // 这类卡不放进学习会话，留给复习卡自己翻
                    val cn = f.getOrNull(3).orEmpty().trim()
                    if (cn.isBlank()) continue
                    out.add(
                        StudyWord(
                            cardId = qc.card.id,
                            word = word,
                            ipa = f.getOrNull(1).orEmpty().trim(),
                            ipaUs = if (f.size > 12) f[12].trim() else "",
                            syllable = f.getOrNull(9).orEmpty().trim(),
                            pos = f.getOrNull(2).orEmpty().trim(),
                            cn = cn,
                            exampleEn = f.getOrNull(4).orEmpty().trim(),
                            exampleCn = f.getOrNull(5).orEmpty().trim(),
                            image = f.getOrNull(6).orEmpty().trim(),
                            bookCode = f.getOrNull(10).orEmpty().trim(),
                            isNew = qc.queue == QueuedCards.Queue.NEW,
                        ),
                    )
                }
                out
            }
        }.getOrElse { emptyList() }

    /**
     * 今日队列还剩多少张（含新卡/学习中/待复习），用于「本组学完，还剩 N 张」。
     *
     * 筛牌组会按每日上限重新收卡（1429 张新卡永远能收满 20），所以 `counts().new` 不反映
     * 「今天还能学几个新词」。这里按 daily.new 减去今天已答过的新卡数（revlog type=0）再封顶。
     */
    suspend fun remaining(ctx: android.content.Context): Int =
        runCatching {
            withCol {
                val c = sched.counts()
                val learned = newAnsweredToday()
                val left = (VikiPlan.newPerDay(ctx) - learned).coerceAtLeast(0)
                left.coerceAtMost(c.new) + c.lrn + c.rev
            }
        }.getOrDefault(0)

    /** 今天已经答过的新卡数：revlog 里 type=0 的行，一行就是一次新卡作答 */
    private fun com.ichi2.anki.libanki.Collection.newAnsweredToday(): Int {
        val start = (sched.dayCutoff - 86_400L) * 1000L
        return db.queryScalar("select count(*) from revlog where id > ? and type = 0", start)
    }

    /**
     * 结账一张卡：检测通过 → GOOD，没通过 → AGAIN（今天会再来一次）＋ 进错题本。
     * AGAIN 不额外改到期日，交给调度器自己按「今天再来」处理。
     */
    suspend fun settle(
        ctx: android.content.Context,
        word: StudyWord,
        correct: Boolean,
    ): Boolean =
        runCatching {
            withCol {
                val card = Card(this, word.cardId)
                sched.answerCard(card, if (correct) Rating.GOOD else Rating.AGAIN)
            }
            if (!correct) {
                // 识别型答错只打标、不动出本进度（错题本进度只认输出型，见规格 §3）
                VikiWeak.markRecognizedWrong(ctx, word.word)
            }
            true
        }.getOrDefault(false)
}
