package com.yaoahos.myfilebox.android.ui

import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.yaoahos.myfilebox.core.FileEntry
import com.yaoahos.myfilebox.core.FileKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 缩略图内存缓存。
 *
 * 上限按**字节**而不是条目数：条目数计数在缩略图尺寸变大或视频帧偏大时完全失真，
 * 120 张 192×192 的位图约 17MB，而同样 120 张 512 宽的图会直接吃掉上百 MB。
 * 这里按 ARGB_8888（宽×高×4）估算，封顶 16MB。
 */
private object ThumbCache {
    private val lru = object : LruCache<String, ImageBitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            value.width * value.height * 4
    }
    fun get(key: String): ImageBitmap? = lru.get(key)
    fun put(key: String, bitmap: ImageBitmap) {
        lru.put(key, bitmap)
    }
}

/**
 * 远程图片缩略图加载器：把远端文件下载到缓存后返回可解码的本地路径。
 * 由 AppRoot 注入 ViewModel 实现，列表本身不直接依赖网络层。
 */
typealias RemoteThumbLoader = suspend (FileEntry) -> String?

val LocalRemoteThumbLoader = staticCompositionLocalOf<RemoteThumbLoader?> { null }

/** 只有本地绝对路径且真实存在的图片 / 视频才能直接解码。 */
private fun localDecodable(file: FileEntry): Boolean {
    if (file.kind != FileKind.IMAGE && file.kind != FileKind.VIDEO) return false
    if (!file.path.startsWith("/")) return false
    return runCatching { File(file.path).isFile }.getOrDefault(false)
}

/** 用 inSampleSize 采样解码图片，避免把大图整张读进内存。 */
private fun decodeImage(path: String, size: Dp): ImageBitmap? = try {
    val target = (size.value * 2f).toInt().coerceAtLeast(96)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
    var sample = 1
    if (maxDim > target) {
        while (maxDim / (sample * 2) >= target) sample *= 2
    }
    val opts = BitmapFactory.Options().apply { inSampleSize = sample.coerceAtLeast(1) }
    BitmapFactory.decodeFile(path, opts)?.asImageBitmap()
} catch (t: Throwable) {
    null
}

/**
 * 取视频一帧作为缩略图。
 *
 * 两个坑：
 * 1. `getFrameAtTime()` 返回的是**解码后的原始分辨率**，一部 4K 视频单帧就是
 *    3840×2160×4 ≈ 33MB，缓存里放十来张就足以 OOM。API 27 起改用
 *    `getScaledFrameAtTime` 直接取缩放帧；26 只能取原帧再缩放。
 * 2. 缩放必须**保持画面比例**（短边缩到目标值），直接给正方形会把竖屏视频
 *    压扁——显示侧用 ContentScale.Crop，压扁的位图裁不出正确画面。
 */
private fun decodeVideo(path: String, size: Dp): ImageBitmap? {
    val target = (size.value * 2f).toInt().coerceAtLeast(96)
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(path)
        val videoW = retriever
            .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
        val videoH = retriever
            .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
        val known = videoW > 0 && videoH > 0
        // 只缩小不放大：小视频放大会变糊，还白占内存。
        val scale = if (known) (target.toFloat() / minOf(videoW, videoH)).coerceAtMost(1f) else 1f
        val targetW = (videoW * scale).toInt().coerceAtLeast(1)
        val targetH = (videoH * scale).toInt().coerceAtLeast(1)
        val frame = if (known && android.os.Build.VERSION.SDK_INT >= 27) {
            retriever.getScaledFrameAtTime(
                0L,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                targetW,
                targetH
            )
        } else {
            retriever.getFrameAtTime()?.let { raw ->
                if (!known) return@let raw
                val scaled = android.graphics.Bitmap.createScaledBitmap(raw, targetW, targetH, true)
                if (scaled !== raw) raw.recycle()
                scaled
            }
        }
        frame?.asImageBitmap()
    } catch (t: Throwable) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}

/**
 * 文件缩略图。
 * - IMAGE / VIDEO 且是本地文件：异步采样解码或取帧，视频叠加播放三角。
 * - 其它类型 / 远程文件 / 解码失败：回退到类型图标。
 * - [size] 同时作为显示尺寸、采样基准与缓存 key 的一部分；[modifier] 用于附加装饰。
 */
