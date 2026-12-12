package com.yaoahos.myfilebox.android.ui

import com.yaoahos.myfilebox.core.FileEntry
import com.yaoahos.myfilebox.core.FileKind
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 列表排序的两条口径。
 *
 * 这里锁住的是「搜索结果不把目录前置」——它是真机上「先出来文件夹、
 * 十秒后才出来文件」的直接成因：群晖服务端搜索是分批到达的，NAS 往往先扫到目录、
 * 后扫到文件；若目录恒前置，每一批文件都只能追加在所有目录之后。
 *
 * 浏览页 / 分类页仍走「目录恒前置」，那是文件管理器的常规预期，不能一起改掉。
 */
class SortEntryTest {

    private fun file(name: String, modified: Long, isDir: Boolean = false, size: Long = 0L) = FileEntry(
        id = name,
        name = name,
        kind = if (isDir) FileKind.FOLDER else FileKind.DOCUMENT,
        path = "/share/$name",
        folder = "share",
        sizeBytes = size,
        modified = modified
    )

    @Test
    fun `目录前置时目录永远排在文件前面，与时间无关`() {
        val items = listOf(
            file("新文件.txt", modified = 3_000L),
            file("旧目录", modified = 1_000L, isDir = true),
            file("很旧的文件.txt", modified = 2_000L)
        )
        val sorted = sortEntryList(items, key = "time", dir = "desc", foldersFirst = true)
        // 目录在前，其内部再按时间倒序；文件按时间倒序。
        assertEquals("旧目录", sorted[0].name)
        assertEquals("新文件.txt", sorted[1].name)
        assertEquals("很旧的文件.txt", sorted[2].name)
    }

    @Test
    fun `搜索口径下目录不前置，文件不会因分批到达被压到末尾`() {
        val items = listOf(
            file("目录A", modified = 5_000L, isDir = true),
            file("目录B", modified = 4_000L, isDir = true),
            file("刚扫到的文件.txt", modified = 9_000L)
        )
        val sorted = sortEntryList(items, key = "time", dir = "desc", foldersFirst = false)
        // 按修改时间倒序：最新的文件在最前，目录并列其中，而不是被顶到前面。
        assertEquals("刚扫到的文件.txt", sorted[0].name)
        assertEquals("目录A", sorted[1].name)
        assertEquals("目录B", sorted[2].name)
    }

    @Test
    fun `搜索结果按名称排序时目录与文件混排`() {
        val items = listOf(
            file("b目录", modified = 1_000L, isDir = true),
            file("a文件.txt", modified = 1_000L),
            file("c文件.txt", modified = 1_000L)
        )
        val sorted = sortEntryList(items, key = "name", dir = "asc", foldersFirst = false)
        assertEquals(listOf("a文件.txt", "b目录", "c文件.txt"), sorted.map { it.name })
    }

    @Test
    fun `名称为数字时走自然排序，不是字典序`() {
        val items = listOf(
            file("文件10.txt", modified = 1_000L),
            file("文件2.txt", modified = 1_000L),
            file("文件1.txt", modified = 1_000L)
        )
        val sorted = sortEntryList(items, key = "name", dir = "asc", foldersFirst = false)
        assertEquals(listOf("文件1.txt", "文件2.txt", "文件10.txt"), sorted.map { it.name })
    }

    @Test
    fun `按大小排序时目录前置口径下目录依然在最前`() {
        val items = listOf(
            file("大文件.bin", modified = 1_000L, size = 900L),
            file("小目录", modified = 1_000L, isDir = true),
            file("小文件.bin", modified = 1_000L, size = 10L)
        )
        val sorted = sortEntryList(items, key = "size", dir = "desc", foldersFirst = true)
        assertEquals("小目录", sorted[0].name)
        assertEquals("大文件.bin", sorted[1].name)
        assertEquals("小文件.bin", sorted[2].name)
    }

    @Test
    fun `单元素与空列表原样返回`() {
        val one = listOf(file("a.txt", 1_000L))
        assertEquals(one, sortEntryList(one, "time", "desc"))
        assertEquals(emptyList<FileEntry>(), sortEntryList(emptyList(), "time", "desc"))
    }
}
