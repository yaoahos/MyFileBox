package com.yaoahos.myfilebox.android.data

import com.yaoahos.myfilebox.core.displayLeaf

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.yaoahos.myfilebox.core.FileEntry
import com.yaoahos.myfilebox.core.FileKinds
import com.yaoahos.myfilebox.core.FileKind
import com.yaoahos.myfilebox.core.FolderCard
import com.yaoahos.myfilebox.core.RecycleItem
import com.yaoahos.myfilebox.core.compareNatural
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.charset.Charset
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * 解压时遇到同名文件的处理方式。
 *
 * 早期是直接 `outputStream()` 盖掉：包里的 `报告.docx` 会无声替换掉目标目录里的同名
 * 文件，用户既没被告知也没有机会换一种做法。现在由界面先问一次再按选择执行。
 */
enum class ExtractConflict {
    /** 用压缩包里的版本覆盖已有文件。 */
    OVERWRITE,

    /** 保留已有文件，跳过这一条。 */
    SKIP,

    /** 两份都留：`报告.docx` → `报告 (1).docx`。 */
    KEEP_BOTH
}

/**
 * 加密压缩包需要密码：解压层抛出后由界面弹密码框重试。
 *
 * 不复用底层的 PasswordRequiredException：那个类型在不同压缩格式里含义不一，
 * 界面只需要知道「问一次密码再重试」，而且密码错误时也要走同一个弹窗。
 */
class ArchivePasswordRequired(message: String = "该压缩包已加密，请输入密码") :
    IllegalStateException(message)

data class LocalSnapshot(
    val files: List<FileEntry>,
    val photos: List<FileEntry>,
    val folders: List<FolderCard>,
    val counts: Map<FileKind, Int>,
    val usedGb: Double,
    val freeGb: Double,
    val totalGb: Double,
    val hasAccess: Boolean,
    val rootPath: String
)

/**
 * 一次实时搜索的结果。
 *
 * [scannedEntries] / [truncated] / [roots] 都要回给界面：用户看到「0 个结果」时，
 * 最需要知道的是「到底扫了哪里、扫了多少、是不是被上限截断了」，
 * 否则只会以为搜索坏了。
 */
data class LocalSearchResult(
    val items: List<FileEntry>,
    val scannedDirs: Int,
    val scannedEntries: Int,
    val truncated: Boolean,
    val roots: List<String>
)

/**
 * Real local storage access. On Android 11+ this needs MANAGE_EXTERNAL_STORAGE;
 * until it is granted we fall back to the app-specific external directory so
 * the UI still shows real files from the app's own storage.
 */
/**
 * 回收站目录名：`Android/media/<包名>/.trash`（Android 10 及以下是 `存储根/.trash`）。
 *
 * 已经在包名目录里，不再带应用名；以点开头才会被当作隐藏目录：自家遍历不显示、不扫进
 * 「最近」，系统媒体库也不会索引。
 */
private const val RECYCLE_DIR_NAME = ".trash"

/** 改名前用的目录名，只在迁移老数据时读取。 */
private const val LEGACY_RECYCLE_DIR_NAME = ".myfilebox_recycle"

/**
 * 存储根那份回收站（`/sdcard/.myfilebox_recycle`）是正式包写的，迁移只允许它来做。
 *
 * 调试包只是共用过同一个路径，不能去搬——否则会把正式版的回收站内容藏进自己的私有目录，
 * 正式版看起来就像「回收站被清空了」。
 */
private const val LEGACY_RECYCLE_OWNER = "com.yaoahos.myfilebox"

/** 条目索引的后缀：数据文件叫 `<id>`，旁边一份 `<id>.meta`。 */
private const val RECYCLE_META_SUFFIX = ".meta"

/** 防媒体库扫描的标记文件，`emptyRecycle` 等清理路径必须跳过它。 */
private const val NO_MEDIA = ".nomedia"

/**
 * 还原文件夹时最多通知媒体库重新扫描多少个文件。
 *
 * `MediaScannerConnection.scanFile` 一次收一个数组，但它会在服务侧逐个排队扫描；
 * 一个上千文件的大目录还原后一次性塞进去，会把媒体扫描服务排满、拖慢后续相册操作。
 * 2000 已覆盖绝大多数相片目录，更多的部分交给系统自己的例行扫描兜底。
 */
private const val MAX_RESCAN_FILES = 2000

/**
 * 旧版回收站文件名：`<13 位毫秒>_<批次下标>_<原名>`。
 *
 * 只在 meta 丢失时用来把原名和删除时间捞回来。新条目已经换成随机名，不会再走这里。
 */
private val LEGACY_RECYCLE_NAME = Regex("^(\\d{13})_(\\d+)_(.+)")

