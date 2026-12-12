package com.yaoahos.myfilebox.android.data

import com.yaoahos.myfilebox.core.FileEntry
import com.yaoahos.myfilebox.core.FileKind
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 远端搜索索引的编解码回归。
 *
 * 索引落盘的目的就是「冷启动不用重建」，所以最关键的两条是：
 * 1. 往返之后能搜到同样的条目（名称 / 路径 / 大小 / 时间都不能丢）；
 * 2. 坏数据不能让搜索崩——索引是加速手段，坏了就当作没有。
 */
class SearchIndexCacheTest {

    private fun entry(name: String, path: String = "/share/$name", size: Long = 0L) = FileEntry(
        id = path,
        name = name,
        kind = FileKind.UNKNOWN,
        folder = "share",
        path = path,
        sizeBytes = size,
        modified = 1_700_000_000_000
    )

    @Test
    fun `条目往返保持一致`() {
        val list = listOf(
            entry("a.jpg", "/photo/a.jpg", 1024),
            entry("报告.docx", "/photo/文档/报告.docx", 2048),
            entry("子目录", "/photo/子目录")
        )
        val decoded = SearchIndexCache.decodeArray(
            SearchIndexCache.encodeArray(list)
        )
        assertEquals(list.map { it.name }, decoded.map { it.name })
        assertEquals(list.map { it.path }, decoded.map { it.path })
        assertEquals(1024L, decoded[0].sizeBytes)
        assertEquals(2048L, decoded[1].sizeBytes)
    }

    @Test
    fun `空数组与缺名条目被安全丢弃`() {
        val arr = JSONArray(
            """[{"n":"","p":"/x"},{"n":"ok","p":"/ok"},null]"""
        )
        val decoded = SearchIndexCache.decodeArray(arr)
        assertEquals(1, decoded.size)
        assertEquals("ok", decoded[0].name)
    }

    @Test
    fun `坏 JSON 当作没有缓存`() {
        assertNull(SearchIndexCache.decode("{not json"))
        assertNull(SearchIndexCache.decode(""))
        assertNull(SearchIndexCache.decode(null))
    }

    @Test
    fun `归属键不同即视为失效`() {
        assertEquals("nas|user", SearchIndexCache.synoOwner("nas", "user"))
        assertEquals("", SearchIndexCache.synoOwner("", "user"))
        val owner = SearchIndexCache.netOwner(listOf("c1" to "/share", "c2" to "/"))
        assertTrue(owner.contains("c1@/share"))
        assertTrue(owner.contains("c2@/"))
    }
}
