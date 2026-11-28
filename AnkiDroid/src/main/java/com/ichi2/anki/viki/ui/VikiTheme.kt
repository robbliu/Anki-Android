// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.viki.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ichi2.anki.settings.Prefs
import com.ichi2.anki.settings.enums.AppTheme

/**
 * Viki Words 品牌主题（暖橙童趣）。
 *
 * 依据 `docs/UI_SPEC.md` §2 配色 / §3 字号 / §4 形状与间距。所有 Viki 自绘页面必须包在
 * [VikiTheme] 里，页面内只允许使用语义 token（`MaterialTheme.vikiColors`、
 * `MaterialTheme.vikiType`、`MaterialTheme.vikiDimens`），不要再写字面颜色值。
 *
 * 明暗两套只换底色与主色亮度，暖橙色相不变（§6.1 深色模式说明）。
 */
@Immutable
data class VikiColors(
    val primary: Color,
    val primaryDark: Color,
    val primarySoft: Color,
    val background: Color,
    val surface: Color,
    val outline: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accentYellow: Color,
    val accentGreen: Color,
    val accentBlue: Color,
    val errorSoft: Color,
    /** 四档调度条底色：重来 / 困难 / 良好 / 简单（§5.3） */
    val ratingAgain: Color,
    val ratingHard: Color,
    val ratingGood: Color,
    val ratingEasy: Color,
    val isLight: Boolean,
)

val VikiLightColors =
    VikiColors(
        primary = Color(0xFFFF8A3D),
        primaryDark = Color(0xFFE06A1E),
        primarySoft = Color(0xFFFFE7D3),
        background = Color(0xFFFFF8F0),
        surface = Color(0xFFFFFFFF),
        outline = Color(0xFFF1E3D6),
        textPrimary = Color(0xFF5A3A28),
        textSecondary = Color(0xFF8A6A55),
        textTertiary = Color(0xFFB39C8B),
        accentYellow = Color(0xFFFFC24B),
        accentGreen = Color(0xFF7BC47F),
        accentBlue = Color(0xFF5AA9E6),
        errorSoft = Color(0xFFF28C7A),
        ratingAgain = Color(0xFFFFE3DC),
        ratingHard = Color(0xFFF0EAE4),
        ratingGood = Color(0xFFDFF1DE),
        ratingEasy = Color(0xFFDEEBF8),
        isLight = true,
    )

val VikiDarkColors =
    VikiColors(
        primary = Color(0xFFFFA45C),
        primaryDark = Color(0xFFE06A1E),
        primarySoft = Color(0xFF3A2A20),
        background = Color(0xFF1A1512),
        surface = Color(0xFF241D19),
        outline = Color(0xFF3B302A),
        textPrimary = Color(0xFFF3E6DA),
        textSecondary = Color(0xFFC9B4A3),
        textTertiary = Color(0xFF9C8879),
        accentYellow = Color(0xFFFFD27A),
        accentGreen = Color(0xFF8FD493),
        accentBlue = Color(0xFF7FC0F0),
        errorSoft = Color(0xFFF7A091),
        ratingAgain = Color(0xFF4A2C25),
        ratingHard = Color(0xFF3A322C),
        ratingGood = Color(0xFF2C3D2C),
        ratingEasy = Color(0xFF27343F),
        isLight = false,
    )

/** Provided by [VikiTheme]; the default only shows up in previews and tests. */
val LocalVikiColors = staticCompositionLocalOf { VikiLightColors }

@Immutable
data class VikiType(
    /** 复习正面主词 56 / Bold */
    val wordLarge: TextStyle = TextStyle(fontSize = 56.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.SansSerif),
    /** 背面或次级单词 40 / SemiBold */
    val wordMedium: TextStyle = TextStyle(fontSize = 40.sp, fontWeight = FontWeight.SemiBold),
    /** 页面标题 30 / Bold */
    val pageTitle: TextStyle = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold),
    /** 释义正文 26 / Medium */
    val definition: TextStyle = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Medium),
    /** 例句英文 22 / Regular */
    val exampleEn: TextStyle = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Normal),
    /** 例句中文 18 / Regular */
    val exampleCn: TextStyle = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Normal),
    /** 音标 18 / Regular / 衬线 */
    val ipa: TextStyle = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Normal, fontFamily = FontFamily.Serif),
    /** 按钮文字 26 / SemiBold */
    val button: TextStyle = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.SemiBold),
    /** 辅助说明 15 / Regular */
    val caption: TextStyle = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal),
    /** 四档按钮下方间隔小字 14 / Regular */
    val ratingHint: TextStyle = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Normal),
)