class LocalRepository(private val context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("myfilebox_prefs", Context.MODE_PRIVATE)

    fun hasAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(app, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun root(): File {
        return if (hasAccess()) {
            Environment.getExternalStorageDirectory()
        } else {
            app.getExternalFilesDir(null) ?: app.filesDir
        }
    }

    fun downloadsDir(): File {
        val public = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        return if (hasAccess() && (public.exists() || public.mkdirs())) public else File(root(), "Download").apply { mkdirs() }
    }

    fun currentDownloadFolder(): String {
        val stored = prefs.getString("real_download_folder", null)
        if (!stored.isNullOrBlank() && File(stored).exists()) return stored
        return downloadsDir().absolutePath
    }

    fun setDownloadFolder(path: String) {
        prefs.edit().putString("real_download_folder", path).apply()
    }

    private fun storage(): Triple<Double, Double, Double> {
        return runCatching {
            val stat = StatFs(root().absolutePath)
            val total = stat.blockCountLong * stat.blockSizeLong
            val free = stat.availableBlocksLong * stat.blockSizeLong
            val used = (total - free).coerceAtLeast(0)
            Triple(used / GB, free / GB, total / GB)
        }.getOrElse { Triple(0.0, 0.0, 0.0) }
    }

    /**
     * 只读取根目录一层的快照。
     *
     * 全盘遍历（[snapshot]）在文件多的机器上要几秒，冷启动这段时间首页是空白的，
     * 用户会以为「没读到文件，得手动下拉刷新」。先用这一层数据把首页铺满，
     * 深扫描完成后再整体替换。
     */
    fun quickSnapshot(showHidden: Boolean = false): LocalSnapshot {
        val root = root()
        val entries = list(root.absolutePath, showHidden).filterNot { it.isFolder }
        val (used, free, total) = storage()
        return LocalSnapshot(
            files = entries,
            photos = emptyList(),
            folders = folderCards(root, showHidden),
            counts = emptyMap(),
            usedGb = used,
            freeGb = free,
            totalGb = total,
            hasAccess = hasAccess(),
            rootPath = root.absolutePath
        )
    }

    /**
     * 全盘快照。
     *
     * @param showHidden 是否收录 `.` 开头的隐藏项。默认 false：隐藏目录里绝大多数是
     *   应用内部产物（`.thumbnails`、`.trash`、`.nomedia` 之类），用户默认不想在分类和
     *   「最近」里看到它们。打开开关后遍历层会照常收录，这是「显示隐藏文件」唯一的
     *   数据入口——不是在展示层补一层过滤，避免出现「列表有、搜索没有」的不一致。
     */
    fun snapshot(showHidden: Boolean = false): LocalSnapshot {
        val root = root()
        val files = java.util.concurrent.ConcurrentHashMap<String, FileEntry>()
        // 两阶段并行扫描：
        // 阶段一单线程只走目录骨架（readdir 很便宜），收集每个目录的子项清单；
        // 阶段二把每个目录的「子项 → FileEntry」（stat 为主要开销）扔进固定线程池并行处理。
        // 相比「每个一级目录一个线程」，大子树不再独占线程，也避免一级目录很多时的线程风暴。
        val batches = mutableListOf<List<File>>()
        collectBatches(root, 0, batches, showHidden)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
        try {
            for (batch in batches) {
                pool.execute {
                    for (child in batch) {
                        if (child.length() >= 0) files[child.absolutePath] = child.toEntry()
                    }
                }
            }
        } finally {
            pool.shutdown()
            runCatching { pool.awaitTermination(30, java.util.concurrent.TimeUnit.SECONDS) }
        }
        val all = files.values.toList()
        val photos = all.filter { it.kind == FileKind.IMAGE }.sortedByDescending { it.modified }
        // 单次分组统计：原来对同一列表按 17 个 kind 各 count 一遍（O(17×N)）。
        val grouped = all.groupingBy { it.kind }.eachCount()
        val counts = FileKind.entries.associateWith { grouped[it] ?: 0 }
        val folders = folderCards(root, showHidden)
        val (used, free, total) = storage()
        return LocalSnapshot(
            files = all,
            photos = photos,
            folders = folders,
            counts = counts,
            usedGb = used,
            freeGb = free,
            totalGb = total,
            hasAccess = hasAccess(),
            rootPath = root.absolutePath
        )
    }

    /** 阶段一：递归收集目录骨架与各目录的文件清单（只 readdir，不做 stat 聚合）。 */
    private fun collectBatches(
        dir: File,
        depth: Int,
        into: MutableList<List<File>>,
        showHidden: Boolean
    ) {
        if (depth > MAX_SCAN_DEPTH) return
        val children = runCatching { dir.listFiles() }.getOrNull() ?: return
        val filesHere = mutableListOf<File>()
        for (child in children) {
            if (!showHidden && child.name.startsWith(".")) continue
            if (child.isDirectory) {
                if (skippedDir(child)) continue
                collectBatches(child, depth + 1, into, showHidden)
            } else if (child.isFile) {
                filesHere += child
            }
        }
        if (filesHere.isNotEmpty()) into += filesHere
    }

    /**
     * 扫描时不进入的目录。
     *
     * 隐藏目录已在外层按 `.` 前缀跳过；这里只补两类：
     * ① Android/data 与 Android/obb 既大又受系统限制，用户也看不到，扫了纯浪费；
     * ② 系统残留目录。
     *
     * **备份目录不再在这里跳过**：早先按目录名（backup / 备份 / xxx 备份）整棵跳过，
     * 副作用是「最近」确实干净了，但搜索和文件分类也一起搜不到 Documents/Backup
     * 里的文件——用户在那儿放了自己的文档，却怎么都找不到。现在遍历层照常收录，
     * 「最近」的排除交给 [RecentPolicy.isBackupPath] 在展示层做，两边各管一件事。
     */
    private fun skippedDir(child: File): Boolean {
        val name = child.name
        if (name == "LOST.DIR" || name == "\$RECYCLE.BIN") return true
        val path = child.absolutePath
        return path.endsWith("/Android/data") || path.endsWith("/Android/obb")
    }

    private fun walk(dir: File, depth: Int, into: MutableMap<String, FileEntry>) {
        // Index the whole shared storage rather than a shallow sample. Hidden
        // folders (including our own recycle bin) are intentionally skipped.
        if (depth > MAX_SCAN_DEPTH) return
        val children = runCatching { dir.listFiles() }.getOrNull() ?: return
        for (child in children) {
            if (child.name.startsWith(".")) continue
            if (child.isDirectory) {
                if (skippedDir(child)) continue
                walk(child, depth + 1, into)
            } else if (child.isFile && child.length() >= 0) {
                into[child.absolutePath] = child.toEntry()
            }
        }
    }

    fun list(path: String, showHidden: Boolean = false): List<FileEntry> {
        val dir = File(path)
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        return runCatching { dir.listFiles() }.getOrNull()
            ?.filter { showHidden || !it.name.startsWith(".") }
            ?.map { it.toEntry() }
            ?.sortedWith(compareBy<FileEntry> { !it.isFolder }.thenByDescending { it.modified })
            .orEmpty()
    }

    /**
     * 按条件**实时遍历**本地存储找文件 / 文件夹（搜索专用，边遍历边匹配）。
     *
     * 为什么不用启动时那份全盘快照：
     *
     * - 快照有 `MAX_SCAN_DEPTH = 6` 的深度上限，第 7 层以后的文件永远搜不到，
     *   用户看到的就是「明明有这个文件，搜索却找不到」；
     * - 快照是页面加载时拍的，之后新增 / 改名 / 删除都要等下次全盘扫描才反映，
     *   搜索结果是旧数据；
     * - 快照只收录「文件」，不收录深层文件夹，所以在深层目录里搜文件夹也搜不到。
     *
     * 这里是「搜索时才跑一次」的按需遍历：命中条件立即收集，与关键字无关的
     * 子树仍然要进去（父目录名不匹配不代表子文件不匹配），但可以先按目录名
     * 提前收集命中的文件夹。遍历本身只 readdir + 一次 stat，比全量快照轻。
     *
     * @param roots 从哪些目录开扫（用户选了某个位置就只扫那一支，避免整盘遍历）
     * @param maxDepth 深度上限，0 表示不限（用 [Int.MAX_VALUE] 传）
     * @param limit 命中条数上限，防止极宽的条件把内存撑爆
     * @param matchName 名称关键字，空表示不限（**只看文件名，不看路径**）
     * @param matchExt 后缀集合（已小写、不带点），空表示不限；文件夹不参与后缀判定
     * @param wantFolders 是否把命中的文件夹也算作结果
     */
    fun searchFiles(
        roots: List<String>,
        nameQuery: String,
        extTokens: Set<String>,
        wantFolders: Boolean,
        maxDepth: Int = MAX_SEARCH_DEPTH,
        limit: Int = MAX_SEARCH_RESULTS,
        /** 是否把隐藏项也搜出来；与列表的「显示隐藏文件」开关同一口径。 */
        showHidden: Boolean = false,
        onProgress: (Int) -> Unit = {}
    ): LocalSearchResult {
        val q = nameQuery.trim()
        val out = ArrayList<FileEntry>(minOf(limit, 512))
        var scanned = 0
        var truncated = false
        val visited = HashSet<String>(1024)

        fun hitName(name: String) = q.isEmpty() || name.contains(q, true)

        fun hitExt(name: String, isDir: Boolean): Boolean {
            if (extTokens.isEmpty()) return true
            if (isDir) return false
            val dot = name.lastIndexOf('.')
            if (dot <= 0 || dot == name.length - 1) return false
            return extTokens.contains(name.substring(dot + 1).lowercase())
        }

        /** 返回 true 表示还应该继续遍历（未达上限）。 */
        fun walk(dir: File, depth: Int): Boolean {
            if (depth > maxDepth) return true
            // FUSE 上同一目录可能通过不同路径到达（软链接 / 挂载别名），按绝对路径去重。
            val key = runCatching { dir.absolutePath }.getOrNull() ?: return true
            if (!visited.add(key)) return true
            val children = runCatching { dir.listFiles() }.getOrNull() ?: return true
            for (child in children) {
                if (!showHidden && child.name.startsWith(".")) continue
                scanned++
                if (child.isDirectory) {
                    if (skippedDir(child)) continue
                    if (wantFolders && hitName(child.name) && hitExt(child.name, true)) {
                        out += child.toEntry()
                        if (out.size >= limit) { truncated = true; return false }
                    }
                    if (!walk(child, depth + 1)) return false
                } else if (child.isFile) {
                    if (hitName(child.name) && hitExt(child.name, false)) {
                        out += child.toEntry()
                        if (out.size >= limit) { truncated = true; return false }
                    }
                }
                if (scanned % 400 == 0) onProgress(scanned)
            }
            return true
        }

        val starts = roots.filter { it.isNotBlank() }.distinct()
        for (root in starts) {
            if (!walk(File(root), 0)) break
        }
        onProgress(scanned)
        return LocalSearchResult(
            items = out,
            scannedDirs = visited.size,
            scannedEntries = scanned,
            truncated = truncated,
            roots = starts
        )
    }

    /**
     * 取单个路径的条目；不存在（或读不到）返回 null。
     *
     * 收藏页要显示「深层目录里的文件夹」：首页快照只到存储根的一层（`folderCards(root)`），
     * 深层文件夹根本不在里面，光靠快照永远筛不出来。有了这个入口就能按收藏里记的路径
     * 反查一次，显示名、子项数、时间都与列表页一致。
     *
     * 只在收藏解析那条后台路径上调用（IO 线程），不要放进首帧渲染链路。
     */
    fun stat(path: String): FileEntry? {
        if (path.isBlank()) return null
        val file = File(path)
        if (!file.exists()) return null
        return runCatching { file.toEntry() }.getOrNull()
    }

    fun category(kind: FileKind): List<FileEntry> {
        val roots = listOf(
            File(root(), Environment.DIRECTORY_DOWNLOADS),
            File(root(), Environment.DIRECTORY_DCIM),
            File(root(), Environment.DIRECTORY_PICTURES),
            File(root(), Environment.DIRECTORY_DOCUMENTS),
            File(root(), Environment.DIRECTORY_MUSIC),
            File(root(), Environment.DIRECTORY_MOVIES),
            File(root(), "WeiXin"),
            root()
        )
        val result = LinkedHashMap<String, FileEntry>()
        for (dir in roots.distinctBy { it.absolutePath }) {
            if (dir.exists()) walk(dir, 0, result)
        }
        return result.values.filter { it.kind == kind }.sortedByDescending { it.modified }
    }

    /**
     * 「最近」快路径：直接查系统媒体库索引，不再等全盘遍历。
     *
     * 全盘遍历在文件多的机器上要几秒，而这个查询是索引命中，与文件总量基本无关，
     * 且天然跨卷（含 SD 卡）。索引会漏掉 `.nomedia` 目录与部分 ROM 未收录的文件，
     * 所以调用方要用遍历结果做一次合并兜底，见 RecentPolicy.merge。
     */
    /**
     * MediaStore 的「最近」快路径。
     *
     * 关键：**必须自己过滤隐藏项**。全盘遍历层按 `.` 前缀跳过隐藏，但 MediaStore
     * 是系统媒体库，它照样会把 `/.thumbnails/`、`/.screenshot/`、`/.trash/` 这类
     * 隐藏目录里的文件返回出来——用户看到的「最近文件里混进隐藏文件」就来自这里。
     * 判定要**逐段检查路径**，不能只看文件名：隐藏的是目录段，不是文件本身。
     *
     * @param showHidden 与列表开关同口径；为 true 时不做隐藏过滤。
     */
    fun recentFromMediaStore(
        sinceMs: Long,
        limit: Int = RecentPolicy.LIMIT,
        showHidden: Boolean = false
    ): List<FileEntry> {
        if (!hasAccess()) return emptyList()
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Files.getContentUri("external")
        }
        val projection = arrayOf(MediaStore.MediaColumns.DATA)
        val selection = "${MediaStore.MediaColumns.DATE_MODIFIED} >= ?"
        val args = arrayOf((sinceMs / 1000L).toString())
        val sort = "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
        val out = ArrayList<FileEntry>(minOf(limit, 256))
        runCatching {
            app.contentResolver.query(collection, projection, selection, args, sort)?.use { cursor ->
                val pathIndex = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                if (pathIndex < 0) return@use
                while (cursor.moveToNext() && out.size < limit) {
                    val path = cursor.getString(pathIndex) ?: continue
                    if (!showHidden && hasHiddenSegment(path)) continue
                    // 索引行不代表磁盘上还有：刚删掉、换了存储卷都会留下陈旧条目。
                    val file = File(path)
                    if (!file.isFile) continue
                    out += file.toEntry()
                }
            }
        }
        return out
    }

    /**
     * 路径里是否存在 `.` 开头的目录段（`/sdcard/.thumbnails/a.jpg`）。
     *
     * 只检查**目录段**，不看最后一段文件名：`.gitignore` 这类文件在用户显式
     * 显示隐藏时应当可见，不能因为文件名以点开头就把整条路径判成隐藏。
     */
    fun hasHiddenSegment(path: String): Boolean {
        val normalized = path.replace('\\', '/')
        val segments = normalized.split('/')
        // 最后一段是文件名，不参与判定；其余非空段只要以 `.` 开头就算隐藏目录。
        for (i in 0 until segments.size - 1) {
            val seg = segments[i]
            if (seg.length > 1 && seg.startsWith(".")) return true
        }
        return false
    }

    fun folderCards(root: File, showHidden: Boolean = false): List<FolderCard> {
        // Show what is actually on this device. Never invent preferred folders.
        return runCatching { root.listFiles() }.getOrNull()
            ?.asSequence()
            ?.filter { it.isDirectory && (showHidden || !it.name.startsWith(".")) && it.canRead() }
            ?.sortedWith(Comparator { a, b -> compareNatural(a.name, b.name) })
            ?.map { dir ->
                val count = runCatching {
                    dir.listFiles()?.count { showHidden || !it.name.startsWith(".") }
                }.getOrNull() ?: 0
                FolderCard(
                    name = dir.name,
                    meta = "$count 项",
                    kind = FileKind.FOLDER,
                    path = dir.absolutePath,
                    date = formatStamp(dir.lastModified()),
                    count = count
                )
            }
            ?.toList()
            .orEmpty()
    }

    fun createFolder(parent: String, name: String): Boolean =
        runCatching { File(parent, name).mkdirs() }.getOrDefault(false)

    /** 在 parent 下新建空文件；重名时自动加序号，返回实际创建的文件。 */
    fun createFile(parent: String, name: String): File? {
        val clean = name.trim()
        if (clean.isBlank() || clean.contains('/') || clean.contains('\\')) return null
        val dir = File(parent)
        if (!dir.exists() || !dir.isDirectory) return null
        val target = uniqueTarget(dir, clean)
        return runCatching {
            if (target.createNewFile()) target else null
        }.getOrNull()
    }

    fun rename(entry: FileEntry, newName: String): Boolean {
        val clean = newName.trim()
        if (clean.isBlank() || clean.contains('/') || clean.contains('\\')) return false
        val source = File(entry.path)
        if (!source.exists()) return false
        val target = File(source.parentFile, clean)
        if (target.absolutePath == source.absolutePath) return true
        if (target.exists()) return false
        return runCatching { source.renameTo(target) }.getOrDefault(false)
    }

    /**
     * 生成压缩包。format 只支持 "zip" / "7z"；baseName 不带扩展名。
     * password 为空 = 不加密；非空时 7z 用原生加密，zip 用 zip4j 的 AES-256。
     */
    fun createArchive(
        entries: List<FileEntry>,
        destination: String,
        baseName: String,
        format: String = "zip",
        abort: (() -> Boolean)? = null,
        password: CharArray? = null
    ): File? {
        if (entries.isEmpty()) return null
        val dir = File(destination)
        if (!dir.exists() || !dir.isDirectory) return null
        val ext = if (format.equals("7z", true)) "7z" else "zip"
        val plain = baseName.trim().removeSuffix(".zip").removeSuffix(".7z").ifBlank { "压缩包" }
        val target = uniqueTarget(dir, "$plain.$ext")
        return runCatching {
            if (ext == "7z") writeSevenZ(entries, target, abort, password)
            else writeZip(entries, target, abort, password)
            target
        }.onFailure {
            // 取消或失败都把半成品删掉：留一个能打开但不完整的压缩包，
            // 比没有更糟——用户会以为压缩成功了。
            runCatching { if (target.exists()) target.delete() }
        }.getOrNull()
    }

    fun createZip(entries: List<FileEntry>, destination: String, baseName: String = "压缩包"): File? =
        createArchive(entries, destination, baseName, "zip")

    private fun writeZip(
        entries: List<FileEntry>,
        target: File,
        abort: (() -> Boolean)?,
        password: CharArray?
    ) {
        if (password == null) {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(target))).use { zip ->
                entries.forEach { entry ->
                    val source = File(entry.path)
                    if (source.exists()) addToZip(source, entry.name, zip, abort)
                }
            }
            return
        }
        // 加密 zip：JDK 的 ZipOutputStream 没有加密 API，走 zip4j 的 AES-256。
        // 文件名保留原有的相对路径与隐藏文件过滤，取消仍靠逐项查旗标。
        // zip4j 的 ZipFile 是 Closeable：压缩过程中它会缓存文件句柄与中央目录，
        // 不关就靠 GC 兜底，连续压多个包时句柄会攒着不放。
        net.lingala.zip4j.ZipFile(target, password).use { zip ->
            // 与无密码分支一致：写入统一用 UTF-8，读取侧仍按 zipCharsetOf 探测 GBK。
            zip.charset = Charsets.UTF_8
            val parameters = net.lingala.zip4j.model.ZipParameters().apply {
                isEncryptFiles = true
                encryptionMethod = net.lingala.zip4j.model.enums.EncryptionMethod.AES
                aesKeyStrength = net.lingala.zip4j.model.enums.AesKeyStrength.KEY_STRENGTH_256
                compressionMethod = net.lingala.zip4j.model.enums.CompressionMethod.DEFLATE
            }
            entries.forEach { entry ->
                val collected = mutableListOf<Pair<File, String>>()
                collectZipSources(File(entry.path), entry.name, abort, collected)
                collected.forEach { (file, path) ->
                    if (abort?.invoke() == true) throw TransferAbortedException()
                    parameters.fileNameInZip = path
                    if (file.isDirectory) zip.addFolder(file, parameters) else zip.addFile(file, parameters)
                }
            }
        }
    }

    /** 递归收集待写入 zip 的文件，规则与 [addToZip] 完全一致。 */
    private fun collectZipSources(
        file: File,
        path: String,
        abort: (() -> Boolean)?,
        out: MutableList<Pair<File, String>>
    ) {
        if (abort?.invoke() == true) throw TransferAbortedException()
        if (file.isDirectory) {
            val children = file.listFiles()?.filter { !it.name.startsWith(".") }.orEmpty()
            if (children.isEmpty()) out += file to "$path/"
            else children.forEach { collectZipSources(it, "$path/${it.name}", abort, out) }
        } else {
            out += file to path
        }
    }

    private fun writeSevenZ(
        entries: List<FileEntry>,
        target: File,
        abort: (() -> Boolean)?,
        password: CharArray?
    ) {
        val out = if (password == null) {
            org.apache.commons.compress.archivers.sevenz.SevenZOutputFile(target)
        } else {
            org.apache.commons.compress.archivers.sevenz.SevenZOutputFile(target, password)
        }
        try {
            entries.forEach { entry ->
                val source = File(entry.path)
                if (source.exists()) addToSevenZ(source, entry.name, out, abort)
            }
        } finally {
            out.close()
        }
    }

    private fun addToSevenZ(
        file: File,
        path: String,
        out: org.apache.commons.compress.archivers.sevenz.SevenZOutputFile,
        abort: (() -> Boolean)?
    ) {
        if (abort?.invoke() == true) throw TransferAbortedException()
        if (file.isDirectory) {
            val children = file.listFiles()?.filter { !it.name.startsWith(".") }.orEmpty()
            children.forEach { addToSevenZ(it, "$path/${it.name}", out, abort) }
        } else {
            val entry = org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry()
            entry.name = path
            out.putArchiveEntry(entry)
            FileInputStream(file).use { input ->
                // SevenZOutputFile 不是 OutputStream，用不了 copyWithAbort，同样的循环抄一遍。
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    if (abort?.invoke() == true) throw TransferAbortedException()
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                }
            }
            out.closeArchiveEntry()
        }
    }

    private fun addToZip(file: File, path: String, zip: ZipOutputStream, abort: (() -> Boolean)?) {
        if (abort?.invoke() == true) throw TransferAbortedException()
        if (file.isDirectory) {
            val children = file.listFiles()?.filter { !it.name.startsWith(".") }.orEmpty()
            if (children.isEmpty()) {
                zip.putNextEntry(ZipEntry("$path/"))
                zip.closeEntry()
            } else {
                children.forEach { addToZip(it, "$path/${it.name}", zip, abort) }
            }
        } else {
            zip.putNextEntry(ZipEntry(path))
            FileInputStream(file).use { input -> copyWithAbort(input, zip, abort) }
            zip.closeEntry()
        }
    }

    fun delete(entry: FileEntry): Boolean =
        runCatching { File(entry.path).deleteRecursively() }.getOrDefault(false)

    /**
     * 复制 / 移动单个条目。
     *
     * [onProgress] 逐文件回调（copied 从 1 开始，total 为该目录下的文件数）。
     * 目录复制不能再用 `copyRecursively`：它中途不回调，粘贴一个几千文件的目录时
     * 界面在整段时间里是死的，用户以为没点动（只有结束才冒一条结果）。
     */
    fun copy(
        entry: FileEntry,
        destDir: String,
        move: Boolean,
        onProgress: ((copied: Int, total: Int) -> Unit)? = null
    ): Boolean {
        val source = File(entry.path)
        if (!source.exists()) return false
        val target = uniqueTarget(File(destDir), source.name)
        return runCatching {
            if (source.isDirectory) {
                if (!copyDirectory(source, target, onProgress)) {
                    // 中途失败（磁盘满 / 权限 / 单个文件读失败）会留下半截副本。
                    // target 是 uniqueTarget 新起的名字，删掉不会碰到用户已有数据；
                    // 留着反而让人以为复制成功了。
                    runCatching { target.deleteRecursively() }
                    return false
                }
            } else {
                target.parentFile?.mkdirs()
                source.copyTo(target, overwrite = false)
                onProgress?.invoke(1, 1)
            }
            if (move) source.deleteRecursively()
            true
        }.getOrDefault(false)
    }

    /**
     * 目录复制：先建目录骨架，再逐文件复制并回报进度。
     *
     * 语义与 `copyRecursively(overwrite = false)` 保持一致：目标已存在同名文件时
     * 不覆盖、直接判失败（否则会把用户已有文件冲掉）。
     */
    private fun copyDirectory(
        source: File,
        target: File,
        onProgress: ((copied: Int, total: Int) -> Unit)?
    ): Boolean = copyDirectoryTree(source, target, onProgress)

    private fun uniqueTarget(dir: File, name: String): File {
        var target = File(dir, name)
        if (!target.exists()) return target
        val base = name.substringBeforeLast('.', name)
        val ext = name.substringAfterLast('.', "")
        var i = 1
        while (target.exists()) {
            target = File(dir, if (ext.isBlank()) "$base ($i)" else "$base ($i).$ext")
            i++
        }
        return target
    }

    private fun displayName(raw: String): String = when (raw) {
        Environment.DIRECTORY_DOWNLOADS -> "下载"
        Environment.DIRECTORY_DCIM -> "相机"
        Environment.DIRECTORY_PICTURES -> "图片"
        Environment.DIRECTORY_DOCUMENTS -> "文档"
        Environment.DIRECTORY_MUSIC -> "音乐"
        Environment.DIRECTORY_MOVIES -> "视频"
        else -> raw
    }

    @Volatile
    private var recycleRoot: File? = null

    /**
     * 回收站目录：`Android/media/<包名>/.trash`。
     *
     * Android 11+ 放 App 私有的媒体目录 `Android/media/<包名>/`：它在主 FUSE 挂载上（不像
     * `Android/data` 是独立挂载点），删除/还原仍是 rename，500MB 也只有几十毫秒；同时系统
     * 卸载时会把整个 `<包名>` 目录删掉，不会像存储根的回收站那样留在原地。
     *
     * 已经在包名目录里，文件夹名就不带应用名了；`.trash` 以点开头，走隐藏目录规则——
     * 自己的遍历不显示、不扫进「最近」，系统媒体库也不会索引。
     *
     * Android 10 及以下没有「卸载即删的 per-app media 目录」这回事，继续放存储根：
     * 宁可卸载后残留，也不要把删除大文件退化成跨挂载复制。
     *
     * 老目录名/老位置首次访问时整体迁过来（同卷 rename，瞬时）。
     * 个别搬不动的条目留在原处、旧目录不删，[listRecycle] 也会把旧目录一起扫，
     * 保证这批条目在界面上始终看得到。
     */
    private fun recycleDir(): File {
        recycleRoot?.let { return it }
        synchronized(this) {
            recycleRoot?.let { return it }
            val dir = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                // getExternalMediaDirs 可能为空（存储不可用），逐级回落；存在但不可写也要回落——
                // 否则第一次删除就会 rename 失败，用户只看到「删除失败」。
                val base = app.getExternalMediaDirs()?.filterNotNull()
                    ?.firstOrNull { (it.exists() || it.mkdirs()) && it.canWrite() }
                    ?: app.getExternalFilesDir(null)
                    ?: app.filesDir
                File(base, RECYCLE_DIR_NAME).apply { mkdirs() }
            } else {
                File(root(), RECYCLE_DIR_NAME).apply { mkdirs() }
            }
            ensureNoMedia(dir)
            migrateLegacyRecycle(dir)
            recycleRoot = dir
            return dir
        }
    }

    /**
     * 往回收站目录里放 `.nomedia`。
     *
     * 两道保险：`.trash` 以点开头本身就躲在隐藏目录规则后面，`.nomedia` 再挡一次媒体库。
     * 少了它，回收站里的照片/视频会出现在系统相册里——删掉的图还能在相册看到，非常吓人。
     *
     * 每次都查一遍 `exists()`（一次 stat，可忽略）：第三方清理软件会把这类标记文件
     * 当垃圾删掉，光在首次建目录时写一次，被删掉后就再也不会补回来了。
     */
    private fun ensureNoMedia(dir: File) {
        val marker = File(dir, NO_MEDIA)
        if (!marker.exists()) runCatching { marker.createNewFile() }
    }

    /**
     * 启动预热：尽早把老版本留在存储根的回收站搬进私有目录。
     *
     * 有「自动清理」时这条路径本来就会被 purge 触发；设成「永不」的用户不会走那条，
     * 需要这一下，否则那堆文件会一直躺在 /sdcard 里、卸载也不清。只能在 IO 线程调。
     */
    fun warmRecycle() {
        runCatching { recycleDir() }
    }

    /**
     * 把老版本的回收站搬进当前目录。
     *
     * 只有两个来源：有存储权限的老版本写在存储根 `/sdcard/.myfilebox_recycle`，
     * 没权限时 `root()` 回落到 App 私有外部目录，即 `Android/data/<包名>/files` 下。
     * （1.0.0~1.1.3 全部是 `File(root(), ".myfilebox_recycle")`，从没有版本写过 media 目录。）
     *
     * 这两处都是正式包写的，调试包不能来搬——否则会把正式版的回收站内容藏进自己的私有目录，
     * 正式版看起来就像「回收站被清空了」。
     */
    private fun migrateLegacyRecycle(target: File) {
        if (app.packageName != LEGACY_RECYCLE_OWNER) return
        legacyRecycleSources().forEach { legacy ->
            if (legacy.absolutePath != target.absolutePath) migrateLegacyRecycleDir(legacy, target)
        }
    }

    /** 老版本可能留下回收站的两个位置；只有正式包才认。 */
    private fun legacyRecycleSources(): List<File> = listOfNotNull(
        File(Environment.getExternalStorageDirectory(), LEGACY_RECYCLE_DIR_NAME),
        app.getExternalFilesDir(null)?.let { File(it, LEGACY_RECYCLE_DIR_NAME) }
    ).distinctBy { it.absolutePath }

    /**
     * 列表要扫的目录：当前回收站 + 还没搬完的旧位置。
     *
     * 迁移失败（权限不足、目标不可写）时条目会原地留着，只扫当前目录的话
     * 用户看到的是「回收站空了」，文件其实还在。旧目录有内容就一起读。
     */
    private fun recycleScanRoots(): List<File> {
        val dirs = linkedSetOf(recycleDir())
        if (app.packageName == LEGACY_RECYCLE_OWNER) dirs += legacyRecycleSources()
        return dirs.filter { it.isDirectory }
    }

    /**
     * 把条目移进 App 自带的回收站，返回成功数量。
     *
     * [onProgress] 每处理完一项回调一次（done 从 1 开始）。批量删除几十上百个文件时
     * 界面要能显示「正在删除 12/50 项」——否则用户只看到界面卡住，不知道还要等多久。
     *
     * 落盘名换成随机串（[newRecycleId]），不再带原文件名：原来的
     * `时间戳_批次下标_原名` 在同一毫秒删同名文件时会撞名，而 `renameTo` 是静默覆盖，
     * 上一条被顶掉、`.meta` 也一起被覆盖，那份文件从此没有任何索引指向它。
     */
    fun recycle(
        entries: List<FileEntry>,
        onProgress: ((done: Int, total: Int) -> Unit)? = null
    ): Int = recycleDetailed(entries, onProgress).size

    /**
     * 移入回收站，返回**确实搬成功**的条目。
     *
     * 与 [recycle] 的区别是保留「哪几条成功」这一信息：批量删除里常有几条
     * 搬不动（正在被其它应用占用、源目录只读）。老接口只返回数量，
     * 调用方只能判断 `> 0`，于是把没删掉的也算进「已删除 N 项」，
     * 用户刷新后看到文件还在、再删又报权限错误。
     */
    fun recycleDetailed(
        entries: List<FileEntry>,
        onProgress: ((done: Int, total: Int) -> Unit)? = null
    ): List<FileEntry> {
        val dir = recycleDir()
        ensureNoMedia(dir)
        val moved = ArrayList<FileEntry>(entries.size)
        val total = entries.size
        entries.forEachIndexed { index, entry ->
            val source = File(entry.path)
            if (!source.exists()) {
                onProgress?.invoke(index + 1, total)
                return@forEachIndexed
            }
            val isDir = source.isDirectory
            val size = if (isDir) 0L else source.length()
            val originalPath = source.absolutePath
            // 移动前先取修改时间：目录被搬进 .trash 后 mtime 会变成删除时刻，
            // 详情里的「修改时间」必须在搬运前记下（2026-12-17）。
            val modified = source.lastModified().takeIf { it > 0 } ?: System.currentTimeMillis()
            val id = newRecycleId(dir)
            if (moveEntryIntoRecycle(dir, source, id, originalPath, entry.name, isDir, size, modified)) {
                moved += entry
            }
            onProgress?.invoke(index + 1, total)
        }
        return moved
    }

    /**
     * 生成一个不与现有条目冲突的 id：12 位随机 hex（48 bit）。
     *
     * 无状态是重点——不掺时间戳，系统时间被回拨也不会退化；撞名概率约 1/2.8×10¹⁴，
     * 再用 `exists()` 查一遍（数据和 `.meta` 都查），连续 16 次都撞才退到 UUID。
     */
    private fun newRecycleId(dir: File): String {
        repeat(16) {
            val id = randomRecycleId()
            if (!File(dir, id).exists() && !File(dir, "$id$RECYCLE_META_SUFFIX").exists()) return id
        }
        return UUID.randomUUID().toString().replace("-", "")
    }

    /**
     * 列出回收站。
     *
     * 扫的不止当前目录：迁移失败（权限不足、目标不可写）的旧条目还躺在存储根或 `files` 下，
     * 只看 `.trash` 的话用户会以为回收站被清空了。顺带做三件事——认领没有索引的数据文件、
     * 用旧命名规则救回原名、清掉数据已不存在的无主索引。
     */
    fun listRecycle(): List<RecycleItem> =
        recycleScanRoots()
            .flatMap { readRecycleRoot(it) }
            .sortedByDescending { it.deletedAt }

    /**
     * 还原一条条目；成功返回恢复到哪个绝对路径，失败 null。
     *
     * 同名不覆盖：原来的写法固定拼 `(恢复 1)`，如果那份也已经存在，
     * `copyTo(overwrite = true)` 会把它直接顶掉——等于还原时又删了一次用户的文件。
     */
    fun restoreRecycle(item: RecycleItem): String? {
        val source = File(item.trashPath)
        if (!source.exists()) return null
        // 原路径未知（认领回来的孤儿）：放回下载目录，至少让内容回到用户找得到的地方
        val original = item.originalPath.ifBlank {
            File(downloadsDir(), item.name).absolutePath
        }
        val target = File(original)
        val dest = runCatching {
            val parent = target.parentFile ?: error("原目录不可用")
            if (!parent.exists() && !parent.mkdirs()) error("无法创建原目录")
            if (source.isDirectory && target.isDirectory) {
                // **同名目录已存在（如 Download / DCIM 这类系统文件夹被系统重建）：逐项合并，
                // 不能另起 `Download (1)`。**（用户 2026-12-17：「回收站还原系统文件夹时会出现
                // 重复文件夹(1)，如 download」。）旧逻辑一律 uniqueTargetFile 改名，恢复出的
                // 内容落在旁边那个 `X (1)` 里，系统相册/下载器仍只看原目录，看起来既没恢复
                // 又多了个重复文件夹。合并时重名文件再按唯一名搬，已有内容不覆盖。
                mergeDirectoryInto(source, target)
                if (source.exists()) error("文件夹未能完全合并")
                target
            } else {
                val spot = if (target.exists()) uniqueTargetFile(parent, target.name) else target
                moveRecycleEntry(source, spot)
                // moveRecycleEntry 在目标已存在时会静默跳过。源还在就说明根本没搬，
                // 不能因为「目标路径上有文件」就报成功——那等于告诉用户已还原，实际没动。
                if (source.exists()) error("目标位置已有同名文件")
                spot
            }
        }.getOrNull()
        if (dest != null) runCatching { metaOfRecycleItem(item).delete() }
        // **还原后要让媒体库重新收录这个路径。**
        //
        // 删除那一步我们用 MediaIndexCleaner 把索引摘掉了（否则相册里留僵尸条目）；
        // 文件搬回原处后，那一行并不会自动回来 —— 扫描器只对「被显式通知的路径」
        // 建索引。不补这一步，用户会看到「从回收站恢复了视频，但相册里没有」，
        // 与删除前正好相反的另一半坑。
        if (dest != null) {
            if (dest.isFile) {
                runCatching {
                    android.media.MediaScannerConnection.scanFile(
                        app,
                        arrayOf(dest.absolutePath),
                        null,
                        null
                    )
                }
            } else {
                // 文件夹还原：把里面每一层都通知一遍，否则整棵子树都不会进索引。
                runCatching {
                    val files = dest.walkTopDown()
                        .filter { it.isFile && it.length() > 0 }
                        .map { it.absolutePath }
                        .take(MAX_RESCAN_FILES)
                        .toList()
                    if (files.isNotEmpty()) {
                        android.media.MediaScannerConnection.scanFile(
                            app,
                            files.toTypedArray(),
                            null,
                            null
                        )
                    }
                }
            }
        }
        return dest?.absolutePath
    }

    fun purgeRecycle(days: Int): Int {
        // days <= 0 means 永不: never delete anything.
        if (days <= 0) return 0
        val cutoff = System.currentTimeMillis() - days.toLong() * 24L * 60L * 60L * 1000L
        var purged = 0
        listRecycle().filter { it.deletedAt < cutoff }.forEach { item ->
            if (deleteRecycleEntry(item)) purged++
        }
        return purged
    }

    /**
     * 删掉一条回收站条目；返回是否真删干净。
     *
     * 数据文件删不掉（被占用、只读）时**必须保留 meta**。meta 是列表的唯一索引：
     * 先删 meta 会让那条数据永久隐身——列表里没有、清空也够不着，只能占着空间，
     * 而且返回的「已删除 N 项」也是假的。
     */
    private fun deleteRecycleEntry(item: RecycleItem): Boolean {
        val data = File(item.trashPath)
        val gone = !data.exists() || (if (data.isDirectory) data.deleteRecursively() else data.delete())
        if (!gone) return false
        runCatching { metaOfRecycleItem(item).delete() }
        return true
    }

    /**
     * 彻底删除若干条目；返回**真删掉**的数量。
     *
     * 删不掉（被占用、只读）的条目留着索引与文件，下次进来还能看到、能再试，
     * 而不是报一句「已删除 N 项」把它们从列表里抹掉、文件却还在磁盘上。
     */
    fun deleteRecycleItems(
        items: List<RecycleItem>,
        onProgress: ((done: Int, total: Int) -> Unit)? = null
    ): Int {
        var removed = 0
        items.forEachIndexed { index, item ->
            if (deleteRecycleEntry(item)) removed++
            onProgress?.invoke(index + 1, items.size)
        }
        return removed
    }

    /** 清空结果：真删掉几项、几项没删掉。 */
    fun emptyRecycle(): EmptyRecycleResult {
        var removed = 0
        var failed = 0
        listRecycle().forEach { item ->
            if (deleteRecycleEntry(item)) removed++ else failed++
        }
        return EmptyRecycleResult(removed, failed)
    }

    /**
     * 解压 zip。
     *
     * 用 [ZipFile] 而不是 [ZipInputStream]：只有前者能指定条目名的字符集。
     * 字符集由 [zipCharsetOf] 探测——Windows 资源管理器、好压这类工具打的包，
     * 条目名是 GBK 且不带 UTF-8 标志位，硬按 UTF-8 解出来是一串替换字符。
     */
    private fun extractZip(
        sourcePath: String,
        destination: File,
        abort: (() -> Boolean)?,
        conflict: ExtractConflict,
        created: MutableList<File>,
        password: CharArray? = null
    ): File {
        val root = destination.canonicalFile
        root.mkdirs()
        if (password != null) {
            return extractEncryptedZip(sourcePath, root, abort, conflict, created, password)
        }
        val src = File(sourcePath)
        val zip = try {
            ZipFile(src, ZipFile.OPEN_READ, zipCharsetOf(src))
        } catch (e: java.util.zip.ZipException) {
            throw IllegalStateException("压缩包已损坏，或使用了不支持的加密方式", e)
        }
        zip.use {
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                if (abort?.invoke() == true) throw TransferAbortedException()
                val entry = entries.nextElement()
                // 先判路径合法性（null = 越界，必须报错），再判冲突策略
                // （null = 按用户选择跳过，属于正常流程），两者不能混成一个 null。
                val base = safeExtractTarget(root, entry.name)
                    ?: throw SecurityException("压缩包包含非法路径")
                if (entry.isDirectory) {
                    base.mkdirs()
                    continue
                }
                // 目录不参与冲突策略：给它另起名字只会让子文件散到两个目录里。
                val target = conflictTarget(base, conflict) { f -> f.exists() } ?: continue
                if (!target.exists()) created += target
                target.parentFile?.mkdirs()
                zip.getInputStream(entry).use { input ->
                    target.outputStream().use { output -> copyWithAbort(input, output, abort) }
                }
            }
        }
        return root
    }

    /**
     * 带密码的 zip 解压。用 zip4j 只为「取条目流」，路径校验、冲突策略、取消与
     * 新建文件记录都和 [extractZip] 共用同一套规则；字符集仍走 [zipCharsetOf]，
     * 保住国产压缩工具打出的 GBK 中文名。
     */
    private fun extractEncryptedZip(
        sourcePath: String,
        root: File,
        abort: (() -> Boolean)?,
        conflict: ExtractConflict,
        created: MutableList<File>,
        password: CharArray
    ): File {
        val src = File(sourcePath)
        val zip = net.lingala.zip4j.ZipFile(src, password)
        zip.charset = zipCharsetOf(src)
        try {
            zip.fileHeaders.forEach { entry ->
                if (abort?.invoke() == true) throw TransferAbortedException()
                val base = safeExtractTarget(root, entry.fileName)
                    ?: throw SecurityException("压缩包包含非法路径")
                if (entry.isDirectory) {
                    base.mkdirs()
                    return@forEach
                }
                val target = conflictTarget(base, conflict) { it.exists() } ?: return@forEach
                if (!target.exists()) created += target
                target.parentFile?.mkdirs()
                val input = try {
                    zip.getInputStream(entry)
                } catch (e: net.lingala.zip4j.exception.ZipException) {
                    throw if (passwordLooksWrong(e)) {
                        ArchivePasswordRequired("密码错误，请重新输入")
                    } else e
                }
                input.use { stream ->
                    target.outputStream().use { output -> copyWithAbort(stream, output, abort) }
                }
            }
        } catch (e: net.lingala.zip4j.exception.ZipException) {
            if (passwordLooksWrong(e)) throw ArchivePasswordRequired("密码错误，请重新输入")
            throw e
        } finally {
            // Closeable 但异常路径不关就会留着句柄；close 自身再失败也没法补救，
            // 不能让它盖住上面真正的解压错误。
            runCatching { zip.close() }
        }
        return root
    }

    /** zip4j 的密码错误文案按版本有出入，统一按关键字判定，避免误报成包损坏。 */
    private fun passwordLooksWrong(e: Throwable): Boolean =
        e.message?.contains("password", ignoreCase = true) == true

    private fun extractSevenZ(
        sourcePath: String,
        destination: File,
        abort: (() -> Boolean)?,
        conflict: ExtractConflict,
        created: MutableList<File>,
        password: CharArray? = null
    ): File {
        val root = destination.canonicalFile
        root.mkdirs()
        try {
            val seven = if (password == null) {
                org.apache.commons.compress.archivers.sevenz.SevenZFile(File(sourcePath))
            } else {
                org.apache.commons.compress.archivers.sevenz.SevenZFile.Builder()
                    .setFile(File(sourcePath))
                    .setPassword(password)
                    .get()
            }
            try {
                var entry = seven.nextEntry
                while (entry != null) {
                    if (abort?.invoke() == true) throw TransferAbortedException()
                    val base = safeExtractTarget(root, entry.name)
                        ?: throw SecurityException("压缩包包含非法路径")
                    if (entry.isDirectory) {
                        base.mkdirs()
                    } else {
                        val target = conflictTarget(base, conflict) { it.exists() }
                        if (target != null) {
                            if (!target.exists()) created += target
                            target.parentFile?.mkdirs()
                            target.outputStream().use { output ->
                                seven.getInputStream(entry).use { copyWithAbort(it, output, abort) }
                            }
                        }
                    }
                    entry = seven.nextEntry
                }
            } finally {
                seven.close()
            }
        } catch (e: org.apache.commons.compress.PasswordRequiredException) {
            throw ArchivePasswordRequired()
        } catch (e: java.io.IOException) {
            val msg = e.message.orEmpty()
            // 密码错误时底层可能是带 password 的 IOException，也可能是 xz 解密失败抛的
            // CorruptedInputException（文案只有 "Corrupted input"），两种都要让用户重输。
            if (password != null && (
                msg.contains("password", ignoreCase = true) ||
                e is org.tukaani.xz.CorruptedInputException
            )) {
                throw ArchivePasswordRequired("密码错误，请重新输入")
            }
            // 未支持编码（如 PPMd 等老变体）底层只抛英文 IOException，这里翻成可执行的中文指引。
            if (msg.contains("Unsupported compression method", ignoreCase = true)) {
                throw IllegalStateException("该 7z 文件使用了暂不支持的压缩编码；可先用 7-Zip 另存为 zip 后重试")
            }
            throw e
        }
        return root
    }

    private fun extractTar(
        sourcePath: String,
        destination: File,
        gzip: Boolean,
        abort: (() -> Boolean)?,
        conflict: ExtractConflict,
        created: MutableList<File>
    ): File {
        val root = destination.canonicalFile
        root.mkdirs()
        // tar 头里没有编码标记，只能解一遍看名字坏没坏；坏了再按 GBK 重来。
        val encoding = if (tarLooksNonUtf8(sourcePath, gzip)) GBK.name() else Charsets.UTF_8.name()
        TarArchiveInputStream(openTarStream(sourcePath, gzip), encoding).use { tar ->
            var entry = tar.nextEntry
            while (entry != null) {
                if (abort?.invoke() == true) throw TransferAbortedException()
                val base = safeExtractTarget(root, entry.name)
                    ?: throw SecurityException("压缩包包含非法路径")
                if (entry.isDirectory) {
                    base.mkdirs()
                } else {
                    val target = conflictTarget(base, conflict) { it.exists() }
                    if (target != null) {
                        if (!target.exists()) created += target
                        target.parentFile?.mkdirs()
                        target.outputStream().use { output -> copyWithAbort(tar, output, abort) }
                    }
                }
                entry = tar.nextEntry
            }
        }
        return root
    }

    private fun openTarStream(sourcePath: String, gzip: Boolean) =
        BufferedInputStream(FileInputStream(File(sourcePath))).let {
            if (gzip) GzipCompressorInputStream(it) else it
        }

    /** tar 的条目名是否不是 UTF-8：读一遍头，出现替换字符即判定。 */
    private fun tarLooksNonUtf8(sourcePath: String, gzip: Boolean): Boolean = runCatching {
        TarArchiveInputStream(openTarStream(sourcePath, gzip)).use { tar ->
            var entry = tar.nextEntry
            while (entry != null) {
                if (entry.name.contains('\uFFFD')) return@use true
                entry = tar.nextEntry
            }
            false
        }
    }.getOrDefault(false)

    /**
     * 解压到 [destination]。
     *
     * @param abort 每读一块前问一次「是否已取消」：解压是纯阻塞 IO，`job.cancel()`
     *   只能在下个挂起点生效，不传这个回调的话点了取消后台仍在写盘。
     * @param conflict 目标已存在同名文件时的处理方式。
     */
    fun extractArchive(
        sourcePath: String,
        destination: File,
        abort: (() -> Boolean)? = null,
        conflict: ExtractConflict = ExtractConflict.OVERWRITE,
        password: CharArray? = null,
        passwordVerified: Boolean = false
    ): File {
        val created = mutableListOf<File>()
        val name = File(sourcePath).name.lowercase(Locale.ROOT)
        // 跳过同名文件或 0 字节条目时，解压循环可能一次密文都不读；正式解压前
        // 先独立校验一次，保证错密码在任何冲突策略下都会触发重输提示。
        // 调用方已经校验过（[passwordVerified]）就不再重验——以前同一个密码
        // 要连开两遍全量条目，几万个小文件的包光这一步就要几秒。
        if (!passwordVerified && password != null && (name.endsWith(".zip") || name.endsWith(".7z")) &&
            !verifyArchivePassword(sourcePath, password)
        ) {
            throw ArchivePasswordRequired("密码错误，请重新输入")
        }
        try {
            if (name.endsWith(".zip")) return extractZip(sourcePath, destination, abort, conflict, created, password)
            if (name.endsWith(".7z")) return extractSevenZ(sourcePath, destination, abort, conflict, created, password)
            if (!(name.endsWith(".tar") || name.endsWith(".tar.gz") || name.endsWith(".tgz"))) {
                throw IllegalArgumentException("仅支持 zip / 7z / tar / tar.gz")
            }
            val gzip = name.endsWith(".tar.gz") || name.endsWith(".tgz")
            return extractTar(sourcePath, destination, gzip, abort, conflict, created)
        } catch (e: Throwable) {
            // 取消或失败时把本次新建的文件删掉：否则解到一半点取消，目录里会留下
            // 几个大小正确、内容截断的"好文件"，用户下次根本分不出来。
            // 只删新建的；覆盖过的（原本就存在）保留——原内容已经没了，删掉连半份都不剩。
            created.forEach { runCatching { it.delete() } }
            throw e
        }
    }

    /**
     * 解压前扫一遍：目标目录里已经存在的同名条目（只报文件，目录会合并）。
     *
     * 单独做一次、而不是在解压循环里回调 UI：解压跑在 IO 线程，弹窗在主线程，
     * 中途来回切线程既容易卡也容易在用户没回应时把已写的半个文件留下。
     * 先把冲突一次问清，再按选定策略一把解完。
     */
    fun archiveConflictNames(
        sourcePath: String,
        destination: File,
        limit: Int = 20,
        password: CharArray? = null
    ): List<String> {
        val root = destination.canonicalFile
        if (!root.exists()) return emptyList()
        val hits = LinkedHashSet<String>()
        runCatching {
            when {
                File(sourcePath).name.lowercase(Locale.ROOT).endsWith(".zip") -> {
                    val src = File(sourcePath)
                    if (password == null) {
                        ZipFile(src, ZipFile.OPEN_READ, zipCharsetOf(src)).use { zip ->
                            val entries = zip.entries()
                            while (entries.hasMoreElements() && hits.size < limit) {
                                val entry = entries.nextElement()
                                if (entry.isDirectory) continue
                                val target = safeExtractTarget(root, entry.name) ?: continue
                                if (target.exists()) hits += entry.name
                            }
                        }
                    } else {
                        // 加密包的名字在中央目录里不加密，但要按探测出的字符集读，
                        // 否则 GBK 中文名会变成替换字符，冲突一行也扫不出来。
                        net.lingala.zip4j.ZipFile(src, password).use { zip ->
                            zip.charset = zipCharsetOf(src)
                            zip.fileHeaders.forEach { entry ->
                                if (hits.size >= limit) return@forEach
                                if (entry.isDirectory) return@forEach
                                val target = safeExtractTarget(root, entry.fileName) ?: return@forEach
                                if (target.exists()) hits += entry.fileName
                            }
                        }
                    }
                }
                File(sourcePath).name.lowercase(Locale.ROOT).endsWith(".7z") -> {
                    val seven = if (password == null) {
                        org.apache.commons.compress.archivers.sevenz.SevenZFile(File(sourcePath))
                    } else {
                        org.apache.commons.compress.archivers.sevenz.SevenZFile.Builder()
                            .setFile(File(sourcePath))
                            .setPassword(password)
                            .get()
                    }
                    seven.use { seven ->
                        var entry = seven.nextEntry
                        while (entry != null && hits.size < limit) {
                            if (!entry.isDirectory) {
                                val target = safeExtractTarget(root, entry.name)
                                if (target != null && target.exists()) hits += entry.name
                            }
                            entry = seven.nextEntry
                        }
                    }
                }
                else -> {
                    val n = File(sourcePath).name.lowercase(Locale.ROOT)
                    val gzip = n.endsWith(".tar.gz") || n.endsWith(".tgz")
                    val encoding = if (tarLooksNonUtf8(sourcePath, gzip)) GBK.name() else Charsets.UTF_8.name()
                    TarArchiveInputStream(openTarStream(sourcePath, gzip), encoding).use { tar ->
                        var entry = tar.nextEntry
                        while (entry != null && hits.size < limit) {
                            if (!entry.isDirectory) {
                                val target = safeExtractTarget(root, entry.name)
                                if (target != null && target.exists()) hits += entry.name
                            }
                            entry = tar.nextEntry
                        }
                    }
                }
            }
        }
        return hits.toList()
    }

    /**
     * 真正校验口令能否解开条目内容。冲突扫描和正式解压前都要调用：
     * zip4j / 7z 在「列出条目名」阶段不读密文，若目标已存在且用户选了跳过，
     * 解压循环可能一次流都不开，错密码就不会暴露。只读一字节，不解码整项。
     */
    fun verifyArchivePassword(sourcePath: String, password: CharArray): Boolean =
        verifyArchivePasswordOf(sourcePath, password)

    /**
     * 压缩包是否带密码。只读文件头 / 中央目录，不读条目内容。
     *
     * 放在冲突扫描之前：加密包的头都不解密就没法列条目，先问密码再扫同名冲突，
     * 用户才不会在输完密码后又冒出第二个弹窗。
     */
    fun archiveNeedsPassword(sourcePath: String): Boolean = try {
        val file = File(sourcePath)
        when {
            file.name.endsWith(".zip", ignoreCase = true) ->
                // 探测本身也要关：ZipFile 构造时会读中央目录并保持文件打开。
                net.lingala.zip4j.ZipFile(file).use { it.isEncrypted() }
            file.name.endsWith(".7z", ignoreCase = true) -> {
                // 7z 的密码需求不在构造或读条目头时暴露：要试着读一个字节才会触发
                // PasswordRequiredException / xz 解密失败。探测另开一个流，不影响正式解压。
                org.apache.commons.compress.archivers.sevenz.SevenZFile(file).use { seven ->
                    var entry = seven.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory && entry.hasStream()) {
                            seven.read(ByteArray(1))
                            break
                        }
                        entry = seven.nextEntry
                    }
                }
                false
            }
            else -> false
        }
    } catch (e: org.apache.commons.compress.PasswordRequiredException) {
        true
    } catch (e: org.tukaani.xz.CorruptedInputException) {
        // 无密码读 7z 加密流时，xz 解密失败只会抛这个异常。
        true
    } catch (e: Throwable) {
        // 损坏或不支持的包由正式解压路径报错，不要误弹密码框。
        false
    }

    /**
     * 压缩包条目名的字符集。
     *
     * 先按 UTF-8 打开扫一遍：只要有条目名解出替换字符，就说明这个包不是 UTF-8，
     * 换 GBK 再来。不看通用标志位 bit 11——实测大量国产压缩工具压根不写这个位，
     * 而「能解出干净名字」这个判据对所有真实文件名都成立。
     *
     * 反过来的情况不需要担心：UTF-8 的包按 UTF-8 解不会有替换字符，不会误走 GBK。
     */
    private fun zipCharsetOf(src: File): java.nio.charset.Charset {
        val broken = runCatching {
            ZipFile(src, ZipFile.OPEN_READ, Charsets.UTF_8).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    if (entries.nextElement().name.contains('\uFFFD')) return@use true
                }
                false
            }
        }.getOrDefault(false)
        return if (broken) GBK else Charsets.UTF_8
    }

    /**
     * 文件所在位置的显示名。
     *
     * /storage/emulated/0 的末段就是「0」，直接取 parentFile.name 会让根目录下的文件
     * 在详情里显示「所在位置 0」。根目录按用户能读懂的叫法显示成「根目录」。
     */
    private fun folderLabelOf(file: File): String {
        val parent = file.parentFile ?: return ""
        return displayLeaf(parent.absolutePath, root().absolutePath)
    }

    private fun File.toEntry(): FileEntry {
        val isDir = isDirectory
        val kind = if (isDir) FileKind.FOLDER else FileKinds.of(name)
        val count = if (isDir) (runCatching { listFiles()?.count { !it.name.startsWith(".") } }.getOrNull() ?: 0) else 0
        return FileEntry(
            id = absolutePath,
            name = name,
            kind = kind,
            sizeLabel = if (isDir) "$count 项" else formatSize(length()),
            timeLabel = formatStamp(lastModified()),
            folder = folderLabelOf(this),
            childCount = count,
            path = absolutePath,
            sizeBytes = if (isDir) 0 else length(),
            modified = lastModified(),
            mime = mimeOf(name)
        )
    }

    companion object {
        const val GB = 1024.0 * 1024.0 * 1024.0

        /**
         * 目录树复制（纯文件操作，不依赖 Context，单测可直接调用）。
         *
         * 不能用 `copyRecursively`：它中途不回调，粘贴一个几千文件的目录时界面在
         * 整段时间里没有任何反馈。这里逐文件复制并回报进度，语义与
         * `copyRecursively(overwrite = false)` 一致——遇到已存在的同名文件不覆盖，
         * 直接返回 false（否则会把用户已有文件冲掉）。
         *
         * [onProgress] 的 total 是文件总数；空目录也算一次 (1, 1)，
         * 让调用方不会停在「0 项」上。
         */
        fun copyDirectoryTree(
            source: File,
            target: File,
            onProgress: ((copied: Int, total: Int) -> Unit)? = null
        ): Boolean {
            if (!source.isDirectory) return false
            if (!target.isDirectory && !target.mkdirs()) return false
            // 第一遍：建目录骨架 + 数文件。只遍历、不落列表——原来用
            // `walkTopDown().toList()` 把整棵树装进内存，十万个文件光 File 对象就十兆；
            // 而且必须遍历完才开始复制，前几秒进度条一直停在 0，看着像没动。
            var total = 0
            for (entry in source.walkTopDown()) {
                if (entry.isDirectory) {
                    File(target, entry.relativeTo(source).path).mkdirs()
                } else {
                    total++
                }
            }
            // 空目录也要算一次，别让调用方停在「0 项」。
            if (total == 0) {
                onProgress?.invoke(1, 1)
                return true
            }
            // 第二遍：逐文件复制并回报进度。walkTopDown 是前序遍历，父目录一定先于子项。
            var copied = 0
            for (entry in source.walkTopDown()) {
                if (!entry.isFile) continue
                val out = File(target, entry.relativeTo(source).path)
                out.parentFile?.mkdirs()
                // 与 copyRecursively(overwrite = false) 一致：已存在同名文件判失败，
                // 绝不覆盖用户已有文件。
                if (out.exists()) return false
                entry.copyTo(out, overwrite = false)
                copied++
                onProgress?.invoke(copied, total)
            }
            return true
        }

        /**
         * 遍历深度上限：6 层。
         *
         * 早期是 8 层，比业界常见（4–6）更深，多出来的两层基本落在第三方 App
         * 的目录树里（缓存、资源包、离线内容），对「找文件」没有帮助，只是把
         * 扫描时间和 stat 次数放大。
         */
        const val MAX_SCAN_DEPTH = 6

        /**
         * 搜索遍历的深度上限：20 层。
         *
         * 与 [MAX_SCAN_DEPTH] 刻意不同：那个是「首页分类 / 最近 / 收藏」用的全盘快照，
         * 越深越慢，而且深层基本是第三方 App 的缓存；搜索是用户明确要找一个文件，
         * 漏搜的代价远大于多扫几层。20 层足以覆盖 `DCIM/应用名/年/月/项目/导出` 这类
         * 真实目录，同时仍然挡得住无限递归（FUSE 上偶见自引用）。
         */
        const val MAX_SEARCH_DEPTH = 20

        /** 单次搜索最多收集这么多条：避免「后缀 jpg」这种极宽条件把内存吃满。 */
        const val MAX_SEARCH_RESULTS = 6000

        /**
         * 纯校验入口：不依赖 Context，单测可直接调用。
         *
         * 只读**第一个有内容的条目**的一个字节即可判定密码对错：错密码在第一次解流时
         * 就会抛异常。以前要遍历全部条目、每个都开一次流——几百个小文件的包就是几百次
         * AES 初始化和 CRC 校验，这正是「输入密码后要等一下」的来源。
         * 全是空文件 / 空目录的极端包读不出内容，退回逐个开流，保证错密码仍能被发现。
         */
        fun verifyArchivePasswordOf(sourcePath: String, password: CharArray): Boolean {
            if (password.isEmpty()) return false
            val file = File(sourcePath)
            return try {
                when {
                    file.name.endsWith(".zip", ignoreCase = true) -> {
                        net.lingala.zip4j.ZipFile(file, password).use { zip ->
                            val entries = zip.fileHeaders.filter { !it.isDirectory }
                            val probe = entries.firstOrNull { it.uncompressedSize > 0 } ?: entries.firstOrNull()
                            if (probe != null) zip.getInputStream(probe).use { it.read() }
                        }
                        true
                    }
                    file.name.endsWith(".7z", ignoreCase = true) -> {
                        org.apache.commons.compress.archivers.sevenz.SevenZFile.Builder()
                            .setFile(file)
                            .setPassword(password)
                            .get().use { seven ->
                                var entry = seven.nextEntry
                                while (entry != null &&
                                    (entry.isDirectory || !entry.hasStream() || entry.size == 0L)
                                ) {
                                    entry = seven.nextEntry
                                }
                                if (entry != null) {
                                    seven.getInputStream(entry).use { it.read() }
                                } else {
                                    // 没有任何带内容的条目：退回逐个开流，别让错密码蒙过去。
                                    var probe = seven.nextEntry
                                    while (probe != null) {
                                        if (!probe.isDirectory) seven.getInputStream(probe).use { it.read() }
                                        probe = seven.nextEntry
                                    }
                                }
                            }
                        true
                    }
                    else -> true
                }
            } catch (e: org.apache.commons.compress.PasswordRequiredException) {
                false
            } catch (e: net.lingala.zip4j.exception.ZipException) {
                if (passwordLooksWrongForVerify(e)) false else throw e
            } catch (e: org.tukaani.xz.CorruptedInputException) {
                false
            } catch (e: java.io.IOException) {
                if (passwordLooksWrongForVerify(e)) false else throw e
            }
        }

        /**
         * 加密包用错口令时，底层可能抛「password」，也可能只说校验失败：
         * AES 解密出的是乱码，zip4j / commons-compress 会在 CRC / HMAC / checksum
         * 处才报错。这些都算「口令不对」，交回上层提示重新输入。
         */
        private fun passwordLooksWrongForVerify(e: Throwable): Boolean {
            val m = e.message.orEmpty()
            return m.contains("password", ignoreCase = true) ||
                m.contains("checksum", ignoreCase = true) ||
                m.contains("crc", ignoreCase = true) ||
                m.contains("hmac", ignoreCase = true) ||
                m.contains("bad key", ignoreCase = true)
        }

        /** `bak` 只有作为独立词（bak / old.bak / bak_2026）才算备份标记，`bake`、`Bank` 不算。 */
        private val BAK_WORD = Regex("(^|[._\\-\\s])bak([._\\-\\s]|$)")

        /**
         * 目录名是否属于「备份」：`Backup`、`Backups`、`auto-backup`、`我的备份`、`old.bak`…
         * 命中后整棵子树不参与扫描（分类计数、首页、「最近」都不再收录），
         * 但目录本身仍能进入浏览——`list()` 不走这条判定。
         */
        fun isBackupDirName(name: String): Boolean {
            val n = name.lowercase(Locale.ROOT)
            if (n.isEmpty()) return false
            if (n.contains("backup")) return true
            if (n.contains("备份") || n.contains("備份")) return true
            return BAK_WORD.containsMatchIn(n)
        }

        /** 委托 core 的唯一口径；GB 不再单独用两位小数，与其他页面保持一致。 */
        fun formatSize(bytes: Long): String = com.yaoahos.myfilebox.core.FileSizeFormat.format(bytes)

        fun formatTime(ms: Long): String {
            if (ms <= 0) return ""
            val now = Calendar.getInstance()
            val then = Calendar.getInstance().apply { timeInMillis = ms }
            val sameDay = now.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
                now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
            val yesterday = now.clone() as Calendar
            yesterday.add(Calendar.DAY_OF_YEAR, -1)
            val isYesterday = yesterday.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
                yesterday.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
            val hm = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))
            return when {
                sameDay -> "今天 $hm"
                isYesterday -> "昨天 $hm"
                now.get(Calendar.YEAR) == then.get(Calendar.YEAR) ->
                    SimpleDateFormat("MM月dd日 HH:mm", Locale.getDefault()).format(Date(ms))
                else -> SimpleDateFormat("yyyy年MM月dd日", Locale.getDefault()).format(Date(ms))
            }
        }

        /** 列表里显示的紧凑日期，固定 yyyy/MM/dd。 */
        fun formatDate(ms: Long): String {
            if (ms <= 0) return ""
            return formatted("yyyy/MM/dd", ms)
        }

        /**
         * 列表里的时间列：日期与时间一起给全（`yyyy/MM/dd HH:mm:ss`）。
         * 早期版本「当天只给 HH:mm:ss、更早只给日期」，同一天与跨天两种口径来回切，
         * 反而看不出「哪天几点」。列表统一成完整时间，详情页口径与之一致。
         */
        fun formatStamp(ms: Long): String {
            if (ms <= 0) return ""
            return formatted("yyyy/MM/dd HH:mm:ss", ms)
        }

        /**
         * 宫格里的时间列：当天只给 `HH:mm:ss`，更早只给 `yyyy/MM/dd`。
         *
         * 宫格一行排 4 格，宽度放不下 `yyyy/MM/dd HH:mm:ss`；同一天的文件靠时间区分、
         * 跨天的靠日期区分，才既省地方又能一眼看懂。列表不受此限，一律给全。
         */
        fun formatGridStamp(ms: Long, nowMs: Long = System.currentTimeMillis()): String {
            if (ms <= 0) return ""
            val now = Calendar.getInstance().apply { timeInMillis = nowMs }
            val then = Calendar.getInstance().apply { timeInMillis = ms }
            val sameDay = now.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
                now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
            return if (sameDay) formatted("HH:mm:ss", ms) else formatted("yyyy/MM/dd", ms)
        }

        /**
         * 按线程缓存格式化器。
         *
         * SimpleDateFormat 每次构造都要读本地化数据，并不便宜；列表行的显示时间是在
         * 组合里现算的（回收站每行一次），滚动 / 反复重组时每行都新建一个纯属浪费。
         * 它本身不是线程安全的，所以用 ThreadLocal 各存一份，既不共享也不重复构造。
         */
        private val formatters = object : ThreadLocal<MutableMap<String, SimpleDateFormat>>() {
            override fun initialValue() = HashMap<String, SimpleDateFormat>(4)
        }

        /**
         * 按自定义格式输出时间，走同一套线程内缓存。
         *
         * 列表 / 卡片里现算时间的地方不少，每一次都 `SimpleDateFormat(pattern, locale)`
         * 都要重新读本地化数据。统一走这里之后，同一种格式只构造一次。
         */
        fun formatWith(pattern: String, ms: Long): String = formatted(pattern, ms)

        private fun formatted(pattern: String, ms: Long): String {
            // SimpleDateFormat 构造时会把默认时区/语言固化下来，用户改了系统时区或语言后，
            // 旧实例仍按老口径格式化（跨零点时直接差一天）。缓存键带上这两项，
            // 设置一变就换新实例，旧的自然被淘汰。
            val zone = TimeZone.getDefault()
            val locale = Locale.getDefault()
            val key = pattern + '|' + zone.id + '|' + locale.toLanguageTag()
            val cache = formatters.get() ?: HashMap<String, SimpleDateFormat>(4).also { formatters.set(it) }
            val formatter = cache.getOrPut(key) {
                SimpleDateFormat(pattern, locale).apply { timeZone = zone }
            }
            return formatter.format(Date(ms))
        }

        /**
         * 已格式化成字符串的时间（`yyyy/MM/dd HH:mm:ss`）→ 宫格口径。
         *
         * FolderCard 只带显示字符串、没有时间戳，只能从字符串反推：日期是今天且带时间，
         * 就给时间部分；否则只留日期部分。不是日期形状的文本（如群晖共享卡的副标题）
         * 原样返回，别把「2 天前更新」按空格切成「2」。
         */
        fun formatGridText(text: String, nowMs: Long = System.currentTimeMillis()): String {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return ""
            val datePart = trimmed.substringBefore(" ").trim()
            if (!dateShape.matches(datePart)) return trimmed
            val timePart = trimmed.substringAfter(" ", "").trim()
            val today = formatDate(nowMs)
            return if (timePart.isNotEmpty() && datePart == today) timePart else datePart
        }

        private val dateShape = Regex("""\d{4}/\d{2}/\d{2}""")

        /** 详情弹窗用：日期与时间都给全（`yyyy/MM/dd HH:mm:ss`）。 */
        fun formatFull(ms: Long): String {
            if (ms <= 0) return ""
            return SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.getDefault()).format(Date(ms))
        }

        /** 分区标题用：本年度可省略年份（MM/dd），跨年才带年份。 */
        fun formatDateShort(ms: Long): String {
            if (ms <= 0) return ""
            val now = Calendar.getInstance()
            val then = Calendar.getInstance().apply { timeInMillis = ms }
            val sameYear = now.get(Calendar.YEAR) == then.get(Calendar.YEAR)
            return if (sameYear) SimpleDateFormat("MM/dd", Locale.getDefault()).format(Date(ms))
            else SimpleDateFormat("yyyy/MM/dd", Locale.getDefault()).format(Date(ms))
        }

        /**
         * 解压目标路径校验（zip-slip 防护，纯规则可单测）：
         * 先 canonical 化消掉 ../ 与符号链接，再要求目标严格落在 root 目录内部。
         * 越界条目（如 ../evil、a/../../evil）返回 null，由调用方拒绝。
         */
        fun safeExtractTarget(root: File, entryName: String): File? {
            val rootPath = root.canonicalFile.path
            val target = File(root, entryName).canonicalFile
            return if (target.path.startsWith(rootPath + File.separator)) target else null
        }

        /**
         * 按冲突策略算出真正要写的路径；返回 null 表示这一条跳过。
         *
         * [exists] 由调用方注入（生产环境是 `File.exists`），这样单测不用造真实文件。
         * KEEP_BOTH 的命名规格是 `报告.docx` → `报告 (1).docx`：
         * 点号在最前面时（`.gitignore`）不算扩展名，避免拼出 `(1).gitignore` 这种怪名。
         */
        fun conflictTarget(
            target: File,
            conflict: ExtractConflict,
            exists: (File) -> Boolean
        ): File? {
            if (conflict == ExtractConflict.OVERWRITE || !exists(target)) return target
            if (conflict == ExtractConflict.SKIP) return null
            val dir = target.parentFile
            val name = target.name
            val dot = name.lastIndexOf('.')
            val base = if (dot > 0) name.substring(0, dot) else name
            val ext = if (dot > 0) name.substring(dot) else ""
            var index = 1
            while (true) {
                val candidate = File(dir, "$base ($index)$ext")
                if (!exists(candidate)) return candidate
                index++
                // 一万个重名还没撞到空位基本只可能是病态目录，直接放弃而不是死循环。
                if (index > 9_999) return null
            }
        }

        /** 中文 Windows 的默认代码页，读 GBK 压缩包条目名用。 */
        internal val GBK: Charset = Charset.forName("GBK")

        fun mimeOf(name: String): String {
            val ext = name.substringAfterLast('.', "").lowercase()
            val known = when (ext) {
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                "gif" -> "image/gif"
                "webp" -> "image/webp"
                "mp4" -> "video/mp4"
                "mkv" -> "video/x-matroska"
                "mp3" -> "audio/mpeg"
                "m4a" -> "audio/mp4"
                "flac" -> "audio/flac"
                "pdf" -> "application/pdf"
                "apk" -> "application/vnd.android.package-archive"
                "zip" -> "application/zip"
                // **.md 归到纯文本**：与 AppViewModelOpen.mimeFromName 的口径保持一致。
                // 这里不补的话，MimeTypeMap 对 md 返回 null，.md 在列表里会被当成
                // application/octet-stream（未知类型），与「打开方式」用的 MIME 脱节，
                // 同一个文件在两处读成两种类型。
                "md", "markdown" -> "text/plain"
                else -> null
            }
            if (known != null) return known
            // 以前这里直接回落 application/octet-stream，于是 .txt / .docx 在「打开方式」
            // 里全被归成一个「未知类型文件」，记住的默认应用也跟着串。改用系统扩展名表，
            // 认不出来的才真的算未知（JVM 单测里 MimeTypeMap 是桩，会安全地返回 null）。
            return runCatching {
                android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            }.getOrNull() ?: "application/octet-stream"
        }
    }
}

