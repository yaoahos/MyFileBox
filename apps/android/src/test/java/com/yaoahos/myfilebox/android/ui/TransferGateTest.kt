package com.yaoahos.myfilebox.android.ui

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * 传输并发闸门的回归测试。
 *
 * 这里锁定的是「设置里的并发数真的限制了同时写文件的个数」这一条——
 * 它正是用户反馈「并发下载数量的设置好像没生效」时缺失的保证。
 * 旧实现把并发只做在「一条文件夹任务内部」，多选拆出的多条任务串行跑，
 * 所以这个测试在旧代码上没有对应的可测对象；现在有独立闸门就可以直接验证。
 */
class TransferGateTest {

    @Test
    fun `并发数 1 时同时只有一个持证者`() = runBlocking {
        val gate = TransferGate(1)
        val live = AtomicInteger(0)
        val peak = AtomicInteger(0)
        (0 until 6).map {
            async {
                gate.withPermit {
                    val now = live.incrementAndGet()
                    if (now > peak.get()) peak.set(now)
                    delay(20)
                    live.decrementAndGet()
                }
            }
        }.awaitAll()
        assertEquals("同时持证最多 1 个", 1, peak.get())
        assertEquals("全部结束后名额归还", 0, gate.active)
    }

    @Test
    fun `并发数 3 时最多同时 3 个持证者，且总耗时不退化为串行`() = runBlocking {
        val gate = TransferGate(3)
        val live = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val started = AtomicLong(System.currentTimeMillis())
        (0 until 9).map {
            async {
                gate.withPermit {
                    val now = live.incrementAndGet()
                    if (now > peak.get()) peak.set(now)
                    delay(30)
                    live.decrementAndGet()
                }
            }
        }.awaitAll()
        val spent = System.currentTimeMillis() - started.get()
        assertTrue("并发上限不超过 3", peak.get() <= 3)
        assertEquals("名额用满", 3, peak.get())
        // **不用墙钟判断「是否串行」。**
        //
        // 早先这里写 `spent < 200`：串行要 270ms、三路并发约 90ms，取 200 当上界。
        // 但 CI / 并行编译时机器满载，实测到过 250ms，于是正确实现也会红。
        // 「并发到底有没有发生」已经由上面的 peak 断言精确证明（峰值必须正好是 3）；
        // 墙钟还受线程调度与 GC 影响，留着只会制造假失败。
        // 这里只保留一个极宽的兜底：真退化成串行会是 9×30=270ms 量级，
        // 而 800ms 已经远在任何正常调度的抖动之外。
        assertTrue("耗时异常（实际 ${spent}ms，串行约 270ms）", spent < 800)
    }

    @Test
    fun `调小并发数后已在跑的收尾，新请求按新上限排队`() = runBlocking {
        val gate = TransferGate(4)
        val live = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val jobs = (0 until 2).map {
            async {
                gate.withPermit {
                    val now = live.incrementAndGet()
                    if (now > peak.get()) peak.set(now)
                    delay(120)
                    live.decrementAndGet()
                }
            }
        }
        delay(30)
        gate.setLimit(1)
        val late = async {
            gate.withPermit {
                val now = live.incrementAndGet()
                if (now > peak.get()) peak.set(now)
                delay(20)
                live.decrementAndGet()
            }
        }
        (jobs + late).awaitAll()
        assertEquals("调小后不再叠加", 2, peak.get())
        assertEquals(0, gate.active)
    }

    @Test
    fun `非法并发数被夹到合法范围，不会把闸门关死`() = runBlocking {
        val gate = TransferGate(0)
        // 0 夹到 1：仍然能拿到名额，不会永久阻塞。
        var ran = false
        gate.withPermit { ran = true }
        assertTrue(ran)
        assertTrue(gate.active == 0)
    }
}
