// SPDX-License-Identifier: GPL-3.0-or-later
// Viki Words：首页 / 报告的数据聚合（全部本地集合 + 本地上报状态，不联网）
package com.ichi2.anki.viki.ui

import android.content.Context
import androidx.preference.PreferenceManager
import com.ichi2.anki.CollectionManager
import com.ichi2.anki.libanki.CardType
import com.ichi2.anki.report.WordReport
import timber.log.Timber

private const val DAY_MS = 86_400_000L
private const val DAY_SEC = 86_400L
private const val KEY_DAILY_LIMIT = "viki_daily_limit_min"

/**
 * 首页与报告页共用的一份快照。
 *
 * 口径（与 SPEC §9 上报口径一致）：
 * - 时长取 [WordReport.todayUsedSec]，即已封顶后的"计入时长"，不是停留时长；
 * - 正确率 = ease > 1 的作答 / 总作答；
 * - 新词 = 今天首次作答且 `type = New` 的卡；复习 = 今天其余作答。
 */
data class VikiStats(
    val todaySeconds: Long,
    val targetMinutes: Int,
    val dueNew: Int,
    val dueLrn: Int,
    val dueRev: Int,
    val todayAnswered: Int,
    val todayCorrect: Int,
    val todayNew: Int,
    val todayRev: Int,
    /** 7 根柱子，index 0 = 6 天前 … 6 = 今天，单位分钟 */
    val weekMinutes: IntArray,
    val streakDays: Int,
    val studyDays: Int,
) {
    val targetSeconds: Long get() = targetMinutes.toLong() * 60L

    val goalProgress: Float
        get() = if (targetMinutes <= 0) 1f else (todaySeconds.toFloat() / targetSeconds).coerceIn(0f, 1f)

    val accuracy: Float
        get() = if (todayAnswered <= 0) 0f else todayCorrect.toFloat() / todayAnswered

    val weekMax: Int get() = weekMinutes.maxOrNull()?.coerceAtLeast(1) ?: 1
}

private fun dailyLimitMinutes(ctx: Context): Int =
    PreferenceManager
        .getDefaultSharedPreferences(ctx)
        .getString(KEY_DAILY_LIMIT, "30")
        ?.toIntOrNull()
        ?: 30

/**
 * 在 IO 侧读集合。集合没打开时 [CollectionManager.withCol] 会负责打开；任何异常都返回 null，
 * 让界面显示占位而不是崩。
 */
suspend fun loadVikiStats(ctx: Context): VikiStats? =
    runCatching {
        val limit = dailyLimitMinutes(ctx)
        val usedSec = WordReport.todayUsedSec(ctx)
        CollectionManager.withCol {
            val counts = sched.counts()
            // 注意：Scheduler.dayCutoff 是「明天 4 点」的边界，不是今天开始。
            // 拿它直接当「今天 0 点」用会把今天已有的作答全部挡在外面（今日作答/正确率恒为 0），
            // 所以要减一天的秒数。
            val todayStartMs = (sched.dayCutoff - DAY_SEC) * 1000L

            var answered = 0
            var correct = 0
            var newToday = 0
            var revToday = 0

            db
                .query("select type, ease from revlog where id > ?", todayStartMs)
                .use { cur ->
                    while (cur.moveToNext()) {
                        answered++
                        if (cur.getInt(1) > 1) correct++
                        if (cur.getInt(0) == CardType.New.code) newToday++ else revToday++
                    }
                }

            // 最近 7 天（含今天）：一根柱子一天，按 dayCutoff 的日界切
            val bars = IntArray(7)
            db
                .query("select id, time from revlog where id > ?", todayStartMs - 6 * DAY_MS)
                .use { cur ->
                    while (cur.moveToNext()) {
                        val idx = ((todayStartMs - cur.getLong(0)) / DAY_MS).toInt()
                        if (idx in 0..6) bars[6 - idx] += cur.getInt(1) / 60_000 // time 列单位是毫秒，除以 60000 得分钟
                    }
                }

            // 连续打卡 + 累计天数：只往回看 400 天，够用且不扫全表
            var streak = 0
            var totalDays = 0
            var expect = 0
            db
                .query("select id from revlog where id > ? order by id desc", todayStartMs - 400 * DAY_MS)
                .use { cur ->
                    var lastIdx = -1
                    while (cur.moveToNext()) {
                        val idx = ((todayStartMs - cur.getLong(0)) / DAY_MS).toInt()
                        if (idx == lastIdx) continue
                        lastIdx = idx
                        totalDays++
                        if (idx == expect) {
                            streak++
                            expect++
                        }
                    }
                }

            VikiStats(
                todaySeconds = usedSec,
                targetMinutes = limit,
                dueNew = counts.new,
                dueLrn = counts.lrn,
                dueRev = counts.rev,
                todayAnswered = answered,
                todayCorrect = correct,
                todayNew = newToday,
                todayRev = revToday,
                weekMinutes = bars,
                streakDays = streak,
                studyDays = totalDays,
            )
        }
    }.onFailure { Timber.w(it, "Viki: 首页统计读取失败") }.getOrNull()
