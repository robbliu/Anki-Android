// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.viki.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.preference.PreferenceManager
import com.ichi2.anki.BuildConfig
import com.ichi2.anki.R
import com.ichi2.anki.report.WordReport

private const val DAILY_LIMIT_KEY = "viki_daily_limit_min"
private const val PRESET_KEY = "viki_deck_preset"
private const val NEW_PER_DAY_KEY = "viki_new_per_day"
private const val BATCH_SIZE_KEY = "viki_batch_size"
private const val QUIZ_COUNT_KEY = "viki_quiz_count"
private const val OPTION_COUNT_KEY = "viki_option_count"
private const val WEAK_LIMIT_KEY = "viki_weak_limit"
private const val WEAK_BATCH_KEY = "viki_weak_batch"
private const val RATING_MODE_KEY = "viki_rating_mode"
private const val QUIZ_LEVEL_KEY = "viki_quiz_level"
private const val BLOCK_KEY = "viki_block_when_done"
private const val SOUND_KEY = "viki_sound_enabled"
private const val ACCENT_KEY = "viki_voice_accent"
private const val RATE_KEY = "viki_speech_rate"
private const val PIN_KEY = "viki_parent_pin"
private const val APP_THEME_KEY = "appTheme"
private const val KEEP_SCREEN_ON_KEY = "keepScreenOn"

private data class OptionRequest(
    val title: String,
    val values: Array<String>,
    val labels: Array<String>,
    val current: String,
    val onPick: (String) -> Unit,
)

