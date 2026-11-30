// SPDX-License-Identifier: GPL-3.0-or-later
// Viki Words：首页（今日目标环 + 继续学习 + 三格入口）
package com.ichi2.anki.viki.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ichi2.anki.viki.StudyMode

/** 底部导航的四个格子：先用系统 emoji 当图标（真素材等统一做 UI 时再换） */
enum class VikiTab(
    val label: String,
    val icon: String,
) {
    HOME("首页", "🏠"),
    DECKS("词书", "📚"),
    REPORT("报告", "📊"),
    SETTINGS("设置", "⚙️"),
}

@Composable
fun VikiHomeScreen(
    stats: VikiStats?,
    onStartStudy: (StudyMode) -> Unit,
    onOpenDecks: () -> Unit,
    onOpenReport: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenQuiz: () -> Unit = {},
    /** 刚解锁、还没告知用户的徽章（首页弹一次） */
    newBadges: List<VikiBadge> = emptyList(),
    onDismissNewBadges: () -> Unit = {},
) {
    val colors = MaterialTheme.vikiColors
    val dims = MaterialTheme.vikiDimens
    val ctx = LocalContext.current
    Scaffold(
        containerColor = colors.background,
        bottomBar = {
            VikiBottomBar(selected = VikiTab.HOME, onSelect = { tab ->
                when (tab) {
                    VikiTab.HOME -> Unit
                    VikiTab.DECKS -> onOpenDecks()
                    VikiTab.REPORT -> onOpenReport()
                    else -> onOpenSettings()
                }
            })
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = dims.screenEdge),
            verticalArrangement = Arrangement.spacedBy(dims.cardGap),
        ) {
            Spacer(Modifier.height(dims.space8))
            Text(
                text = "Viki Words",
                style = MaterialTheme.vikiType.wordMedium.copy(fontSize = 34.sp),
                color = colors.primary,
            )
            Text(
                text = "每天一点，英语更棒！",
                style = MaterialTheme.vikiType.caption.copy(fontSize = 16.sp),
                color = colors.textSecondary,
                modifier = Modifier.padding(bottom = dims.space4),
            )

            // 今日目标
            VikiCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GoalRing(
                        progress = stats?.goalProgress ?: 0f,
                        top = if (stats == null) "—" else "${(stats.todaySeconds / 60).toInt()}",
                        bottom = if (stats == null || stats.targetMinutes <= 0) "分钟" else "/${stats.targetMinutes} 分钟",
                    )
                    Spacer(Modifier.size(dims.space16))
                    Column(verticalArrangement = Arrangement.spacedBy(dims.space8)) {
                        Text("今日目标", style = MaterialTheme.vikiType.definition.copy(fontSize = 24.sp), color = colors.textPrimary)
                        Spacer(Modifier.height(dims.space4))
                        Text(
                            text = "已学 ${((stats?.todaySeconds ?: 0L) / 60).toInt()} 分钟",
                            style = MaterialTheme.vikiType.caption.copy(fontSize = 17.sp),
                            color = colors.textPrimary,
                        )
                        Text(
                            text = "连续打卡 ${stats?.streakDays ?: 0} 天",
                            style = MaterialTheme.vikiType.caption.copy(fontSize = 17.sp),
                            color = colors.textPrimary,
                        )
                        Text(
                            text = "⭐ 今天攒了 ${stats?.todayStars ?: 0} 颗星",
                            style = MaterialTheme.vikiType.caption.copy(fontSize = 17.sp),
                            color = colors.primaryDark,
                        )
                    }
                }
            }

            // 今日任务：一个入口把“今天要做什么”说完，别让人在四个按钮之间猜
            VikiCard(modifier = Modifier.background(colors.primarySoft, RoundedCornerShape(dims.cardCorner))) {
                Text(
                    text = "今天的任务",
                    style = MaterialTheme.vikiType.definition.copy(fontSize = 26.sp),
                    color = colors.textPrimary,
                )
                Text(
                    text =
                        if (stats == null) {
                            "集合还没准备好，稍后再试"
                        } else if (stats.dueNew + stats.dueLrn + stats.dueRev == 0) {
                            "今天的词已经清空了，明天见"
                        } else {
                            "新词 ${stats.dueNew} 个 · 复习 ${stats.dueRev + stats.dueLrn} 个"
                        },
                    style = MaterialTheme.vikiType.caption.copy(fontSize = 17.sp),
                    color = colors.textSecondary,
                    modifier = Modifier.padding(top = dims.space4),
                )
                Text(
                    text = "新词先看一遍卡，复习直接考",
                    style = MaterialTheme.vikiType.caption,
                    color = colors.textTertiary,
                    modifier = Modifier.padding(top = 2.dp, bottom = dims.space12),
                )
                VikiPrimaryButton(text = "开始学习", onClick = { onStartStudy(StudyMode.NORMAL) })
            }

            // 次要入口：只想单独练某一类时用
            Text(
                text = "只想单独练一类？",
                style = MaterialTheme.vikiType.caption.copy(fontSize = 16.sp),
                color = colors.textTertiary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(dims.space12)) {
                EntryTile(
                    icon = "🌱",
                    title = "新词",
                    caption = "只看新词",
                    value = "${stats?.dueNew ?: 0} 个",
                    tint = colors.accentGreen,
                    modifier = Modifier.weight(1f),
                    onClick = { onStartStudy(StudyMode.NEW_FIRST) },
                )
                EntryTile(
                    icon = "🔁",
                    title = "复习",
                    caption = "只清复习",
                    value = "${(stats?.dueRev ?: 0) + (stats?.dueLrn ?: 0)} 个",
                    tint = colors.accentYellow,
                    modifier = Modifier.weight(1f),
                    onClick = { onStartStudy(StudyMode.REVIEW_FIRST) },
                )
                EntryTile(
                    icon = "✅",
                    title = "小测",
                    caption = "不计学习时长",
                    value = "${VikiQuizLevel.quizCount(ctx)} 题",
                    tint = colors.accentBlue,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenQuiz,
                )
            }
            Spacer(Modifier.height(dims.space24))
        }
    }

    // 新徽章提示：解锁即弹，一次收下全部新得的（不做逐枚动画，等统一 UI 时再做）
    if (newBadges.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = onDismissNewBadges,
            title = { Text(if (newBadges.size == 1) "拿到一枚新徽章！" else "拿到 ${newBadges.size} 枚新徽章！") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    newBadges.forEach { badge ->
                        Text(
                            "🏅 ${badge.title}",
                            style = MaterialTheme.vikiType.exampleCn.copy(fontSize = 20.sp),
                            color = colors.textPrimary,
                        )
                        Text(
                            badge.desc,
                            style = MaterialTheme.vikiType.caption.copy(fontSize = 15.sp),
                            color = colors.textSecondary,
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = onDismissNewBadges) { Text("收下") } },
        )
    }
}

