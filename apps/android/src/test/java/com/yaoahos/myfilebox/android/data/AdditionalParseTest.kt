package com.yaoahos.myfilebox.android.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 群晖搜索结果里 `additional.size` / `additional.time` 的解析。
 *
 * 这条链路曾经让「搜到的文件不显示时间」：解析只认对象形态
 * `{"time":{"mtime":...}}`，而 DSM 多数固件直接返回数字，
 * `optJSONObject("time")` 取不到 → mtime=0 → 时间串为空，行内只剩文件夹名。
 * 文件夹能显示时间、文件不能，正是「两种条目落在不同字段形态上」造成的。
 */
class AdditionalParseTest {

    @Test
    fun `时间为数字时能取到`() {
        // 多数固件的实际形态。
        val a = JSONObject("""{"size":1024,"time":1696000000}""")
        assertEquals(1696000000L, additionalMtime(a))
    }

    @Test
    fun `时间为对象时取 mtime`() {
        val a = JSONObject("""{"time":{"mtime":1696000000,"crtime":1695000000}}""")
        assertEquals(1696000000L, additionalMtime(a))
    }

    @Test
    fun `对象里只有 crtime 时退回它`() {
        // 目录常常不给 mtime；宁可显示创建时间，也好过整行没有时间。
        val a = JSONObject("""{"time":{"crtime":1695000000}}""")
        assertEquals(1695000000L, additionalMtime(a))
    }

    @Test
    fun `时间是字符串数字时能取到`() {
        val a = JSONObject("""{"time":"1696000000"}""")
        assertEquals(1696000000L, additionalMtime(a))
    }

    @Test
    fun `时间是日期字符串时转成秒`() {
        // DSM 用 `yyyy/MM/dd HH:mm:ss`，不是 ISO 的 T 分隔。
        val a = JSONObject("""{"time":"2025/09/29 07:23:09"}""")
        // 该时刻的 UTC 秒数，只校验量级与解析成功（时区随机器，不做绝对值断言）。
        assertEquals(true, additionalMtime(a) > 1_700_000_000L)
    }

    @Test
    fun `没有 time 字段时返回 0`() {
        assertEquals(0L, additionalMtime(JSONObject("""{"size":1}""")))
        assertEquals(0L, additionalMtime(null))
    }

    @Test
    fun `size 的三种形态都能取到`() {
        assertEquals(1024L, additionalSize(JSONObject("""{"size":1024}""")))
        assertEquals(2048L, additionalSize(JSONObject("""{"size":{"size":2048,"num_dir_children":2}}""")))
        assertEquals(4096L, additionalSize(JSONObject("""{"size":"4096"}""")))
        assertEquals(0L, additionalSize(JSONObject("""{"time":1}""")))
        assertEquals(0L, additionalSize(null))
    }

    @Test
    fun `对象形态没有 size 字段时退到 total_size`() {
        assertEquals(8192L, additionalSize(JSONObject("""{"size":{"total_size":8192}}""")))
    }
}
