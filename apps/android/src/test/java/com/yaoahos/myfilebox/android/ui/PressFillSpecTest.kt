package com.yaoahos.myfilebox.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 按压淡片的取值口径。
 *
 * 参考 MyPurePlayer 的 `glassPressFill`，但用户 2026-12-21 要求「触感反馈淡一些，
 * 选中时颜色深一些」：按压从 20%/12% 降为**亮色主色 15%、深色白 10%**，
 * 让持久的选中态在视觉权重上压过瞬时按压。
 *
 * 这里把这两个数锁住：既防止改回看不清的旧值 0.06，也防止再次盖过选中态。
 */
class PressFillSpecTest {

    @Test
    fun `亮色主题下按压色是主色 15%`() {
        assertEquals(0.15f, PRESS_FILL_ALPHA_LIGHT)
    }

    @Test
    fun `深色主题下按压色是白色 10%`() {
        assertEquals(0.10f, PRESS_FILL_ALPHA_DARK)
    }

    @Test
    fun `亮色强度必须高于此前那个看不出变化的旧值`() {
        // 旧值 0.06 让用户完全看不出按下，这条断言防它被改回去。
        assertTrue(PRESS_FILL_ALPHA_LIGHT > 0.10f)
    }

    @Test
    fun `选中态必须深于按压态（用户 12-21 要求反过来）`() {
        // 持久的选中要压过瞬时的按压，否则用户会觉得「选中颜色很淡」。
        assertTrue(SELECTED_ROW_ALPHA_LIGHT > PRESS_FILL_ALPHA_LIGHT)
        assertTrue(SELECTED_ROW_ALPHA_DARK > PRESS_FILL_ALPHA_DARK)
    }
}

/**
 * 淡片半径必须**大于**默认值，且在视觉上贴合卡片。
 *
 * 这里只锁一个方向性事实：设置页的淡片半径不应小于默认 14dp。
 * 「是否与卡片 19dp 一致」由代码里显式传 `radius = SETTINGS_CARD_RADIUS` 保证，
 * 写在常量上是同一真值，用断言互相比较没有意义，所以不重复测。
 */
class PressRadiusSpecTest {

    @Test
    fun `淡片默认半径不小于 14dp 的视觉下限`() {
        org.junit.Assert.assertTrue(GLASS_PRESS_RADIUS.value >= 14f)
    }
}