/** 目标环：轨道 + 进度弧 + 中心数字（不接图片素材，纯 Canvas） */
@Composable
private fun GoalRing(
    progress: Float,
    top: String,
    bottom: String,
) {
    val colors = MaterialTheme.vikiColors
    Box(contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(118.dp)) {
            val stroke = 14.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(
                color = colors.primarySoft,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke),
            )
            val sweep = 360f * progress.coerceIn(0f, 1f)
            if (sweep > 0f) {
                drawArc(
                    color = colors.primary,
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = stroke),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text = top, style = MaterialTheme.vikiType.pageTitle.copy(fontSize = 32.sp), color = colors.textPrimary)
            Text(text = bottom, style = MaterialTheme.vikiType.caption, color = colors.textSecondary)
        }
    }
}

@Composable
private fun EntryTile(
    icon: String,
    title: String,
    caption: String,
    value: String,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)?,
) {
    val colors = MaterialTheme.vikiColors
    Column(
        modifier =
            modifier
                .clip(RoundedCornerShape(MaterialTheme.vikiDimens.cardCorner))
                .background(tint.copy(alpha = 0.16f))
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(MaterialTheme.vikiDimens.cardPadding)
                .heightIn(min = 118.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(icon, style = MaterialTheme.vikiType.caption.copy(fontSize = 26.sp))
        Text(
            title,
            style = MaterialTheme.vikiType.exampleCn.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold),
            color = colors.textPrimary,
        )
        Text(caption, style = MaterialTheme.vikiType.caption, color = colors.textSecondary)
        Spacer(Modifier.height(6.dp))
        Text(value, style = MaterialTheme.vikiType.definition.copy(fontSize = 20.sp), color = colors.textPrimary)
    }
}

/** 底部四项导航（§5.6：24dp 图标 + 14sp 文字；素材未定稿，先用文字与短横条） */
@Composable
fun VikiBottomBar(
    selected: VikiTab,
    onSelect: (VikiTab) -> Unit,
) {
    val colors = MaterialTheme.vikiColors
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(colors.surface)
                // 必须给手势条留位：否则 14sp 文字正好压在系统手势区，点「报告/设置」会点不动
                .navigationBarsPadding()
                .padding(top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        VikiTab.entries.forEach { tab ->
            val isSelected = tab == selected
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier =
                    Modifier
                        .clickable { onSelect(tab) }
                        .heightIn(min = 48.dp, max = 56.dp)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = tab.icon,
                    style = MaterialTheme.vikiType.caption.copy(fontSize = 22.sp),
                    modifier = Modifier.alpha(if (isSelected) 1f else 0.55f),
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = tab.label,
                    style = MaterialTheme.vikiType.ratingHint.copy(fontSize = 14.sp),
                    color = if (isSelected) colors.primary else colors.textSecondary,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
