package com.yaoahos.myfilebox.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 还原同名文件夹时的合并语义（用户 2026-12-17：「回收站还原系统文件夹时会出现
 * 重复文件夹(1)，如 download」）。
 *
 * `Download` / `DCIM` 这类系统目录被删除后系统会立刻重建，回收站里的那份还原时
 * 目标路径已经有同名目录。旧逻辑用 `uniqueTargetFile` 搬到 `Download (1)`，用户
 * 看到的就是多出一个重复文件夹、原目录里却没有恢复内容。这里锁住「合并进原目录、
 * 冲突文件才改名、不覆盖已有内容、源目录搬完清掉」四条。
 */
class RecycleDirectoryMergeTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `同名目录合并而不产生 (1)`() {
        val parent = tmp.newFolder("root")
        val target = File(parent, "Download").apply { mkdirs() }
        File(target, "existing.txt").writeText("keep")
        val source = File(tmp.root, "Download-source").apply { mkdirs() }
        File(source, "new.txt").writeText("new")

        mergeDirectoryInto(source, target)

        assertFalse("源目录应已清掉：${source.absolutePath}", source.exists())
        assertFalse("不得产生 Download (1)", File(parent, "Download (1)").exists())
        assertEquals("keep", File(target, "existing.txt").readText())
        assertEquals("new", File(target, "new.txt").readText())
    }

    @Test
    fun `重名文件改名保留两份内容`() {
        val target = tmp.newFolder("Download")
        File(target, "a.txt").writeText("live")
        val source = tmp.newFolder("trash")
        File(source, "a.txt").writeText("from-trash")

        mergeDirectoryInto(source, target)

        assertEquals("live", File(target, "a.txt").readText())
        assertEquals("from-trash", File(target, "a (1).txt").readText())
        assertTrue(source.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `嵌套目录递归合并且清理空子目录`() {
        val target = File(tmp.newFolder("DCIM"), "Camera").apply { mkdirs() }
        File(target, "old.jpg").writeText("old")
        val source = tmp.newFolder("trash-camera")
        File(source, "old.jpg").writeText("backup")
        File(source, "new.jpg").writeText("new")
        val emptySub = File(source, "empty").apply { mkdirs() }
        // 目标里已有同名子目录，来源里也有：递归合并而不是整体改名
        val targetSub = File(target, "sub").apply { mkdirs() }
        File(targetSub, "a.txt").writeText("live")
        val sourceSub = File(source, "sub").apply { mkdirs() }
        File(sourceSub, "a.txt").writeText("backup")
        File(sourceSub, "b.txt").writeText("new")

        mergeDirectoryInto(source, target)

        assertEquals("old", File(target, "old.jpg").readText())
        assertEquals("backup", File(target, "old (1).jpg").readText())
        assertEquals("new", File(target, "new.jpg").readText())
        assertEquals("live", File(targetSub, "a.txt").readText())
        assertEquals("backup", File(targetSub, "a (1).txt").readText())
        assertEquals("new", File(targetSub, "b.txt").readText())
        assertFalse(emptySub.exists())
        assertFalse("子目录空壳也要清掉：${sourceSub.absolutePath}", sourceSub.exists())
        assertFalse(source.exists())
    }

    @Test
    fun `同名但类型冲突时不覆盖`() {
        val target = tmp.newFolder("Download")
        // 目标是文件、来源是目录（或反过来）：不能用目录去覆盖文件
        File(target, "conflict").writeText("file-content")
        val source = tmp.newFolder("trash")
        val dir = File(source, "conflict").apply { mkdirs() }
        File(dir, "inner.txt").writeText("inner")

        mergeDirectoryInto(source, target)

        assertEquals("file-content", File(target, "conflict").readText())
        assertTrue(File(target, "conflict (1)").isDirectory)
        assertEquals("inner", File(target, "conflict (1)/inner.txt").readText())
        assertFalse(source.exists())
    }
}
