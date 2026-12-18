package com.yaoahos.myfilebox.android.data

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.net.Uri
import android.provider.MediaStore

/**
 * 把「被云同步放回来的图片 / 视频」交给**相册应用**打开，以便在相册里完成真正的删除。
 *
 * 完全移植自 MyPurePlayer 的 `GalleryLink`（2026-12-14 本机 dumpsys 实测结论）：
 *
 *  · 小米相册（`com.miui.gallery`）真正接收单条内容的是
 *    `com.android.camera.action.REVIEW`（`MediaStore.ACTION_REVIEW` 是它的官方常量）；
 *  · `android.intent.action.VIEW` 那一组只接 **目录**类型，用 `VIEW + video/mp4`
 *    匹配不到相册，会落到视频播放器或相册首页——这正是「点了只是回到相册首页」的成因；
 *  · 正确路径是 `REVIEW + content URI + 指定相册包名`。
 *
 * `REVIEW` 不是 CTS 强制项，别的 ROM 可能没注册，所以它是「先探测再用」，
 * 探测不到才退化成相册首页，并**如实告诉调用方走到了哪一级**。
 *
 * 与 MyPurePlayer 的差异只有一处：它只处理视频，这里同时处理图片与视频——
 * 本应用要标注的是「图片和视频删除被云备份恢复」，两种都要能跳相册处理。
 * MIME 由调用方传入，不在这里写死成视频类型。
 */
object GalleryLink {

    /** 单条查看动作：AOSP 老相机沿用下来的事实标准，多数国产相册只认这个。 */
    private const val ACTION_REVIEW_LEGACY = "com.android.camera.action.REVIEW"

    /**
     * 未知 MIME 时交给相册/系统的兜底类型。
     *
     * 注意：源码里**任何地方都不要出现星号紧跟斜杠的组合**（注释、字符串里都不行），
     * Kotlin 词法分析会把它当成块注释起始，把后面整段代码吞掉、报「Unclosed comment」。
     * 这里用拼接避开，注释也只用文字描述。
     */
    private const val MIME_ANY = "*" + "/" + "*"

    enum class Route {
        /** 用相册打开了这一条（REVIEW 命中相册，最理想） */
        ALBUM_ITEM,

        /** 用别的应用按条目打开了（不是相册，但至少是这条文件） */
        ITEM,

        /** 只打开了相册首页，没有定位到该文件 */
        GALLERY,

        /** 一个都没成功 */
        NONE
    }

    /**
     * 一个能接收该文件的**相册类**应用。
     *
     * 只列相册：用户点这个入口的目的就是去相册删掉它，把播放器、转码工具
     * 也列出来只是噪音。
     */
    data class AlbumApp(
        val label: String,
        val packageName: String,
        /** 该应用是否注册了单条 REVIEW（能直接打开那一条，否则只能开首页） */
        val supportsItem: Boolean
    )

    /**
     * 用**指定相册**打开这一条。
     *
     * @param mediaUri    该文件的 `content://media/...`；为空表示媒体库还没收录，
     *                    这时只能打开相册首页。
     * @param packageName 用户选定的相册包名；null 表示自动挑一个最合适的。
     */
    fun openInAlbum(context: Context, mediaUri: String?, mime: String?, packageName: String? = null): Route {
        val app = packageName ?: preferredAlbum(context, mime)?.packageName
        // ① 指定了相册且它注册了 REVIEW：直接单条打开
        if (app != null && mediaUri != null && startReview(context, mediaUri, mime, app)) {
            return Route.ALBUM_ITEM
        }
        // ② 没指定相册（或指定的不支持）：交给系统自己挑 REVIEW 的处理者
        if (mediaUri != null && startReview(context, mediaUri, mime, null)) {
            return Route.ALBUM_ITEM
        }
        // ③ 退化成相册首页（指定了哪个应用就开哪个）
        if (openGalleryHome(context, app)) return Route.GALLERY
        return Route.NONE
    }

    /**
     * 用**指定的应用**打开（用户在说明卡里点选的那个相册）。
     *
     * 先试 REVIEW（这才是相册能吃到的动作），失败再试 VIEW，都不行就开该应用首页 ——
     * 因为相册的 VIEW 只接目录类型，光用 VIEW 打不开「那一条」。
     */
    fun openWith(context: Context, mediaUri: String?, mime: String?, packageName: String): Route {
        if (mediaUri != null && startReview(context, mediaUri, mime, packageName)) {
            return Route.ALBUM_ITEM
        }
        if (mediaUri != null && startView(context, mediaUri, mime, packageName)) {
            return Route.ITEM
        }
        if (openGalleryHome(context, packageName)) return Route.GALLERY
        return Route.NONE
    }

