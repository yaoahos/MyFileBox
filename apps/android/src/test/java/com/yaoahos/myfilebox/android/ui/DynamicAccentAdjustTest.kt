package com.yaoahos.myfilebox.android.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.yaoahos.myfilebox.android.ui.theme.accentBaseColor
import com.yaoahos.myfilebox.android.ui.theme.adjustAccentColor
import com.yaoahos.myfilebox.android.ui.theme.seedToPrimary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 「动态取色 + 主题色亮度 / 饱和度调节」回归（用户 2026-12-18 反馈）：
 *  · 调节开启时基准主色必须仍是壁纸主色，不能退回自选色（否则一拖滑块动态取色就失效）；
 *  · 只有取不到可用壁纸色（防止回落到自选色）时，才以自选主题色为基准；
 *  · 调节只是在这个基准上乘倍率，色相保持基准（壁纸）的色相。
 */
class DynamicAccentAdjustTest {

    private val wallpaperSeed = Color(0xFFE0683C) // 偏橙的壁纸种子
    private val selectedAccent = Color(0xFF1F6BFF) // 自选品牌蓝

    private fun hsl(c: Color): Triple<Float, Float, Float> {
        val r = c.red
        val g = c.green
        val b = c.blue
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val delta = max - min
        val l = (max + min) / 2f
        if (delta == 0f) return Triple(0f, 0f, l)
        val s = delta / (1f - abs(2f * l - 1f))
        val raw = when (max) {
            r -> ((g - b) / delta) % 6f
            g -> (b - r) / delta + 2f
            else -> (r - g) / delta + 4f
        }
        var h = raw * 60f
        if (h < 0f) h += 360f
        return Triple(h, s, l)
    }

    private fun hueDistance(a: Color, b: Color): Float {
        val d = abs(hsl(a).first - hsl(b).first)
        return minOf(d, 360f - d)
    }

    @Test
    fun `动态取色可用时基准主色来自壁纸而不是自选色`() {
        val base = accentBaseColor(wallpaperSeed, selectedAccent, dark = false)
        val expected = seedToPrimary(wallpaperSeed, false)
        assertEquals("基准必须等于壁纸主色", expected, base)
        assertNotEquals("不能退回自选色", selectedAccent, base)
    }

    @Test
    fun `深色模式下基准主色同样跟随壁纸`() {
        val base = accentBaseColor(wallpaperSeed, selectedAccent, dark = true)
        assertEquals(seedToPrimary(wallpaperSeed, true), base)
        assertTrue("深色壁纸主色应与自选色不同", base != selectedAccent)
    }

    @Test
    fun `取不到壁纸色时才回落到自选主题色`() {
        assertEquals(selectedAccent, accentBaseColor(null, selectedAccent, dark = false))
        assertEquals(selectedAccent, accentBaseColor(null, selectedAccent, dark = true))
    }

    @Test
    fun `调节在壁纸主色上生效且色相仍是壁纸的色相`() {
        val base = accentBaseColor(wallpaperSeed, selectedAccent, dark = false)
        val adjusted = adjustAccentColor(base, 0.5f, 1.0f)
        assertTrue("低饱和度应降低饱和度", hsl(adjusted).second < hsl(base).second)
        assertTrue(
            "色相必须保持壁纸主色的色相",
            hueDistance(adjusted, base) < 3f
        )
        assertTrue(
            "不能跑到自选主题色的色相上",
            hueDistance(adjusted, selectedAccent) > 30f
        )
    }

    @Test
    fun `倍率 1x 时与原壁纸主色完全一致`() {
        val base = accentBaseColor(wallpaperSeed, selectedAccent, dark = false)
        assertEquals(base.toArgb(), adjustAccentColor(base, 1f, 1f).toArgb())
    }
}
