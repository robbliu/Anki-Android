// SPDX-License-Identifier: GPL-3.0-or-later
// Viki Words：首页 / 报告的数据聚合（全部本地集合 + 本地上报状态，不联网）
package com.ichi2.anki.viki.ui

import android.content.Context
import androidx.preference.PreferenceManager
import com.ichi2.anki.CollectionManager
import com.ichi2.anki.libanki.CardType
import com.ichi2.anki.report.WordReport
import com.ichi2.anki.viki.VikiPlan
import timber.log.Timber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val DAY_MS = 86_400_000L
private const val DAY_SEC = 86_400L
private const val KEY_DAILY_LIMIT = "viki_daily_limit_min"

/**
 * 首页与报告页共用的一份快照。
 *
 * 口径（与 SPEC §9 上报口径一致）：
 * - 时长取 [WordReport.todayUsedSec]，即已封顶后的"计入时长"，不是停留时长；
 * - 周柱今天及已上报过的日子取 [WordReport.usedSecOn] 的真实累计，更早的日子回落到 revlog 估算；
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
    /** 掌握词量：卡片间隔 ≥ 21 天（进入长时记忆）的张数 */
    val masteredCards: Int = 0,
    /** 累计作答次数（全表 revlog，排除手动改到期） */
    val totalAnswered: Int = 0,
    /** 单日答题峰值 */
    val peakDayAnswered: Int = 0,
    /** 累计计分学习分钟（daysec_ 汇总） */
    val totalMinutes: Int = 0,
    /** 今天答对攒的星数（纯本地计数，见 VikiStars） */
    val todayStars: Int = 0,
) {
    val targetSeconds: Long get() = targetMinutes.toLong() * 60L

    val goalProgress: Float
        get() = if (targetMinutes <= 0) 1f else (todaySeconds.toFloat() / targetSeconds).coerceIn(0f, 1f)

    val accuracy: Float
        get() = if (todayAnswered <= 0) 0f else todayCorrect.toFloat() / todayAnswered

    val weekMax: Int get() = weekMinutes.maxOrNull()?.coerceAtLeast(1) ?: 1

    /** 「满分日」徽章的进度值：只有当天 100% 才把题量算进来，否则记 0 */
    val perfectBase: Int
        get() = if (todayAnswered > 0 && todayCorrect == todayAnswered) todayAnswered else 0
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
                // type = 4 是「手动改到期」的流水（ease 恒为 0），不是一次作答：
                // 错题逻辑把卡改到今天到期时会补写一条，算进分母会把正确率腰斩。
                .query("select type, ease from revlog where id > ? and type <> 4", todayStartMs)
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

            // 真实时长优先：会话结束时 WordReport 会按日落一份「当天计分秒数」（含 2 分钟空闲封顶），
            // 有记录就直接用它，没有（比如装了新版之前的日子）才回落到上面按 revlog.time 估的分钟数。
            run {
                val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                for (idx in 0..6) {
                    val day = fmt.format(Date(todayStartMs - idx * DAY_MS))
                    val sec = WordReport.usedSecOn(ctx, day)
                    if (sec > 0) bars[6 - idx] = (sec / 60).toInt()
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

            // 筛牌组按每日上限重新收卡，counts().new 永远能收满（还有 1429 张新卡没碰），
            // 所以「今天还能学几个新词」按 daily.new 减掉今天已答的新卡数再封顶。
            val newLeft = (VikiPlan.newPerDay(ctx) - newToday).coerceAtLeast(0).coerceAtMost(counts.new)

            android.util.Log.i(
                "VikiStats",
                "counts new=${counts.new} lrn=${counts.lrn} rev=${counts.rev} newLeft=$newLeft " +
                    "answered=$answered correct=$correct todayStart=$todayStartMs cutoff=${sched.dayCutoff}",
            )

            // 徽章口径的四个累计量：掌握词量 / 总答题量 / 单日峰值 / 累计时长
            var mastered = 0
            db.query("select count() from cards where ivl >= 21 and queue <> -1").use { cur ->
                if (cur.moveToNext()) mastered = cur.getInt(0)
            }
            var totalAnswered = 0
            var peakDay = 0
            run {
                val perDay = HashMap<Int, Int>()
                db.query("select id from revlog where type <> 4").use { cur ->
                    while (cur.moveToNext()) {
                        totalAnswered++
                        val dayIdx = ((sched.dayCutoff * 1000L - cur.getLong(0)) / DAY_MS).toInt()
                        perDay[dayIdx] = (perDay[dayIdx] ?: 0) + 1
                    }
                }
                peakDay = perDay.values.maxOrNull() ?: 0
            }
            var totalSec = 0L
            var hasToday = false
            run {
                val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                val todayKey = "daysec_" + fmt.format(Date(todayStartMs))
                PreferenceManager.getDefaultSharedPreferences(ctx).all.forEach { (k, v) ->
                    if (k.startsWith("daysec_")) {
                        val sec = (v as? Long) ?: (v as? String)?.toLongOrNull() ?: 0L
                        totalSec += sec
                        if (k == todayKey) hasToday = true
                    }
                }
                // 今天还没结算会话时 daysec_ 里没有今天，补上当前计分秒，避免总时长倒扣
                if (!hasToday) totalSec += usedSec
            }

            VikiStats(
                todaySeconds = usedSec,                targetMinutes = limit,
                dueNew = newLeft,
                dueLrn = counts.lrn,
                dueRev = counts.rev,
                todayAnswered = answered,
                todayCorrect = correct,
                todayNew = newToday,
                todayRev = revToday,
                weekMinutes = bars,
                streakDays = streak,
                studyDays = totalDays,
                masteredCards = mastered,
                totalAnswered = totalAnswered,
                peakDayAnswered = peakDay,
                totalMinutes = (totalSec / 60).toInt(),
                todayStars = VikiStars.today(ctx),
            )
        }
    }.onFailure { Timber.w(it, "Viki: 首页统计读取失败") }.getOrNull()
