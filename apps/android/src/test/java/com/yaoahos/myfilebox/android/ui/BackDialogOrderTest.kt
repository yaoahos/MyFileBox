package com.yaoahos.myfilebox.android.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 返回链里「对话框层」的优先级。
 *
 * 对话框是用户看得见的一层界面，返回键必须先关它、再谈页面层的事。
 * 早先它们的开合状态散在各页面的局部 `remember` 里，根状态看不见，
 * 于是按返回会跳过对话框直接执行下一层动作（清筛选 / 退页面）——
 * 用户看到的就是「一步到位退到了首页」（原话）。
 *
 * 这里锁住两条：只要有一个对话框开着，返回的第一步就一定是关对话框。
 */
class BackDialogOrderTest {

    @Test
    fun `筛选对话框开着时返回先关它`() {
        assertEquals(
            BackDialogLayer.FILTER,
            backDialogLayer(filterDialogOpen = true, recycleFilterDialogOpen = false)
        )
    }

    @Test
    fun `回收站筛选对话框开着时返回先关它`() {
        assertEquals(
            BackDialogLayer.RECYCLE_FILTER,
            backDialogLayer(filterDialogOpen = false, recycleFilterDialogOpen = true)
        )
    }

    @Test
    fun `两个都没开时对话框层为空`() {
        assertEquals(
            BackDialogLayer.NONE,
            backDialogLayer(filterDialogOpen = false, recycleFilterDialogOpen = false)
        )
    }

    @Test
    fun `同时为真时优先关筛选对话框，不会同时关两个`() {
        // 正常交互下两者互斥（一个在浏览页、一个在回收站），但状态残留时也必须
        // 只产生一个动作：一次返回只退一层。
        assertEquals(
            BackDialogLayer.FILTER,
            backDialogLayer(filterDialogOpen = true, recycleFilterDialogOpen = true)
        )
    }
}
