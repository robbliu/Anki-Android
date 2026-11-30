// SPDX-License-Identifier: GPL-3.0-or-later
// Viki Words：成就徽章墙（7 维度 × 3 档）。入口在报告页「成就徽章」卡。
package com.ichi2.anki.viki.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 各档配色：Ⅰ 暖黄 / Ⅱ 薄荷绿 / Ⅲ 天蓝 */
@Composable
internal fun tierTint(tier: Int): Color {
    val colors = MaterialTheme.vikiColors
    return when (tier) {
        1 -> colors.accentYellow
        2 -> colors.accentGreen
        else -> colors.accentBlue
    }
}

private val TIER_LABEL = listOf("Ⅰ", "Ⅱ", "Ⅲ")

@Composable
fun VikiBadgesScreen(
    unlocked: Set<String>,
    stats: VikiStats?,
    onBack: () -> Unit,
) {
    val colors = MaterialTheme.vikiColors
    val dims = MaterialTheme.vikiDimens
    val total = VIKI_BADGES.size
    val lightCount = VIKI_BADGES.count { it.id in unlocked }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(colors.background)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = dims.screenEdge),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(dims.cardGap),
        ) {
            Spacer(Modifier.height(dims.space8))
            Text("成就徽章", style = MaterialTheme.vikiType.pageTitle.copy(fontSize = 32.sp), color = colors.primary)
            Text(
                "七个维度各三档 · 已点亮 $lightCount / $total（点亮的永久保留）",
                style = MaterialTheme.vikiType.caption.copy(fontSize = 15.sp),
                color = colors.textSecondary,
            )

            VIKI_BADGE_GROUPS.forEach { group ->
                val badges = VIKI_BADGES.filter { it.group == group }
                VikiCard {
                    Text(
                        group,
                        style = MaterialTheme.vikiType.definition.copy(fontSize = 22.sp),
                        color = colors.textPrimary,
                    )
                    Spacer(Modifier.height(dims.space12))
                    Row(horizontalArrangement = Arrangement.spacedBy(dims.space8)) {
                        badges.forEach { badge ->
                            BadgeCell(
                                badge = badge,
                                unlocked = badge.id in unlocked,
                                stats = stats,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        // 不足三档的维度右对齐补空位，保持列宽一致
                        repeat(3 - badges.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }

            Spacer(Modifier.height(dims.space8))
            VikiSecondaryButton(text = "回上一页", onClick = onBack)
            Spacer(Modifier.height(dims.space24))
        }
    }
}

@Composable
private fun BadgeCell(
    badge: VikiBadge,
    unlocked: Boolean,
    stats: VikiStats?,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.vikiColors
    val tint = tierTint(badge.tier)
    val current = stats?.let { badge.current(it) } ?: 0
    val progress = if (badge.target <= 0) 1f else (current.toFloat() / badge.target).coerceIn(0f, 1f)

    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(32.dp))
                    .background(if (unlocked) tint.copy(alpha = 0.35f) else colors.outline),
        ) {
            Text(
                text = if (unlocked) "★" else "☆",
                fontSize = 26.sp,
                color = if (unlocked) colors.primary else colors.textTertiary,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = TIER_LABEL[(badge.tier - 1).coerceIn(0, 2)],
                fontSize = 11.sp,
                color = if (unlocked) tint else colors.textTertiary,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 6.dp, bottom = 4.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = badge.title,
            style = MaterialTheme.vikiType.caption.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
            color = if (unlocked) colors.textPrimary else colors.textTertiary,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
        Text(
            text = if (unlocked) "已点亮" else "${current.coerceAtMost(badge.target)} / ${badge.target}",
            style = MaterialTheme.vikiType.caption.copy(fontSize = 12.sp),
            color = if (unlocked) tint else colors.textTertiary,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
        Text(
            text = badge.desc,
            style = MaterialTheme.vikiType.caption.copy(fontSize = 12.sp),
            color = colors.textTertiary,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}

/** 报告页卡片用的一行摘要：下一枚目标 */
internal fun nextBadgeHint(
    unlocked: Set<String>,
    stats: VikiStats?,
): String {
    val next = VIKI_BADGES.firstOrNull { it.id !in unlocked } ?: return "全部 21 枚已点亮，厉害了！"
    val current = stats?.let { next.current(it) } ?: 0
    return "下一枚：${next.desc}（${current.coerceAtMost(next.target)} / ${next.target}）"
}
