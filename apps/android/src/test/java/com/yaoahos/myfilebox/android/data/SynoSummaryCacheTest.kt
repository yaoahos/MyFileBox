package com.yaoahos.myfilebox.android.data

import com.yaoahos.myfilebox.core.FileEntry
import com.yaoahos.myfilebox.core.FileKind
import com.yaoahos.myfilebox.core.ShareFolder
import com.yaoahos.myfilebox.core.Volume
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SynoSummaryCacheTest {

    private fun share(key: String, title: String = "共享") = ShareFolder(
        key = key,
        title = title,
        subtitle = "时间机器",
        count = 12,
        path = "/$key"
    )

    private fun volume(id: String) = Volume(
        id = id, name = "存储空间 $id", usedTb = 1.5, totalTb = 4.0, percent = 37, type = "SHR"
    )

    @Test
    fun `共享列表往返一致`() {
        val shares = listOf(share("photo", "照片"), share("music", "音乐"))
        val volumes = listOf(volume("volume_1"))

        val decoded = SynoSummaryCodec.decode(SynoSummaryCodec.encode(shares, volumes))!!

        assertEquals(listOf("photo", "music"), decoded.shares.map { it.key })
        assertEquals(listOf("照片", "音乐"), decoded.shares.map { it.title })
        assertEquals("时间机器", decoded.shares[0].subtitle)
        assertEquals(12, decoded.shares[0].count)
        assertEquals("/photo", decoded.shares[0].path)
        assertEquals(1, decoded.volumes.size)
        assertEquals("存储空间 volume_1", decoded.volumes[0].name)
        assertEquals(37, decoded.volumes[0].percent)
        assertEquals(4.0, decoded.volumes[0].totalTb, 0.001)
    }

    @Test
    fun `进入共享后的条目不进快照`() {
        // items 是打开共享后按目录拉的，可能上万条；快照只保留首页要显示的字段。
        val share = share("photo").copy(
            items = listOf(
                FileEntry(
                    id = "/photo/大文件.jpg",
                    name = "大文件.jpg",
                    kind = FileKind.IMAGE,
                    path = "/photo/大文件.jpg",
                    sizeBytes = 1_000_000,
                    modified = 1_700_000_000_000
                )
            )
        )
        val raw = SynoSummaryCodec.encode(listOf(share), emptyList())

        val decoded = SynoSummaryCodec.decode(raw)!!
        assertTrue(decoded.shares[0].items.isEmpty())
        assertTrue(raw.length < 400)
    }

    @Test
    fun `坏数据一律当作没有缓存`() {
        assertNull(SynoSummaryCodec.decode(""))
        assertNull(SynoSummaryCodec.decode("不是 JSON"))
        assertNull(SynoSummaryCodec.decode("{}"))
        assertNull(SynoSummaryCodec.decode("""{"shares":[],"volumes":[]}"""))
    }

    @Test
    fun `缺少关键字段的条目被丢弃而不是显示空壳`() {
        val raw = """
            {"shares":[
              {"key":"photo","title":"照片"},
              {"title":"没有 key"},
              {"key":"","title":"空 key"}
            ],
            "volumes":[
              {"id":"volume_1","name":"存储空间 1"},
              {"name":"没有 id"}
            ]}
        """.trimIndent()

        val decoded = SynoSummaryCodec.decode(raw)!!
        assertEquals(1, decoded.shares.size)
        assertEquals("photo", decoded.shares[0].key)
        assertEquals(1, decoded.volumes.size)
        assertEquals("volume_1", decoded.volumes[0].id)
    }

    @Test
    fun `只有卷没有共享也保留`() {
        val decoded = SynoSummaryCodec.decode(
            SynoSummaryCodec.encode(emptyList(), listOf(volume("volume_2")))
        )!!
        assertTrue(decoded.shares.isEmpty())
        assertEquals(1, decoded.volumes.size)
    }
}
