package com.yaoahos.myfilebox.android.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 传输文件明细的显示名回归测试。
 *
 * 用户 2026-12-21 反馈：文件夹下载展开后，每个子项都显示
 * 「文件夹名/文件名」的完整相对路径，而卡片标题已经是那个文件夹，
 * 读起来像有两层同名文件夹。只去掉最外层父文件夹，保留更深的子目录层级。
 */
class TransferDetailDisplayTest {

    @Test
    fun `文件夹子项只去掉最外层父文件夹`() {
        assertEquals(
            "S01E08.mkv",
            childDisplayName("犬屋敷.Inuyashiki.2017.S01.1080p/S01E08.mkv")
        )
    }

    @Test
    fun `多级子目录保留除最外层以外的层级`() {
        // 下载 a 文件夹时：a/1.txt 显示 1.txt，a/b/1.txt 显示 b/1.txt。
        assertEquals("b/1.txt", childDisplayName("a/b/1.txt"))
        assertEquals("b/c/第三集.mp4", childDisplayName("a/b/c/第三集.mp4"))
    }

    @Test
    fun `单文件名与空文件名安全回退`() {
        assertEquals("movie.mp4", childDisplayName("movie.mp4"))
        assertEquals("", childDisplayName(""))
    }

    @Test
    fun `以斜杠结尾的相对路径去掉尾斜杠`() {
        assertEquals("空目录", childDisplayName("空目录/"))
    }
}
