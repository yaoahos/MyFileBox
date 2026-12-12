package com.yaoahos.myfilebox.android.ui

import kotlinx.coroutines.delay

/**
 * 全局文件传输闸门：同一时刻最多允许 [limit] 个文件在真正读写网络 / 磁盘。
 *
 * 为什么需要它（旧实现的两个毛病）：
 *
 * 1. **多选下载完全串行**。多选 N 项会被拆成 N 条记录，调用方
 *    `created.forEach { ... join() }` 一条条等，设置里的「N 个文件同时下载」
 *    对最常见的「选中多个文件下载」一次都没生效过。并发只发生在「一条记录内部
 *    的多文件」这一种情况（文件夹下载），而那条路径的 worker 数量是独立算的，
 *    于是用户体验就是「调了也没用」。
 * 2. **文件夹 × 多选会失控**。如果简单地把多条记录并发起来，每条记录内部又有
 *    `limit` 个 worker，实际并发就是「任务数 × 并发数」，弱网和中继直接被打爆。
 *
 * 所以并发名额收在一处、按**单个文件**领取：多选的任务可以同时起跑，
 * 文件夹内部也可以同时排 worker，但真正持证的始终只有 [limit] 个。
 *
 * 用轮询而不是信号量队列：等待方随时可能被协程取消（暂停 / 关页面），
 * 队列里留下的僵尸 waiter 会让名额永久泄漏；轮询只依赖 `delay`，
 * 取消即退出，不需要额外的清理逻辑。25ms 的粒度对分钟级的传输没有可感影响。
 *
 * @param initial 初始并发数，与 `prefs.downloadConcurrency` 同一口径。
 */
internal class TransferGate(initial: Int = 3) {
    @Volatile
    private var limit: Int = initial.coerceIn(1, MAX_CONCURRENCY)
    private val inUse = java.util.concurrent.atomic.AtomicInteger(0)

    /** 设置变更立即生效：已经在跑的不动，新领名额的按新上限排队。 */
    fun setLimit(value: Int) {
        limit = value.coerceIn(1, MAX_CONCURRENCY)
    }

    /** 当前持证数，供测试与诊断使用。 */
    val active: Int get() = inUse.get()

    /**
     * 领取一个名额执行 [block]，结束后一定归还。
     *
     * 只包住真正的文件读写，不要包住「整条任务」：任务里还会派生子 worker（文件夹下载），
     * 父任务持证再等子任务持证，在 [limit] = 1 时就是死锁。
     */
    suspend fun <T> withPermit(block: suspend () -> T): T {
        while (true) {
            val cur = inUse.get()
            if (cur < limit && inUse.compareAndSet(cur, cur + 1)) break
            delay(POLL_MS)
        }
        return try {
            block()
        } finally {
            inUse.decrementAndGet()
        }
    }

    private companion object {
        const val POLL_MS = 25L
        /** 设置界面上限是 6；这里留一点余量，避免非法值把闸门彻底关死。 */
        const val MAX_CONCURRENCY = 8
    }
}
