package com.yaoahos.myfilebox.android.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.yaoahos.myfilebox.android.ui.theme.lightScheme
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 浅色底色的主题倾向回归。
 *
 * 用户 2026-12-18 定稿口径（两类底色分开）：
 *  · 卡片 / 区域白底（surface）——分类卡片、底栏、网络连接、设置分区——还原
 *    原版纯白 Color.White，不带任何主题倾向；
 *  · 页面大底色（background）以 #F1F5FC 为底混 1% 原主题色，留一层极淡主题色，
 *    比纯白卡片深一档，撑出明度层级；亮度/饱和度滑块只改 primary，不改底色。
 */
class ThemeSurfaceTintTest {

    private val primaries = listOf(
        Color(0xFF1F6BFF), // 品牌蓝
        Color(0xFFCA8A04), // 黄
        Color(0xFF16A34A)  // 绿
    )

    @Test
    fun `surface stays pure white without theme tint`() {
        primaries.forEach { primary ->
            val scheme = lightScheme(primary)
            assertTrue(
                "surface must be pure white for $primary",
                scheme.surface == Color.White
            )
        }
    }

    @Test
    fun `background carries a faint 1 percent theme tint`() {
        primaries.forEach { primary ->
            val scheme = lightScheme(primary)
            // 1% 混色：与纯 #F1F5FC 有差异，但极淡（每通道差 < 0.04）。
            val base = Color(0xFFF1F5FC)
            val gap = kotlin.math.abs(scheme.background.red - base.red) +
                kotlin.math.abs(scheme.background.green - base.green) +
                kotlin.math.abs(scheme.background.blue - base.blue)
            assertTrue(
                "background must carry a faint theme tint for $primary: gap=$gap",
                gap > 0.001f && gap < 0.06f
            )
        }
    }

    @Test
    fun `background ignores the adjusted color while primary follows it`() {
        primaries.forEach { primary ->
            val original = lightScheme(primary)
            val tuned = lightScheme(
                primary = com.yaoahos.myfilebox.android.ui.theme.adjustAccentColor(primary, 1.5f, 1.5f),
                backgroundSeed = primary
            )
            // 亮度/饱和度调节后 primary 变了，但页面底色必须与原色方案一致。
            assertTrue(
                "background must ignore theme adjustment for $primary",
                tuned.background == original.background
            )
            assertTrue(
                "primary must follow theme adjustment for $primary",
                tuned.primary != original.primary
            )
        }
    }

    @Test
    fun `background stays deeper than pure white surface`() {
        primaries.forEach { primary ->
            val scheme = lightScheme(primary)
            assertTrue(
                "surface must stay brighter than background for $primary",
                scheme.surface.luminance() > scheme.background.luminance()
            )
        }
    }

    @Test
    fun `surface remains opaque`() {
        val scheme = lightScheme(Color(0xFF1F6BFF))
        assertTrue("surface must stay opaque", scheme.surface.alpha >= 0.99f)
    }
}