fun formatTb(value: Double): String = String.format(Locale.US, "%.2f TB", value)
fun formatGb(value: Double): String = String.format(Locale.US, "%.1f GB", value)

/** 清空回收站的结果：真删掉几项、几项没删掉（被占用 / 只读）。 */
data class EmptyRecycleResult(val removed: Int, val failed: Int)

/** 回收站条目名的随机源。顶层只建一次——`SecureRandom` 的初始化不便宜。 */
private val recycleRandom = SecureRandom()

/**
 * 12 位随机 hex，用作回收站条目的落盘名。
 *
 * 不带原文件名与扩展名：既避免撞名，也让按扩展名归类扫盘的清理软件认不出来。
 * 48 bit 的空间配合调用方的 `exists()` 查重足够，且不掺时间戳——系统时间回拨也不会退化。
 */
internal fun randomRecycleId(): String {
    val bytes = ByteArray(6)
    recycleRandom.nextBytes(bytes)
    val sb = StringBuilder(12)
    bytes.forEach { sb.append((it.toInt() and 0xff).toString(16).padStart(2, '0')) }
    return sb.toString()
}

/**
 * 在 [dir] 里找一个不重名的落点：`报告.docx` → `报告 (1).docx`。
 *
 * 命名风格与解压「两份都留」保持一致。还原时用它替代固定拼 `(恢复 1)`：
 * 那份也存在时会把用户的文件顶掉，而覆盖等于又删了一次。
 */
