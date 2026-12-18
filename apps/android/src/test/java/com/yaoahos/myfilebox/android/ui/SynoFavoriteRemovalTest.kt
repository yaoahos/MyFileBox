package com.yaoahos.myfilebox.android.ui

import com.yaoahos.myfilebox.core.FileEntry
import com.yaoahos.myfilebox.core.FileKind
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 群晖取消收藏残留回归（用户 2026-12-18：
 * 「取消收藏显示生效但列表还有，刷新也还在」）。
 *
 * 解析收藏页时网络请求较慢，期间用户点了取消收藏；旧代码把请求发出时拿到的
 * resolved 快照原样写回 browser.items，于是已取消的那条又被写回页面。
 * 这里锁定「最终集合必须按当前收藏集合再过滤一次」。
 */
class SynoFavoriteRemovalTest {

    private fun folder(path: String) = FileEntry(
        id = "id:$path",
        name = path.substringAfterLast('/'),
        kind = FileKind.FOLDER,
        sizeLabel = "",
        timeLabel = "",
        folder = path.substringBeforeLast('/', ""),
        path = path
    )

    @Test
    fun `stale resolved favorite is hidden after local removal`() {
        val kept = folder("/photo/keep")
        val removed = folder("/photo/removed")
        val visible = visibleSynoFavorites(
            resolved = listOf(kept, removed),
            allowedKeys = setOf("/photo/keep")
        )
        assertEquals(listOf(kept.path), visible.map { it.path })
    }

    @Test
    fun `server favorite not in current keys is still visible`() {
        // DSM 网页端 / 另一台设备加的收藏也要显示：服务端路径在 allowedKeys 里即可。
        val fromServer = folder("/photo/from-dsm")
        val visible = visibleSynoFavorites(
            resolved = listOf(fromServer),
            allowedKeys = setOf("/photo/from-dsm")
        )
        assertEquals(listOf(fromServer.path), visible.map { it.path })
    }

    @Test
    fun `empty allowed keys hides every stale entry`() {
        val visible = visibleSynoFavorites(
            resolved = listOf(folder("/photo/a"), folder("/photo/b")),
            allowedKeys = emptySet()
        )
        assertEquals(emptyList<String>(), visible.map { it.path })
    }
}
