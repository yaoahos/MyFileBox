package com.yaoahos.myfilebox.android.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 各底栏排序偏好互相独立。
 *
 * 群晖文件排序「不生效、只跟随本地」的直接成因，是进入群晖 / 网络根目录那一刻
 * `state.browser` 还是首页，导致按 local 的偏好排序；这里锁住取值契约：
 * 每一栏设过就用自己那份，不能因为全局值被别的栏改过就跟着变。
 */
class TabSortPreferenceTest {

    @Test
    fun `各栏设过排序时互不影响，全局值被改也不跟随`() {
        val tabSorts = mapOf(
            "local_key" to "name", "local_dir" to "asc",
            "syno_key" to "size", "syno_dir" to "desc",
            "net_key" to "time", "net_dir" to "asc"
        )
        // 全局值是最后一次设置留下的（比如刚在本地改过 name/asc）。
        val globalKey = "name"
        val globalDir = "asc"

        assertEquals("name", sortKeyForTab(tabSorts, globalKey, "local"))
        assertEquals("asc", sortDirForTab(tabSorts, globalDir, "local"))
        assertEquals("size", sortKeyForTab(tabSorts, globalKey, "syno"))
        assertEquals("desc", sortDirForTab(tabSorts, globalDir, "syno"))
        assertEquals("time", sortKeyForTab(tabSorts, globalKey, "net"))
        assertEquals("asc", sortDirForTab(tabSorts, globalDir, "net"))
    }

    @Test
    fun `在某一栏改排序不会动其它栏，也不会产生跨栏污染`() {
        // 三栏都设过：各自独立
        val before = mapOf(
            "local_key" to "name", "local_dir" to "asc",
            "syno_key" to "time", "syno_dir" to "desc",
            "net_key" to "name", "net_dir" to "asc"
        )
        // 在群晖把排序改成「按大小 · 升序」
        val after = tabSortsAfterPick(before, "size", "asc", "syno")

        // 群晖自己变了
        assertEquals("size", after["syno_key"])
        assertEquals("asc", after["syno_dir"])
        // 本地与网络一格不能动
        assertEquals("name", after["local_key"])
        assertEquals("asc", after["local_dir"])
        assertEquals("name", after["net_key"])
        assertEquals("asc", after["net_dir"])
        // 且没有多写出别的键
        assertEquals(before.size, after.size)
    }

    @Test
    fun `从空白状态在群晖设排序，只写群晖这一组键`() {
        val after = tabSortsAfterPick(emptyMap(), "time", "desc", "syno")
        assertEquals(setOf("syno_key", "syno_dir"), after.keys)
        // 本地此时没有自己的键 → 仍回退全局；但**不能**因为群晖设过就被改写。
        assertEquals("name", sortKeyForTab(after, "name", "local"))
        assertEquals("asc", sortDirForTab(after, "asc", "local"))
    }

    @Test
    fun `页面上下文到排序键的映射三端一致`() {
        assertEquals("local", sortTabKeyOf(FileContext.LOCAL))
        assertEquals("syno", sortTabKeyOf(FileContext.SYNO))
        assertEquals("net", sortTabKeyOf(FileContext.NET))
        // 首页（browser 为 null）按 null 进来时也必须有确定答案，不能抛出。
        assertEquals("local", sortTabKeyOf(null))
    }

    @Test
    fun `某栏没设过时才回退全局偏好`() {
        val tabSorts = mapOf("local_key" to "size", "local_dir" to "desc")
        // 群晖从未单独设过排序 → 回退全局；这正是允许用户给新栏一个初始排序的兜底。
        assertEquals("name", sortKeyForTab(tabSorts, "name", "syno"))
        assertEquals("asc", sortDirForTab(tabSorts, "asc", "syno"))
    }
}
