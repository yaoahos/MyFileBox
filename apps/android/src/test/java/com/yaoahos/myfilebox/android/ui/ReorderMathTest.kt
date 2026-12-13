package com.yaoahos.myfilebox.android.ui

import com.yaoahos.myfilebox.core.ReorderMath
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 拖拽排序的位置换算。
 *
 * 这些算式出错时只在真机上表现为「跳行」「落位对不上」，靠人工拖动很难回归，
 * 所以把它们抽到 `core/ReorderMath` 并用单测固定住行为。
 */
class ReorderMathTest {

    @Test
    fun `位移按实际行高限制在首末行之间`() {
        // 3 行、行高 100、拖的是第 1 行（下标 1）：最多上下各 100。
        assertEquals(100f, ReorderMath.clampOffset(300f, 1, 3, 100f))
        assertEquals(-100f, ReorderMath.clampOffset(-300f, 1, 3, 100f))
        assertEquals(50f, ReorderMath.clampOffset(50f, 1, 3, 100f))
    }

    @Test
    fun `首行不能再往上拖 末行不能再往下拖`() {
        assertEquals(0f, ReorderMath.clampOffset(-80f, 0, 3, 100f))
        assertEquals(0f, ReorderMath.clampOffset(80f, 2, 3, 100f))
    }

    @Test
    fun `跨行步数按过半行取整`() {
        // 49px 不到半行 → 不跨；51px 过半 → 跨一行。
        assertEquals(0, ReorderMath.netSteps(49f, 100f))
        assertEquals(1, ReorderMath.netSteps(51f, 100f))
        assertEquals(-1, ReorderMath.netSteps(-51f, 100f))
        assertEquals(2, ReorderMath.netSteps(250f, 100f))
    }

    @Test
    fun `行高为零时不产生任何位移`() {
        // 还没测到行高时的兜底：不能因为除零算出非法步数。
        assertEquals(0, ReorderMath.netSteps(120f, 0f))
        assertEquals(0f, ReorderMath.clampOffset(120f, 1, 3, 0f))
    }

    @Test
    fun `向下拖时被跨过的行向上让位`() {
        // 从下标 0 向下跨 2 行：1、2 都要往上让一格。
        assertEquals(-80f, ReorderMath.shiftFor(0, 2, 1, 80f))
        assertEquals(-80f, ReorderMath.shiftFor(0, 2, 2, 80f))
        assertEquals(0f, ReorderMath.shiftFor(0, 2, 0, 80f))
        assertEquals(0f, ReorderMath.shiftFor(0, 2, 3, 80f))
    }

    @Test
    fun `向上拖时被跨过的行向下让位`() {
        // 从下标 2 向上跨 2 行：1、0 都要往下让一格。
        assertEquals(70f, ReorderMath.shiftFor(2, -2, 1, 70f))
        assertEquals(70f, ReorderMath.shiftFor(2, -2, 0, 70f))
        assertEquals(0f, ReorderMath.shiftFor(2, -2, 2, 70f))
    }

    @Test
    fun `让位位移用被让位那一行自己的高度`() {
        // 同样的跨度，两行高度不同 → 位移量也不同。
        // 这正是「相邻行不等高时对不齐」的根因，用同一常量位移就是错的。
        assertEquals(-120f, ReorderMath.shiftFor(0, 1, 1, 120f))
        assertEquals(-60f, ReorderMath.shiftFor(0, 1, 1, 60f))
    }

    @Test
    fun `没有拖拽时不产生让位`() {
        assertEquals(0f, ReorderMath.shiftFor(-1, 1, 0, 100f))
        assertEquals(0f, ReorderMath.shiftFor(0, 0, 1, 100f))
    }
}