@Composable
fun FileThumb(
    file: FileEntry,
    size: Dp,
    modifier: Modifier = Modifier,
    dark: Boolean = false,
    /**
     * 这条被系统相册云备份放回来过：在缩略图**正中间**压一个可点的感叹号。
     *
     * 位置按用户 2026-12-15 要求：**替换视频原来的播放三角**。
     * 放在正中而不是角上，是因为正中本来就是「视频」这个属性的标记位，
     * 换上去语义连贯，也不与右上角的选中勾、行尾的收藏/更多抢位置。
     */
    restoredMark: Boolean = false,
    onRestoredMarkClick: (() -> Unit)? = null,
    /** 长按感叹号区时转发给谁。对齐 [restoredMark]：标记不能吞掉整格的长按。 */
    onRestoredMarkLongClick: (() -> Unit)? = null
) {
    val loader = LocalRemoteThumbLoader.current
    val decodable = remember(file.path, file.kind) {
        file.kind == FileKind.IMAGE || file.kind == FileKind.VIDEO
    }
    if (!decodable) {
        // 直接画图标（useThumb = false），避免再次触发 FileThumb 造成递归。
        Box(Modifier.then(modifier)) {
            IconTile(file.kind, size.value.toInt(), useThumb = false)
        }
        return
    }

    // 清单 2：缩略图底板一律用类型浅彩，深色模式也不退化成灰色 surfaceVariant。
    val plate = fileTint(file.kind).first
    val shape = RoundedCornerShape((size.value * 0.14f).coerceIn(6f, 18f).dp)
    val cacheKey = "${file.path}@${size.value}"

    var bitmap by remember(cacheKey) { mutableStateOf(ThumbCache.get(cacheKey)) }
    LaunchedEffect(cacheKey) {
        val cached = ThumbCache.get(cacheKey)
        if (cached != null) {
            bitmap = cached
            return@LaunchedEffect
        }
        // 本地文件直接解码；远程图片 / 小体积视频通过注入的加载器取回缓存后解码，
        // 大视频或加载失败时回退到带播放角标的类型图标。
        //
        // 判断「本地能否解码」要 stat 一次文件，原来这步在主线程（LaunchedEffect 默认
        // Main）上做，一屏十几张图就是一串同步 stat。整段挪进 IO，主线程不再碰文件系统。
        val loaded = withContext(Dispatchers.IO) {
            val path = if (localDecodable(file)) file.path else loader?.invoke(file)
            if (path.isNullOrBlank()) {
                null
            } else if (file.kind == FileKind.VIDEO) {
                decodeVideo(path, size)
            } else {
                decodeImage(path, size)
            }
        }
        if (loaded != null) {
            ThumbCache.put(cacheKey, loaded)
            bitmap = loaded
        }
    }

    Box(
        modifier = Modifier
            .size(size)
            .then(modifier)
            .clip(shape)
            .background(plate),
        contentAlignment = Alignment.Center
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize()
            )
            if (file.kind == FileKind.VIDEO) {
                Box(
                    Modifier.matchParentSize(),
                    contentAlignment = Alignment.Center
                ) {
                    // 被系统相册恢复的这条：正中换成感叹号（**替换**播放三角，
                    // 两者同占中心位，叠在一起谁都看不清）。
                    // 徽标由外层统一绘制，见下方；这里只决定「不画播放三角」。
                    if (!(restoredMark && onRestoredMarkClick != null)) {
                        // 彩色圆底 + 白色播放三角：角标本身也是彩色，不再是孤零零的白图标。
                        // 圆底跟随主题色，视频缩略图在换配色后不会再留一颗品牌蓝角标。
                        Box(
                            Modifier
                                .size((size.value * 0.42f).dp)
                                .clip(RoundedCornerShape(percent = 50))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.9f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Filled.PlayArrow,
                                "播放",
                                tint = Color.White,
                                modifier = Modifier.size((size.value * 0.28f).dp)
                            )
                        }
                    }
                }
            }
        } else {
            // 加载中 / 解码失败：直接画类型图标，复用外层底板，不再调用 IconTile。
            Icon(
                fileIcon(file.kind),
                null,
                // 清单 2：加载中 / 解码失败也用饱和彩色，深色模式不再退化成单色 primary。
                tint = fileTint(file.kind).second,
                modifier = Modifier.size((size.value * 0.45f).dp)
            )
        }
    }

    // **感叹号画在最外层，不受缩略图的 clip 裁切。**
    //
    // 之前把它画在缩略图内部：外层 `clip(shape)` 会把可点区裁成与缩略图一样大，
    // 圆点贴边只剩半颗、白色「!」也被切掉（「显示都不全，看不出是个感叹号」）；
    // 而且图片分支压根没画，所以「恢复的图片没有感叹号标记」。
    //
    // **点击区只覆盖圆点本身，不能盖住整个缩略图。**
    // 上一版把整个缩略图铺成可点区，结果长按缩略图无法进入操作栏——
    // 触摸被这层 `clickable` 全吞了（用户原话「长按文件感叹号区域时，
    // 不会触发操作栏」）。
    //
    // 现在只让圆点外扩 12dp 可点（手指好命中，又远小于整格），
    // 并且**这个可点区自身也响应长按**：长按转发给行的 `onLongClick`，
    // 也就是操作栏。只缩小可点区是不够的——用户的长按手指正好落在圆点上，
    // 那里仍然被吃掉（用户第二次反馈「感叹号范围内还是不能长按」）。
    if (restoredMark && onRestoredMarkClick != null) {
        // **与视频播放圆底完全同尺寸**（`size × 0.42`，见上方播放三角那段）。
        // 用户 2026-12-15 明确：「感叹号整个圆形图标缩小一点，保持与视频标记按钮尺寸一样」。
        // 早先这里是 0.46 且带 18dp 下限——在同一张缩略图上比播放圆底大一圈，
        // 换成感叹号时视觉重量明显更重，看起来像「贴了个更大的角标」。
        // 现在两者取同一个系数，尺寸严格一致；下限也去掉：有下限就会在小宫格里
        // 反而比播放圆底大，破坏「一样大」这条要求。
        val dot = (size.value * 0.42f).dp
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            RestoredMarkDot(
                dotSize = dot,
                onClick = onRestoredMarkClick,
                // 可点范围比圆点大一圈（+12dp），手指容易命中。
                touchSize = dot + 12.dp,
                // 长按穿透到行的长按：标记只是「点一下看解释」，
                // 不能因为压在上面就让整格失去操作栏。
                onLongClick = onRestoredMarkLongClick
            )
        }
    }
}
