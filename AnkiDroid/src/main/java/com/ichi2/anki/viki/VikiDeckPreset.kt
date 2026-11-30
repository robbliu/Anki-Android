// SPDX-License-Identifier: GPL-3.0-or-later
// Viki Words：把「设置页」的三档预设 + 每日新词写进 Anki 牌组选项（UI_SPEC §6.1 B）
// 设计：设置页只改 pref，真正写牌组选项发生在下次进入复习页时（那时集合一定已打开）
package com.ichi2.anki.viki

import android.content.Context
import android.util.Log
import androidx.preference.PreferenceManager
import com.ichi2.anki.CollectionManager.withCol
import org.json.JSONArray
import org.json.JSONObject

object VikiDeckPreset {
    private const val TAG = "VikiDeckPreset"

    const val PREF_PRESET = "viki_deck_preset"
    const val PREF_NEW_PER_DAY = "viki_new_per_day"

    /** 每天新学几个词：只由「每天学几个新词」这一项决定，不再跟节奏预设绑定 */
    const val DEFAULT_NEW_PER_DAY = 20

    fun newPerDay(ctx: Context): Int =
        PreferenceManager
            .getDefaultSharedPreferences(ctx)
            .getString(PREF_NEW_PER_DAY, null)
            ?.toIntOrNull()
            ?: DEFAULT_NEW_PER_DAY
    private const val PREF_APPLIED = "viki_deck_preset_applied"

    const val PRESET_LIGHT = "light"
    const val PRESET_STANDARD = "standard"
    const val PRESET_STRICT = "strict"

    /**
     * @param stepsSec 学习步骤，单位秒（1m → 10m → 1d 即 60/600/86400）
     * @param intervalFactor 间隔系数（后端 `rev.ivlFct`），小于 1 会让复习间隔变短
     *
     * 注意：规范里的「Easy 间隔（4/4/3 天）」**尚未写入**。旧版 Anki 对应 `new.ints[1]`，
     * 但当前 anki-backend 0.1.77 的配置字段里检索不到 `ints`（.so 里只剩
     * `delays / initialFactor / perDay / ease4 / ivlFct / maxIvl / hardFactor ...`），
     * 盲写会被后端忽略，等于假开关。待真机 dump 一份 deck config JSON 确认键名后再补。
     */
    data class Spec(
        val revPerDay: Int,
        val stepsSec: List<Int>,
        val intervalFactor: Double,
    )

    fun spec(preset: String): Spec? =
        when (preset) {
            PRESET_LIGHT -> Spec(revPerDay = 100, stepsSec = listOf(60, 600), intervalFactor = 0.85)
            PRESET_STANDARD -> Spec(revPerDay = 200, stepsSec = listOf(60, 600, 86_400), intervalFactor = 1.0)
            PRESET_STRICT -> Spec(revPerDay = 300, stepsSec = listOf(600, 3600, 86_400), intervalFactor = 1.1)
            else -> null
        }

    /**
     * 若 pref 与「已应用标记」不一致，则把新卡上限/复习上限/学习步骤写进所有牌组配置。
     * 标记记在默认 SharedPreferences 的 `viki_deck_preset_applied`，避免每次进复习都重复写库。
     */
    suspend fun applyIfNeeded(ctx: Context) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(ctx)
        val preset = prefs.getString(PREF_PRESET, PRESET_STANDARD) ?: PRESET_STANDARD
        val target = spec(preset) ?: return
        // 新卡/天只跟「每天学几个新词」走，节奏预设不再提供这一项
        val newLimit = newPerDay(ctx)
        val marker = "$preset|$newLimit|${target.revPerDay}|${target.stepsSec}|${target.intervalFactor}"

        if (prefs.getString(PREF_APPLIED, null) == marker) return

        withCol {
            decks.allConfig().forEach { config ->
                val newObj = config.jsonObject.optJSONObject("new") ?: JSONObject().also { config.jsonObject.put("new", it) }
                newObj.put("perDay", newLimit)
                newObj.put("delays", JSONArray(target.stepsSec))

                val revObj = config.jsonObject.optJSONObject("rev") ?: JSONObject().also { config.jsonObject.put("rev", it) }
                revObj.put("perDay", target.revPerDay)
                // 间隔系数（后端 rev.ivlFct，默认 1.0）：0.85 更密、1.1 更疏
                revObj.put("ivlFct", target.intervalFactor)

                decks.save(config)
            }
        }
        prefs.edit().putString(PREF_APPLIED, marker).apply()
        Log.i(TAG, "牌组预设已写入：$marker")
    }
}
