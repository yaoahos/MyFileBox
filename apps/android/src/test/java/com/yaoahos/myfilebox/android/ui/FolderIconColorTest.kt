package com.yaoahos.myfilebox.android.ui

import androidx.compose.ui.graphics.Color
import com.yaoahos.myfilebox.android.ui.theme.ACCENT_ADJUST_MAX
import com.yaoahos.myfilebox.android.ui.theme.ACCENT_ADJUST_MIN
import com.yaoahos.myfilebox.android.ui.theme.adjustAccentColor
import com.yaoahos.myfilebox.android.ui.theme.folderIconColorOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 文件夹图标色 + 主题色微调回归（用户 2026-12-18 最终口径）：
 *  · 文件夹图标 = 主题色本身，饱和度 / 亮度一律不压（含极艳青柠 / 亮黄）；
 *  · 亮度 / 饱和度调节是全主题色范围的倍率微调，页面底色不走这里；
 *  · 倍率 1f 原样、0.5x 降、1.5x 升，色相不丢，结果落在 0..1。
 */
class FolderIconColorTest {

    private fun hueOf(c: Color): Float {
        val r = c.red
        val g = c.green
        val b = c.blue
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val delta = max - min
        if (delta <= 0f) return 0f
        val raw = when (max) {
            r -> ((g - b) / delta) % 6f
            g -> (b - r) / delta + 2f
            else -> (r - g) / delta + 4f
        }.let { if (it < 0f) it + 6f else it }
        return raw * 60f
    }

    private fun valueOf(c: Color): Float = maxOf(c.red, c.green, c.blue)

    private fun saturationOf(c: Color): Float {
        val max = valueOf(c)
        val min = minOf(c.red, c.green, c.blue)
        return if (max <= 0f) 0f else (max - min) / max
    }

    @Test
    fun `folder icon is exactly the theme color for every kind of theme`() {
        listOf(
            Color(0xFF1F6BFF), // 品牌蓝
            Color(0xFF65A30D), // 青柠（曾被认为太艳）
            Color(0xFFEAB308), // 亮黄
            Color(0xFFEF4444), // 红
            Color(0xFF64748B)  // 近灰
        ).forEach { primary ->
            val folder = folderIconColorOf(primary)
            assertEquals("folder icon must equal theme color: $primary", primary.copy(alpha = 1f), folder)
        }
    }

    @Test
    fun `adjust with neutral multipliers returns the exact original color`() {
        listOf(Color(0xFF1F6BFF), Color(0xFFCA8A04), Color(0xFF64748B)).forEach { c ->
            assertEquals(c.copy(alpha = 1f), adjustAccentColor(c, 1f, 1f))
        }
    }

    @Test
    fun `saturation slider is monotonic and keeps hue`() {
        val base = Color(0xFF1F6BFF)
        val hue = hueOf(base)
        val low = adjustAccentColor(base, ACCENT_ADJUST_MIN, 1f)
        val high = adjustAccentColor(base, ACCENT_ADJUST_MAX, 1f)
        assertTrue("0.5x should desaturate", saturationOf(low) < saturationOf(base))
        assertTrue("1.5x should saturate or clamp", saturationOf(high) >= saturationOf(base))
        listOf(low, high).forEach { c ->
            val d = kotlin.math.abs(hueOf(c) - hue)
            assertTrue("hue must not drift: $c", kotlin.math.min(d, 360f - d) < 3f)
        }
    }

    @Test
    fun `brightness slider is monotonic and keeps hue`() {
        // 用中明度色测双向：品牌蓝 value 已是 1.0，1.5x 会被 clamp 到 1.0 无法再亮。
        val base = Color(0xFF1F6B99)
        val hue = hueOf(base)
        val low = adjustAccentColor(base, 1f, ACCENT_ADJUST_MIN)
        val high = adjustAccentColor(base, 1f, ACCENT_ADJUST_MAX)
        assertTrue("0.5x should darken", valueOf(low) < valueOf(base))
        assertTrue("1.5x should brighten", valueOf(high) > valueOf(base))
        listOf(low, high).forEach { c ->
            val d = kotlin.math.abs(hueOf(c) - hue)
            assertTrue("hue must not drift: $c", kotlin.math.min(d, 360f - d) < 3f)
        }
    }

    @Test
    fun `adjustment result always stays within zero to one channels`() {
        listOf(Color(0xFF1F6BFF), Color(0xFFEAB308), Color(0xFF65A30D)).forEach { c ->
            val out = adjustAccentColor(c, ACCENT_ADJUST_MAX, ACCENT_ADJUST_MAX)
            listOf(out.red, out.green, out.blue).forEach { ch ->
                assertTrue("channel out of range: $ch", ch >= 0f && ch <= 1f)
            }
        }
    }
}
