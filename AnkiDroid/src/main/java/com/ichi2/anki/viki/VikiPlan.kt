// SPDX-License-Identifier: GPL-3.0-or-later
// Viki Words：「学习计划」——决定新词来自哪几册，复习永远跨全书。
//
// 为什么用「筛牌组」而不是改每册的每日新卡上限：
// Anki 学习父牌组时只用父牌组自己的上限，子牌组上限会被忽略，
// 所以「新词只来自计划里的册、复习来自所有已学册」只能靠筛牌组（filtered deck）表达。
package com.ichi2.anki.viki

import android.content.Context
import androidx.preference.PreferenceManager
import anki.collection.OpChangesWithId
import anki.decks.Deck.Filtered.SearchTerm.Order
import anki.decks.DeckKt.FilteredKt.searchTerm
import anki.decks.DeckKt.filtered
import anki.decks.filteredDeckForUpdate
import com.ichi2.anki.CollectionManager.withCol
import com.ichi2.anki.libanki.Collection
import com.ichi2.anki.libanki.DeckId
import com.ichi2.anki.viki.ui.VikiLibrary

object VikiPlan {
    const val PREF_PLAN_BOOKS = "viki_plan_books"

    /** 筛牌组固定名：不叫「今日学习」而挂在 Viki Words 下，牌组树里不至于和教材混在一起 */
    private const val DECK_NAME = "Viki Words::今日学习"

    fun books(ctx: Context): List<String> =
        prefs(ctx)
            .getString(PREF_PLAN_BOOKS, null)
            .orEmpty()
            .split(',')
            .map { it.trim() }
            .filter { it.isNotBlank() }

    fun setBooks(
        ctx: Context,
        codes: List<String>,
    ) {
        prefs(ctx).edit().putString(PREF_PLAN_BOOKS, codes.joinToString(",")).apply()
    }

    fun hasPlan(ctx: Context): Boolean = books(ctx).isNotEmpty()

    fun isInPlan(
        ctx: Context,
        code: String,
    ): Boolean = code in books(ctx)

    fun toggle(
        ctx: Context,
        code: String,
    ) {
        val current = books(ctx).toMutableList()
        if (!current.remove(code)) current.add(code)
        setBooks(ctx, current)
    }

    private fun prefs(ctx: Context) = PreferenceManager.getDefaultSharedPreferences(ctx)

    private fun newPerDay(ctx: Context): Int {
        val prefs = prefs(ctx)
        prefs.getString(VikiDeckPreset.PREF_NEW_PER_DAY, null)?.toIntOrNull()?.let { return it }
        val preset = prefs.getString(VikiDeckPreset.PREF_PRESET, VikiDeckPreset.PRESET_STANDARD) ?: VikiDeckPreset.PRESET_STANDARD
        return VikiDeckPreset.spec(preset)?.newPerDay ?: 20
    }

    private fun revPerDay(ctx: Context): Int {
        val prefs = prefs(ctx)
        val preset = prefs.getString(VikiDeckPreset.PREF_PRESET, VikiDeckPreset.PRESET_STANDARD) ?: VikiDeckPreset.PRESET_STANDARD
        return VikiDeckPreset.spec(preset)?.revPerDay ?: 200
    }

    /**
     * 计划里各册对应的牌组名。
     *
     * 注意不能用 `VikiLibrary.read(ctx).books.deckNames`：那是**静态**词库（deckNames 恒为空），
     * 牌组名只有 `loadVikiLibraryWithProgress` 才回填。这里直接按「版本名/册名」去匹配 decks 表。
     */
    private fun Collection.deckNamesForPlan(
        ctx: Context,
        codes: List<String>,
    ): List<String> {
        if (codes.isEmpty()) return emptyList()
        val books = VikiLibrary.read(ctx).books.filter { it.code in codes }
        if (books.isEmpty()) return emptyList()
        val deckNames = mutableListOf<String>()
        db.query("select name from decks where id != 1").use { cur ->
            while (cur.moveToNext()) deckNames.add(cur.getString(0) ?: "")
        }
        return books
            .flatMap { book ->
                deckNames.filter { name ->
                    name.contains(book.title) && (name.contains(book.publisher) || name.contains(book.code))
                }
            }
            .distinct()
    }

    /**
     * 重建并选中「今日学习」筛牌组：到期卡取自所有已学册，新卡只取自计划各册。
     *
     * @return 可学习的牌组 id；计划为空或没导入过任何词时返回 null
     */
    suspend fun prepareStudyDeck(ctx: Context): DeckId? =
        withCol {
            val codes = books(ctx)
            if (codes.isEmpty()) return@withCol null
            val names = deckNamesForPlan(ctx, codes)
            if (names.isEmpty()) return@withCol null

            val newSearch =
                "is:new (" + names.joinToString(" or ") {
                    // decks 表里的层级分隔符是 \u001f，搜索语法要用 "::"
                    "deck:\"" + it.replace("\u001f", "::") + "\""
                } + ")"
            val existing = decks.idForName(DECK_NAME)
            val input =
                filteredDeckForUpdate {
                    id = existing ?: 0
                    name = DECK_NAME
                    allowEmpty = true
                    config =
                        filtered {
                            // 重新排期：在筛牌组里答的卡按正常记忆曲线走，不会掉回「新卡」
                            reschedule = true
                            // 错题优先：先补 1~2 张打过 viki_weak 的卡（不管它是新卡还是到期的）
                            searchTerms.add(
                                searchTerm {
                                    search = "tag:${VikiWeak.TAG}"
                                    limit = VikiWeak.SESSION_LIMIT
                                    order = Order.RANDOM
                                },
                            )
                            searchTerms.add(
                                searchTerm {
                                    search = "is:due"
                                    limit = revPerDay(ctx)
                                    order = Order.OLDEST_REVIEWED_FIRST
                                },
                            )
                            searchTerms.add(
                                searchTerm {
                                    search = newSearch
                                    limit = newPerDay(ctx)
                                    order = Order.ADDED
                                },
                            )
                        }
                }
            val changes = sched.addOrUpdateFilteredDeck(input)
            val did = changes.id
            decks.select(did)
            android.util.Log.i("VikiPlan", "筛牌组已重建 did=$did new=$newSearch")
            did
        }

    /** 计划里「还没学」的词数，用来在首页提示今天还有多少新词 */
    suspend fun remainingNew(ctx: Context): Int? =
        runCatching {
            withCol {
                val codes = books(ctx)
                val names = deckNamesForPlan(ctx, codes)
                if (names.isEmpty()) return@withCol 0
                db.query(
                    "select count(*) from cards c join decks d on c.did = d.id " +
                        "where c.type = 0 and d.name in (" +
                        names.joinToString(",") { "\"" + it.replace("\"", "") + "\"" } + ")",
                ).use { cur -> if (cur.moveToNext()) cur.getInt(0) else 0 }
            }
        }.getOrNull()

    /** 仅供调试：当前计划文本 */
    fun describe(ctx: Context): String = books(ctx).joinToString(",").ifBlank { "(空)" }
}
