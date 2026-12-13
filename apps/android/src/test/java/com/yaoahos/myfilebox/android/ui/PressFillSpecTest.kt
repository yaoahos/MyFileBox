package com.yaoahos.myfilebox.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 按压淡片的取值口径。
 *
 * 用户的要求是「参考 mypureplayer 的阴影和高亮还有按压反馈颜色」。
 * MyPurePlayer 的 `glassPressFill` 是：**亮色主题色 20%、深色白 12%**，
 * 并且注释里明确说过「10% 压在淡色卡上只差 2~3/255，按下去几乎看不出」。
 *
 * 这里把这两个数锁住，防止以后又被改回看不清的淡值。
 */
class PressFillSpecTest {

    @Test
    fun `亮色主题下按压色是主色 20%`() {
        assertEquals(0.20f, PRESS_FILL_ALPHA_LIGHT)
    }

    @Test
    fun `深色主题下按压色是白色 12%`() {
        assertEquals(0.12f, PRESS_FILL_ALPHA_DARK)
    }

    @Test
    fun `亮色强度必须高于此前那个看不出变化的旧值`() {
        // 旧值 0.06 让用户完全看不出按下，这条断言防它被改回去。
        assertTrue(PRESS_FILL_ALPHA_LIGHT > 0.10f)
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
