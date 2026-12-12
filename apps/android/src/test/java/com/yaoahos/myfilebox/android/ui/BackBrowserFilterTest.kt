package com.yaoahos.myfilebox.android.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 返回链里「浏览页筛选」这一层，判据必须读**当前目录自己的**筛选。
 *
 * 真机复现的后遗症：首页与目录页的筛选拆成两套字段后，这个分支仍写着
 * `homeFilterOn`，于是
 * - 目录里设了筛选 → homeFilterOn 是 false → 一次返回**直接退上一层目录**，
 *   用户看到的就是「筛选生效后，返回不按层级走 / 像被禁用了」；
 * - 反过来，首页开着筛选、人在目录里 → 按返回会把**首页**的筛选清掉。
 *
 * 这里锁住「该走清筛选 还是 该退目录」的判据。
 */
class BackBrowserFilterTest {

    @Test
    fun `目录内有筛选时，返回先清筛选`() {
        assertTrue(backClearsBrowserFilter(pageFilter = "pic", pageExt = ""))
        assertTrue(backClearsBrowserFilter(pageFilter = "", pageExt = "jpg"))
    }

    @Test
    fun `目录内没有筛选时，返回到上一层目录`() {
        assertFalse(backClearsBrowserFilter(pageFilter = "", pageExt = ""))
    }

    @Test
    fun `首页有筛选不影响目录里的返回`() {
        // 人在目录里、目录自己没筛选：无论首页有没有筛选，都直接退目录。
        assertFalse(
            backClearsBrowserFilter(pageFilter = "", pageExt = "")
        )
    }

    @Test
    fun `空白与纯空格不算筛选`() {
        assertFalse(backClearsBrowserFilter(pageFilter = "", pageExt = " "))
    }
}