/**
 * 还原时「原位置已经有同名文件了吗」—— 有就收敛，不再搬第二份。
 *
 * ## 为什么这条判据要独立成函数
 *
 * 单条还原与批量还原是两条代码路径，之前**批量漏了这一步**：
 * 单条会收敛成一份，批量却直接 `restoreRecycle` → 每次搬出 `xxx (1).jpg`。
 * 用户报的「视频和图片还原都会产生重复文件」在多选还原时 100% 复现。
 * 抽成一处实现，两条路径共用，避免再漏。
 *
 * ## 为什么只判「存在同名」而不比大小 / 宽高
 *
 * 用户 2026-12-17：「图片会消除感叹号标记，视频不会」。旧判定要求
 * 「文件名一致 + 不超过原大小 1.05 倍」，视频被相册转码后体积变化大 → 判成
 * 「不是同一份」→ 照常搬出第二份。而还原的语义就是「让这个文件回到原位置」，
 * 目的地已经有同名文件，就不该再产生一份副本。
 *
 * 必须**同名**才收敛：不同名说明原位置那份是另一个文件（用户另存的同名改件），
 * 照常搬出并改名才是对的。
 *
 * @param originalPath 回收站条目记录的原路径
 * @param name 回收站条目记录的原文件名
 */
internal fun sameNameAlreadyAt(originalPath: String, name: String): Boolean {
    if (originalPath.isBlank() || name.isBlank()) return false
    val live = File(originalPath)
    return live.isFile && live.name == name
}


