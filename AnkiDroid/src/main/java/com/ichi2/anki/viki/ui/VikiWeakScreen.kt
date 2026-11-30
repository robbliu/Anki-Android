// SPDX-License-Identifier: GPL-3.0-or-later
// Viki Words：错题本页面（§3.4）——列表 + 出本进度 + 「拼一拼这 N 个」+ 家长移除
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ichi2.anki.viki.VikiWeak
import com.ichi2.anki.viki.WeakEntry
import kotlinx.coroutines.launch

/**
 * 错题本。
 *
 * @param onBack 回上一页
 * @param onStartDrill 点「拼一拼这 N 个」：带上这批词进拼写小测（唯一出本路径）
 */
@Composable
fun VikiWeakScreen(
    onBack: () -> Unit,
    onStartDrill: (List<String>) -> Unit,
    /** 「只练这几个」：这批词进小测选型页，题型由用户挑 */
    onStartPractice: (List<String>) -> Unit,
) {
    val colors = MaterialTheme.vikiColors
    val dims = MaterialTheme.vikiDimens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf<List<WeakEntry>?>(null) }
    var pendingRemove by remember { mutableStateOf<WeakEntry?>(null) }

    suspend fun reload() {
        entries = VikiWeak.entries(ctx)
    }

    LaunchedEffect(Unit) { reload() }

    val list = entries.orEmpty()
    val drillCount = list.size.coerceAtMost(VikiWeak.BATCH_LIMIT)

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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("错题本", style = MaterialTheme.vikiType.pageTitle.copy(fontSize = 32.sp), color = colors.primary)
                    Text(
                        "${list.size} 词 · 输出型拼对 2 次（隔天才算数）就毕业",
                        style = MaterialTheme.vikiType.caption.copy(fontSize = 15.sp),
                        color = colors.textSecondary,
                    )
                }
            }

            when {
                entries == null ->
                    Text("正在读取错题本…", style = MaterialTheme.vikiType.caption, color = colors.textSecondary)
                list.isEmpty() ->
                    VikiCard {
                        Text(
                            "错题本是空的",
                            style = MaterialTheme.vikiType.definition.copy(fontSize = 22.sp),
                            color = colors.textPrimary,
                        )
                        Text(
                            "小测里答错的词会自动进这里。答错打标、拼写/乱序答对 2 次（跨天）就自动划掉。",
                            style = MaterialTheme.vikiType.caption.copy(fontSize = 16.sp),
                            color = colors.textSecondary,
                        )
                    }
                else ->
                    list.forEach { entry ->
                        WeakRow(
                            entry = entry,
                            onLongPress = { pendingRemove = entry },
                        )
                    }
            }

            if (list.isNotEmpty()) {
                Spacer(Modifier.height(dims.space8))
                VikiPrimaryButton(
                    text = "拼一拼这 $drillCount 个",
                    onClick = { onStartDrill(list.take(VikiWeak.BATCH_LIMIT).map { it.word }) },
                )
                VikiSecondaryButton(
                    text = "只练这几个（选题型）",
                    onClick = { onStartPractice(list.take(VikiWeak.BATCH_LIMIT).map { it.word }) },
                )
                VikiSecondaryButton(text = "回上一页", onClick = onBack)
            } else {
                VikiSecondaryButton(text = "回上一页", onClick = onBack)
            }
            Spacer(Modifier.height(dims.space24))
        }
    }

    pendingRemove?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingRemove = null },
            title = { Text("从错题本移除？") },
            text = { Text("「${target.word}」会被摘掉错题标，进度与「认出 ✓」一起清空。适合家长手动放行已掌握的词。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        val w = target.word
                        pendingRemove = null
                        scope.launch {
                            VikiWeak.remove(ctx, w)
                            reload()
                        }
                    },
                ) { Text("移除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemove = null }) { Text("取消") }
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WeakRow(
    entry: WeakEntry,
    onLongPress: () -> Unit,
) {
    val colors = MaterialTheme.vikiColors
    val dims = MaterialTheme.vikiDimens
    val need = (2 - entry.progress).coerceAtLeast(0)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(dims.innerCorner))
                .background(colors.surface)
                .combinedClickable(onClick = {}, onLongClick = onLongPress)
                .padding(horizontal = dims.space16, vertical = dims.space12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    entry.word,
                    style = MaterialTheme.vikiType.definition.copy(fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary,
                    // 长词条（整句 note）不能把词性挤成竖排：单词占满宽度后就省略，词性保持一行
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (entry.pos.isNotBlank()) {
                    Spacer(Modifier.width(dims.space8))
                    Text(entry.pos, style = MaterialTheme.vikiType.caption, color = colors.textTertiary, maxLines = 1)
                }
            }
            Text(
                entry.cn,
                style = MaterialTheme.vikiType.caption.copy(fontSize = 15.sp),
                color = colors.textSecondary,
            )
        }
        if (entry.recognized) {
            Box(
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(dims.tagCorner))
                        .background(colors.accentGreen.copy(alpha = 0.18f))
                        .padding(horizontal = dims.space8, vertical = 2.dp),
            ) {
                Text("认出 ✓", style = MaterialTheme.vikiType.caption, color = colors.accentGreen)
            }
            Spacer(Modifier.width(dims.space8))
        }
        // 进度：两格，填满几格就是已经拼对几天
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(2) { i ->
                Box(
                    modifier =
                        Modifier
                            .width(20.dp)
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (i < entry.progress) colors.primary else colors.primarySoft),
                )
            }
        }
        Spacer(Modifier.width(dims.space8))
        Text(
            "差 $need 次",
            style = MaterialTheme.vikiType.caption.copy(fontSize = 14.sp),
            color = colors.textTertiary,
        )
    }
}
