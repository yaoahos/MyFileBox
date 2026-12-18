package com.yaoahos.myfilebox.android.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 云相册回填判定回归。
 *
 * 重点是用户 2026-12-18 反馈的「优化过的小分辨率图片识别不出」：
 * 相册回写的可能只有原图的缩小版，字节数差几十倍，不能再按 ±4KB 判定。
 */
class CloudRestoreSignatureTest {

    @Test
    fun `等比缩小的小图算作回填`() {
        assertTrue(
            CloudRestoreWatch.restoredCopyMatches(
                currentSize = 24_000L,
                originalSize = 3_500_000L,
                currentWidth = 1200,
                currentHeight = 900,
                originalWidth = 4000,
                originalHeight = 3000
            )
        )
    }

    @Test
    fun `EXIF 旋转后宽高互换也算回填`() {
        assertTrue(
            CloudRestoreWatch.restoredCopyMatches(
                currentSize = 18_000L,
                originalSize = 3_500_000L,
                currentWidth = 900,
                currentHeight = 1200,
                originalWidth = 4000,
                originalHeight = 3000
            )
        )
    }

    @Test
    fun `旧清单没有宽高时按同路径较小文件判定`() {
        assertTrue(
            CloudRestoreWatch.restoredCopyMatches(
                currentSize = 120_000L,
                originalSize = 8_000_000L,
                currentWidth = 0,
                currentHeight = 0,
                originalWidth = 0,
                originalHeight = 0
            )
        )
    }

    @Test
    fun `明显更大的新文件不算回填`() {
        assertFalse(
            CloudRestoreWatch.restoredCopyMatches(
                currentSize = 9_000_000L,
                originalSize = 8_000_000L,
                currentWidth = 0,
                currentHeight = 0,
                originalWidth = 0,
                originalHeight = 0
            )
        )
    }

    @Test
    fun `比例和尺寸都不同的照片不算回填`() {
        assertFalse(
            CloudRestoreWatch.restoredCopyMatches(
                currentSize = 2_000_000L,
                originalSize = 3_500_000L,
                currentWidth = 3000,
                currentHeight = 3000,
                originalWidth = 4000,
                originalHeight = 3000
            )
        )
    }
}
