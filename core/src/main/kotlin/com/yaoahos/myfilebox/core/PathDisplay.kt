package com.yaoahos.myfilebox.core

/**
 * 内部存储根目录（`/storage/emulated/0`）唯一的用户可见名。
 *
 * 全应用只认这一个叫法：面包屑、文件夹选择器、搜索位置、详情「所在位置」、提示文案
 * 全部用它。以前有的地方叫「根目录」、有的叫「内部存储」，同一个位置出现两个名字，
 * 用户会以为是两个不同的目录。
 */
const val STORAGE_ROOT_LABEL = "内部存储"

/**
 * 面包屑第一层：模块名，三个模块（底栏三个 Tab）对称。
 *
 * 第一层只说「这是哪个模块」，第二层起才是用户真正走过的东西——本地是首页里的
 * 文件夹、网络是连接名、群晖是共享文件夹。不要再往中间插「网络存储」「群晖 NAS」
 * 「内部存储」这类结构层：它们既不是页面，点了也回不去，只会把面包屑挤成
 * 「网络存储 › 网络文件 › 我的群晖 › WebDAV › Backup」这种谁也读不懂的长串。
 *
 * [STORAGE_ROOT_LABEL] 是**根目录**的名字（用在「所在位置」「已解压到」），
 * 不是模块名；两者别混用。
 */
const val MODULE_LABEL_LOCAL = "本地文件"
const val MODULE_LABEL_SYNO = "群晖文件"
const val MODULE_LABEL_NET = "网络文件"

/**
 * 从搜索结果钻进来的目录页，面包屑首段用这两个名字。
 *
 * 用户在这里看到的目录是「某次搜索的一条结果点进去的」，不是从模块根目录一路走下来的。
 * 若仍写「本地文件」「群晖文件」，面包屑读起来就像「我从本地文件根目录进到了这里」，
 * 而实际路径可能压根不在根目录那一支——用户明确要求区分开。
 */
const val SEARCH_LABEL_LOCAL = "本地搜索"
const val SEARCH_LABEL_SYNO = "群晖搜索"

/**
 * 面包屑首段该写什么。
 *
 * 两种状态互斥：
 * - 正常浏览：写模块名（本地文件 / 群晖文件 / 网络文件），表示「从模块根目录进来的」；
 * - 从搜索结果钻取：[drilledFromSearch] = true 时写「本地搜索 / 群晖搜索」，
 *   表示这里的目录是「某条搜索结果点进去的」，未必在根目录那一支。
 *
 * 抽成纯函数是为了能被单测直接覆盖——它决定了用户对「我在哪」的第一印象。
 * 网络位置没有服务端搜索，搜索结果只来自本地索引，不参与这个切换。
 */
fun breadcrumbModuleLabel(ctxLabel: String, drilledFromSearch: Boolean): String {
    if (!drilledFromSearch) return ctxLabel
    return when (ctxLabel) {
        MODULE_LABEL_LOCAL -> SEARCH_LABEL_LOCAL
        MODULE_LABEL_SYNO -> SEARCH_LABEL_SYNO
        else -> ctxLabel
    }
}

/**
 * 路径末段的用户可见名。
 *
 * 内部存储根目录是 `/storage/emulated/0`，末段正好是「0」。各处直接取末段当名字，
 * 就会在详情、提示、设置项里冒出「已解压到0」「所在位置 0」这类机器路径。
 * 这里统一把根目录归一成 [rootLabel]，其余情况仍取末段。
 *
 * [root] 传调用方的根目录（UI 层 `state.localRoot`，数据层 `root().absolutePath`）。
 */
fun displayLeaf(path: String, root: String, rootLabel: String = STORAGE_ROOT_LABEL): String {
    val trimmed = path.trim().trimEnd('/')
    if (trimmed.isBlank() || trimmed == "0") return rootLabel
    if (trimmed == root.trimEnd('/')) return rootLabel
    return trimmed.substringAfterLast('/').ifBlank { rootLabel }
}

/**
 * 文件所在父目录的用户可见名，供「所在位置 / 已还原到 / 已解压到」复用。
 *
 * 例如 `/storage/emulated/0/photo.jpg` → 「内部存储」，`/sdcard/A/B/x.txt` → 「B」。
 */
fun displayParent(path: String, root: String, rootLabel: String = STORAGE_ROOT_LABEL): String =
    displayLeaf(path.trim().trimEnd('/').substringBeforeLast('/'), root, rootLabel)

/** 一级上层目录：显示名 + 该层的绝对路径。 */
data class PathLevel(val name: String, val path: String)

/**
 * 一条目录路径的逐级上层（从最外层开始，不含自身）。
 *
 * 从收藏这类「集合快照」直接跳进某个目录时，面包屑原先是在来源页后面拼目标名，
 * 于是 /photo/2026/旅行 会显示成「收藏 › 旅行」——收藏不是目录，层级是错的。
 * 有了这份上层列表，才能按真实位置显示「photo › 2026 › 旅行」。
 *
 * [base] 是这一端的根：本地传存储根，网络位置传连接里填的起始路径（如 `/dav`）。
 * 摘掉 [base] 之后剩下的段才是一级级目录；只剩一段（就是根自身）时没有上层。
 * WebDAV 的条目路径是完整 URL，`scheme://host` 会先摘掉再拆，重建时原样拼回，
 * 免得「https:」被当成一级目录。
 */
fun ancestorLevels(location: String, base: String = ""): List<PathLevel> {
    val clean = location.trim().trimEnd('/')
    val root = base.trim().trimEnd('/')
    if (clean.isBlank() || clean == root) return emptyList()
    // 完整 URL：拆出 "scheme://host" 前缀，剩下的才是目录部分。
    val schemeEnd = clean.indexOf("://")
    val authority = if (schemeEnd >= 0) {
        val afterScheme = clean.substring(schemeEnd + 3)
        val slash = afterScheme.indexOf('/')
        if (slash < 0) return emptyList()
        clean.substring(0, clean.length - afterScheme.length + slash)
    } else ""
    val pathPart = clean.removePrefix(authority)
    val underRoot = root.isNotBlank() && pathPart.startsWith("$root/")
    val relative = if (underRoot) pathPart.removePrefix(root) else pathPart
    if (!relative.startsWith("/")) return emptyList()
    val segments = relative.split('/').filter { it.isNotBlank() }
    if (segments.size <= 1) return emptyList()
    var acc = if (underRoot) authority + root else authority
    return segments.dropLast(1).map { name ->
        acc = if (acc.isBlank() || acc == "/") "/$name" else "$acc/$name"
        PathLevel(name, acc)
    }
}