/**
 * Viki 设置页（Compose 版，替换原来的 preference XML 列表）。
 *
 * 只放 §6.1 A 组可见项 + 关于；Anki 原始设置仍隐藏。
 * 「评分方式」暂不出现：手动/自动两档必须等复习页支持自动映射后再上，
 * 否则就是一个切了没效果的假开关。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VikiSettingsScreen(onBack: () -> Unit) {
    VikiTheme {
        val ctx = LocalContext.current
        val prefs = remember { PreferenceManager.getDefaultSharedPreferences(ctx) }
        // 老版本把每日上限写成 Int 放在 viki_word_report 里，这里保留一次性迁移（只补缺）
        remember { migrateLegacyDailyLimit(ctx, prefs) }
        // 改完一个值 +1，触发整页重读（设置项不多，比逐项 remember 少踩漏刷新的坑）
        var revision by remember { mutableIntStateOf(0) }
        var optionRequest by remember { mutableStateOf<OptionRequest?>(null) }
        var pinState by remember { mutableStateOf<PinRequest?>(null) }
        val colors = MaterialTheme.vikiColors
        val dims = MaterialTheme.vikiDimens

        fun putString(
            key: String,
            value: String,
        ) {
            prefs.edit().putString(key, value).apply()
            revision++
        }

        fun putBoolean(
            key: String,
            value: Boolean,
        ) {
            prefs.edit().putBoolean(key, value).apply()
            revision++
        }

        /** 家长锁：密码通过（或首次设定完成）后才执行 action */
        fun withParentPin(action: () -> Unit) {
            pinState = PinRequest(action)
        }

        fun openOptions(
            title: String,
            valuesRes: Int,
            labelsRes: Int,
            key: String,
            fallback: String,
            gated: Boolean,
        ) {
            val values = ctx.resources.getStringArray(valuesRes)
            val labels = ctx.resources.getStringArray(labelsRes)
            val current = prefs.getString(key, fallback) ?: fallback
            optionRequest =
                OptionRequest(title, values, labels, current) { picked ->
                    if (gated) {
                        withParentPin { putString(key, picked) }
                    } else {
                        putString(key, picked)
                    }
                }
        }

        val streak = remember(revision) { WordReport.unknownStreak(ctx) }
        val pendingReports = remember(revision) { WordReport.pendingCount(ctx) }

        Scaffold(
            containerColor = colors.background,
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = ctx.getString(R.string.viki_settings_title),
                            style = MaterialTheme.vikiType.pageTitle.copy(fontSize = 22.sp),
                            color = colors.textPrimary,
                        )
                    },
                    navigationIcon = {
                        Text(
                            text = "‹",
                            fontSize = 28.sp,
                            color = colors.primary,
                            modifier =
                                Modifier
                                    .clickable(onClick = onBack)
                                    .padding(horizontal = dims.space16, vertical = dims.space4),
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.background),
                )
            },
        ) { padding ->
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = dims.screenEdge, vertical = dims.space8),
                verticalArrangement = Arrangement.spacedBy(dims.cardGap),
            ) {
                SectionTitle(ctx.getString(R.string.viki_cat_study))

                if (streak >= 3) {
                    VikiCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "同步异常，数据已本地留存",
                                    style = MaterialTheme.vikiType.caption.copy(fontSize = 16.sp),
                                    color = colors.textPrimary,
                                )
                                Text(
                                    text = "待续传 $pendingReports 条 · 连续 $streak 次未收到回执",
                                    style = MaterialTheme.vikiType.caption,
                                    color = colors.textSecondary,
                                )
                            }
                            Text(
                                text = "立即重发",
                                style = MaterialTheme.vikiType.caption.copy(fontSize = 16.sp),
                                color = colors.primary,
                                modifier =
                                    Modifier
                                        .clickable {
                                            WordReport.retryNow(ctx)
                                            revision++
                                        }.padding(dims.space8),
                            )
                        }
                    }
                }

                ValueRow(
                    title = ctx.getString(R.string.viki_daily_limit_title),
                    summary = ctx.getString(R.string.viki_daily_limit_summary),
                    value =
                        labelFor(
                            ctx,
                            R.array.viki_daily_limit_values,
                            R.array.viki_daily_limit_entries,
                            prefs.getString(DAILY_LIMIT_KEY, "30") ?: "30",
                        ),
                    onClick = {
                        openOptions(
                            ctx.getString(R.string.viki_daily_limit_title),
                            R.array.viki_daily_limit_values,
                            R.array.viki_daily_limit_entries,
                            DAILY_LIMIT_KEY,
                            "30",
                            gated = true,
                        )
                    },
                )

                ValueRow(
                    title = ctx.getString(R.string.viki_deck_preset_title),
                    summary = ctx.getString(R.string.viki_deck_preset_summary),
                    value =
                        labelFor(
                            ctx,
                            R.array.viki_preset_values,
                            R.array.viki_preset_entries,
                            prefs.getString(PRESET_KEY, "standard") ?: "standard",
                        ),
                    onClick = {
                        openOptions(
                            ctx.getString(R.string.viki_deck_preset_title),
                            R.array.viki_preset_values,
                            R.array.viki_preset_entries,
                            PRESET_KEY,
                            "standard",
                            gated = true,
                        )
                    },
                )

                ValueRow(
                    title = ctx.getString(R.string.viki_new_per_day_title),
                    summary = ctx.getString(R.string.viki_new_per_day_summary),
                    value =
                        labelFor(
                            ctx,
                            R.array.viki_new_per_day_values,
                            R.array.viki_new_per_day_entries,
                            prefs.getString(NEW_PER_DAY_KEY, "20") ?: "20",
                        ),
                    onClick = {
                        openOptions(
                            ctx.getString(R.string.viki_new_per_day_title),
                            R.array.viki_new_per_day_values,
                            R.array.viki_new_per_day_entries,
                            NEW_PER_DAY_KEY,
                            "20",
                            gated = true,
                        )
                    },
                )

                ValueRow(
                    title = ctx.getString(R.string.viki_batch_size_title),
                    summary = ctx.getString(R.string.viki_batch_size_summary),
                    value =
                        labelFor(
                            ctx,
                            R.array.viki_batch_size_values,
                            R.array.viki_batch_size_entries,
                            prefs.getString(BATCH_SIZE_KEY, "7") ?: "7",
                        ),
                    onClick = {
                        openOptions(
                            ctx.getString(R.string.viki_batch_size_title),
                            R.array.viki_batch_size_values,
                            R.array.viki_batch_size_entries,
                            BATCH_SIZE_KEY,
                            "7",
                            gated = false,
                        )
                    },
                )

                ValueRow(
                    title = ctx.getString(R.string.viki_quiz_count_title),
                    summary = ctx.getString(R.string.viki_quiz_count_summary),
                    value =
                        labelFor(
                            ctx,
                            R.array.viki_quiz_count_values,
                            R.array.viki_quiz_count_entries,
                            prefs.getString(QUIZ_COUNT_KEY, "10") ?: "10",
                        ),
                    onClick = {
                        openOptions(
                            ctx.getString(R.string.viki_quiz_count_title),
                            R.array.viki_quiz_count_values,
                            R.array.viki_quiz_count_entries,
                            QUIZ_COUNT_KEY,
                            "10",
                            gated = false,
                        )
                    },
                )

                ValueRow(
                    title = ctx.getString(R.string.viki_option_count_title),
                    summary = ctx.getString(R.string.viki_option_count_summary),
                    value =
                        labelFor(
                            ctx,
                            R.array.viki_option_count_values,
                            R.array.viki_option_count_entries,
                            prefs.getString(OPTION_COUNT_KEY, "4") ?: "4",
                        ),
                    onClick = {
                        openOptions(
                            ctx.getString(R.string.viki_option_count_title),
                            R.array.viki_option_count_values,
                            R.array.viki_option_count_entries,
                            OPTION_COUNT_KEY,
                            "4",
                            gated = false,
                        )
                    },
                )

                ValueRow(
                    title = ctx.getString(R.string.viki_weak_limit_title),
                    summary = ctx.getString(R.string.viki_weak_limit_summary),
                    value =
                        labelFor(
                            ctx,
                            R.array.viki_weak_limit_values,
                            R.array.viki_weak_limit_entries,
                            prefs.getString(WEAK_LIMIT_KEY, "2") ?: "2",
                        ),
                    onClick = {
                        openOptions(
                            ctx.getString(R.string.viki_weak_limit_title),
                            R.array.viki_weak_limit_values,
                            R.array.viki_weak_limit_entries,
                            WEAK_LIMIT_KEY,
                            "2",
                            gated = false,
                        )
                    },
                )

                ValueRow(
                    title = ctx.getString(R.string.viki_weak_batch_title),
                    summary = ctx.getString(R.string.viki_weak_batch_summary),
                    value =
                        labelFor(
                            ctx,
                            R.array.viki_weak_batch_values,
                            R.array.viki_weak_batch_entries,
                            prefs.getString(WEAK_BATCH_KEY, "10") ?: "10",
                        ),
                    onClick = {
                        openOptions(
                            ctx.getString(R.string.viki_weak_batch_title),
                            R.array.viki_weak_batch_values,
                            R.array.viki_weak_batch_entries,
                            WEAK_BATCH_KEY,
                            "10",
                            gated = false,
                        )
                    },
                )

                ValueRow(
                    title = ctx.getString(R.string.viki_quiz_level_title),
                    summary = ctx.getString(R.string.viki_quiz_level_summary),
                    value =
                        labelFor(
                            ctx,
                            R.array.viki_quiz_level_values,
                            R.array.viki_quiz_level_entries,
                            prefs.getString(QUIZ_LEVEL_KEY, "standard") ?: "standard",
                        ),
                    onClick = {
                        openOptions(
                            ctx.getString(R.string.viki_quiz_level_title),
                            R.array.viki_quiz_level_values,
                            R.array.viki_quiz_level_entries,
                            QUIZ_LEVEL_KEY,
                            "standard",
                            gated = true,
                        )
                    },
                )

                ValueRow(
                    title = ctx.getString(R.string.viki_rating_mode_title),
                    summary = ctx.getString(R.string.viki_rating_mode_summary),
                    value =
                        labelFor(
                            ctx,
                            R.array.viki_rating_mode_values,
                            R.array.viki_rating_mode_entries,
                            prefs.getString(RATING_MODE_KEY, "auto") ?: "auto",
                        ),
                    onClick = {
                        openOptions(
                            ctx.getString(R.string.viki_rating_mode_title),
                            R.array.viki_rating_mode_values,
                            R.array.viki_rating_mode_entries,
                            RATING_MODE_KEY,
                            "auto",
                            gated = false,
                        )
                    },
                )

                SwitchRow(
                    title = ctx.getString(R.string.viki_block_when_done_title),
                    summary = ctx.getString(R.string.viki_block_when_done_summary),
                    checked = prefs.getBoolean(BLOCK_KEY, false),
                    onCheckedChange = { target -> withParentPin { putBoolean(BLOCK_KEY, target) } },
                )

                SwitchRow(
                    title = ctx.getString(R.string.viki_sound_enabled_title),
                    summary = ctx.getString(R.string.viki_sound_enabled_summary),
                    checked = prefs.getBoolean(SOUND_KEY, true),
                    onCheckedChange = { target -> putBoolean(SOUND_KEY, target) },
                )

                ValueRow(
                    title = ctx.getString(R.string.viki_voice_accent_title),
                    summary = ctx.getString(R.string.viki_voice_accent_summary),
                    value =
                        labelFor(
                            ctx,
                            R.array.viki_voice_accent_values,
                            R.array.viki_voice_accent_entries,
                            prefs.getString(ACCENT_KEY, "us") ?: "us",
                        ),
                    onClick = {
                        openOptions(
                            ctx.getString(R.string.viki_voice_accent_title),
                            R.array.viki_voice_accent_values,
                            R.array.viki_voice_accent_entries,
                            ACCENT_KEY,
                            "us",
                            gated = false,
                        )
                    },
                )

                ValueRow(
                    title = ctx.getString(R.string.viki_speech_rate_title),
                    summary = ctx.getString(R.string.viki_speech_rate_summary),
                    value = "×" + (prefs.getString(RATE_KEY, "1.0") ?: "1.0"),
                    onClick = {
                        openOptions(
                            ctx.getString(R.string.viki_speech_rate_title),
                            R.array.viki_speech_rate_values,
                            R.array.viki_speech_rate_entries,
                            RATE_KEY,
                            "1.0",
                            gated = false,
                        )
                    },
                )

                ValueRow(
                    title = ctx.getString(R.string.viki_dark_mode_title),
                    summary = "只切明暗，暖橙主色不变",
                    value = themeLabel(ctx, prefs.getString(APP_THEME_KEY, "0") ?: "0"),
                    onClick = { optionRequest = themeRequest(ctx) },
                )

                SwitchRow(
                    title = ctx.getString(R.string.viki_keep_screen_on_title),
                    summary = ctx.getString(R.string.viki_keep_screen_on_summary),
                    checked = prefs.getBoolean(KEEP_SCREEN_ON_KEY, true),
                    onCheckedChange = { target -> putBoolean(KEEP_SCREEN_ON_KEY, target) },
                )

                SectionTitle(ctx.getString(R.string.viki_cat_about))

                ValueRow(
                    title = ctx.getString(R.string.viki_version_title),
                    summary = "${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）",
                    value = null,
                )

                ValueRow(
                    title = ctx.getString(R.string.viki_license_title),
                    summary = ctx.getString(R.string.viki_license_summary),
                    value = "GPL-3.0",
                    onClick = { openLicense(ctx) },
                )

                Text(
                    text = "学习参数（新卡/复习上限、学习步骤、间隔系数）由「学习强度预设」统一写入，不单独暴露数值。",
                    style = MaterialTheme.vikiType.caption,
                    color = colors.textTertiary,
                    modifier = Modifier.padding(top = dims.space8, bottom = dims.space24),
                )
            }
        }

        optionRequest?.let { req ->
            OptionDialog(
                request = req,
                onDismiss = { optionRequest = null },
                onPicked = { picked ->
                    optionRequest = null
                    if (picked != req.current) req.onPick(picked)
                },
            )
        }

        pinState?.let { req ->
            val stored = prefs.getString(PIN_KEY, null)
            ParentPinDialog(
                isSetup = stored.isNullOrEmpty(),
                onDismiss = { pinState = null },
                onConfirm = { entered ->
                    if (stored.isNullOrEmpty()) {
                        prefs.edit().putString(PIN_KEY, entered).apply()
                        pinState = null
                        req.action()
                        true
                    } else if (entered == stored) {
                        pinState = null
                        req.action()
                        true
                    } else {
                        false
                    }
                },
            )
        }
    }
}

