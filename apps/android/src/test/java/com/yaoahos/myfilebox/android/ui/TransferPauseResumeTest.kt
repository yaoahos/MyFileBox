package com.yaoahos.myfilebox.android.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 文件夹整体暂停 / 单项恢复的回归测试（用户 2026-12-21 反馈）。
 *
 * 两个症状：
 * 1. 恢复一个明细却把所有暂停项一起恢复——根因是整体暂停没把等待中/排队中的子项标记为 PAUSED，
 *    恢复时 prePausedKeys 读不到它们，全部重建入队。
 * 2. 把所有明细都暂停后文件夹又变「已完成」——根因是恢复完成回调只看 ok，没有暂停子项兜底。
 */
class TransferPauseResumeTest {

    private fun child(key: String, status: TransferChildStatus) = TransferChild(
        key = key, name = key, path = "/src/$key", status = status
    )

    @Test
    fun `整体暂停把等待和下载中的子项标记为已暂停，已完成和失败的不动`() {
        val children = listOf(
            child("a", TransferChildStatus.QUEUED),
            child("b", TransferChildStatus.RUNNING),
            child("c", TransferChildStatus.SUCCESS),
            child("d", TransferChildStatus.FAILED)
        )
        val marked = childrenPausedOnGlobalPause(children)
        assertEquals(TransferChildStatus.PAUSED, marked[0].status)
        assertEquals(TransferChildStatus.PAUSED, marked[1].status)
        assertEquals(TransferChildStatus.SUCCESS, marked[2].status)
        assertEquals(TransferChildStatus.FAILED, marked[3].status)
    }

    @Test
    fun `恢复完成回调有暂停子项时判暂停，不能判成功`() {
        val children = listOf(
            child("a", TransferChildStatus.SUCCESS),
            child("b", TransferChildStatus.PAUSED)
        )
        // ok=true 且有暂停子项——仍必须是 PAUSED
        assertEquals(
            TransferStatus.PAUSED,
            resumeFinalStatus(cancelled = false, currentStatus = TransferStatus.RUNNING, children = children, ok = true)
        )
    }

    @Test
    fun `恢复完成回调任务已是暂停态时判暂停`() {
        assertEquals(
            TransferStatus.PAUSED,
            resumeFinalStatus(
                cancelled = false, currentStatus = TransferStatus.PAUSED,
                children = listOf(child("a", TransferChildStatus.SUCCESS)), ok = true
            )
        )
    }

    @Test
    fun `恢复完成回调无暂停子项且成功时判成功`() {
        val children = listOf(
            child("a", TransferChildStatus.SUCCESS),
            child("b", TransferChildStatus.SUCCESS)
        )
        assertEquals(
            TransferStatus.SUCCESS,
            resumeFinalStatus(cancelled = false, currentStatus = TransferStatus.RUNNING, children = children, ok = true)
        )
    }

    @Test
    fun `恢复完成回调有失败时判失败`() {
        assertEquals(
            TransferStatus.FAILED,
            resumeFinalStatus(
                cancelled = false, currentStatus = TransferStatus.RUNNING,
                children = listOf(child("a", TransferChildStatus.FAILED)), ok = false
            )
        )
    }

    @Test
    fun `恢复完成回调有排队未处理的子项时判暂停，不能判成功`() {
        // 单项恢复后某个明细卡在 QUEUED（无控制器消费）时，任务绝不能被误判成
        // SUCCESS——否则 UI 不再给恢复按钮，剩余明细再也下不了（用户 2026-12-21）。
        assertEquals(
            TransferStatus.PAUSED,
            resumeFinalStatus(
                cancelled = false, currentStatus = TransferStatus.RUNNING,
                children = listOf(
                    child("a", TransferChildStatus.SUCCESS),
                    child("b", TransferChildStatus.QUEUED)
                ), ok = true
            )
        )
    }

    @Test
    fun `单项恢复只重置目标子项，其余暂停状态原样保留`() {
        val children = listOf(
            child("a", TransferChildStatus.PAUSED).copy(completedBytes = 120L, error = "已暂停"),
            child("b", TransferChildStatus.PAUSED).copy(completedBytes = 340L, error = "已暂停"),
            child("c", TransferChildStatus.SUCCESS).copy(completedBytes = 500L)
        )
        val resumed = childrenAfterSingleChildResume(children, "b")
        assertEquals(TransferChildStatus.PAUSED, resumed[0].status)
        assertEquals(120L, resumed[0].completedBytes)
        assertEquals(TransferChildStatus.QUEUED, resumed[1].status)
        assertEquals(0L, resumed[1].completedBytes)
        assertEquals(null, resumed[1].error)
        assertEquals(TransferChildStatus.SUCCESS, resumed[2].status)
        assertEquals(500L, resumed[2].completedBytes)
    }

