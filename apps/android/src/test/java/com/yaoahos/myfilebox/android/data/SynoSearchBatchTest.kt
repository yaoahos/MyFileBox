package com.yaoahos.myfilebox.android.data

import com.yaoahos.myfilebox.core.FileKind
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 群晖服务端搜索的批次解析。
 *
 * 这批用例对应一个真机现象：**「显示搜索完成，过一会又刷新出几条新内容」**。
 * 成因是翻页游标用了「客户端过滤后的条数」，而不是服务端结果集的下标——
 * 服务端返回 1000 条、被关键词筛掉 700 条之后，下一轮从第 300 条开始取，
 * 于是已经显示过的条目又回来一次。用户看到的既是「重复」，也是「完成后还在长」。
 *
 * 这里锁住三条不变量：
 * 1. 同一路径在同一次搜索里只出现一次（跨轮共享 [seen]）；
 * 2. 关键词 / 后缀的客户端二次过滤照常生效；
 * 3. `#recycle` 与无名条目不进结果。
 */
class SynoSearchBatchTest {

    private fun item(
        path: String,
        name: String = path.substringAfterLast('/'),
        isDir: Boolean = false,
        size: Long = 1024L,
        mtime: Long = 1_700_000_000L
    ): JSONObject = JSONObject().apply {
        put("path", path)
        put("name", name)
        put("isdir", isDir)
        put("additional", JSONObject().apply {
            put("size", size)
            put("time", JSONObject().put("mtime", mtime))
        })
    }

    private fun arr(vararg items: JSONObject): JSONArray =
        JSONArray().apply { items.forEach { put(it) } }

    @Test
    fun `重复路径只收一次，跨轮共享 seen`() {
        val seen = HashSet<String>()
        val first = parseSearchBatch(
            arr(item("/share/a.txt"), item("/share/b.txt")),
            keyword = "", extensions = emptySet(), seen = seen
        )
        // 第二轮把第一轮的内容又返回一遍（部分固件忽略 offset）+ 一条新的。
        val second = parseSearchBatch(
            arr(item("/share/a.txt"), item("/share/b.txt"), item("/share/c.txt")),
            keyword = "", extensions = emptySet(), seen = seen
        )
        assertEquals(listOf("/share/a.txt", "/share/b.txt"), first.map { it.path })
        assertEquals(listOf("/share/c.txt"), second.map { it.path })
    }

    @Test
    fun `关键词不匹配的条目被客户端筛掉`() {
        val batch = parseSearchBatch(
            arr(
                item("/share/报告-2024.pdf"),
                item("/share/流量报告.docx"),
                item("/share/readme.txt")
            ),
            keyword = "报告", extensions = emptySet(), seen = HashSet()
        )
        assertEquals(2, batch.size)
        assertTrue(batch.all { it.name.contains("报告") })
    }

    @Test
    fun `关键词匹配不区分大小写`() {
        val batch = parseSearchBatch(
            arr(item("/share/Report.txt"), item("/share/other.txt")),
            keyword = "report", extensions = emptySet(), seen = HashSet()
        )
        assertEquals(listOf("Report.txt"), batch.map { it.name })
    }

    @Test
    fun `后缀筛选同时丢掉不匹配的文件与所有目录`() {
        val batch = parseSearchBatch(
            arr(
                item("/share/a.jpg"),
                item("/share/b.png"),
                item("/share/c.txt"),
                item("/share/photos", isDir = true)
            ),
            keyword = "", extensions = setOf("jpg"), seen = HashSet()
        )
        assertEquals(listOf("a.jpg"), batch.map { it.name })
        assertEquals(FileKind.IMAGE, batch.first().kind)
    }

    @Test
    fun `回收站与无名条目不进结果`() {
        val batch = parseSearchBatch(
            arr(
                item("/share/#recycle"),
                item("/share/", name = ""),
                item("/share/keep.txt")
            ),
            keyword = "", extensions = emptySet(), seen = HashSet()
        )
        assertEquals(listOf("keep.txt"), batch.map { it.name })
    }

    @Test
    fun `目录在没有后缀筛选时照常返回`() {
        val batch = parseSearchBatch(
            arr(item("/share/docs", isDir = true), item("/share/a.txt")),
            keyword = "", extensions = emptySet(), seen = HashSet()
        )
        assertEquals(2, batch.size)
        assertEquals(FileKind.FOLDER, batch.first().kind)
        // 目录没有大小，标签留空而不是「0 B」。
        assertEquals("", batch.first().sizeLabel)
    }
}
