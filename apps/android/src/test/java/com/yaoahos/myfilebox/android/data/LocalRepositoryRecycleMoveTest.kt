package com.yaoahos.myfilebox.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 删除入回收站的「不留双份」契约：
 *
 * `renameTo` 失败后走复制回退时，只有源确实删掉才允许副本出现在可见回收站；
 * 源因权限/占用删不掉时，暂存副本必须清干净，否则会出现
 * 「报权限问题，回收站有、原位置也有」的孤儿条目。
 */
class LocalRepositoryRecycleMoveTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `rename失败且源删不掉时回收站不留副本`() {
        val root = tmp.newFolder("root")
        val trash = File(root, ".trash").apply { mkdirs() }
        val sourcePath = File(root, "photo.jpg").apply { writeText("DATA") }
        // 模拟 FUSE / 只读目录下 rename 与 delete 都被拒（真实权限在 JVM 单测里复现不了）
        val source = object : File(sourcePath.absolutePath) {
            override fun renameTo(dest: File): Boolean = false
            override fun delete(): Boolean = false
        }

        val ok = moveEntryIntoRecycle(
            dir = trash, source = source, id = "id1",
            originalPath = sourcePath.absolutePath, name = "photo.jpg",
            isDir = false, size = 4L, modifiedAt = 1_000L
        )

        assertFalse(ok)
        assertTrue(sourcePath.exists())
        assertEquals("DATA", sourcePath.readText())
        assertFalse(File(trash, "id1").exists())
        assertFalse(File(trash, "id1.meta").exists())
        assertFalse(File(File(root, ".trash-pending"), "id1").exists())
    }

    @Test
    fun `rename失败但源可删时仍完整移入回收站并写索引`() {
        val root = tmp.newFolder("root2")
        val trash = File(root, ".trash").apply { mkdirs() }
        val sourcePath = File(root, "note.txt").apply { writeText("CONTENT") }
        val source = object : File(sourcePath.absolutePath) {
            override fun renameTo(dest: File): Boolean = false
        }

        val ok = moveEntryIntoRecycle(
            dir = trash, source = source, id = "id2",
            originalPath = sourcePath.absolutePath, name = "note.txt",
            isDir = false, size = 7L, modifiedAt = 2_000L
        )

        assertTrue(ok)
        assertFalse(sourcePath.exists())
        assertEquals("CONTENT", File(trash, "id2").readText())
        assertTrue(File(trash, "id2.meta").exists())
        assertFalse(File(File(root, ".trash-pending"), "id2").exists())
    }

    @Test
    fun `目录回退搬运删源失败时回滚目标不产生双份`() {
        val root = tmp.newFolder("root3")
        val srcPath = File(root, "source.bin").apply { writeText("ABC") }
        val src = object : File(srcPath.absolutePath) {
            override fun renameTo(dest: File): Boolean = false
            override fun delete(): Boolean = false
        }
        val dest = File(root, "dest.bin")

        moveRecycleEntry(src, dest)

        assertTrue(srcPath.exists())
        assertFalse(dest.exists())
    }

    @Test
    fun `严格删除目录树时逐项确认`() {
        val dir = tmp.newFolder("tree")
        File(dir, "a.txt").writeText("A")
        File(dir, "sub").mkdirs()
        File(dir, "sub/b.txt").writeText("B")

        assertTrue(deleteTreeStrict(dir))
        assertFalse(dir.exists())
    }

    @Test
    fun `索引写入失败仍算移入成功且回收站可认领`() {
        val root = tmp.newFolder("root4")
        val trash = File(root, ".trash").apply { mkdirs() }
        val sourcePath = File(root, "pic.jpg").apply { writeText("IMG") }
        val source = object : File(sourcePath.absolutePath) {
            override fun renameTo(dest: File): Boolean = false
        }
        // 让 `.meta` 写不进去（同路径先占一个同名目录），模拟索引写入失败。
        File(trash, "id9.meta").mkdirs()

        val ok = moveEntryIntoRecycle(
            dir = trash, source = source, id = "id9",
            originalPath = sourcePath.absolutePath, name = "pic.jpg",
            isDir = false, size = 3L, modifiedAt = 3_000L
        )

        // 数据已在回收站，删除本身必须判成功；否则界面保留原条目却打不开。
        assertTrue(ok)
        assertFalse(sourcePath.exists())
        assertEquals("IMG", File(trash, "id9").readText())
        // 没有有效索引时回收站仍能列出这份数据（按孤儿数据认领），不会变成看不见的占用。
        val items = readRecycleRoot(trash)
        assertTrue(items.any { File(it.trashPath).name == "id9" })
    }
}
