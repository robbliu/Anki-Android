// SPDX-License-Identifier: GPL-3.0-or-later
// Viki Words：今日报告（正确率环 + 三项指标 + 本周柱图 + 徽章）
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun VikiReportScreen(
    stats: VikiStats?,
    dateLabel: String,
    weakCount: Int = 0,
    onOpenWeak: () -> Unit = {},
    onOpenHome: () -> Unit,
    onOpenDecks: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val colors = MaterialTheme.vikiColors
    val dims = MaterialTheme.vikiDimens
    Scaffold(
        containerColor = colors.background,
        bottomBar = {
            VikiBottomBar(
                selected = VikiTab.REPORT,
                onSelect = {
                    when (it) {
                        VikiTab.HOME -> onOpenHome()
                        VikiTab.DECKS -> onOpenDecks()
                        else -> onOpenSettings()
                    }
                },
            )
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
                text = "今天的收获",
                style = MaterialTheme.vikiType.pageTitle.copy(fontSize = 32.sp),
                color = colors.primary,
            )
            Text(
                text = dateLabel,
                style = MaterialTheme.vikiType.caption.copy(fontSize = 15.sp),
                color = colors.textSecondary,
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.textPrimary.copy(alpha = 0.06f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
            )

            VikiCard {
                Text("学习成果", style = MaterialTheme.vikiType.definition.copy(fontSize = 22.sp), color = colors.textPrimary)
                Spacer(Modifier.height(dims.space12))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AccuracyRing(stats?.accuracy ?: 0f)
                    Spacer(Modifier.size(dims.space16))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        MetricRow("学习时长", "${((stats?.todaySeconds ?: 0L) / 60).toInt()}", "分钟", colors.accentYellow)
                        MetricRow("新学单词", "${stats?.todayNew ?: 0}", "个", colors.accentGreen)
                        MetricRow("复习单词", "${stats?.todayRev ?: 0}", "个", colors.accentBlue)
                    }
                }
            }

            VikiCard(modifier = Modifier.clip(RoundedCornerShape(24.dp)).clickable(onClick = onOpenWeak)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("错题本", style = MaterialTheme.vikiType.definition.copy(fontSize = 22.sp), color = colors.textPrimary)
                        Text(
                            if (weakCount > 0) "$weakCount 词等着拼一拼" else "还没有错题，继续保持",
                            style = MaterialTheme.vikiType.caption.copy(fontSize = 15.sp),
                            color = colors.textSecondary,
                        )
                    }
                    Text(
                        if (weakCount > 0) "$weakCount 词 →" else "去看看 →",
                        style = MaterialTheme.vikiType.caption.copy(fontSize = 16.sp),
                        color = colors.primary,
                    )
                }
            }

            VikiCard {
                Text("本周学习时长", style = MaterialTheme.vikiType.definition.copy(fontSize = 22.sp), color = colors.textPrimary)
                Spacer(Modifier.height(dims.space12))
                WeekBars(stats?.weekMinutes ?: IntArray(7), stats?.weekMax ?: 1)
            }

            VikiCard {
                Text("成就徽章", style = MaterialTheme.vikiType.definition.copy(fontSize = 22.sp), color = colors.textPrimary)
                Spacer(Modifier.height(dims.space12))
                Row(horizontalArrangement = Arrangement.spacedBy(dims.space12)) {
                    Badge(
                        title = "连续 5 天",
                        caption = "坚持学习，真棒！",
                        unlocked = (stats?.streakDays ?: 0) >= 5,
                        tint = colors.accentYellow,
                        modifier = Modifier.weight(1f),
                    )
                    Badge(
                        title = "满分一次",
                        caption = "今天的正确率 100%",
                        unlocked = (stats?.todayAnswered ?: 0) >= 5 && stats?.accuracy == 1f,
                        tint = colors.accentGreen,
                        modifier = Modifier.weight(1f),
                    )
                    Badge(
                        title = "小小学者",
                        caption = "累计学习 30 天",
                        unlocked = (stats?.studyDays ?: 0) >= 30,
                        tint = colors.accentBlue,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(dims.space24))
        }
    }
}

@Composable
private fun AccuracyRing(accuracy: Float) {
    val colors = MaterialTheme.vikiColors
    Box(contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(120.dp)) {
            val stroke = 16.dp.toPx()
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
            val sweep = 360f * accuracy.coerceIn(0f, 1f)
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
            Text(
                text = "${(accuracy * 100).toInt()}%",
                style = MaterialTheme.vikiType.pageTitle.copy(fontSize = 30.sp),
                color = colors.textPrimary,
            )
            Text("正确率", style = MaterialTheme.vikiType.caption, color = colors.textSecondary)
        }
    }
}

@Composable
private fun MetricRow(
    label: String,
    value: String,
    unit: String,
    tint: Color,
) {
    val colors = MaterialTheme.vikiColors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(
            modifier =
                Modifier
                    .size(10.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(tint),
        )
        Spacer(Modifier.size(8.dp))
        Text(
            label,
            style = MaterialTheme.vikiType.caption.copy(fontSize = 16.sp),
            color = colors.textSecondary,
            modifier = Modifier.weight(1f),
        )
        Text(value, style = MaterialTheme.vikiType.definition.copy(fontSize = 22.sp), color = colors.primary)
        Spacer(Modifier.size(2.dp))
        Text(unit, style = MaterialTheme.vikiType.caption, color = colors.textSecondary)
    }
}

/** 中文单字星期标签：周一到周日 */
private fun weekdayShort(date: LocalDate): String {
    val full = date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.SIMPLIFIED_CHINESE)
    return full.removePrefix("星期")
}

/** 七根柱子 + 顶部数值，纯 Canvas 绘制，最大值为今天的相对高度 */
@Composable
private fun WeekBars(
    minutes: IntArray,
    max: Int,
) {
    val colors = MaterialTheme.vikiColors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        // 标签按真实日期算，最后一个是今天（不能写死「一..日」，否则今天落到「日」）
        val today = LocalDate.now()
        val labels = (6 downTo 0).map { daysAgo -> weekdayShort(today.minusDays(daysAgo.toLong())) }
        minutes.forEachIndexed { index, value ->
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = value.toString(),
                    style = MaterialTheme.vikiType.ratingHint,
                    color = colors.textSecondary,
                )
                Spacer(Modifier.height(4.dp))
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height((14 + 64 * (value.toFloat() / max)).dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (index == 6) colors.primary else colors.primary.copy(alpha = 0.55f)),
                )
                Spacer(Modifier.height(6.dp))
                Text(labels[index], style = MaterialTheme.vikiType.ratingHint, color = colors.textTertiary)
            }
        }
    }
}

@Composable
private fun Badge(
    title: String,
    caption: String,
    unlocked: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.vikiColors
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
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
        }
        Text(
            title,
            style = MaterialTheme.vikiType.caption.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
            color = colors.textPrimary,
        )
        Text(caption, style = MaterialTheme.vikiType.ratingHint, color = colors.textSecondary)
    }
}
