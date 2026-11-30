// SPDX-License-Identifier: GPL-3.0-or-later
// Viki Words：错题本（薄弱词）——方案 A：
// 打标 `viki_weak` 后，只有「输出型题」（拼写 / 听写 / 乱序拼词 / 词形变化）答对才推进度，
// 同一 Anki day 只计 1 次，答错清零，跨天再拼对一次即毕业摘标。
// 识别型（选择 / 听音 / 看图 / 例句填空）答对只点亮「认出 ✓」，不推进出本进度。
package com.ichi2.anki.viki

import android.content.Context
import androidx.preference.PreferenceManager
import com.ichi2.anki.CollectionManager.withCol
import com.ichi2.anki.libanki.sched.SetDueDateDays

/** 错题本列表的一行：单词 + 释义 + 进度（0/1）+ 是否已认出 */
data class WeakEntry(
    val word: String,
    val pos: String,
    val cn: String,
    /** 出本进度：0 = 还差 2 次，1 = 还差 1 次。毕业即摘标，不会以 2 留存 */
    val progress: Int,
    /** 识别型答对过（列表里点亮「认出 ✓」） */
    val recognized: Boolean,
)

object VikiWeak {
    const val TAG = "viki_weak"

    /** 出本进度（0/1/2），每词一个 key */
    private const val STREAK_PREFIX = "viki_weak_streak_"

    /** 上次计入进度的那一天（Anki day），用于「同一天只计 1 次」 */
    private const val LASTDAY_PREFIX = "viki_weak_lastday_"

    /** 识别型答对计数，只做展示 */
    private const val RECOG_PREFIX = "viki_weak_recognized_"

    /** 一次「拼一拼」最多带几个词（§3.4） */
    const val BATCH_LIMIT = 10

    /** 历史常量，保留兼容，不再使用 */
    /** 输出型题跨天拼对几次算毕业（默认 2，设置项 viki_weak_limit 可改） */
    const val SESSION_LIMIT = 2

    /** 错题本默认勾选几个（0 = 全部），设置项 viki_weak_batch */
    const val BATCH_DEFAULT_KEY = "viki_weak_batch"

    /** 毕业所需次数：设置里可改 1/2/3，非法值回落 2 */
    fun sessionLimit(ctx: Context): Int =
        PreferenceManager
            .getDefaultSharedPreferences(ctx)
            .getString("viki_weak_limit", SESSION_LIMIT.toString())
            ?.toIntOrNull()
            ?.coerceIn(1, 5)
            ?: SESSION_LIMIT

    /** 进错题本默认勾选的数量；0 表示「全部」 */
    fun defaultBatch(ctx: Context): Int =
        PreferenceManager
            .getDefaultSharedPreferences(ctx)
            .getString(BATCH_DEFAULT_KEY, BATCH_LIMIT.toString())
            ?.toIntOrNull()
            ?.coerceIn(0, 100)
            ?: BATCH_LIMIT

    private fun prefs(ctx: Context) = PreferenceManager.getDefaultSharedPreferences(ctx)

    private fun keyOf(
        prefix: String,
        word: String,
    ) = prefix + word.lowercase()

    private fun progress(
        ctx: Context,
        word: String,
    ): Int = prefs(ctx).getInt(keyOf(STREAK_PREFIX, word), 0)

    private fun setProgress(
        ctx: Context,
        word: String,
        value: Int,
    ) {
        val editor = prefs(ctx).edit()
        val key = keyOf(STREAK_PREFIX, word)
        if (value <= 0) editor.remove(key) else editor.putInt(key, value)
        editor.apply()
    }

    private fun lastDay(
        ctx: Context,
        word: String,
    ): Int = prefs(ctx).getInt(keyOf(LASTDAY_PREFIX, word), -1)

    private fun setLastDay(
        ctx: Context,
        word: String,
        day: Int,
    ) {
        val editor = prefs(ctx).edit()
        val key = keyOf(LASTDAY_PREFIX, word)
        if (day < 0) editor.remove(key) else editor.putInt(key, day)
        editor.apply()
    }

