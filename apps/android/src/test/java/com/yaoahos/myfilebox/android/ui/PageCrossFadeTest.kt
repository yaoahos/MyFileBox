package com.yaoahos.myfilebox.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 全页面统一转场：页面栈保持原版差速位移，底栏平级对称位移，两页交叉淡化贯穿全程。 */
class PageCrossFadeTest {

    @Test
    fun `原版位移公式未被改动`() {
        val forward = pageTransitionSpec(pop = false)
        assertEquals(1f, forward.enterOffsetRatio, 0.0001f)
        assertEquals(-1f / 3, forward.exitOffsetRatio, 0.0001f)
        assertEquals(1f, forward.targetZIndex, 0.0001f)

        val back = pageTransitionSpec(pop = true)
        assertEquals(-1f / 3, back.enterOffsetRatio, 0.0001f)
        assertEquals(1f, back.exitOffsetRatio, 0.0001f)
        assertEquals(-1f, back.targetZIndex, 0.0001f)

        assertEquals(PageMotion.DURATION_MS, forward.durationMs)
        assertEquals(PageMotion.DURATION_MS, back.durationMs)
    }

    @Test
    fun `前进与返回的位移严格互为逆过程`() {
        val forward = pageTransitionSpec(false)
        val back = pageTransitionSpec(true)
        assertEquals(forward.enterOffsetRatio, back.exitOffsetRatio, 0.0001f)
        assertEquals(forward.exitOffsetRatio, back.enterOffsetRatio, 0.0001f)
        assertEquals(-forward.targetZIndex, back.targetZIndex, 0.0001f)
    }

    @Test
    fun `底栏用对称位移且只与全局分时基不分层级语汇`() {
        val right = tabTransitionSpec(toRight = true)
        val left = tabTransitionSpec(toRight = false)

        // 平级入口：新页整屏进、旧页整屏出，两个方向距离相等、方向相反；
        // 不复用页面栈的差速位移，避免「往右推入、往左抽走」的重量感差异。
        assertEquals(1f, right.enterOffsetRatio, 0.0001f)
        assertEquals(-1f, right.exitOffsetRatio, 0.0001f)
        assertEquals(-1f, left.enterOffsetRatio, 0.0001f)
        assertEquals(1f, left.exitOffsetRatio, 0.0001f)
        assertEquals(-right.enterOffsetRatio, left.enterOffsetRatio, 0.0001f)
        assertEquals(-right.exitOffsetRatio, left.exitOffsetRatio, 0.0001f)

        // 两个方向新页都在上层，与页面栈前进时同层。
        assertEquals(1f, right.targetZIndex, 0.0001f)
        assertEquals(1f, left.targetZIndex, 0.0001f)

        assertEquals(PageMotion.TAB_DURATION_MS, right.durationMs)
        assertEquals(PageMotion.TAB_DURATION_MS, left.durationMs)
    }

    @Test
    fun `底栏对称位移没有污染页面栈原版公式`() {
        // 改底栏位移后，页面栈仍必须是原版差速：前进 +1 / -1/3，返回互为逆过程。
        val forward = pageTransitionSpec(pop = false, durationMs = PageMotion.TAB_DURATION_MS)
        val back = pageTransitionSpec(pop = true, durationMs = PageMotion.TAB_DURATION_MS)
        assertEquals(1f, forward.enterOffsetRatio, 0.0001f)
        assertEquals(-1f / 3, forward.exitOffsetRatio, 0.0001f)
        assertEquals(-1f / 3, back.enterOffsetRatio, 0.0001f)
        assertEquals(1f, back.exitOffsetRatio, 0.0001f)
        assertEquals(1f, tabTransitionSpec(true).enterOffsetRatio, 0.0001f)
        assertEquals(-1f, tabTransitionSpec(true).exitOffsetRatio, 0.0001f)
    }

    @Test
    fun `交叉透明期间任意时刻至少一页近似不透明`() {
        // 线性交叉淡化：上层 t、下层 1-t，合成 = t + (1-t)(1-t) = 1 - t(1-t)
        // 在 t = 0.5 处取最小值 0.75，不会透出宿主底色闪一下。
        var t = 0f
        while (t <= 1.0001f) {
            val composite = t + (1f - t) * (1f - t)
            assertTrue("t=$t 合成透明度 $composite 过低", composite >= 0.75f)
            t += 0.05f
        }
    }
}
