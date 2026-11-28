// SPDX-License-Identifier: GPL-3.0-or-later
// Viki Words：错题（薄弱词）——小测答错打 `viki_weak` 标签，连对两次自动摘掉。
package com.ichi2.anki.viki

import android.content.Context
import androidx.preference.PreferenceManager
import com.ichi2.anki.CollectionManager.withCol
import com.ichi2.anki.libanki.sched.SetDueDateDays

object VikiWeak {
    const val TAG = "viki_weak"

    /** 连续答对的计数（每词一个 key），到 2 就摘标签 */
    private const val STREAK_PREFIX = "viki_weak_streak_"

    /** 一次学习会话里最多先补几张错题卡 */
    const val SESSION_LIMIT = 2

    private fun prefs(ctx: Context) = PreferenceManager.getDefaultSharedPreferences(ctx)

    private fun streak(
        ctx: Context,
        word: String,
    ): Int = prefs(ctx).getInt(STREAK_PREFIX + word.lowercase(), 0)

    private fun setStreak(
        ctx: Context,
        word: String,
        value: Int,
    ) {
        val editor = prefs(ctx).edit()
        val key = STREAK_PREFIX + word.lowercase()
        if (value <= 0) editor.remove(key) else editor.putInt(key, value)
        editor.apply()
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

    /** 小测答错：打标签，把连对计数清零，并把卡片改到今天到期（下次学习排进「到期」队列） */
    suspend fun markWrong(
        ctx: Context,
        word: String,
    ) {
        setStreak(ctx, word, 0)
        setTagged(word, true)
        dueNow(word)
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

    /**
     * 小测答对：如果这词在错题本里，累计连对次数，够 2 次就摘标签。
     * 不在错题本里就什么也不做。
     */
    suspend fun markRight(
        ctx: Context,
        word: String,
    ) {
        val nids = noteIdsOf(word)
        if (nids.isEmpty()) return
        val tagged = runCatching {
            withCol { nids.any { nid -> getNote(nid).tags.contains(TAG) } }
        }.getOrDefault(false)
        if (!tagged) {
            setStreak(ctx, word, 0)
            return
        }
        val next = streak(ctx, word) + 1
        if (next >= 2) {
            setStreak(ctx, word, 0)
            setTagged(word, false)
        } else {
            setStreak(ctx, word, next)
        }
    }

    /** 错题本里的词（按 Word 字段），最多 limit 个 */
    suspend fun weakWords(limit: Int = 200): List<String> =
        runCatching {
            withCol {
                val out = mutableListOf<String>()
                db.query("select flds from notes where tags like '%$TAG%'").use { cur ->
                    while (cur.moveToNext() && out.size < limit) {
                        val head = (cur.getString(0) ?: "").split('\u001f').firstOrNull().orEmpty()
                        if (head.isNotBlank()) out.add(head)
                    }
                }
                out
            }
        }.getOrDefault(emptyList())

    /** 错题本里的词，按 note id 取，供学习会话补卡时用 */
    suspend fun weakNoteIds(limit: Int = SESSION_LIMIT): List<Long> =
        runCatching {
            withCol {
                val out = mutableListOf<Long>()
                db.query("select id from notes where tags like '%$TAG%'").use { cur ->
                    while (cur.moveToNext() && out.size < limit) out.add(cur.getLong(0))
                }
                out
            }
        }.getOrDefault(emptyList())
}
