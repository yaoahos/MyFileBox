package com.yaoahos.myfilebox.android.ui

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 「重新下载 / 重试上传」时按记录还原源条目，必须把文件大小补回来。
 *
 * 用户反馈的现象是：下载异常停止后恢复，进度条里「文件大小」和「已下载量」
 * 都变成 0。根因就在条目重建：记录里只存了路径，旧实现直接 `sizeBytes = 0`，
 * 于是进度分母为 0、卡片整行显示 0 B。
 *
 * 这些用例直接验证 [entryFromRecord] 的三级兜底顺序。大小解析是纯文件判断，
 * 不依赖 Android 运行时，可以在 JVM 里跑。
 */
class TransferEntrySizeTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun task(
        sources: List<String>,
        target: String = "",
        children: List<TransferChild> = emptyList(),
        totalBytes: Long = 0L,
        status: TransferStatus = TransferStatus.PAUSED,
        sourceCtx: String = FileContext.SYNO.name
    ): TransferTask = TransferTask(
        id = "rec", mode = TransferMode.DOWNLOAD, title = "文件", detail = "",
        total = sources.size, totalBytes = totalBytes, status = status,
        target = target, sources = sources, children = children, sourceCtx = sourceCtx
    )

    @Test
    fun `子项明细里有大小就用它——暂停中的目标只是半截文件，不能拿它当分母`() {
        // 暂停时长 1000 字节、目标只有 400 字节（半截）。分母必须是 1000。
        val partial = File(folder.root, "a.bin").apply { writeBytes(ByteArray(400)) }
        val t = task(
            sources = listOf("/remote/a.bin"),
            target = partial.absolutePath,
            children = listOf(
                TransferChild(
                    key = "a.bin", name = "a.bin", path = "/remote/a.bin",
                    sizeBytes = 1000L, status = TransferChildStatus.PAUSED,
                    target = partial.absolutePath
                )
            )
        )
        val entry = entryFromRecord(t, "/remote/a.bin")
        assertEquals(1000L, entry.sizeBytes)
    }

    @Test
    fun `没有子项时单文件记录用 totalBytes 兜底`() {
        val t = task(sources = listOf("/remote/b.bin"), totalBytes = 2_048L)
        val entry = entryFromRecord(t, "/remote/b.bin")
        assertEquals(2_048L, entry.sizeBytes)
    }

    @Test
    fun `上传记录源在本机时直接读源文件长度`() {
        val src = File(folder.root, "c.txt").apply { writeText("hello world") }
        val t = task(
            sources = listOf(src.absolutePath),
            status = TransferStatus.FAILED,
            sourceCtx = FileContext.LOCAL.name
        )
        val entry = entryFromRecord(t, src.absolutePath)
        assertEquals("hello world".length.toLong(), entry.sizeBytes)
    }

    @Test
    fun `已成功的单文件记录可以按目标文件长度还原`() {
        val done = File(folder.root, "d.bin").apply { writeBytes(ByteArray(64)) }
        val t = task(
            sources = listOf("/remote/d.bin"),
            target = done.absolutePath,
            status = TransferStatus.SUCCESS
        )
        val entry = entryFromRecord(t, "/remote/d.bin")
        assertEquals(64L, entry.sizeBytes)
    }

    @Test
    fun `路径里带中文与空格也能正确取名字`() {
        val entry = entryFromRecord(
            task(sources = listOf("/remote/报告 2024/年度 总结.pdf")),
            "/remote/报告 2024/年度 总结.pdf"
        )
        assertEquals("年度 总结.pdf", entry.name)
    }

    @Test
    fun `多文件且无任何线索时保持 0，不猜一个假的大小`() {
        val t = task(sources = listOf("/remote/x1", "/remote/x2"), totalBytes = 900L)
        val entry = entryFromRecord(t, "/remote/x1")
        // 多文件时 totalBytes 是总量，不能分摊给单个条目——宁可 0，也不能给出错误的大小。
        assertEquals(0L, entry.sizeBytes)
    }
}
