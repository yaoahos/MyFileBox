package com.yaoahos.myfilebox.android.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「从搜索结果点进目录后，返回必须先退目录、搜索页与筛选条件都要还在」。
 *
 * 真机复现的原问题：搜索 / 筛选之后点进一个结果文件夹，再按返回，
 * 搜索页连同关键词和「位置 / 后缀」筛选一起没了——要重搜一次才能回到刚才那份列表。
 * 用户原话：「点击进入结果，会清除筛选，导致返回时丢失筛选结果」。
 *
 * 根因是 `openSearchResult` 里先 `search = null` 再开目录，把返回链的一站删了。
 * 现在搜索态保留，靠 [searchPageVisible] 区分「搜索页在屏幕上」还是「目录页盖在上面」。
 * 这两个判据必须与 `pageKeyOf` 的分支一致，否则会出现「显示的是一页、返回在处理另一页」。
 */
class SearchPageBackTest {

    @Test
    fun `停在搜索页时，返回应该处理搜索页自己的层级`() {
        // 没有压栈、也没有浏览页盖着 → 搜索页就是当前页。
        assertTrue(searchPageVisible(hasSearch = true, drillPath = "", hasBrowser = false))
    }

    @Test
    fun `从搜索结果进了目录后，返回不能动搜索页`() {
        // 有 browser 盖在上面（哪怕栈是空的，浏览页也在显示）→ 搜索页不可见。
        // 钻目录标记非空（正在看结果里的目录）→ 搜索页不可见（哪怕返回栈是空的）。
        assertFalse(searchPageVisible(hasSearch = true, drillPath = "/Media/Link/电视", hasBrowser = true))
        // 钻了多层目录 → 同样不可见。
        assertFalse(searchPageVisible(hasSearch = true, drillPath = "/Media/Link/电视/a", hasBrowser = true))
    }

    @Test
    fun `没有搜索态时永远不可见`() {
        assertFalse(searchPageVisible(hasSearch = false, drillPath = "", hasBrowser = false))
        assertFalse(searchPageVisible(hasSearch = false, drillPath = "/x", hasBrowser = true))
    }

    @Test
    fun `退回目录栈空后，搜索页重新成为当前页`() {
        // backFromBrowser 在栈空时把 browser 置 null，搜索态还在 → 回到搜索页。
        assertTrue(searchPageVisible(hasSearch = true, drillPath = "", hasBrowser = false))
    }
}
