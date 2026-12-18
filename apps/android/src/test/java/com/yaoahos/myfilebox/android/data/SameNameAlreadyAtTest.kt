package com.yaoahos.myfilebox.android.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 还原判据：原位置已有同名文件时收敛，不再搬第二份。
 *
 * 用户 2026-12-17 报的「视频和图片还原都会产生重复文件」就是这个判据没生效：
 * 旧实现比「文件名 + 大小」，视频被相册转码后体积变化大 → 判成「不是同一份」
 * → 照常搬出 `xxx (1).mp4`。批量还原更是直接漏了这一步。
 */
class SameNameAlreadyAtTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `原路径有同名文件时判定为已在原位置`() {
        val folder = tmp.newFolder("pics")
        val live = folder.resolve("detail--1.jpg")
        live.writeText("content")

        assertTrue(sameNameAlreadyAt(live.absolutePath, "detail--1.jpg"))
        // 视频同理：判据不区分媒体类型，这是「图片消标记、视频不消」的修法。
        val video = folder.resolve("VID_1.mp4")
        video.writeText("content")
        assertTrue(sameNameAlreadyAt(video.absolutePath, "VID_1.mp4"))
    }

    @Test
    fun `原路径不存在或名字不同时不收敛`() {
        val folder = tmp.newFolder("pics2")
        // 不存在
        assertFalse(sameNameAlreadyAt(folder.resolve("missing.jpg").absolutePath, "missing.jpg"))
        // 存在但名字不同（说明是另一个文件，应照常搬出并改名）
        val other = folder.resolve("other.jpg")
        other.writeText("x")
        assertFalse(sameNameAlreadyAt(other.absolutePath, "detail--1.jpg"))
        // 目录不是文件
        assertFalse(sameNameAlreadyAt(tmp.newFolder("adir").absolutePath, "adir"))
        // 空参数
        assertFalse(sameNameAlreadyAt("", "a.jpg"))
        assertFalse(sameNameAlreadyAt("/tmp/a.jpg", ""))
    }
}
