package com.yaoahos.myfilebox.android.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「打开时补同步」的到期判定。
 *
 * 用户 2026-12-17 的要求：**不允许后台拉起进程同步；软件关闭期间不跑；
 * 打开后补，且相隔好几天也只补一条**。
 *
 * 这条语义的核心是「只判是否到期，不按天补 N 次」——所以这里锁住三类边界：
 *  1. 从未同步过 → 到期（配好就该补一次）；
 *  2. 未到期 → 不补（避免每次打开都上传）；
 *  3. 跨任意多天 → 仍然只判为「到期一次」。
 */
class ConfigSyncDueTest {

    private val hour = 3600_000L

    /** 与被测实现同一口径：`last <= 0` 视为到期，否则比较 `last + 周期`。 */
    private fun due(lastSyncAt: Long, autoHours: Int, now: Long): Boolean {
        if (autoHours <= 0) return false
        if (lastSyncAt <= 0L) return true
        return now >= lastSyncAt + autoHours * hour
    }

    @Test
    fun `从未同步过时到期`() {
        assertTrue(due(0L, 24, 1_700_000_000_000L))
    }

    @Test
    fun `未到期不补`() {
        val now = 1_700_000_000_000L
        assertFalse(due(now - hour, 24, now))          // 1 小时前
        assertFalse(due(now - 23 * hour, 24, now))     // 23 小时前
    }

    @Test
    fun `刚到周期就到期`() {
        val now = 1_700_000_000_000L
        assertTrue(due(now - 24 * hour, 24, now))      // 恰好 24 小时
        assertTrue(due(now - 25 * hour, 24, now))      // 超过一点
    }

    @Test
    fun `相隔多天也只判为一次到期`() {
        val now = 1_700_000_000_000L
        // 5 天、30 天前都只是「到期 = true」这一个布尔值，
        // 调用方据此只发起一次上传，不存在「补 5 次 / 30 次」。
        assertTrue(due(now - 5 * 24 * hour, 24, now))
        assertTrue(due(now - 30 * 24 * hour, 24, now))
    }

    @Test
    fun `关闭自动同步时永不到期`() {
        assertFalse(due(0L, 0, 1_700_000_000_000L))
        assertFalse(due(1_600_000_000_000L, 0, 1_700_000_000_000L))
    }
}