/** 间距与尺寸（§4：基数 4dp、页边 20dp、卡片内边 20dp、卡片间距 14dp、最小触控 56dp）。 */
@Immutable
data class VikiDimens(
    val space4: Dp = 4.dp,
    val space8: Dp = 8.dp,
    val space12: Dp = 12.dp,
    val space16: Dp = 16.dp,
    val space20: Dp = 20.dp,
    val space24: Dp = 24.dp,
    val screenEdge: Dp = 20.dp,
    val cardPadding: Dp = 20.dp,
    val cardGap: Dp = 14.dp,
    val touchMin: Dp = 56.dp,
    val primaryButtonHeight: Dp = 64.dp,
    val progressHeight: Dp = 6.dp,
    /** 大卡片 24dp */
    val cardCorner: Dp = 24.dp,
    /** 小卡片 / 图片区 20dp */
    val innerCorner: Dp = 20.dp,
    /** 按钮 28dp 胶囊 */
    val buttonCorner: Dp = 28.dp,
    /** 标签 10dp */
    val tagCorner: Dp = 10.dp,
)

val LocalVikiDimens = staticCompositionLocalOf { VikiDimens() }

val VikiShapes =
    Shapes(
        extraSmall = RoundedCornerShape(10.dp),
        small = RoundedCornerShape(10.dp),
        medium = RoundedCornerShape(20.dp),
        large = RoundedCornerShape(24.dp),
        extraLarge = RoundedCornerShape(28.dp),
    )

private val VikiTypeTokens = VikiType()

val VikiTypography: Typography =
    Typography().let { base ->
        base.copy(
            displayLarge = VikiTypeTokens.wordLarge,
            headlineLarge = VikiTypeTokens.pageTitle,
            bodyLarge = VikiTypeTokens.definition,
            labelLarge = VikiTypeTokens.button,
            bodySmall = VikiTypeTokens.caption,
        )
    }

/** Access tokens: `MaterialTheme.vikiColors`, `MaterialTheme.vikiType`, `MaterialTheme.vikiDimens`. */
val MaterialTheme.vikiColors: VikiColors
    @Composable
    @ReadOnlyComposable
    get() = LocalVikiColors.current

val MaterialTheme.vikiType: VikiType
    @Composable
    @ReadOnlyComposable
    get() = VikiTypeTokens

val MaterialTheme.vikiDimens: VikiDimens
    @Composable
    @ReadOnlyComposable
    get() = LocalVikiDimens.current

/** 深色判定：跟随设置页的「深色模式」（Anki `appTheme`），跟随系统时读系统。 */
@Composable
fun isVikiDarkTheme(): Boolean =
    when (Prefs.appTheme) {
        AppTheme.DAY -> false
        AppTheme.NIGHT -> true
        AppTheme.FOLLOW_SYSTEM -> isSystemInDarkTheme()
    }

@Composable
fun VikiTheme(
    darkTheme: Boolean = isVikiDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colors = if (darkTheme) VikiDarkColors else VikiLightColors
    val scheme = remember(darkTheme) { colors.toVikiColorScheme() }
    CompositionLocalProvider(LocalVikiColors provides colors, LocalVikiDimens provides VikiDimens()) {
        MaterialTheme(colorScheme = scheme, typography = VikiTypography, shapes = VikiShapes, content = content)
    }
}

private fun VikiColors.toVikiColorScheme(): ColorScheme {
    val base = if (isLight) lightColorScheme() else darkColorScheme()
    return base.copy(
        primary = primary,
        onPrimary = Color.White,
        primaryContainer = primarySoft,
        onPrimaryContainer = if (isLight) primaryDark else textPrimary,
        secondary = accentYellow,
        onSecondary = textPrimary,
        secondaryContainer = primarySoft,
        onSecondaryContainer = textPrimary,
        tertiary = accentBlue,
        onTertiary = Color.White,
        error = errorSoft,
        onError = if (isLight) Color.White else Color(0xFF3A1E18),
        errorContainer = if (isLight) Color(0xFFFDE8E3) else ratingAgain,
        onErrorContainer = if (isLight) Color(0xFF8A4A3E) else textPrimary,
        background = background,
        onBackground = textPrimary,
        surface = surface,
        onSurface = textPrimary,
        surfaceVariant = primarySoft,
        onSurfaceVariant = textSecondary,
        outline = outline,
        outlineVariant = outline,
        surfaceContainerLowest = background,
        surfaceContainerLow = if (isLight) Color(0xFFFFFBF6) else Color(0xFF211A16),
        surfaceContainer = surface,
        surfaceContainerHigh = if (isLight) Color(0xFFFFF4E8) else Color(0xFF2B231E),
        surfaceContainerHighest = if (isLight) primarySoft else Color(0xFF33291F),
    )
}
