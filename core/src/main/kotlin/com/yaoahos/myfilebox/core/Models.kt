package com.yaoahos.myfilebox.core

enum class FileKind { IMAGE, VIDEO, DOCUMENT, PDF, SHEET, AUDIO, ARCHIVE, APK, FOLDER, UNKNOWN }

enum class TabKey { LOCAL, SYNO, NET }

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/**
 * A real file or folder. [path] is an absolute local path, a DSM path
 * ("/photo/2026") or a protocol path ("/team/design"). [id] is stable for
 * the current listing and can be the same path.
 */
data class FileEntry(
    val id: String,
    val name: String,
    val kind: FileKind,
    val sizeLabel: String = "",
    val timeLabel: String = "",
    val folder: String = "",
    val childCount: Int = 0,
    val path: String = "",
    val sizeBytes: Long = 0L,
    val modified: Long = 0L,
    val mime: String = ""
) {
    val isFolder: Boolean get() = kind == FileKind.FOLDER
}

data class ShareFolder(
    val key: String,
    val title: String,
    val subtitle: String,
    val count: Int,
    val items: List<FileEntry> = emptyList(),
    val path: String = ""
)

data class NetworkConnection(
    val id: String,
    val name: String,
    val protocol: String,
    val host: String,
    val port: Int,
    val path: String,
    val online: Boolean,
    val latency: Int,
    val username: String = "",
    val password: String = "",
    val secure: Boolean = false
)

data class ThemePrefs(
    val mode: ThemeMode = ThemeMode.SYSTEM,
    val accent: Long = 0xFF1F6BFF,
    /**
     * Material You 动态取色：从桌面壁纸取一套配色（Android 12+）。
     *
     * 关闭时用 [accent] 自己算深浅色方案；开启时 [accent] 仍然保留，
     * 用户随时可以切回自选色，不用重新挑一遍。
     */
    val dynamic: Boolean = false,
    /** 主题色亮度 / 饱和度调节开关：开启后把 [accent] 按下面两个倍率微调。 */
    val accentAdjustEnabled: Boolean = false,
    /** 饱和度倍率，1f = 原样；范围 0.5f ~ 1.5f。 */
    val accentSaturation: Float = 1f,
    /** 亮度倍率，1f = 原样；范围 0.5f ~ 1.5f。 */
    val accentBrightness: Float = 1f
)

/** 群晖官方共享链接（SYNO.FileStation.Sharing list/create 的结果）。 */
data class ShareLink(
    val id: String,
    val path: String,
    val url: String,
    val hasPassword: Boolean = false,
    val expireAt: Long = 0L, // 0 = 永不失效；否则为到期时间戳（毫秒）
    val invalid: Boolean = false // 链接目标已不存在 / 未返回 url
)

/**
 * 单个层级的排列与排序覆盖（关闭「排列与排序应用到所有层级」时使用）。
 *
 * 三个字段都为 null 表示该层没单独改过，回退到所在端的全局偏好；
 * 只写用户实际改过的字段，避免「只改了排序却把排列锁成默认」。
 */
data class LevelLayout(
    val viewMode: String? = null,
    val sortKey: String? = null,
    val sortDir: String? = null
)

data class AppPrefs(
    val defaultTab: TabKey = TabKey.LOCAL,
    val showLocal: Boolean = true,
    val showSyno: Boolean = true,
    val showNet: Boolean = true,
    val tabOrder: List<TabKey> = listOf(TabKey.LOCAL, TabKey.SYNO, TabKey.NET),
    val downloadFolder: String = "",
    /** 下载文件夹时同时传输的文件数，1~6；数值越大越快，但对 NAS / 弱网压力也越大。 */
    val downloadConcurrency: Int = 3,
    val theme: ThemePrefs = ThemePrefs(),
    val moduleOrder: List<String> = listOf(
        "local:categories", "local:folders",
        "syno:shares"
    ),
    val hiddenModules: Set<String> = emptySet(),
    val volumeId: String = "",
    val sectionViews: Map<String, String> = mapOf(
        "localRecent" to "list",
        "localFolders" to "grid",
        "synoShares" to "grid",
        "synoRecent" to "list"
    ),
    val viewMode: String = "grid",
    val tabViews: Map<String, String> = mapOf("local" to "grid", "syno" to "grid", "net" to "grid"),
    val favorites: Set<String> = emptySet(),
    /**
     * 是否显示隐藏文件 / 文件夹（`.` 开头的项）。
     *
     * 默认关：隐藏目录里绝大多数是应用内部产物（缩略图缓存、回收站、`.nomedia`），
     * 混在文件列表与「最近」里只会干扰浏览。开关只作用于**展示与搜索**，
     * 不影响压缩、上传等写操作（那些仍然跳过隐藏项，避免把缓存打进压缩包）。
     */
    val showHiddenFiles: Boolean = false,
    val sortKey: String = "name",
    val sortDir: String = "asc",
    /** 每个底栏独立的排序：key = "local_key"/"local_dir"/"syno_key"/…，空 = 用全局 sortKey/sortDir。 */
    val tabSorts: Map<String, String> = emptyMap(),
    /**
     * 排列与排序是否应用到所有层级。默认开（保持原有行为：同一端内的目录共用该端偏好）。
     * 关闭后每个目录独立保存自己的排列与排序，见 [LevelLayout]。
     */
    val layoutAllLevels: Boolean = true,
    /** 逐层排列与排序覆盖：key = "local:<path>" / "syno:<server>:<location>" / "net:<netId>:<location>"。 */
    val levelLayouts: Map<String, LevelLayout> = emptyMap(),
    val recycleDays: Int = 30,
    /**
     * 在线打开 / 预览产生的本机缓存保留天数：0 = 永不自动清理。
     * 缓存目录是 cacheDir 下的 open-* / preview-* / thumbs / uploads。
     */
    val cacheKeepDays: Int = 7,
    /** 本地文件 8 个分类的展示顺序（清单 4）：分类名列表，空 = 默认顺序。 */
    val categoryOrder: List<String> = emptyList(),
    /**
     * 首页分类卡片是否展开。与排序、展示样式一样属于视图偏好：
     * 切页、切底栏、进程重建后都要保持，只有用户主动收起才变回默认。
     */
    val categoryExpanded: Boolean = false,
    /**
     * 「始终用某个应用打开」的记忆：key = audio / video / image / 具体 mime，value = 包名。
     * 空 = 每次都弹「打开方式」让用户选。
     */
    val openDefaults: Map<String, String> = emptyMap(),
    /**
     * 更新渠道：默认 Gitee（国内直连），可切到 GitHub（Releases）；
     * 检查更新与下载失败时都会自动回退另一渠道。键名 `gitee` / `github`。
     */
    val updateChannel: String = "gitee"
)

