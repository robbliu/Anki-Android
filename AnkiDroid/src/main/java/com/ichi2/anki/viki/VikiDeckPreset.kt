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
    private const val PREF_APPLIED = "viki_deck_preset_applied"

    const val PRESET_LIGHT = "light"
    const val PRESET_STANDARD = "standard"
    const val PRESET_STRICT = "strict"

    /** @param stepsSec 学习步骤，单位秒（1m → 10m → 1d 即 60/600/86400） */
    data class Spec(
        val newPerDay: Int,
        val revPerDay: Int,
        val stepsSec: List<Int>,
    )

    fun spec(preset: String): Spec? =
        when (preset) {
            PRESET_LIGHT -> Spec(newPerDay = 10, revPerDay = 100, stepsSec = listOf(60, 600))
            PRESET_STANDARD -> Spec(newPerDay = 20, revPerDay = 200, stepsSec = listOf(60, 600, 86_400))
            PRESET_STRICT -> Spec(newPerDay = 30, revPerDay = 300, stepsSec = listOf(600, 3600, 86_400))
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
        // 每日新词单独可调（5–50）：有值就覆盖预设里的新卡/日，复习上限仍按预设
        val manualNew = prefs.getString(PREF_NEW_PER_DAY, null)?.toIntOrNull()
        val newPerDay = manualNew ?: target.newPerDay
        val marker = "$preset|$newPerDay|${target.revPerDay}|${target.stepsSec}"

        if (prefs.getString(PREF_APPLIED, null) == marker) return

        withCol {
            decks.allConfig().forEach { config ->
                val newObj = config.jsonObject.optJSONObject("new") ?: JSONObject().also { config.jsonObject.put("new", it) }
                newObj.put("perDay", newPerDay)
                newObj.put("delays", JSONArray(target.stepsSec))

                val revObj = config.jsonObject.optJSONObject("rev") ?: JSONObject().also { config.jsonObject.put("rev", it) }
                revObj.put("perDay", target.revPerDay)

                decks.save(config)
            }
        }
        prefs.edit().putString(PREF_APPLIED, marker).apply()
        Log.i(TAG, "牌组预设已写入：$marker")
    }
}