private fun migrateLegacyDailyLimit(
    ctx: Context,
    prefs: android.content.SharedPreferences,
) {
    if (prefs.contains(DAILY_LIMIT_KEY)) return
    val legacy = ctx.getSharedPreferences("viki_word_report", Context.MODE_PRIVATE).getInt(DAILY_LIMIT_KEY, -1)
    if (legacy >= 0) {
        prefs.edit().putString(DAILY_LIMIT_KEY, legacy.toString()).apply()
    }
}

private class PinRequest(
    val action: () -> Unit,
)

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.vikiType.pageTitle.copy(fontSize = 18.sp),
        color = MaterialTheme.vikiColors.textSecondary,
        modifier = Modifier.padding(top = MaterialTheme.vikiDimens.space8, start = MaterialTheme.vikiDimens.space4),
    )
}

@Composable
private fun SwitchRow(
    title: String,
    summary: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    VikiCard {
        Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.vikiDimens.space4)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.vikiType.caption.copy(fontSize = 18.sp),
                    color = MaterialTheme.vikiColors.textPrimary,
                )
                Switch(checked = checked, onCheckedChange = onCheckedChange)
            }
            Text(text = summary, style = MaterialTheme.vikiType.caption, color = MaterialTheme.vikiColors.textSecondary)
        }
    }
}

