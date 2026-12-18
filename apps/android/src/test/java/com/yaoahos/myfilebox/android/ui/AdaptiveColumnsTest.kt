package com.yaoahos.myfilebox.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 平板布局的列数口径。
 *
 * 之前宫格写死 `Fixed(4)`、列表是单列 `LazyColumn`，平板上一格被拉到 180dp 以上、
 * 列表行拉满 1200dp，横向空间全浪费。改为按可用宽反推列数，这里锁住三条契约：
 *
 *  1. 手机仍是 4 列（不能因为换了公式掉成 3 列）；
 *  2. 平板/横屏明显加列，且单格不会被压得过小；
 *  3. **列数随可用宽单调不减** —— 档位切换处若出现回退，拖动窗口时列数会一增一减。
 */
class AdaptiveColumnsTest {

    @Test
    fun `手机竖屏保持四列`() {
        // 393dp 屏宽 → 可用 361dp
        assertEquals(4, gridColumnsForWidth(361f))
        // 更窄（分屏 / 小屏）也不能掉到 3 列：3 列时每格 113dp，一行三张太大。
        assertEquals(4, gridColumnsForWidth(320f))
        assertEquals(4, gridColumnsForWidth(280f))
    }

    @Test
    fun `平板与横屏明显加列`() {
        // 平板竖屏 813dp 屏宽 → 可用 781dp → 5 列（单格约 149dp）
        assertEquals(5, gridColumnsForWidth(781f))
        // 平板横屏 1000dp 屏宽 → 可用 968dp → 6 列（单格约 154dp）
        assertEquals(6, gridColumnsForWidth(968f))
        // 大平板横屏 1280dp 屏宽 → 可用 1248dp → 7 列（单格约 171dp）
        assertEquals(7, gridColumnsForWidth(1248f))
    }

    @Test
    fun `列数随可用宽单调不减且不越过上下限`() {
        var previous = 0
        var width = 200f
        while (width <= 2400f) {
            val current = gridColumnsForWidth(width)
            assertTrue(
                "宽度 $width 处列数从 $previous 降到 $current，档位切换处出现回退",
                current >= previous
            )
            assertTrue("列数不得低于 4（上限见下）", current >= 4)
            previous = current
            width += 2f
        }
        // 上限 8 列：再宽也不无限加列，否则单格小到看不清。
        assertEquals(8, gridColumnsForWidth(2400f))
    }

    @Test
    fun `单格宽不会被档位切换压得过小`() {
        val cases = listOf(
            361f to 4,   // 手机竖屏
            781f to 5,   // 平板竖屏
            968f to 6,   // 平板横屏
            1248f to 7   // 大平板横屏
        )
        cases.forEach { (available, expectedColumns) ->
            assertEquals("可用宽 $available", expectedColumns, gridColumnsForWidth(available))
            val cellWidth = (available - (expectedColumns - 1) * 9f) / expectedColumns
            assertTrue("单格宽 $cellWidth dp 过窄，缩略图会看不清", cellWidth >= 76f)
        }
    }

    /**
     * 首页文件夹行、分类页宫格也是同一套「手工分行」逻辑，必须同样单调不减。
     * 直接测**真实实现** `adaptiveCount`（不复制一份逻辑），否则实现改了测试还绿。
     */
    /**
     * 首页三个底栏（本地 / 群晖 / 网络）的**列表**展示也要按平板分列。
     *
     * 用户 2026-12-17：「三个底栏首页的列表展示没有做平板优化么，不要搞两套规则」。
     * `FolderList` 嵌在 `LazyColumn` 的 item 里、不能换成 LazyVerticalGrid，
     * 所以用 `listColumnsForWidth` 手工分列 —— 它必须与 `listColumns()` 同一套档位。
     */
    @Test
    fun `首页列表在平板分列且不回退`() {
        // 手机：恒单列（列表行拉满屏宽才是手机该有的样子）
        assertEquals(1, listColumnsForWidth(345f))
        assertEquals(1, listColumnsForWidth(600f))   // 折叠展开仍单列
        // 平板：2 列
        assertEquals(2, listColumnsForWidth(781f))   // 平板竖屏
        assertEquals(2, listColumnsForWidth(968f))   // 平板横屏
        // 超宽：3 列
        assertEquals(3, listColumnsForWidth(1600f))

        var previous = 0
        var width = 200f
        while (width <= 2600f) {
            val current = listColumnsForWidth(width)
            assertTrue("列表在 $width dp 处列数回退（$previous → $current）", current >= previous)
            previous = current
            width += 2f
        }
    }

    @Test
    fun `分类页列数在平板加列且不回退`() {
        val bands = listOf(1248f to 112f, 968f to 104f, 668f to 96f)
        fun categoryColumns(available: Float): Int =
            adaptiveCount(available, bands, phoneMinSize = 96f).coerceIn(4, 9)

        // 手机仍是 4 列，平板明显加列
        assertEquals(4, categoryColumns(345f))
        assertEquals(7, categoryColumns(781f))
        assertEquals(9, categoryColumns(968f))

        var previous = 0
        var width = 200f
        while (width <= 2400f) {
            val current = categoryColumns(width)
            assertTrue("分类页在 $width dp 处列数回退", current >= previous)
            previous = current
            width += 2f
        }
    }
}
