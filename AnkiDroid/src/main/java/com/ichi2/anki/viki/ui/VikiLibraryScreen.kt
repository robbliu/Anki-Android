// SPDX-License-Identifier: GPL-3.0-or-later
// Viki Words：词书页（版本切换 + 分册进度 + 搜索）
package com.ichi2.anki.viki.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun VikiLibraryScreen(
    library: VikiLibrary?,
    seriesId: String,
    query: String,
    planCodes: Set<String>,
    weakCount: Int = 0,
    onOpenWeak: () -> Unit = {},
    onTab: (VikiTab) -> Unit,
    onSeriesChange: (String) -> Unit,
    onQueryChange: (String) -> Unit,
    onOpenBook: (VikiBook) -> Unit,
    onTogglePlan: (VikiBook) -> Unit,
) {
    val colors = MaterialTheme.vikiColors
    val dims = MaterialTheme.vikiDimens
    Scaffold(
        containerColor = colors.background,
        bottomBar = { VikiBottomBar(selected = VikiTab.DECKS, onSelect = onTab) },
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
            Text("词书", style = MaterialTheme.vikiType.pageTitle.copy(fontSize = 32.sp), color = colors.primary)
            Text(
                "这里选要背的书、设每天学多少",
                style = MaterialTheme.vikiType.caption.copy(fontSize = 16.sp),
                color = colors.textSecondary,
            )
            Text(
                "勾选要学的册：新词只从勾选的册出，复习会带上以前学过的册",
                style = MaterialTheme.vikiType.caption.copy(fontSize = 16.sp),
                color = colors.textSecondary,
            )

            // 错题本胶囊（§3.4 入口之一）：有错题才显眼，没错题也留着入口
            Surface(
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(dims.buttonCorner))
                        .clickable(onClick = onOpenWeak),
                shape = RoundedCornerShape(dims.buttonCorner),
                color = if (weakCount > 0) colors.primarySoft else Color.Transparent,
                border = androidx.compose.foundation.BorderStroke(1.dp, colors.outline),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = dims.touchMin).padding(horizontal = dims.space16),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "错题本 · $weakCount 词",
                        style = MaterialTheme.vikiType.definition.copy(fontSize = 20.sp),
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        if (weakCount > 0) "拼一拼 →" else "还没有错题 →",
                        style = MaterialTheme.vikiType.caption.copy(fontSize = 15.sp),
                        color = colors.primary,
                    )
                }
            }

            SeriesSwitcher(
                series = library?.series.orEmpty(),
                selected = seriesId,
                onSelect = onSeriesChange,
            )

            SearchField(query = query, onQueryChange = onQueryChange)

            if (query.isBlank()) {
                val books = library?.booksOf(seriesId).orEmpty()
                if (books.isEmpty()) {
                    Text("正在读取词库…", style = MaterialTheme.vikiType.caption, color = colors.textSecondary)
                }
                books.forEach { book ->
                    BookRow(
                        book = book,
                        inPlan = book.code in planCodes,
                        onOpen = { onOpenBook(book) },
                        onTogglePlan = { onTogglePlan(book) },
                    )
                }
            } else {
                val hits = library?.search(query, seriesId).orEmpty()
                if (hits.isEmpty()) {
                    Text("没找到「$query」，换个词试试", style = MaterialTheme.vikiType.caption, color = colors.textSecondary)
                } else {
                    Text("找到 ${hits.size} 个词", style = MaterialTheme.vikiType.caption, color = colors.textTertiary)
                    hits.forEach { word ->
                        WordRow(word = word, bookLabel = library?.bookTitle(word.bookCode).orEmpty())
                    }
                }
            }
            Spacer(Modifier.height(dims.space24))
        }
    }
}

