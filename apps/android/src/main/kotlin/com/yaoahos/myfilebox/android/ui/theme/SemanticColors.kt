package com.yaoahos.myfilebox.android.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/**
 * 语义色统一入口。
 *
 * 之前「成功绿 0xFF15A46B」「暂停橙 0xFFE67E22」在 MainShell / Components /
 * TransferCenter / AppRoot 各写一遍，深色主题下这些固定色不跟随主题，容易出现
 * 对比度不足。这里按明暗两套给出，页面只引用语义，不再散写色值。
 */
object SemanticColors {
    val SUCCESS_LIGHT = Color(0xFF15A46B)
    val SUCCESS_DARK = Color(0xFF5BE3B0)
    val WARNING_LIGHT = Color(0xFFE67E22)
    val WARNING_DARK = Color(0xFFFFB84D)
    val DANGER_LIGHT = Color(0xFFD94848)
    val DANGER_DARK = Color(0xFFFF8A8A)
    val ONLINE_LIGHT = Color(0xFF1AA874)
    val ONLINE_DARK = Color(0xFF5BE3B0)
    val STAR_LIGHT = Color(0xFFFFB020)
    val STAR_DARK = Color(0xFFFFD166)

    val LIGHT = Palette(SUCCESS_LIGHT, WARNING_LIGHT, DANGER_LIGHT, ONLINE_LIGHT, STAR_LIGHT)
    val DARK = Palette(SUCCESS_DARK, WARNING_DARK, DANGER_DARK, ONLINE_DARK, STAR_DARK)

    data class Palette(
        val success: Color,
        val warning: Color,
        val danger: Color,
        val online: Color,
        val star: Color
    )
}

/** 按当前配色方案取语义色。用 surface 亮度判断，跟随应用主题而非系统主题。 */
@Composable
fun semanticColors(): SemanticColors.Palette =
    if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) SemanticColors.DARK
    else SemanticColors.LIGHT

/**
 * 文件夹图标专用色 —— 就是当前主题色本身，一点都不压。
 *
 * 用户 2026-12-18 最终口径：「饱和度亮度都不要再压了，默认就是主题色」。
 * 因此这里直接返回 [primary]（把 alpha 归一到不透明），不再做 HSV 封顶：
 * 品牌蓝、极艳青柠 / 亮黄、近灰主题一律原样。主题色的进一步微调统一走外观页
 * 的「亮度 / 饱和度」开关（[adjustAccentColor]），调节后的 primary 传到这里，
 * 文件夹图标随主题色一起变。
 */
internal fun folderIconColorOf(primary: Color): Color = primary.copy(alpha = 1f)

/**
 * 按外观页滑块调节主题色：在 HSV 空间把饱和度、明度按倍率缩放，色相不动。
 *
 * 倍率 1f = 原样返回；0.5f 减半 / 1.5f 增半。只作用在「主题色影响范围」
 *（primary、按钮、开关、选中态、文件夹图标等），页面底色不经过这里——
 * 底色仍由未调节的原色按 1% 派生（见 Theme.kt 的 background）。
 *
 * 纯函数，便于单测锁住「倍率单调、色相不丢、1f 原样、结果落在 0..1」。
 */
internal fun adjustAccentColor(color: Color, saturation: Float, brightness: Float): Color {
    if (saturation == 1f && brightness == 1f) return color.copy(alpha = 1f)
    val hsv = color.toHsv()
    val s = (hsv.saturation * saturation).coerceIn(0f, 1f)
    val v = (hsv.value * brightness).coerceIn(0f, 1f)
    return hsvToColor(hue = hsv.hue, saturation = s, value = v)
}

/** 滑块倍率范围：0.5x ~ 1.5x（对应外观页两个 Slider 的 valueRange）。 */
internal const val ACCENT_ADJUST_MIN = 0.5f
internal const val ACCENT_ADJUST_MAX = 1.5f

private data class FolderHsv(val hue: Float, val saturation: Float, val value: Float)

private fun Color.toHsv(): FolderHsv {
    val r = red
    val g = green
    val b = blue
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val delta = max - min
    if (delta <= 0f) return FolderHsv(0f, 0f, max)
    val hue = when (max) {
        r -> ((g - b) / delta) % 6f
        g -> (b - r) / delta + 2f
        else -> (r - g) / delta + 4f
    }.let { if (it < 0f) it + 6f else it } * 60f
    return FolderHsv(hue, delta / max, max)
}

private fun hsvToColor(hue: Float, saturation: Float, value: Float): Color {
    val c = value * saturation
    val x = c * (1f - kotlin.math.abs((hue / 60f) % 2f - 1f))
    val m = value - c
    val sector = ((hue % 360f) + 360f) % 360f / 60f
    val (r, g, b) = when {
        sector < 1f -> Triple(c, x, 0f)
        sector < 2f -> Triple(x, c, 0f)
        sector < 3f -> Triple(0f, c, x)
        sector < 4f -> Triple(0f, x, c)
        sector < 5f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color(r + m, g + m, b + m, alpha = 1f)
}

/** 按当前主题取文件夹图标色：就是 theme 的 primary（可能已被亮度/饱和度开关微调）。 */
@Composable
fun folderIconColor(): Color = folderIconColorOf(primary = MaterialTheme.colorScheme.primary)
