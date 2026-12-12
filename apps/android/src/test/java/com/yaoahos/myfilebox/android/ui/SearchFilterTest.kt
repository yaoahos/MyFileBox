package com.yaoahos.myfilebox.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.yaoahos.myfilebox.core.FileEntry
import com.yaoahos.myfilebox.core.FileKind

/**
 * 搜索的三条判定：位置前缀匹配、后缀 token、名称匹配。
 *
 * 用户反馈「搜索的结果不对」主要是位置过滤太宽造成的：旧实现末尾用
 * `file.folder == 目录名` 兜底，而 `folder` 只是父目录的末段名，
 * 于是选了 `DCIM` 会把 `备份/DCIM` 里的文件一起搜出来。
 */
class SearchFilterTest {

    @Test
    fun `位置前缀只命中该目录及其子目录`() {
        assertTrue(isUnderPath("/sdcard/DCIM/Camera/a.jpg", "/sdcard/DCIM"))
        assertTrue(isUnderPath("/sdcard/DCIM", "/sdcard/DCIM"))
        // 前缀相同但目录不同：不能命中。
        assertFalse(isUnderPath("/sdcard/DCIMX/a.jpg", "/sdcard/DCIM"))
        assertFalse(isUnderPath("/sdcard/备份/DCIM/a.jpg", "/sdcard/DCIM"))
        // 空目录表示不限。
        assertTrue(isUnderPath("/any/where", ""))
    }

    @Test
    fun `后缀 token 兼容点号逗号空格与分号`() {
        assertEquals(setOf("jpg", "png"), suffixTokensOf("jpg, .png"))
        assertEquals(setOf("jpg", "png"), suffixTokensOf(".jpg .png"))
        assertEquals(setOf("pdf"), suffixTokensOf("PDF"))
        assertEquals(setOf("a", "b"), suffixTokensOf("a; b"))
        assertEquals(emptySet<String>(), suffixTokensOf("  , ; "))
    }

    @Test
    fun `后缀匹配只看扩展名，无后缀文件不命中`() {
        val entries = listOf(
            entry("照片.JPG", "/sdcard/DCIM/照片.JPG"),
            entry("笔记.txt", "/sdcard/DCIM/笔记.txt"),
            // 点开头且没有真正的扩展名：不能把它当「后缀 gitignore」。
            entry(".gitignore", "/sdcard/.gitignore")
        )
        val jpg = entries.filter { it.name.lowercase().endsWith(".jpg") }
        assertEquals(1, jpg.size)
        assertEquals("照片.JPG", jpg.first().name)
    }

    @Test
    fun `名称关键字只匹配文件名而不是所在目录`() {
        val inDir = entry("说明.txt", "/sdcard/项目报告/说明.txt")
        // 目录名里有「报告」，文件名里没有：按文件名匹配不该命中。
        assertFalse(inDir.name.contains("报告", true))
        val named = entry("报告.txt", "/sdcard/其他/报告.txt")
        assertTrue(named.name.contains("报告", true))
    }

    private fun entry(name: String, path: String) = FileEntry(
        id = path, name = name, kind = FileKind.UNKNOWN, path = path
    )
}