internal fun uniqueTargetFile(dir: File, name: String): File {
    val direct = File(dir, name)
    if (!direct.exists()) return direct
    val dot = name.lastIndexOf('.')
    val base = if (dot > 0) name.substring(0, dot) else name
    val ext = if (dot > 0) name.substring(dot) else ""
    var index = 1
    while (true) {
        val candidate = File(dir, "$base ($index)$ext")
        if (!candidate.exists()) return candidate
        index++
        // 一万个重名还没撞到空位基本只可能是病态目录，直接返回当前候选而不是死循环
        if (index > 9_999) return candidate
    }
}

/**
 * 搬一个老回收站目录到 [target]：数据文件与同名 `.meta` 成对搬，搬完才删旧目录。
 *
 * 放在类外、不碰 Context，是为了能用临时目录做单测——迁移一旦出错就是用户数据丢失，
 * 而冲突改名、只剩孤儿清单这些分支靠真机点几下覆盖不到。
 */
internal fun migrateLegacyRecycleDir(legacy: File, target: File) {
    if (!legacy.isDirectory || legacy.absolutePath == target.absolutePath) return
    val items = legacy.listFiles().orEmpty()
    if (items.isEmpty()) {
        legacy.delete()
        return
    }
    // 只按数据文件分组：一个条目 = 数据文件 + 同名 .meta，分开搬会出现「有文件没清单」的孤儿。
    // 数据文件原名本身以 `.meta` 结尾时，靠「有没有 X.meta.meta 配对」区分，别把数据当索引跳过。
    val names = items.mapTo(HashSet(items.size)) { it.name }
    fun isIndex(f: File): Boolean =
        f.isFile && f.name.endsWith(RECYCLE_META_SUFFIX) && !names.contains(f.name + RECYCLE_META_SUFFIX)
    items.filterNot { isIndex(it) || it.name == NO_MEDIA }.forEach { data ->
        val id = data.name
        // 目标侧已有同一 id（之前搬过一半）：换一个新 id，否则旧目录永远删不掉。
        var newId = id
        var n = 1
        while (File(target, newId).exists() || File(target, "$newId$RECYCLE_META_SUFFIX").exists()) {
            newId = "$id ($n)"
            n++
        }
        moveRecycleEntry(data, File(target, newId))
        File(legacy, "$id$RECYCLE_META_SUFFIX").takeIf { it.exists() }
            ?.let { moveRecycleEntry(it, File(target, "$newId$RECYCLE_META_SUFFIX")) }
    }
    // 数据文件早已丢失、只剩孤立清单：一并搬走，别把旧目录钉住导致卸载后残留。
    legacy.listFiles().orEmpty().forEach { left ->
        if (left.name != NO_MEDIA) moveRecycleEntry(left, File(target, left.name))
    }
    // 旧目录里的 .nomedia 没有迁移价值（新目录自己会写一份）。留着会让
    // `moveRecycleEntry` 因目标已存在而跳过它，旧目录就永远非空、删不掉。
    File(legacy, NO_MEDIA).takeIf { it.exists() }?.delete()
    // 全部搬完才删旧目录：有残留就留着，下次再试，不丢内容。
    if (legacy.listFiles().isNullOrEmpty()) legacy.delete()
}