@Composable
private fun ValueRow(
    title: String,
    summary: String,
    value: String?,
    onClick: (() -> Unit)? = null,
) {
    VikiCard(modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.vikiDimens.space4)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.vikiType.caption.copy(fontSize = 18.sp),
                    color = MaterialTheme.vikiColors.textPrimary,
                )
                if (value != null && value.length <= 10) {
                    Text(
                        text = value,
                        style = MaterialTheme.vikiType.caption.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium),
                        color = MaterialTheme.vikiColors.primaryDark,
                    )
                }
            }
            // 值太长时（如「常规：忘了 1 分钟、10 分钟各回来一次…」）单独占一行，
            // 否则会把标题挤成一列竖排字
            if (value != null && value.length > 10) {
                Text(
                    text = value,
                    style = MaterialTheme.vikiType.caption.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium),
                    color = MaterialTheme.vikiColors.primaryDark,
                )
            }
            Text(text = summary, style = MaterialTheme.vikiType.caption, color = MaterialTheme.vikiColors.textSecondary)
        }
    }
}

@Composable
private fun ParentPinDialog(
    isSetup: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Boolean,
) {
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (isSetup) "设置家长密码" else "请输入家长密码",
                style = MaterialTheme.vikiType.pageTitle.copy(fontSize = 20.sp),
            )
        },
        text = {
            Column {
                Text(
                    text = if (isSetup) "首次使用需要设 4 位数字密码，之后改学习设置都要验证。" else "4 位数字密码，用于保护学习设置。",
                    style = MaterialTheme.vikiType.caption,
                    color = MaterialTheme.vikiColors.textSecondary,
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { input ->
                        text = input.filter { it.isDigit() }.take(4)
                        error = false
                    },
                    singleLine = true,
                    isError = error,
                    label = { Text("4 位数字") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.padding(top = MaterialTheme.vikiDimens.space12),
                )
                if (error) {
                    Text(
                        text = "密码不对，再试一次",
                        style = MaterialTheme.vikiType.caption,
                        color = MaterialTheme.vikiColors.errorSoft,
                        modifier = Modifier.padding(top = MaterialTheme.vikiDimens.space4),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = text.length == 4,
                onClick = {
                    if (!onConfirm(text)) {
                        error = true
                        text = ""
                    }
                },
            ) { Text(if (isSetup) "保存" else "确认", color = MaterialTheme.vikiColors.primary) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = MaterialTheme.vikiColors.textSecondary) }
        },
        containerColor = MaterialTheme.vikiColors.surface,
    )
}

