package com.yaoahos.myfilebox.android.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 选择态下顶栏的排序 / 视图按钮必须不可点。
 *
 * 原因：换排序或宫格↔列表都会让整个列表重排，用户勾选到一半会发现
 * 打勾的位置全跳走了——尤其批量删 / 移之前，很容易误勾到相邻文件。
 *
 * 这里只锁判据本身（`shouldExitSelectionOnBack` 那套选择态口径复用），
 * 按钮的 `enabled` 直接由它取反。
 */
class SortButtonDisabledInSelectionTest {

    @Test
    fun `处于选择态时排序按钮应禁用`() {
        assertFalse(sortControlsEnabled(selecting = true))
    }

    @Test
    fun `不在选择态时排序按钮应可用`() {
        assertTrue(sortControlsEnabled(selecting = false))
    }

    @Test
    fun `残留勾选也算选择态`() {
        // 旧状态里可能只写了勾选而没置标志，判据要认这一种（与返回键口径一致）。
        assertTrue(enteringSelection(selectionActive = false, selectedCount = 1))
        assertFalse(sortControlsEnabled(selecting = enteringSelection(false, 1)))
    }

    @Test
    fun `空勾选但已进入选择态时同样禁用`() {
        // 长按刚进入、还没勾任何一项：这也算选择态，排序仍要禁用。
        assertTrue(enteringSelection(selectionActive = true, selectedCount = 0))
    }
}