/**
 * 复制文件/目录并保留修改时间（跨卷回退路径用）。
 * copyTo / copyRecursively 不带走 mtime，还原后修改时间会变成当前时间
 * （用户 2026-12-17：还原文件或文件夹会修改其修改时间）。
 */
internal fun copyPreservingLastModified(src: File, dest: File) {
    if (src.isDirectory) {
        dest.mkdirs()
        src.listFiles().orEmpty().forEach { child ->
            copyPreservingLastModified(child, File(dest, child.name))
        }
        // 目录自身的 mtime 最后再写，避免被内部子项的写入刷新。
        src.lastModified().takeIf { it > 0 }?.let { dest.setLastModified(it) }
    } else {
        src.copyTo(dest, overwrite = false)
        src.lastModified().takeIf { it > 0 }?.let { dest.setLastModified(it) }
    }
}

/**
 * 把 [source] 目录的内容逐项并入已存在的 [target] 目录（还原同名文件夹用）。
 *
 * - 目标没有同名项：直接搬过去（[moveRecycleEntry] 优先 renameTo，同卷不复制）；
 * - 两边都是目录：递归合并；
 * - 同名文件（或类型冲突）：搬到唯一名 `X (1).ext`，**不覆盖**现有内容；
 * - 搬空的源目录与空子目录顺手删掉；调用方靠 `source.exists()` 判断是否还有没搬成的。
 *
 * 放顶层是为了能用临时目录直接单测：还原时的合并/改名分支真机不好覆盖，
 * 一旦搬错就是丢用户数据。
 */