@Composable
private fun OptionDialog(
    request: OptionRequest,
    onDismiss: () -> Unit,
    onPicked: (String) -> Unit,
) {
    var selected by remember { mutableStateOf(request.current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = request.title, style = MaterialTheme.vikiType.pageTitle.copy(fontSize = 20.sp)) },
        text = {
            Column(modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                request.values.forEachIndexed { index, value ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable { selected = value }
                                .padding(vertical = MaterialTheme.vikiDimens.space4),
                    ) {
                        RadioButton(selected = selected == value, onClick = { selected = value })
                        Text(text = request.labels[index], style = MaterialTheme.vikiType.caption.copy(fontSize = 17.sp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onPicked(selected) }) { Text("确定", color = MaterialTheme.vikiColors.primary) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = MaterialTheme.vikiColors.textSecondary) }
        },
        containerColor = MaterialTheme.vikiColors.surface,
    )
}

private fun themeRequest(ctx: Context): OptionRequest {
    val prefs = PreferenceManager.getDefaultSharedPreferences(ctx)
    val values = ctx.resources.getStringArray(R.array.viki_theme_values)
    val labels = ctx.resources.getStringArray(R.array.app_theme_labels)
    val current = prefs.getString(APP_THEME_KEY, "0") ?: "0"
    return OptionRequest("深色模式", values, labels, current) { picked ->
        prefs.edit().putString(APP_THEME_KEY, picked).apply()
        (ctx as? Activity)?.recreate()
    }
}

private fun labelFor(
    ctx: Context,
    valuesRes: Int,
    labelsRes: Int,
    current: String,
): String {
    val values = ctx.resources.getStringArray(valuesRes)
    val labels = ctx.resources.getStringArray(labelsRes)
    val idx = values.indexOf(current)
    return if (idx >= 0) labels[idx] else current
}

private fun themeLabel(
    ctx: Context,
    current: String,
): String {
    val values = ctx.resources.getStringArray(R.array.viki_theme_values)
    val labels = ctx.resources.getStringArray(R.array.app_theme_labels)
    val idx = values.indexOf(current)
    return if (idx >= 0) labels[idx] else labels.firstOrNull() ?: current
}

private fun openLicense(ctx: Context) {
    try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.gnu.org/licenses/gpl-3.0.html")))
    } catch (_: ActivityNotFoundException) {
        // 没有浏览器时静默忽略；许可链接不是必需路径
    }
}