    private fun isRecognized(
        ctx: Context,
        word: String,
    ): Boolean = prefs(ctx).getInt(keyOf(RECOG_PREFIX, word), 0) > 0

    private fun setRecognized(
        ctx: Context,
        word: String,
    ) {
        prefs(ctx).edit().putInt(keyOf(RECOG_PREFIX, word), 1).apply()
    }

    /** 按单词找 note id：Word 字段完全一致（忽略大小写）。同一单词可能出现在多册里，所以可能多个 */
    suspend fun noteIdsOf(word: String): List<Long> =
        runCatching {
            withCol {
                val ids = mutableListOf<Long>()
                db.query("select id, flds from notes").use { cur ->
                    while (cur.moveToNext()) {
                        val head = (cur.getString(1) ?: "").split('\u001f').firstOrNull().orEmpty()
                        if (head.equals(word, ignoreCase = true)) ids.add(cur.getLong(0))
                    }
                }
                ids
            }
        }.getOrDefault(emptyList())

    private suspend fun setTagged(
        word: String,
        tagged: Boolean,
    ) {
        val nids = noteIdsOf(word)
        if (nids.isEmpty()) {
            android.util.Log.w("VikiWeak", "找不到词条：$word")
            return
        }
        runCatching {
            withCol {
                nids.forEach { nid ->
                    val note = getNote(nid)
                    val tags = note.tags
                    val has = tags.contains(TAG)
                    if (tagged && !has) {
                        note.setTagsFromStr(this, (tags + TAG).joinToString(" "))
                        updateNote(note)
                    } else if (!tagged && has) {
                        note.setTagsFromStr(this, tags.filter { it != TAG }.joinToString(" "))
                        updateNote(note)
                    }
                }
            }
            android.util.Log.i("VikiWeak", "tag=$tagged word=$word notes=${nids.size}")
        }.onFailure { android.util.Log.w("VikiWeak", "打标签失败 word=$word", it) }
    }

    private suspend fun isTagged(word: String): Boolean {
        val nids = noteIdsOf(word)
        if (nids.isEmpty()) return false
        return runCatching {
            withCol { nids.any { nid -> getNote(nid).tags.contains(TAG) } }
        }.getOrDefault(false)
    }

    /** collection 的当日 Anki day（不用系统日期，避免改时间跨时区抖动，§3.1） */
    private suspend fun today(): Int = runCatching { withCol { sched.today } }.getOrDefault(0)

    /**
     * 输出型题（拼写 / 听写 / 乱序拼词 / 词形变化）答错：打标 + 进度清零 + 卡片改到今天到期。
     */
    suspend fun markOutputWrong(
        ctx: Context,
        word: String,
    ) {
        setProgress(ctx, word, 0)
        setLastDay(ctx, word, -1)
        setTagged(word, true)
        dueNow(word)
    }

    /**
     * 输出型题答对。返回 true 表示这词刚好毕业（调用方可以弹「××× 毕业啦」）。
     *
     * 规则（§3.2）：不在错题本里就不动；同一天只计 1 次；跨天凑够「毕业次数」（默认 2）即摘标。
     */
    suspend fun markOutputRight(
        ctx: Context,
        word: String,
    ): Boolean {
        if (!isTagged(word)) return false
        val day = today()
        if (lastDay(ctx, word) == day) {
            // 同一天重复拼对，不再推进进度
            return false
        }
        val goal = sessionLimit(ctx)
        val next = progress(ctx, word) + 1
        if (next >= goal) {
            setProgress(ctx, word, 0)
            setLastDay(ctx, word, -1)
            setTagged(word, false)
            android.util.Log.i("VikiWeak", "毕业 word=$word")
            return true
        }
        setProgress(ctx, word, next)
        setLastDay(ctx, word, day)
        return false
    }

    /** 识别型题（选择 / 听音 / 看图 / 例句填空）答对：只点亮「认出 ✓」，不推进出本 */
    suspend fun markRecognized(
        ctx: Context,
        word: String,
    ) {
        if (!isTagged(word)) return
        setRecognized(ctx, word)
    }

