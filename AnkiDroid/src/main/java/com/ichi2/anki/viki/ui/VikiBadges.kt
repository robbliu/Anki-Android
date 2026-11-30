// SPDX-License-Identifier: GPL-3.0-or-later
// Viki Words：成就徽章体系。
//
// 设计口径：
// - 七个维度，每个维度三档（Ⅰ 入门 / Ⅱ 进阶 / Ⅲ 大师），共 21 枚；
// - 判定全部由本地统计算出，不联网；
// - 一旦点亮就**永久保留**（写 prefs 集合 viki_badges），连续打卡断了也不会把已得的勋章收回。
package com.ichi2.anki.viki.ui

import android.content.Context
import androidx.preference.PreferenceManager

/** 一档徽章：同一个维度下分 1/2/3 级 */
data class VikiBadge(
    val id: String,
    val group: String,
    val tier: Int,
    val title: String,
    val desc: String,
    val target: Int,
    /** 当前进度值（用于展示「62 / 200」和判定是否达标） */
    val current: (VikiStats) -> Int,
)

private const val KEY_UNLOCKED = "viki_badges"

/** 维度顺序 + 展示名（报告页与徽章页共用） */
val VIKI_BADGE_GROUPS: List<String> =
    listOf("坚持", "学习天数", "掌握词量", "答题总量", "单日峰值", "学习时长", "满分日")

/** 21 枚徽章定义（目标值即达标线） */
val VIKI_BADGES: List<VikiBadge> =
    buildList {
        // 1. 坚持：连续打卡天数
        add(VikiBadge("streak1", "坚持", 1, "小有恒心", "连续打卡 5 天", 5) { it.streakDays })
        add(VikiBadge("streak2", "坚持", 2, "习惯养成", "连续打卡 15 天", 15) { it.streakDays })
        add(VikiBadge("streak3", "坚持", 3, "雷打不动", "连续打卡 30 天", 30) { it.streakDays })
        // 2. 学习天数：累计有作答的天数
        add(VikiBadge("days1", "学习天数", 1, "小小学者", "累计学习 30 天", 30) { it.studyDays })
        add(VikiBadge("days2", "学习天数", 2, "勤学不辍", "累计学习 100 天", 100) { it.studyDays })
        add(VikiBadge("days3", "学习天数", 3, "学海无涯", "累计学习 200 天", 200) { it.studyDays })
        // 3. 掌握词量：间隔 ≥ 21 天的卡（进入长时记忆）
        add(VikiBadge("master1", "掌握词量", 1, "入门五十", "掌握 50 个词", 50) { it.masteredCards })
        add(VikiBadge("master2", "掌握词量", 2, "两百词库", "掌握 200 个词", 200) { it.masteredCards })
        add(VikiBadge("master3", "掌握词量", 3, "五百词库", "掌握 500 个词", 500) { it.masteredCards })
        // 4. 答题总量：累计作答次数
        add(VikiBadge("total1", "答题总量", 1, "五百次作答", "累计答题 500 次", 500) { it.totalAnswered })
        add(VikiBadge("total2", "答题总量", 2, "两千次作答", "累计答题 2000 次", 2000) { it.totalAnswered })
        add(VikiBadge("total3", "答题总量", 3, "五千次作答", "累计答题 5000 次", 5000) { it.totalAnswered })
        // 5. 单日峰值：一天最多答多少题
        add(VikiBadge("peak1", "单日峰值", 1, "一天 30 题", "单日答满 30 题", 30) { it.peakDayAnswered })
        add(VikiBadge("peak2", "单日峰值", 2, "一天 60 题", "单日答满 60 题", 60) { it.peakDayAnswered })
        add(VikiBadge("peak3", "单日峰值", 3, "一天 120 题", "单日答满 120 题", 120) { it.peakDayAnswered })
        // 6. 学习时长：累计计分分钟（WordReport 的 daysec_ 汇总）
        add(VikiBadge("time1", "学习时长", 1, "一小时", "累计学习 60 分钟", 60) { it.totalMinutes })
        add(VikiBadge("time2", "学习时长", 2, "五小时", "累计学习 300 分钟", 300) { it.totalMinutes })
        add(VikiBadge("time3", "学习时长", 3, "十五小时", "累计学习 900 分钟", 900) { it.totalMinutes })
        // 7. 满分日：当天正确率 100% 且题量达到门槛（达标即永久点亮）
        add(VikiBadge("perfect1", "满分日", 1, "满分一次", "当天答 5 题全对", 5) { it.perfectBase })
        add(VikiBadge("perfect2", "满分日", 2, "满分十题", "当天答 10 题全对", 10) { it.perfectBase })
        add(VikiBadge("perfect3", "满分日", 3, "满分二十", "当天答 20 题全对", 20) { it.perfectBase })
    }

/** 按 id 取定义 */
fun vikiBadgeOf(id: String): VikiBadge? = VIKI_BADGES.firstOrNull { it.id == id }

/** 读已点亮的徽章 id（永久集合） */
fun unlockedBadges(ctx: Context): Set<String> =
    PreferenceManager
        .getDefaultSharedPreferences(ctx)
        .getStringSet(KEY_UNLOCKED, emptySet())
        ?.toSet()
        ?: emptySet()

/**
 * 用当前统计刷新一次解锁集合：新达标的并进去，旧的一律保留（不回收）。
 *
 * @return 更新后的完整解锁集合
 */
fun refreshBadges(
    ctx: Context,
    stats: VikiStats,
): Set<String> {
    val old = unlockedBadges(ctx)
    val now = VIKI_BADGES.filter { it.current(stats) >= it.target }.map { it.id }.toSet()
    val merged = old + now
    if (merged.size != old.size) {
        PreferenceManager.getDefaultSharedPreferences(ctx).edit().putStringSet(KEY_UNLOCKED, merged).apply()
    }
    return merged
}
