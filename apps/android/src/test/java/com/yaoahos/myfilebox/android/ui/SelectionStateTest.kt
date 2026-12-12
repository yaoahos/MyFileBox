package com.yaoahos.myfilebox.android.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 选择态的两种操作必须区分开：**清空勾选** 与 **退出选择态**。
 *
 * 对应的产品口径（用户原话）：
 * - 「取消全选是清空选择，不是退出选择状态」；
 * - 「不管选择数量是不是 0，返回时都是先退出选择状态」。
 *
 * 这两条以前混在同一个函数里（取消全选直接调 clearXxx，把选择态一起退掉），
 * 于是点「取消全选」整页跳回普通态、底栏复位，用户得再长按一次才能继续挑；
 * 而返回的判定又依赖「勾选数量」，数量为 0 时直接退页面，选择态被跳过了。
 *
 * 判定函数 [shouldExitSelectionOnBack] 在生产代码里（PageHost.kt），
 * 由 performBack 与各页面共用，这里直接测那一份，保证测的就是跑的。
 */
class SelectionStateTest {

    /**
     * 返回时的判定：只要处于选择态就退出，**与勾选数量无关**。
     *
     * 数量为 0 也必须先退出选择态——用户可能刚长按进入、还没勾任何一项。
     */
    @Test
    fun `选择态下返回先退出选择，数量为 0 也一样`() {
        assertTrue(shouldExitSelectionOnBack(selecting = true, selectedCount = 0))
        assertTrue(shouldExitSelectionOnBack(selecting = true, selectedCount = 3))
        assertFalse("非选择态下返回不该走退出选择分支", shouldExitSelectionOnBack(selecting = false, selectedCount = 0))
    }

    /**
     * 非选择态却残留勾选（旧状态 / 中途异常）：返回时仍应识别为选择态并退出，
     * 否则会带着看不见的勾选直接退页面，下一次进入时那批勾选还在。
     */
    @Test
    fun `残留勾选也算处于选择态`() {
        assertTrue(shouldExitSelectionOnBack(selecting = false, selectedCount = 2))
    }
}
