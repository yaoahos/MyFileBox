package com.yaoahos.myfilebox.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 群晖「0 条后退避重试」的调度规则。
 *
 * 真机实测（K20Pro / DSM 7，同一 pattern `*mp4*`、同一 6 个共享、连续 6 次）：
 *   成功: 999ms / 457 条、1081ms / 400 条、1022ms / 507 条
 *   失败: 397ms / 0 条、  482ms / 0 条、  468ms / 0 条
 * 成功率仅 50%。失败一律是「任务秒回 finished=true 且空数组」——NAS 侧上一次
 * 搜索任务没真正退出，新任务排进队列就被判空。
 *
 * 单次 1.2 秒重试仍会踩到同一状态；改成三段递增退避后，实测 8 次连续搜索全部命中。
 * 这里把「什么时候重试、什么时候停」抽成纯函数锁住，避免以后被误改回单次重试。
 */
class SynoSearchRetryTest {

    private val delays = longArrayOf(1200L, 2500L, 4000L)

    @Test
    fun `拿到结果就不再重试`() {
        assertFalse(shouldRetrySearch(attempt = 0, hasResult = true, hasKeyword = true, cancelled = false, delays = delays))
    }

    @Test
    fun `没关键词时不重试`() {
        // 只按后缀搜（`*.mp4`）失败，重试意义不大：那更像真的没有这类文件。
        assertFalse(shouldRetrySearch(attempt = 0, hasResult = false, hasKeyword = false, cancelled = false, delays = delays))
    }

    @Test
    fun `用户取消后不重试`() {
        assertFalse(shouldRetrySearch(attempt = 0, hasResult = false, hasKeyword = true, cancelled = true, delays = delays))
    }

    @Test
    fun `前三次退回都会重试，第四次停止`() {
        assertTrue(shouldRetrySearch(attempt = 0, hasResult = false, hasKeyword = true, cancelled = false, delays = delays))
        assertTrue(shouldRetrySearch(attempt = 1, hasResult = false, hasKeyword = true, cancelled = false, delays = delays))
        assertTrue(shouldRetrySearch(attempt = 2, hasResult = false, hasKeyword = true, cancelled = false, delays = delays))
        // 已经退避三次仍为空，接受「确实没有」这个结论，避免无限重试把界面卡死。
        assertFalse(shouldRetrySearch(attempt = 3, hasResult = false, hasKeyword = true, cancelled = false, delays = delays))
    }

    @Test
    fun `退避间隔递增，累计约 8 秒`() {
        assertEquals(1200L, delays[0])
        assertEquals(2500L, delays[1])
        assertEquals(4000L, delays[2])
        assertTrue(delays[1] > delays[0])
        assertTrue(delays[2] > delays[1])
        assertEquals(7700L, delays.sum())
    }
}
