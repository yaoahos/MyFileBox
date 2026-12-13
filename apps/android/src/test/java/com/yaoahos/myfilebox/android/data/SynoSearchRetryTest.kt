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

    // 直接引用生产常量：早先这里复制了一份字面量，改生产值时测试不会跟着变，
    // 等于没锁住任何东西。
    private val delays = SYNO_SEARCH_RETRY_DELAYS

    @Test
    fun `拿到结果就不再重试`() {
        assertFalse(shouldRetrySearch(attempt = 0, hasResult = true, cancelled = false, delays = delays))
    }

    @Test
    fun `纯后缀筛选失败同样要重试`() {
        // 这是曾经的缺陷：判据要求「有关键词」才重试，于是 `*.mp4` 这种纯后缀筛选
        // 一次都不重试，用户看到「选个后缀搜出 0 个，再搜一次又有了」。
        // 纯后缀走的是同一套 start/list，同样会被串行任务队列判空。
        assertTrue(shouldRetrySearch(attempt = 0, hasResult = false, cancelled = false, delays = delays))
    }

    @Test
    fun `用户取消后不重试`() {
        assertFalse(shouldRetrySearch(attempt = 0, hasResult = false, cancelled = true, delays = delays))
    }

    @Test
    fun `前三次退回都会重试，第四次停止`() {
        assertTrue(shouldRetrySearch(attempt = 0, hasResult = false, cancelled = false, delays = delays))
        assertTrue(shouldRetrySearch(attempt = 1, hasResult = false, cancelled = false, delays = delays))
        assertTrue(shouldRetrySearch(attempt = 2, hasResult = false, cancelled = false, delays = delays))
        // 已经退避三次仍为空，接受「确实没有」这个结论，避免无限重试把界面卡死。
        assertFalse(shouldRetrySearch(attempt = 3, hasResult = false, cancelled = false, delays = delays))
    }

    @Test
    fun `退避间隔递增，累计不超过 6 秒`() {
        assertEquals(3, delays.size)
        assertTrue(delays[1] > delays[0])
        assertTrue(delays[2] > delays[1])
        // 累计不超过 6 秒：纯后缀筛选也会走重试（以前不重试），
        // 等太久会让「确实没有结果」看起来像卡死。
        assertTrue(delays.sum() <= 6000L)
    }
}
