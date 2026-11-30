// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.viki.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 暖橙卡片：白底 + 1dp 描边（§4：卡片用描边替代阴影），圆角 24dp，内边 20dp。
 */
@Composable
fun VikiCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val dimens = MaterialTheme.vikiDimens
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(dimens.cardCorner),
        color = MaterialTheme.vikiColors.surface,
        border = BorderStroke(1.dp, MaterialTheme.vikiColors.outline),
    ) {
        Column(modifier = Modifier.padding(dimens.cardPadding), content = content)
    }
}

/** 主操作按钮：胶囊 28dp、最小高 64dp、主色底白字（§4）。 */
@Composable
fun VikiPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val dimens = MaterialTheme.vikiDimens
    val colors = MaterialTheme.vikiColors
    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = dimens.primaryButtonHeight)
                .clip(RoundedCornerShape(dimens.buttonCorner))
                .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(dimens.buttonCorner),
        color = if (enabled) colors.primary else colors.ratingHard,
    ) {
        Box(modifier = Modifier.fillMaxWidth().heightIn(min = dimens.primaryButtonHeight), contentAlignment = Alignment.Center) {
            Text(
                text = text,
                style = MaterialTheme.vikiType.button,
                color = if (enabled) Color.White else colors.textTertiary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** 次要按钮：透明底 + 1dp 描边，用于「回首页」「退出小测」等不抢主操作的场合。 */
@Composable
fun VikiSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val dimens = MaterialTheme.vikiDimens
    val colors = MaterialTheme.vikiColors
    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = dimens.touchMin)
                .clip(RoundedCornerShape(dimens.buttonCorner))
                .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(dimens.buttonCorner),
        color = Color.Transparent,
        border = BorderStroke(1.dp, colors.outline),
    ) {
        Box(modifier = Modifier.fillMaxWidth().heightIn(min = dimens.touchMin), contentAlignment = Alignment.Center) {
            Text(
                text = text,
                style = MaterialTheme.vikiType.button.copy(fontSize = 22.sp),
                color = if (enabled) colors.textSecondary else colors.textTertiary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * 轻量退出钮（参考百词斩/万词王）：顶栏左侧一个「× 退出」，不占主操作位、不做成显眼大按钮。
 * 视觉淡（灰字），但可点区域仍留 40dp 高，孩子点得到。
 */
@Composable
fun VikiQuitChip(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.vikiColors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        modifier =
            modifier
                .heightIn(min = 40.dp)
                .clip(RoundedCornerShape(18.dp))
                .clickable(onClick = onClick)
                .padding(start = 4.dp, end = 10.dp),
    ) {
        Text(text = "×", fontSize = 18.sp, color = colors.textTertiary)
        Text(text = text, style = MaterialTheme.vikiType.caption.copy(fontSize = 14.sp), color = colors.textTertiary)
    }
}

/**
 * 胶囊进度条（§5.1）：轨道 [VikiColors.primarySoft]，填充 [VikiColors.primary]，右侧跟随 `7/20` 数字。
 */
@Composable
fun VikiPillProgress(
    progress: Float,
    modifier: Modifier = Modifier,
    countLabel: String? = null,
) {
    val dimens = MaterialTheme.vikiDimens
    val colors = MaterialTheme.vikiColors
    val safeProgress = progress.coerceIn(0f, 1f)
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(dimens.space8),
    ) {
        Box(
            modifier =
                Modifier
                    .weight(1f)
                    .height(dimens.progressHeight)
                    .clip(RoundedCornerShape(dimens.progressHeight / 2))
                    .background(colors.primarySoft),
        ) {
            Box(
                modifier =
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(safeProgress)
                        .clip(RoundedCornerShape(dimens.progressHeight / 2))
                        .background(colors.primary),
            )
        }
        if (countLabel != null) {
            Text(text = countLabel, style = MaterialTheme.vikiType.caption, color = colors.textSecondary)
        }
    }
}

/**
 * 四档调度条（§5.3）：等宽四钮「重来 / 困难 / 良好 / 简单」，底色浅红/浅灰/浅绿/浅蓝，
 * 每钮下方小字显示间隔。仅在「手动选择」评分方式下显示。
 *
 * @param ratings 固定为 Again / Hard / Good / Easy 四档，索引 0..3
 */
@Composable
fun VikiRatingBar(
    labels: List<String>,
    intervals: List<String>,
    onRate: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    require(labels.size == 4 && intervals.size == 4) { "VikiRatingBar 需要 4 个档位" }
    val colors = MaterialTheme.vikiColors
    val dimens = MaterialTheme.vikiDimens
    val backgrounds = listOf(colors.ratingAgain, colors.ratingHard, colors.ratingGood, colors.ratingEasy)
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(dimens.space8),
    ) {
        labels.forEachIndexed { index, label ->
            RatingButton(
                label = label,
                hint = intervals[index],
                background = backgrounds[index],
                modifier = Modifier.weight(1f),
                onClick = { onRate(index) },
            )
        }
    }
}

@Composable
private fun RowScope.RatingButton(
    label: String,
    hint: String,
    background: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val dimens = MaterialTheme.vikiDimens
    val colors = MaterialTheme.vikiColors
    Surface(
        modifier =
            modifier
                .heightIn(min = dimens.touchMin)
                .clip(RoundedCornerShape(dimens.tagCorner))
                .clickable(onClick = onClick),
        shape = RoundedCornerShape(dimens.tagCorner),
        color = background,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = dimens.space8, horizontal = dimens.space4),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(text = label, style = MaterialTheme.vikiType.definition, color = colors.textPrimary, textAlign = TextAlign.Center)
            Text(text = hint, style = MaterialTheme.vikiType.ratingHint, color = colors.textSecondary, textAlign = TextAlign.Center)
        }
    }
}