internal fun mergeDirectoryInto(source: File, target: File) {
    if (!source.isDirectory || !target.isDirectory) return
    for (child in source.listFiles().orEmpty()) {
        val dest = File(target, child.name)
        when {
            !dest.exists() -> moveRecycleEntry(child, dest)
            child.isDirectory && dest.isDirectory -> {
                mergeDirectoryInto(child, dest)
                if (child.exists() && child.listFiles().orEmpty().isEmpty()) child.delete()
            }
            else -> moveRecycleEntry(child, uniqueTargetFile(target, child.name))
        }
    }
    if (source.exists() && source.listFiles().orEmpty().isEmpty()) source.delete()
}

/** 同卷 rename 优先（瞬时），失败才退化复制 + 删源。 */
internal fun moveRecycleEntry(src: File, dest: File) {
    if (dest.exists()) return
    if (src.renameTo(dest)) return
    runCatching {
        // overwrite = false：调用方保证 dest 不存在，真撞上时宁可失败也不覆盖
        copyPreservingLastModified(src, dest)
    }.onSuccess {
        // 删源失败就回滚 dest，否则源和 dest 各留一份（迁移、还原都会重复显示）。
        if (!deleteTreeStrict(src)) deleteTreeStrict(dest)
    }.onFailure {
        deleteTreeStrict(dest)
    }
}

