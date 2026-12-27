package com.yaoahos.myfilebox.android.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 删除后「哪些本地条目应同步剔除」的判定契约。
 *
 * 删照片时路径精确命中；删文件夹时其下所有子文件也一并算「已不在」。
 * 判定漏了子文件，photos / recentFiles 等派生列表就会继续保留，点开时
 * 文件已不在原路径，会报出与事实不符的权限提示。
 */
class RemovedLocalPathTest {

    private val removed = setOf("/storage/emulated/0/DCIM/Camera/a.jpg")
    private val folders = listOf("/storage/emulated/0/DCIM/Camera")

    @Test
    fun `精确命中的文件算已删除`() {
        assertTrue(isRemovedLocalPath("/storage/emulated/0/DCIM/Camera/a.jpg", removed, folders))
    }

    @Test
    fun `被删文件夹自身与内部子项都算已删除`() {
        assertTrue(isRemovedLocalPath("/storage/emulated/0/DCIM/Camera", removed, folders))
        assertTrue(isRemovedLocalPath("/storage/emulated/0/DCIM/Camera/sub/b.jpg", removed, folders))
    }

    @Test
    fun `相似前缀的兄弟目录不算已删除`() {
        assertFalse(isRemovedLocalPath("/storage/emulated/0/DCIM/Camera2/a.jpg", removed, folders))
        assertFalse(isRemovedLocalPath("/storage/emulated/0/DCIM/Other/a.jpg", removed, folders))
    }

    @Test
    fun `空路径与非本地路径不算命中`() {
        assertFalse(isRemovedLocalPath("", removed, folders))
        assertFalse(isRemovedLocalPath("/photo/2026/a.jpg", removed, folders))
    }
}