    /** 识别型题答错：打标；已在错题本里则不动进度（不清零） */
    suspend fun markRecognizedWrong(
        ctx: Context,
        word: String,
    ) {
        setTagged(word, true)
        dueNow(word)
    }

    /** 家长手动把词从错题本移除：摘标 + 清进度与识别状态 */
    suspend fun remove(
        ctx: Context,
        word: String,
    ) {
        setProgress(ctx, word, 0)
        setLastDay(ctx, word, -1)
        prefs(ctx).edit().remove(keyOf(RECOG_PREFIX, word)).apply()
        setTagged(word, false)
    }

    /** 把该词已经在按记忆曲线走的卡（复习/重学）改到今天到期；新卡和学卡本来就在今天队列里 */
    private suspend fun dueNow(word: String) {
        val nids = noteIdsOf(word)
        if (nids.isEmpty()) return
        runCatching {
            withCol {
                val cids = mutableListOf<Long>()
                nids.forEach { nid ->
                    db.query("select id, type from cards where nid = $nid").use { cur ->
                        while (cur.moveToNext()) {
                            if (cur.getInt(1) != 0) cids.add(cur.getLong(0))
                        }
                    }
                }
                if (cids.isNotEmpty()) {
                    sched.setDueDate(cids, SetDueDateDays("0"))
                }
                android.util.Log.i("VikiWeak", "改到今天到期 word=$word cards=${cids.size}")
            }
        }.onFailure { android.util.Log.w("VikiWeak", "改到期失败 word=$word", it) }
    }

    /** 错题本里的词条，带释义与进度，供列表页与「拼一拼」用（按最早到期排，错词优先） */
    suspend fun entries(
        ctx: Context,
        limit: Int = 200,
    ): List<WeakEntry> {
        val rows =
            runCatching {
                withCol {
                    val out = mutableListOf<Triple<String, String, String>>()
                    // 同一个词可能在多册各有一张 note，错题本按「词」展示，重复的只留最早到期的那条
                    val seen = mutableSetOf<String>()
                    db.query(
                        """
                        select n.flds, min(c.due) as d from notes n
                        left join cards c on c.nid = n.id
                        where n.tags like '%$TAG%'
                        group by n.id
                        order by d asc, n.id asc
                        """.trimIndent(),
                    ).use { cur ->
                        while (cur.moveToNext() && out.size < limit) {
                            val f = (cur.getString(0) ?: "").split('\u001f')
                            val word = f.firstOrNull().orEmpty()
                            if (word.isBlank()) continue
                            if (!seen.add(word.lowercase())) continue
                            // 字段序：Word / IPA / POS / CN ...
                            val pos = f.getOrNull(2).orEmpty()
                            val cn = f.getOrNull(3).orEmpty()
                            out.add(Triple(word, pos, cn))
                        }
                    }
                    out
                }
            }.getOrDefault(emptyList())
        return rows.map { (word, pos, cn) ->
            WeakEntry(
                word = word,
                pos = pos,
                cn = cn,
                progress = progress(ctx, word),
                recognized = isRecognized(ctx, word),
            )
        }
    }

    /** 错题本里的词（按 Word 字段），最多 limit 个 */
    suspend fun weakWords(
        ctx: Context,
        limit: Int = 200,
    ): List<String> = entries(ctx, limit).map { it.word }

    /** 错题本里的词数（按「词」去重，与列表页一致） */
    suspend fun count(): Int =
        runCatching {
            val words = mutableSetOf<String>()
            withCol {
                db.query("select flds from notes where tags like '%$TAG%'").use { cur ->
                    while (cur.moveToNext()) {
                        val word = (cur.getString(0) ?: "").split('\u001f').firstOrNull().orEmpty()
                        if (word.isNotBlank()) words.add(word.lowercase())
                    }
                }
            }
            words.size
        }.getOrDefault(0)
}
