package com.yaoahos.myfilebox.android.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 更新渠道契约：默认 Gitee、可切 GitHub，失败自动回退；
 * 两个渠道的接口与下载地址都必须在域名白名单内，伪装域名一律拒绝。
 */
class UpdateChannelTest {

    @Test
    fun `default channel is Gitee`() {
        assertEquals(UpdateChannel.GITEE, UpdateChannel.fromKey(null))
        assertEquals(UpdateChannel.GITEE, UpdateChannel.fromKey(""))
        assertEquals(UpdateChannel.GITEE, UpdateChannel.fromKey("unknown"))
        assertEquals(UpdateChannel.GITEE, UpdateChannel.fromKey("GITEE"))
    }

    @Test
    fun `fromKey matches case-insensitively`() {
        assertEquals(UpdateChannel.GITHUB, UpdateChannel.fromKey("GitHub"))
        assertEquals(UpdateChannel.GITHUB, UpdateChannel.fromKey("github"))
    }

    @Test
    fun `orderedFrom puts selected first and keeps both channels`() {
        for (channel in UpdateChannel.entries) {
            val order = UpdateChannel.orderedFrom(channel)
            assertEquals(2, order.size)
            assertEquals(channel, order.first())
            assertEquals(UpdateChannel.entries.toSet(), order.toSet())
        }
        assertEquals(
            listOf(UpdateChannel.GITEE, UpdateChannel.GITHUB),
            UpdateChannel.orderedFrom(UpdateChannel.GITEE)
        )
        assertEquals(
            listOf(UpdateChannel.GITHUB, UpdateChannel.GITEE),
            UpdateChannel.orderedFrom(UpdateChannel.GITHUB)
        )
    }

    @Test
    fun `channel endpoints are allowlisted`() {
        for (channel in UpdateChannel.entries) {
            assertTrue("${channel.label} latest API 必须在白名单内", GitHubUpdater.isAllowedDownloadUrl(channel.latestApi))
            assertTrue("${channel.label} releases API 必须在白名单内", GitHubUpdater.isAllowedDownloadUrl(channel.releasesApi))
            assertTrue(
                "${channel.label} 发布页必须走 https 且在官方域名内",
                GitHubUpdater.isAllowedDownloadUrl(channel.releasesPage)
            )
        }
    }

    @Test
    fun `gitee download hosts are allowlisted without spoofing`() {
        assertTrue(
            GitHubUpdater.isAllowedDownloadUrl(
                "https://gitee.com/yaoahos/MyFileBox/releases/download/v1.1.13/MyFileBox-1.1.13-release.apk"
            )
        )
        // 实测下载链路：gitee.com/attach_files 302 到 foruda.gitee.com/attach_file/...?token=...
        assertTrue(
            GitHubUpdater.isAllowedDownloadUrl(
                "https://foruda.gitee.com/attach_file/1798288325463674957/myfilebox-1.1.13-release.apk?token=abc&ts=1"
            )
        )
        assertTrue(GitHubUpdater.isAllowedDownloadUrl("https://api.gitee.com/foo"))
        assertFalse(GitHubUpdater.isAllowedDownloadUrl("http://gitee.com/yaoahos/MyFileBox"))
        assertFalse(GitHubUpdater.isAllowedDownloadUrl("https://evilgitee.com/x.apk"))
        assertFalse(GitHubUpdater.isAllowedDownloadUrl("https://gitee.com.evil.com/x.apk"))
        assertFalse(GitHubUpdater.isAllowedDownloadUrl("https://evil.com/?gitee.com"))
        assertFalse(GitHubUpdater.isAllowedDownloadUrl("https://foruda.gitee.com.evil.com/x.apk"))
        assertFalse(GitHubUpdater.isAllowedDownloadUrl("https://evil-foruda.gitee.com/x.apk"))
        // 非白名单的 Gitee 子域不因「是 gitee 子域」被盲目放行
        assertFalse(GitHubUpdater.isAllowedDownloadUrl("https://random.gitee.com/x.apk"))
    }

    @Test
    fun `gitee created_at with offset is parsed`() {
        // Gitee Release 接口用 created_at 且带 +08:00 偏移；GitHub 用 UTC 的 published_at。
        assertEquals("2026/12/27", GitHubUpdater.localDate("2026-12-27T18:14:30+08:00"))
        assertEquals("2026/12/27", GitHubUpdater.localDate("2026-12-27T10:14:30Z"))
    }
}