@Composable
private fun SeriesSwitcher(
    series: List<VikiSeries>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    val colors = MaterialTheme.vikiColors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        series.forEach { item ->
            val isSelected = item.id == selected
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(if (isSelected) colors.primary else colors.surface)
                        .clickable { onSelect(item.id) }
                        .padding(vertical = 12.dp, horizontal = 14.dp)
                        .heightIn(min = 56.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    item.name,
                    style = MaterialTheme.vikiType.caption.copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
                    color = if (isSelected) Color.White else colors.textPrimary,
                )
                Text(
                    item.segment,
                    style = MaterialTheme.vikiType.ratingHint,
                    color = if (isSelected) Color.White.copy(alpha = 0.85f) else colors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
) {
    val colors = MaterialTheme.vikiColors
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        shape = RoundedCornerShape(24.dp),
        placeholder = { Text("搜单词或中文释义", color = colors.textTertiary) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
    )
}

@Composable
private fun BookRow(
    book: VikiBook,
    inPlan: Boolean,
    onOpen: () -> Unit,
    onTogglePlan: () -> Unit,
) {
    val colors = MaterialTheme.vikiColors
    val dims = MaterialTheme.vikiDimens
    // 已导入的册：点一下 = 加入/移出学习计划；未导入：点开去 DeckPicker 导入 apkg
    val clickable = if (book.imported) onTogglePlan else onOpen
    VikiCard(
        modifier =
            Modifier
                .clickable(enabled = book.imported || book.total > 0, onClick = clickable)
                .border(
                    width = if (inPlan) 2.dp else 0.dp,
                    color = if (inPlan) colors.primary else Color.Transparent,
                    shape = RoundedCornerShape(dims.cardCorner),
                ),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    book.title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.vikiType.caption.copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary,
                )
                if (inPlan) {
                    Box(
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.primary)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text("✓ 在学", style = MaterialTheme.vikiType.ratingHint, color = Color.White)
                    }
                    Spacer(Modifier.width(8.dp))
                }
                StatusChip(book)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text =
                        when {
                            !book.imported && book.total > 0 -> "共 ${book.total} 词 · 点开导入"
                            !book.imported -> "词表还没录入"
                            else -> "已学 ${book.learned} / ${book.total} 词"
                        },
                    modifier = if (book.imported) Modifier else Modifier.weight(1f),
                    style = MaterialTheme.vikiType.caption,
                    color = colors.textSecondary,
                )
                if (book.imported) {
                    Spacer(Modifier.width(12.dp))
                    BookProgress(
                        progress = book.progress,
                        modifier = Modifier.weight(1f),
                        barHeight = 8.dp,
                    )
                }
            }
            if (book.imported) {
                Text(
                    if (inPlan) "已加入学习计划 · 再点一下移出" else "点一下加入学习计划",
                    style = MaterialTheme.vikiType.ratingHint,
                    color = if (inPlan) colors.primary else colors.textTertiary,
                )
            }
            Spacer(Modifier.height(dims.space4))
        }
    }
}

@Composable
private fun StatusChip(book: VikiBook) {
    val colors = MaterialTheme.vikiColors
    val (label, tint) =
        when {
            !book.imported && book.total > 0 -> "待导入" to colors.primarySoft
            !book.imported -> "未收录" to colors.outline
            book.learned >= book.total && book.total > 0 -> "已学完" to colors.accentGreen
            book.learned > 0 -> "在学" to colors.accentYellow
            else -> "未开始" to colors.primarySoft
        }
    Box(
        modifier =
            Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(tint.copy(alpha = 0.9f))
                .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(label, style = MaterialTheme.vikiType.ratingHint, color = colors.textPrimary)
    }
}

@Composable
private fun WordRow(
    word: VikiWord,
    bookLabel: String,
) {
    val colors = MaterialTheme.vikiColors
    VikiCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        word.word,
                        style = MaterialTheme.vikiType.caption.copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
                        color = colors.textPrimary,
                    )
                    if (word.pos.isNotEmpty()) {
                        Spacer(Modifier.width(8.dp))
                        Text(word.pos, style = MaterialTheme.vikiType.ratingHint, color = colors.accentBlue)
                    }
                }
                Text(word.cn, style = MaterialTheme.vikiType.caption, color = colors.textSecondary)
            }
            Text(bookLabel, style = MaterialTheme.vikiType.ratingHint, color = colors.textTertiary)
        }
    }
}

/** 词库页的进度胶囊（轨道 + 填充），带右侧数字由调用方排版 */
@Composable
private fun BookProgress(
    progress: Float,
    modifier: Modifier = Modifier,
    barHeight: Dp = 8.dp,
) {
    val colors = MaterialTheme.vikiColors
    Box(
        modifier =
            modifier
                .height(barHeight)
                .clip(RoundedCornerShape(barHeight / 2))
                .background(colors.primarySoft),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth(progress.coerceIn(0f, 1f))
                    .height(barHeight)
                    .clip(RoundedCornerShape(barHeight / 2))
                    .background(colors.primary),
        )
    }
}