/**
 * 有效启动页：用户设置的默认页若仍可见就用它，否则退到第一个可见页，
 * 再退到本地文件。冷启动、导入配置、返回到首页三条路径必须共用这一口径，
 * 否则会出现「从群晖一路返回却落到本地文件」这类与默认启动页不符的行为。
 */
fun effectiveDefaultTab(prefs: AppPrefs): TabKey {
    val visible = prefs.tabOrder.filter {
        when (it) {
            TabKey.LOCAL -> prefs.showLocal
            TabKey.SYNO -> prefs.showSyno
            TabKey.NET -> prefs.showNet
        }
    }
    return if (prefs.defaultTab in visible) prefs.defaultTab
    else visible.firstOrNull() ?: TabKey.LOCAL
}

data class RecycleItem(
    val id: String,
    val name: String,
    val originalPath: String,
    val trashPath: String,
    val deletedAt: Long,
    val sizeBytes: Long,
    val isFolder: Boolean,
    val childCount: Int = 0,
    /**
     * 文件 / 文件夹原本的修改时间（毫秒）。
     *
     * 与 [deletedAt] 不同：本地条目在删除入回收站前记下，群晖条目取
     * File Station 返回的 mtime。老版本落盘的条目没有这份信息时为 0，
     * 详情里以「—」显示，不能拿删除时间冒充。
     */
    val modifiedAt: Long = 0L
)

data class Volume(
    val id: String,
    val name: String,
    val usedTb: Double,
    val totalTb: Double,
    val percent: Int,
    val type: String
)

data class Session(
    val server: String,
    val account: String,
    val name: String,
    val nas: String,
    val mode: String,
    val sid: String = "",
    /** DSM 7 的 CSRF 令牌：登录时带 enable_syno_token=yes 获得，写操作（上传/新建/删除）必须带。 */
    val synoToken: String = "",
    val https: Boolean = true,
    /** Resolved base URL used for API calls (QuickConnect may resolve to a LAN/DDNS host). */
    val endpoint: String? = null
)

data class FolderCard(
    val name: String,
    val meta: String,
    val kind: FileKind,
    val path: String = "",
    val date: String = "",
    val count: Int = 0
)

/** Helpers shared by the UI and data layer. */
object FileKinds {
    val imageExt = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "svg")
    val videoExt = setOf("mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v", "ts", "3gp")
    val audioExt = setOf("mp3", "flac", "wav", "aac", "m4a", "ogg", "opus", "wma", "ape")
    val docExt = setOf("doc", "docx", "txt", "md", "rtf", "pages", "odt")
    val sheetExt = setOf("xls", "xlsx", "csv", "numbers", "ods")
    val archiveExt = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "iso")
    val apkExt = setOf("apk", "apks", "xapk")

    fun of(name: String): FileKind {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            in imageExt -> FileKind.IMAGE
            in videoExt -> FileKind.VIDEO
            in audioExt -> FileKind.AUDIO
            in docExt -> FileKind.DOCUMENT
            in sheetExt -> FileKind.SHEET
            in archiveExt -> FileKind.ARCHIVE
            in apkExt -> FileKind.APK
            "pdf" -> FileKind.PDF
            else -> FileKind.UNKNOWN
        }
    }
}