    /** `com.android.camera.action.REVIEW`（必要时 `MediaStore.ACTION_REVIEW`）。 */
    private fun startReview(context: Context, uri: String, mime: String?, target: String?): Boolean {
        if (!uri.startsWith("content://")) return false
        val actions = buildList {
            add(ACTION_REVIEW_LEGACY)
            // MediaStore.ACTION_REVIEW 是 API 29 常量，低版本引用会崩
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                add(MediaStore.ACTION_REVIEW)
            }
        }
        for (action in actions) {
            val ok = runCatching {
                val parsed = Uri.parse(uri)
                val intent = Intent(action).apply {
                    setDataAndType(parsed, mime ?: MIME_ANY)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    clipData = ClipData.newRawUri("", parsed)
                    if (target != null) setPackage(target)
                }
                context.startActivity(intent)
                true
            }.getOrElse { false }
            if (ok) return true
        }
        return false
    }

    /** 通用 `ACTION_VIEW`，可指定包名。 */
    private fun startView(context: Context, uri: String, mime: String?, target: String?): Boolean =
        runCatching {
            val parsed = Uri.parse(uri)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(parsed, mime ?: MIME_ANY)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                clipData = ClipData.newRawUri("", parsed)
                if (target != null) setPackage(target)
            }
            context.startActivity(intent)
            true
        }.getOrElse { false }

    /** 相册首页：`ACTION_MAIN` + `CATEGORY_APP_GALLERY`。 */
    private fun openGalleryHome(context: Context, target: String?): Boolean {
        val base = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_APP_GALLERY)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .let { if (target != null) it.setPackage(target) else it }
        return runCatching { context.startActivity(base); true }.getOrDefault(false)
    }

    /**
     * 这台设备上所有**相册类**应用。
     *
     * 按 REVIEW 与 `CATEGORY_APP_GALLERY` 两类特征探测，再按包名/名称里的相册关键词过滤。
     * 每条都带 [AlbumApp.supportsItem]：注册了 REVIEW 的才能直接打开那一条，
     * 否则只能开首页，调用方据此决定说法。
     *
     * **必须在后台调用**：`queryIntentActivities` 是 PackageManager 查询。
     */
    fun albumApps(context: Context, mime: String?): List<AlbumApp> = runCatching {
        val pm = context.packageManager
        val type = mime ?: MIME_ANY
        val supportsItem = HashSet<String>()

        // 用 REVIEW 探测「能单条打开」的应用
        val reviewIntents = buildList {
            add(Intent(ACTION_REVIEW_LEGACY).apply { setDataAndType(DUMMY_URI, type) })
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                add(Intent(MediaStore.ACTION_REVIEW).apply { setDataAndType(DUMMY_URI, type) })
            }
        }
        val reviewInfos: List<ResolveInfo> = reviewIntents.flatMap {
            runCatching { pm.queryIntentActivities(it, 0) }.getOrDefault(emptyList())
        }.onEach { supportsItem.add(it.activityInfo.packageName) }

        // 用相册首页探测「相册类应用」（有些相册不注册 REVIEW）
        val homeInfos: List<ResolveInfo> = runCatching {
            pm.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_GALLERY),
                0
            )
        }.getOrDefault(emptyList())

        (reviewInfos + homeInfos)
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                val label = runCatching { info.loadLabel(pm).toString() }.getOrNull()
                    ?.ifBlank { null } ?: pkg
                AlbumApp(label, pkg, pkg in supportsItem)
            }
            .filter { isAlbumLike(it.packageName, it.label) }
            .distinctBy { it.packageName }
            // 能单条打开的排前面：点进去就能看到那条，体验最好
            .sortedByDescending { it.supportsItem }
    }.getOrDefault(emptyList())

    /**
     * **系统相册**：`CATEGORY_APP_GALLERY` 的系统默认处理者。
     *
     * 用户要求说明卡里「只显示系统相册一个，不用显示其它的」——
     * 列一堆第三方相册反而让人不知道点哪个，而云备份的删除动作最终都要在
     * 系统相册里完成。所以这里只取一个：
     *  · 先查系统为该类别登记的默认应用（`resolveActivity`）；
     *  · 取不到时退回 `albumApps()` 里排名第一的那个（通常是能单条打开的）。
     *
     * **必须在后台调用**：`PackageManager` 查询。
     */
    fun systemAlbum(context: Context, mime: String?): AlbumApp? {
        val pm = context.packageManager
        val home = runCatching {
            pm.resolveActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_GALLERY),
                0
            )?.activityInfo?.packageName
        }.getOrNull()
        val apps = albumApps(context, mime)
        if (home != null) {
            apps.firstOrNull { it.packageName == home }?.let { return it }
            // 系统默认相册不在相册类名单里（个别 ROM 的默认相册名字里没有关键词）：
            // 仍然按它的包名去探测它是否支持单条打开，然后直接返回。
            val supportsItem = runCatching {
                val type = mime ?: MIME_ANY
                pm.queryIntentActivities(
                    Intent(ACTION_REVIEW_LEGACY).apply { setDataAndType(DUMMY_URI, type) }, 0
                ).any { it.activityInfo?.packageName == home }
            }.getOrDefault(false)
            val label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(home, 0)).toString() }
                .getOrNull() ?: home
            return AlbumApp(label, home, supportsItem)
        }
        return apps.firstOrNull()
    }

    /** 最可能想用的那个相册：优先能单条 REVIEW 的。 */
    fun preferredAlbum(context: Context, mime: String?): AlbumApp? {
        val apps = albumApps(context, mime)
        return apps.firstOrNull { it.supportsItem } ?: apps.firstOrNull()
    }

    /**
     * 包名/名称是否看起来像相册。
     *
     * 关键词覆盖 gallery / photos / 相册 / 图库 / album / mediaviewer。
     * `documentsui`（文件管理）不算 —— 它不是相册，列出来只会让用户更迷惑。
     */
    private fun isAlbumLike(pkg: String, label: String): Boolean {
        val s = (pkg + " " + label).lowercase()
        val keys = listOf("gallery", "photos", "相册", "图库", "album", "mediaviewer")
        return keys.any { s.contains(it) }
    }

    /** 探测用的占位 URI：只是为了让 queryIntentActivities 能匹配 MIME。 */
    private val DUMMY_URI: Uri = Uri.parse("content://media/external/images/media/1")
}
