package com.yaoahos.myfilebox.android.data

import com.yaoahos.myfilebox.core.RecycleItem
import org.junit.Assert.assertEquals
import org.junit.Test

/** 「已被系统相册恢复」弹窗里的份数：回收站清空后必须从 2 变成 1。 */
class CloudRestoreCopyCountTest {

    private fun trash(
        originalPath: String,
        folder: Boolean = false,
        trashPath: String = "/trash/${originalPath.hashCode()}"
    ) = RecycleItem(
        id = trashPath,
        name = originalPath.substringAfterLast('/'),
        originalPath = originalPath,
        trashPath = trashPath,
        deletedAt = 0L,
        sizeBytes = 0L,
        isFolder = folder
    )

    @Test
    fun `recycle still has the deleted copy counts two`() {
        val path = "/storage/emulated/0/DCIM/Camera/a.jpg"
        val recycle = listOf(trash(path))
        assertEquals(2, CloudRestoreMarks.copyCountAfterRestore(path, recycle))
    }

    @Test
    fun `recycle emptied counts one`() {
        val path = "/storage/emulated/0/DCIM/Camera/a.jpg"
        assertEquals(1, CloudRestoreMarks.copyCountAfterRestore(path, emptyList()))
    }

    @Test
    fun `other paths in recycle do not affect the count`() {
        val path = "/storage/emulated/0/DCIM/Camera/a.jpg"
        val recycle = listOf(
            trash("/storage/emulated/0/DCIM/Camera/b.jpg"),
            trash("/storage/emulated/0/Download/a.jpg"),
            trash(path, folder = true)
        )
        assertEquals(1, CloudRestoreMarks.copyCountAfterRestore(path, recycle))
    }

    @Test
    fun `trailing slash differences still match`() {
        val recycle = listOf(trash("/storage/emulated/0/DCIM/Camera/a.jpg/"))
        assertEquals(
            2,
            CloudRestoreMarks.copyCountAfterRestore("/storage/emulated/0/DCIM/Camera/a.jpg", recycle)
        )
    }

    @Test
    fun `multiple deleted copies are all counted`() {
        val path = "/storage/emulated/0/DCIM/Camera/a.jpg"
        val recycle = listOf(trash(path, trashPath = "/trash/1"), trash(path, trashPath = "/trash/2"))
        assertEquals(3, CloudRestoreMarks.copyCountAfterRestore(path, recycle))
    }
}