    @Test
    fun `单项恢复不能清空原任务子项表`() {
        val known = setOf("a", "b", "c")
        // 普通「只剩一个文件」的任务：旧明细确已不适用，允许撤掉。
        assertEquals(true, shouldClearTransferChildren("t1", known, null))
        // 单项恢复：只下一个文件，其余暂停明细必须保留，否则界面明细消失、
        // 用户只能改点整批恢复（表现就是「恢复一个结果全都下载」）。
        assertEquals(false, shouldClearTransferChildren("t1", known, "b"))
        // 没有任务 id 时不写状态，自然也不清表。
        assertEquals(false, shouldClearTransferChildren("", known, null))
    }

    @Test
    fun `单项恢复的完成字节是绝对赋值，每帧累加不会膨胀成TB`() {
        // 基准 = 其它 4 个已完成文件共 2.6GB，本文件 700MB。
        val baseline = 2_600_000_000L
        val size = 700_000_000L
        // 进度回调每来一次都是「baseline + 当前累计」的独立计算，而不是在上一次结果上叠加。
        // 模拟 4 帧：100MB / 300MB / 500MB / 700MB，最终必须停在 3.3GB，不是累加的十几 GB。
        val frames = listOf(100_000_000L, 300_000_000L, 500_000_000L, size)
        val last = frames.fold(0L) { _, done -> singleChildCompletedBytes(baseline, done) }
        assertEquals(baseline + size, last)
        // 完成回调兜底也必须是同一个绝对基准，不能再加一次文件大小。
        assertEquals(baseline + size, singleChildCompletedBytes(baseline, size))
    }

    @Test
    fun `任务暂停后迟到的回写不得把明细改回传输中或等待中`() {
        // 任务整体暂停：worker 在途的 RUNNING / QUEUED 回写都要落成 PAUSED。
        assertEquals(
            TransferChildStatus.PAUSED,
            childStatusAfterReport(TransferStatus.PAUSED, TransferChildStatus.RUNNING, TransferChildStatus.PAUSED)
        )
        assertEquals(
            TransferChildStatus.PAUSED,
            childStatusAfterReport(TransferStatus.PAUSED, TransferChildStatus.QUEUED, TransferChildStatus.PAUSED)
        )
        // 失败 / 成功 / 显式的 PAUSED 回写仍按原值落地，不能被吞掉。
        assertEquals(
            TransferChildStatus.FAILED,
            childStatusAfterReport(TransferStatus.PAUSED, TransferChildStatus.FAILED, TransferChildStatus.PAUSED)
        )
        assertEquals(
            TransferChildStatus.SUCCESS,
            childStatusAfterReport(TransferStatus.PAUSED, TransferChildStatus.SUCCESS, TransferChildStatus.PAUSED)
        )
    }

    @Test
    fun `任务运行中时子项回写不受暂停守卫影响`() {
        // 恢复单项时任务先置 RUNNING，此时 RUNNING / QUEUED 回写必须正常落地。
        assertEquals(
            TransferChildStatus.RUNNING,
            childStatusAfterReport(TransferStatus.RUNNING, TransferChildStatus.RUNNING, TransferChildStatus.QUEUED)
        )
        assertEquals(
            TransferChildStatus.QUEUED,
            childStatusAfterReport(TransferStatus.RUNNING, TransferChildStatus.QUEUED, TransferChildStatus.PAUSED)
        )
    }

    @Test
    fun `界面读取侧也把暂停任务里的等待和传输中明细压成已暂停`() {
        // 用户 2026-12-21：卡片显示「已暂停」但明细还留着「等待中」。
        // 除写入侧守卫外，读取侧（TransferChildRow）复用同一纯函数再兜一层，
        // 避免状态落库与界面重组的时序窗口闪出等待中。
        assertEquals(
            TransferChildStatus.PAUSED,
            childStatusAfterReport(TransferStatus.PAUSED, TransferChildStatus.QUEUED, TransferChildStatus.QUEUED)
        )
        assertEquals(
            TransferChildStatus.PAUSED,
            childStatusAfterReport(TransferStatus.PAUSED, TransferChildStatus.RUNNING, TransferChildStatus.RUNNING)
        )
        // 终态明细不参与：完成 / 失败仍按原样显示。
        assertEquals(
            TransferChildStatus.SUCCESS,
            childStatusAfterReport(TransferStatus.PAUSED, TransferChildStatus.SUCCESS, TransferChildStatus.SUCCESS)
        )
    }
}
