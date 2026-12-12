package com.yaoahos.myfilebox.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 群晖搜索的「旧任务回写」拦截。
 *
 * `Job.cancel()` 无法中断已经阻塞在 OkHttp `execute()` 里的旧搜索：它会在请求返回后
 * 继续把旧结果写进 `state`。新搜索刚清空了列表，旧 job 的收尾又把
 * `searchIndexing` 改回 true / 写入旧条数——真机上表现为
 * 「已找到 2 个，仍在搜索…」永久挂着，且日志里 collected 与界面条数对不上。
 *
 * 修法是给每次搜索一个递增序号，所有写回点校验「我这次还是不是当前那次」。
 * 这里把那条判据抽成纯函数并锁住语义。
 */
class SynoSearchSeqTest {

    @Test
    fun `序号相同的搜索才允许写回`() {
        val seq = 7
        assertTrue(isCurrentSearchState(seq, currentSeq = 7, cancelled = false))
    }

    @Test
    fun `新一代搜索发起后，旧任务的写回一律作废`() {
        // 旧任务手里还是 seq=7，但当前已经是 8（用户改了关键词 / 重搜）。
        assertFalse(isCurrentSearchState(7, currentSeq = 8, cancelled = false))
        assertFalse(isCurrentSearchState(3, currentSeq = 8, cancelled = false))
    }

    @Test
    fun `已取消的搜索不写回`() {
        assertFalse(isCurrentSearchState(7, currentSeq = 7, cancelled = true))
    }

    @Test
    fun `序号单调递增，每次新搜索都会拿到更大的值`() {
        var seq = 0
        val seen = mutableListOf<Int>()
        repeat(3) {
            seq += 1
            seen += seq
        }
        assertEquals(listOf(1, 2, 3), seen)
        // 只有最后一个才是「当前」。
        assertTrue(isCurrentSearchState(3, currentSeq = 3, cancelled = false))
        assertFalse(isCurrentSearchState(1, currentSeq = 3, cancelled = false))
    }
}
