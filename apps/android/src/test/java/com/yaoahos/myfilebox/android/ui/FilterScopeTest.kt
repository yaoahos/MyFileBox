package com.yaoahos.myfilebox.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 筛选跟着「位置」走，不跟着「会话」走。
 *
 * 用户录屏复现的 bug：本地首页筛「pic」（12 项 → 1/12 项），点进 Pictures，
 * 再按返回——筛选条消失、列表变回 12 项。
 *
 * 根因是筛选存在一对全局字段里，进目录时被清空（换目录换筛选本身没错），
 * 于是首页的筛选被一起清掉。现在每层目录各存一份（在各自的 BrowserState 里，
 * 随返回栈一起留着），首页单独一份。
 *
 * 这里测的就是运行时代码里的那几个判据，不是另造一套模型。
 */
class FilterScopeTest {

    @Test
    fun `在目录里时筛选归目录页`() {
        assertEquals(FilterScope.BROWSER, filterScopeOf(hasBrowser = true))
    }

    @Test
    fun `在首页时筛选归首页`() {
        assertEquals(FilterScope.HOME, filterScopeOf(hasBrowser = false))
    }

    @Test
    fun `首页筛选与目录筛选是两份独立的值`() {
        val home = FilterValues(name = "pic", ext = "")
        val browser = FilterValues(name = "", ext = "")
        // 进目录：目录那份为空（看全量），首页那份不动。
        val entered = browserFilterAfterEnteringFolder(home, browser)
        assertEquals("", entered.name)
        assertEquals("", entered.ext)
        val homeKept = homeFilterAfterEnteringFolder(home, browser)
        assertEquals("pic", homeKept.name)
        assertEquals("", homeKept.ext)
    }

    @Test
    fun `目录里已有的筛选在进子目录时被清空`() {
        // Pictures 里筛了 jpg，再进「2024」：新一层不该带着 jpg，否则会看到空目录。
        val pictures = FilterValues(name = "", ext = "jpg")
        val child = browserFilterAfterEnteringFolder(pictures, pictures)
        assertEquals("", child.ext)
    }

    @Test
    fun `首页筛选带后缀时也完整保留`() {
        val home = FilterValues(name = "pic", ext = "jpg,png")
        val kept = homeFilterAfterEnteringFolder(home, FilterValues("abc", "mkv"))
        assertEquals("pic", kept.name)
        assertEquals("jpg,png", kept.ext)
        assertTrue(kept.ext.contains(","))
    }
}
