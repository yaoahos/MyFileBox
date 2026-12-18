package com.yaoahos.myfilebox.android.core

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.yaoahos.myfilebox.android.ui.theme.MIN_WALLPAPER_SDK
import com.yaoahos.myfilebox.android.ui.theme.contrastRatio
import com.yaoahos.myfilebox.android.ui.theme.isSystemWallpaperChange
import com.yaoahos.myfilebox.android.ui.theme.seedScore
import com.yaoahos.myfilebox.android.ui.theme.seedToPrimary
import com.yaoahos.myfilebox.android.ui.theme.toneForPrimary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * 主题色口径回归。
 *
 * 「桌面图标跟随主题色」已移除（不再有分档 alias），这里只守住剩下的那条链：
 * 壁纸种子色 / 自选主色 → [toneForPrimary] → 界面 primary。
 */
class ThemeColorTest {

    private fun hueOf(argb: Int): Float = hsl(argb).first
    private fun saturationOf(argb: Int): Float = hsl(argb).second
    private fun lightnessOf(argb: Int): Float = hsl(argb).third

    private fun hsl(argb: Int): Triple<Float, Float, Float> {
        val r = (argb shr 16 and 0xFF) / 255f
        val g = (argb shr 8 and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val delta = max - min
        val lightness = (max + min) / 2f
        if (delta == 0f) return Triple(0f, 0f, lightness)
        val saturation = delta / (1f - abs(2f * lightness - 1f))
        val raw = when (max) {
            r -> ((g - b) / delta) % 6f
            g -> (b - r) / delta + 2f
            else -> (r - g) / delta + 4f
        }
        var hue = raw * 60f
        if (hue < 0f) hue += 360f
        return Triple(hue, saturation, lightness)
    }

    private fun contrastWithWhite(argb: Int): Double =
        contrastRatio(argb, 0xFFFFFFFF.toInt())

    @Test
    fun `主色口径保留主题色的色相`() {
        val brandBlue = 0xFF1F6BFF.toInt()
        val purple = 0xFFA855F7.toInt()
        val orange = 0xFFF97316.toInt()
        listOf(brandBlue, purple, orange).forEach { source ->
            val toned = toneForPrimary(source)
            val delta = abs(hueOf(toned) - hueOf(source))
            assertTrue("色相不应明显偏移：$source", min(delta, 360f - delta) < 12f)
        }
    }

    @Test
    fun `亮黄绿压暗后仍守住白字对比与色相`() {
        // 白字 4.5:1 是硬约束：高饱和黄绿压暗后明度必然落在 0.29~0.34，
        // 这里守住对比度与色相，色表本身的「沉稳化」由 AccentColorTest 覆盖。
        listOf(
            0xFF06B6D4.toInt(), // 青
            0xFF10B981.toInt(), // 翡翠
            0xFF65A30D.toInt(), // 青柠（沉稳版 lime-600）
            0xFFCA8A04.toInt()  // 黄（沉稳版 yellow-600）
        ).forEach { source ->
            val toned = toneForPrimary(source)
            assertTrue(
                "白字对比不足：#%06X".format(toned and 0xFFFFFF),
                contrastWithWhite(toned) >= 4.5
            )
            val delta = abs(hueOf(toned) - hueOf(source))
            assertTrue(
                "亮色色相偏移：#%06X -> #%06X".format(source and 0xFFFFFF, toned and 0xFFFFFF),
                min(delta, 360f - delta) < 12f
            )
        }
    }

    @Test
    fun `动态取色偏好中等明度而非接近白的高光`() {
        // 同样饱和的浅天蓝（明度 0.8）与正蓝（明度 0.45），应选正蓝，
        // 避免壁纸高光把界面主色带成发飘的浅色。
        val paleBlue = 0xFFB8DCF5.toInt()
        val trueBlue = 0xFF2E7BC4.toInt()
        assertTrue(
            "高光浅色不应盖过正色：%.3f vs %.3f".format(
                seedScore(paleBlue), seedScore(trueBlue)
            ),
            seedScore(trueBlue) > seedScore(paleBlue)
        )
    }

    @Test
    fun `高饱和亮色收敛成清晰但不刺眼的底色`() {
        val loud = listOf(
            0xFFFFFF00.toInt(), // 亮黄
            0xFFD946EF.toInt(), // 品红
            0xFF22C55E.toInt(), // 绿
            0xFF1F6BFF.toInt()  // 品牌蓝
        )
        loud.forEach { source ->
            val toned = toneForPrimary(source)
            assertTrue(
                "饱和度过高：#%06X -> #%06X".format(source and 0xFFFFFF, toned and 0xFFFFFF),
                saturationOf(toned) <= 0.70f
            )
            assertTrue(
                "明度超出可用带：#%06X".format(source and 0xFFFFFF),
                lightnessOf(toned) in 0.10f..0.72f
            )
            assertTrue(
                "白字对比不足：#%06X".format(toned and 0xFFFFFF),
                contrastWithWhite(toned) >= 4.4
            )
        }
    }

    @Test
    fun `深色模式下的主色与深底保持对比`() {
        val backdrop = 0xFF0B1220.toInt()
        listOf(0xFF1F6BFF, 0xFF22C55E, 0xFFA855F7).forEach { source ->
            val toned = toneForPrimary(source.toInt(), dark = true)
            assertTrue(
                "深色主色与深底对比不足：#%06X".format(toned and 0xFFFFFF),
                contrastRatio(toned, backdrop) >= 4.0
            )
        }
    }

    @Test
    fun `自选主色与壁纸主色走同一条链`() {
        // 两条入口（预置色 / 壁纸种子）必须算出同一个结果，否则换动态取色后
        // 界面会在两个近似色之间跳一下。
        listOf(0xFF1F6B00, 0xFF1F6BFF, 0xFFA855F7, 0xFF22C55E, 0xFF64748B).forEach { argb ->
            assertEquals(
                "入口之间算法漂移：#%06X".format(argb and 0xFFFFFF),
                toneForPrimary(argb.toInt()),
                seedToPrimary(Color(argb.toInt()), false).toArgb()
            )
        }
    }

    @Test
    fun `近灰主色不强行上色`() {
        listOf(0xFF808080, 0xFF475569, 0xFF64748B).forEach { raw ->
            val toned = toneForPrimary(raw.toInt())
            assertTrue(
                "近灰被上色：#%06X -> #%06X".format(raw and 0xFFFFFF, toned and 0xFFFFFF),
                saturationOf(toned) < 0.20f
            )
        }
    }

    @Test
    fun `动态取色的壁纸主色保留色相`() {
        listOf(
            0xFF53A4D9.toInt(), // K20Pro 实测的浅蓝壁纸
            0xFFE0683C.toInt(), // 橙
            0xFF3FA67B.toInt(), // 绿
            0xFF7B5AD8.toInt()  // 紫
        ).forEach { raw ->
            val primary = seedToPrimary(Color(raw), false).toArgb()
            val delta = abs(hueOf(primary) - hueOf(raw))
            assertTrue(
                "壁纸主色色相被改掉：#%06X -> #%06X".format(
                    raw and 0xFFFFFF, primary and 0xFFFFFF
                ),
                min(delta, 360f - delta) < 3f
            )
        }
    }

    @Test
    fun `动态取色门槛与壁纸 API 起点一致且只有一处定义`() {
        // Android 12 / S = 31，见 WallpaperSeed.MIN_WALLPAPER_SDK。
        assertEquals(31, MIN_WALLPAPER_SDK)
        assertTrue("门槛不能高于 34", MIN_WALLPAPER_SDK <= 34)
        assertTrue("门槛不能低于壁纸 API 起点 27", MIN_WALLPAPER_SDK >= 27)
    }

    @Test
    fun `只响应桌面壁纸的颜色变化`() {
        assertTrue("仅桌面壁纸", isSystemWallpaperChange(1))   // FLAG_SYSTEM
        assertFalse("仅锁屏壁纸", isSystemWallpaperChange(2))  // FLAG_LOCK
        assertTrue("两者同时变化", isSystemWallpaperChange(3))
        assertFalse("无标志位", isSystemWallpaperChange(0))
    }
}
