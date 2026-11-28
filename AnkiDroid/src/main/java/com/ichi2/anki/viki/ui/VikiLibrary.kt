// SPDX-License-Identifier: GPL-3.0-or-later
// Viki Words：词库页数据层。分册登记表打进 res/raw（离线可用），进度来自本地集合统计。
package com.ichi2.anki.viki.ui

import android.content.Context
import com.ichi2.anki.CollectionManager.withCol
import org.json.JSONArray
import org.json.JSONObject

/** 教材版本（小学=北京版 / 初中=北师大版） */
data class VikiSeries(
    val id: String,
    val name: String,
    val segment: String,
)

/**
 * 一册教材。
 *
 * @param total 该册词条总数（0 = 还没录入词表）
 * @param learned 已学词数（集合里 `reps > 0` 的卡）
 * @param deckNames 命中的牌组名（用来判断是否已导入）
 */
data class VikiBook(
    val code: String,
    val publisher: String,
    val grade: Int,
    val term: Int,
    val level: String,
    val total: Int,
    val learned: Int = 0,
    val deckNames: List<String> = emptyList(),
) {
    val imported: Boolean get() = deckNames.isNotEmpty() && total > 0

    val title: String get() = "${gradeLabel(grade)}${if (term == 1) "上" else "下"}"

    val progress: Float get() = if (total <= 0) 0f else (learned.toFloat() / total).coerceIn(0f, 1f)
}

/** 词条索引：只留搜索需要的字段，避免把整本词表打进包 */
data class VikiWord(
    val word: String,
    val cn: String,
    val pos: String,
    val bookCode: String,
)

data class VikiLibrary(
    val series: List<VikiSeries>,
    val books: List<VikiBook>,
    val words: List<VikiWord>,
) {
    fun booksOf(seriesId: String): List<VikiBook> = books.filter { it.code.startsWith("$seriesId-") }

    fun bookTitle(code: String): String = books.firstOrNull { it.code == code }?.let { "${it.publisher} ${it.title}" } ?: code

    fun search(
        query: String,
        seriesId: String,
        limit: Int = 40,
    ): List<VikiWord> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        return words
            .asSequence()
            .filter { it.bookCode.startsWith("$seriesId-") }
            .filter { it.word.lowercase().contains(q) || it.cn.contains(query.trim()) }
            .take(limit)
            .toList()
    }

    companion object {
        private var cached: VikiLibrary? = null

        fun read(ctx: Context): VikiLibrary {
            cached?.let { return it }
            val text =
                ctx.resources
                    .openRawResource(com.ichi2.anki.R.raw.viki_library)
                    .bufferedReader()
                    .use { it.readText() }
            val root = JSONObject(text)
            val series =
                root.getJSONArray("series").mapObjects {
                    VikiSeries(it.getString("id"), it.getString("name"), it.getString("segment"))
                }
            val books =
                root.getJSONArray("books").mapObjects {
                    VikiBook(
                        code = it.getString("code"),
                        publisher = it.getString("publisher"),
                        grade = it.getInt("grade"),
                        term = it.getInt("term"),
                        level = it.getString("level"),
                        total = it.optInt("total", 0),
                    )
                }
            val words =
                root.getJSONArray("words").mapObjects {
                    VikiWord(it.getString("w"), it.getString("c"), it.getString("p"), it.getString("b"))
                }
            return VikiLibrary(series, books, words).also { cached = it }
        }
    }
}

private fun <T> JSONArray.mapObjects(transform: (JSONObject) -> T): List<T> = (0 until length()).map { transform(getJSONObject(it)) }

/** 一年级 → 七年级；教材的「年级」在界面上直接用中文 */
fun gradeLabel(grade: Int): String =
    when (grade) {
        1 -> "一年级"
        2 -> "二年级"
        3 -> "三年级"
        4 -> "四年级"
        5 -> "五年级"
        6 -> "六年级"
        7 -> "七年级"
        8 -> "八年级"
        else -> "九年级"
    }

/**
 * 把集合里的牌组和分册对上，算「已学 / 总数」。
 * 匹配规则：牌组名同时含版本名与该册标题（如「北京版」「一年级上」），
 * 兼容 `Viki Words::北师大版::七年级上` 与 `Viki Words北京版一年级上` 两种命名。
 */
suspend fun loadVikiLibraryWithProgress(ctx: Context): VikiLibrary? =
    runCatching {
        val base = VikiLibrary.read(ctx)
        val decks = mutableListOf<Pair<Long, String>>()
        val cardCounts = mutableMapOf<Long, Pair<Int, Int>>()
        withCol {
            db.query("select id, name from decks").use { cur ->
                while (cur.moveToNext()) decks.add(cur.getLong(0) to (cur.getString(1) ?: ""))
            }
            db.query("select did, count(*), sum(case when reps > 0 then 1 else 0 end) from cards group by did").use { cur ->
                while (cur.moveToNext()) cardCounts[cur.getLong(0)] = cur.getInt(1) to cur.getInt(2)
            }
        }
        val matched = decks.filter { it.first != 1L }
        val books =
            base.books.map { book ->
                val names =
                    matched.filter { (_, name) ->
                        name.contains(book.title) && (name.contains(book.publisher) || name.contains(book.code))
                    }
                var cards = 0
                var learned = 0
                names.forEach { (id, _) ->
                    cardCounts[id]?.let {
                        cards += it.first
                        learned += it.second
                    }
                }
                book.copy(
                    learned = learned.coerceAtMost(book.total.coerceAtLeast(learned)),
                    deckNames = names.map { it.second },
                    total = if (book.total > 0) book.total else cards,
                )
            }
        base.copy(books = books)
    }.onFailure { android.util.Log.w("VikiLibrary", "词库统计失败", it) }.getOrNull()