/**
 * 把一条移入回收站；只有「源已确实消失、副本已落到回收站」才返回 true。
 *
 * 快路径是同卷 rename（瞬时、原位置立即消失）。rename 失败（跨挂载点、FUSE 限制、
 * 源目录被占用）时，旧实现先复制进可见回收站再删源，删不掉就回滚；但回滚只用了
 * `runCatching`，没检查删除结果，回滚失败会在 `.trash` 里留下无索引的孤儿副本，
 * 又被 [readRecycleRoot] 认领显示——用户看到「报权限问题，回收站有、原位置也有」。
 *
 * 现在先复制到回收站同父目录下的隐藏暂存区 `.trash-pending`，只有源删除成功后
 * 才把副本 rename 到正式条目；任何失败路径下可见回收站都不会出现双份副本。
 */
internal fun moveEntryIntoRecycle(
    dir: File,
    source: File,
    id: String,
    originalPath: String,
    name: String,
    isDir: Boolean,
    size: Long,
    modifiedAt: Long
): Boolean {
    val target = File(dir, id)
    if (!source.renameTo(target)) {
        val pendingDir = File(dir.parentFile, ".trash-pending").apply { mkdirs() }
        runCatching {
            val marker = File(pendingDir, NO_MEDIA)
            if (!marker.exists()) marker.createNewFile()
        }
        val pending = File(pendingDir, id)
        if (!copyEntry(source, pending, isDir)) {
            deleteTreeStrict(pending)
            return false
        }
        if (!deleteTreeStrict(source)) {
            // 源删不掉（无权限 / 被占用）：清掉暂存副本，绝不在回收站留下副本
            deleteTreeStrict(pending)
            return false
        }
        if (!pending.renameTo(target)) {
            if (!copyEntry(pending, target, isDir)) {
                // 源已删，尽量把副本放回原位置，避免数据丢失
                copyEntry(pending, source, isDir)
                return false
            }
            deleteTreeStrict(pending)
        }
    }
    // 走到这里数据已经在回收站里（rename 成功或复制完成），删除本身算成功。
    // `.meta` 只是索引：写失败时 readRecycleRoot 会按孤儿数据认领显示，
    // 不能因为索引写失败把「已移走」判成失败——否则界面保留原条目却打不开，
    // 回收站里又确实有这一份，正是「回收站有文件、本地也有文件、打不开」。
    writeRecycleMeta(dir, id, originalPath, name, isDir, size, modifiedAt = modifiedAt)
    return true
}

/** 逐项复制文件或目录；overwrite = false，目标已存在时判失败。 */
internal fun copyEntry(from: File, to: File, isDir: Boolean): Boolean = runCatching {
    if (isDir) LocalRepository.copyDirectoryTree(from, to)
    else {
        from.copyTo(to, overwrite = false)
        true
    }
}.getOrDefault(false)

/**
 * 严格删除文件或目录树：所有子项都删掉才返回 true，遇到失败立即停止，
 * 避免像 `File.deleteRecursively()` 那样忽略部分失败、或继续破坏剩余子项。
 */
internal fun deleteTreeStrict(file: File): Boolean {
    if (!file.exists()) return true
    if (file.isFile) return file.delete()
    if (!file.isDirectory) return false
    val children = file.listFiles() ?: return false
    if (children.any { !deleteTreeStrict(it) }) return false
    return file.delete()
}

/**
 * 写条目索引；失败只记日志，不阻塞删除。
 *
 * 数据文件此时已经在回收站里了，[readRecycleRoot] 会把它认领成占位条目，
 * 用户至少能看到、能还原。反倒是为了写索引去回滚一次大文件搬运更糟。
 *
 * 放类外是为了能直接拿临时目录做单测——认领、无主索引这些分支真机点不出来。
 */
internal fun writeRecycleMeta(
    dir: File,
    id: String,
    originalPath: String,
    name: String,
    isDir: Boolean,
    size: Long,
    deletedAt: Long = System.currentTimeMillis(),
    modifiedAt: Long = 0L
): Boolean = runCatching {
    File(dir, "$id$RECYCLE_META_SUFFIX").writeText(
        listOf(
            originalPath, name, deletedAt.toString(), isDir.toString(),
            size.toString(), modifiedAt.toString()
        ).joinToString("\n"),
        Charsets.UTF_8
    )
    true
}.getOrElse {
    android.util.Log.w("LocalRepository", "回收站索引写入失败：$id", it)
    false
}

/**
 * 读一个回收站目录。
 *
 * 正常条目读 `.meta`；有数据没索引的认领成占位条目（meta 写失败、或被人删了 meta）；
 * 有索引没数据的直接清掉——否则 `.trash` 里会越攒越多几百字节的无主索引。
 */
internal fun readRecycleRoot(root: File): List<RecycleItem> {
    val files = root.listFiles().orEmpty()
    val names = files.mapTo(HashSet(files.size)) { it.name }
    // 旧版落盘名是 `时间戳_下标_原名`。用户删的文件本身就叫 `照片.meta` 时，数据文件名
    // 也以 `.meta` 结尾，旁边还有一份 `….meta.meta`。只按后缀分类会把它当成索引文件删掉，
    // 用户的文件就这么没了——所以只有「没有 `X.meta.meta` 配对」的 `.meta` 才算索引。
    fun isIndex(f: File): Boolean =
        f.isFile && f.name.endsWith(RECYCLE_META_SUFFIX) &&
            !names.contains(f.name + RECYCLE_META_SUFFIX)
    val data = files
        .filter { it.name != NO_MEDIA && !isIndex(it) }
        .associateBy { it.name }
    val metas = files.filter { isIndex(it) }
    val out = mutableListOf<RecycleItem>()
    val indexed = HashSet<String>(metas.size)
    metas.forEach { meta ->
        val id = meta.name.removeSuffix(RECYCLE_META_SUFFIX)
        val trash = data[id]
        if (trash == null) {
            runCatching { meta.delete() }
            return@forEach
        }
        // 索引读不出来（被截断、格式坏了）也交给后面的认领分支：
        // 数据文件还在，不能因为一份坏索引就让它变成看不见的占用。
        val item = readIndexedItem(meta, trash)
        if (item != null) {
            indexed += id
            out += item
        }
    }
    data.forEach { (name, trash) ->
        if (name !in indexed) out += adoptRecycleItem(root, name, trash)
    }
    return out
}

private fun readIndexedItem(meta: File, trash: File): RecycleItem? = runCatching {
    val lines = meta.readLines(Charsets.UTF_8)
    if (lines.size < 5) return@runCatching null
    val isFolder = lines[3].toBoolean()
    RecycleItem(
        id = meta.name.removeSuffix(RECYCLE_META_SUFFIX),
        name = lines[1],
        originalPath = lines[0],
        trashPath = trash.absolutePath,
        deletedAt = lines[2].toLong(),
        isFolder = isFolder,
        sizeBytes = lines[4].toLong(),
        // 清单 14a：本地回收站文件夹显示子项数量。
        childCount = if (isFolder && trash.isDirectory) childCountOf(trash) else 0,
        // 第 6 行是修改时间（旧版索引只有 5 行）；没有就退回数据文件自身的 mtime。
        modifiedAt = lines.getOrNull(5)?.toLongOrNull()?.takeIf { it > 0 }
            ?: trash.lastModified().takeIf { it > 0 }
            ?: lines[2].toLong()
    )
}.getOrNull()

/**
 * 认领一条没有索引的数据文件。
 *
 * 新条目是随机名，里面没有任何原名信息，只能给占位名；旧版命名
 * `时间戳_下标_原名` 还能用正则把原名和删除时间捞回来。
 * 原路径一律留空——还原时会回落到下载目录。
 */
private fun adoptRecycleItem(root: File, name: String, trash: File): RecycleItem {
    val isFolder = trash.isDirectory
    val legacy = if (isFolder) null else LEGACY_RECYCLE_NAME.matchEntire(name)
    val deletedAt = legacy?.groupValues?.get(1)?.toLongOrNull()?.takeIf { it > 0 }
        ?: trash.lastModified().takeIf { it > 0 }
        ?: System.currentTimeMillis()
    val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date(deletedAt))
    val displayName = legacy?.groupValues?.get(3)?.takeIf { it.isNotBlank() }
        ?: if (isFolder) "恢复的文件夹_$stamp" else "恢复的文件_$stamp"
    val size = if (isFolder) 0L else trash.length()
    val modified = trash.lastModified().takeIf { it > 0 } ?: deletedAt
    // 补一份索引固化下来，下次按正常条目读，不必每次都重新推断
    writeRecycleMeta(root, name, "", displayName, isFolder, size, deletedAt, modifiedAt = modified)
    return RecycleItem(
        id = name,
        name = displayName,
        originalPath = "",
        trashPath = trash.absolutePath,
        deletedAt = deletedAt,
        isFolder = isFolder,
        sizeBytes = size,
        childCount = if (isFolder) childCountOf(trash) else 0,
        modifiedAt = modified
    )
}

/** 文件夹条目里的子项数；`.nomedia` 不算。 */
private fun childCountOf(dir: File): Int =
    dir.listFiles()?.count { it.name != NO_MEDIA } ?: 0

/** 条目的索引文件：永远与数据文件同目录同名，只有后缀不同。 */
private fun metaOfRecycleItem(item: RecycleItem): File {
    val data = File(item.trashPath)
    return File(data.parentFile, "${data.name}$RECYCLE_META_SUFFIX")
}
