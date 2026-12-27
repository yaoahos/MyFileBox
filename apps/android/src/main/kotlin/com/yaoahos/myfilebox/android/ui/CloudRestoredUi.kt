package com.yaoahos.myfilebox.android.ui

import android.webkit.MimeTypeMap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.yaoahos.myfilebox.android.data.CloudRestoreMarks
import com.yaoahos.myfilebox.android.data.CloudRestoreWatch
import com.yaoahos.myfilebox.android.data.GalleryLink
import com.yaoahos.myfilebox.android.data.LocalRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 感叹号圆点本体（纯视觉，用几何图形画，**不依赖字体字形**）。
 *
 * ## 为什么不能再用 `Text("!")`
 *
 * 用户反馈「感叹号图标看着像一个 1 字」。原因是双重的：
 *  · 无衬线字体的 `!` 笔画本身很细，压到 18dp 圆点里再经系统字重渲染，
 *    竖条与下面的点几乎连成一条，读起来就是「1」；
 *  · 字号按比例绑定后，实际只有 11sp；Material 的 `Typography` 又整体放大了
 *    `fontScale`（见 `Theme.kt` 的 `readableDensity`），字形边际更不可控。
 *
 * 几何绘制没有这个问题：竖条上宽下略收、与圆点之间留出明确间隙，
 * 任何字号、任何 ROM 字体下都是同一个图形。
 *  · 竖条 = 圆角矩形，宽 0.16d、高 0.46d，顶端圆角 0.08d；
 *  · 圆点 = 正圆，半径 0.085d，圆心在 0.78d；
 *  · 两者之间留 0.10d 空隙 —— 这是「!」与「1」的视觉分界。
 *
 * [onClick] 为 null 时完全不可点、不拦截触摸（长按会穿透到下层列表行）；
 * 非 null 时**只在 [touchSize] 范围内响应**，且 [onLongClick] 会被转发，
 * 保证「长按感叹号区」仍然能打开操作栏。
 */
@Composable
fun RestoredMarkDot(
    dotSize: Dp,
    onClick: (() -> Unit)? = null,
    touchSize: Dp = dotSize,
    onLongClick: (() -> Unit)? = null
) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    // 与错误提示同一套红：亮色下深红、深色下提亮，保证压在缩略图上仍看得清。
    val red = if (dark) Color(0xFFFF8A8A) else Color(0xFFD32F2F)
    val dot: @Composable () -> Unit = {
        Canvas(Modifier.size(dotSize)) {
            val d = size.minDimension
            val cx = d / 2f
            drawCircle(color = red, radius = d / 2f)
            // ## 感叹号字形：一条**平滑锥形**竖条 + 圆点
            //
            // 用户 2026-12-17 三次反馈，逐次收紧：
            //  ① 「应该是中间细两头粗」—— 早期是等宽胶囊，笔画没有粗细变化；
            //  ② 「不够圆滑顺畅，底部圆点太大了」—— 两段矩形叠出来有台阶；
            //  ③ 「圆点太小了，最上方太粗了，整体不协调」—— 上一版收细比 0.51 太陡
            //      （上宽 16.4% → 下宽 8.4%），而圆点直径只有 9.6%，比竖条细一半多。
            //
            // 当前是**单条 Path**：上端半圆 + 下端半圆，两侧用三次贝塞尔把上半宽
            // 平滑收到下半宽。控制点只做竖直偏移 → 与两端半圆相切，没有拐角。
            //
            // 这一版的比例（相对圆直径 d，按**可见外框**配比）：
            //  · 竖条：上端圆心 0.2425 / 下端圆心 0.590，半宽 **0.0725 → 0.050**
            //    （收细比 **0.69**，比上一版平缓很多，顶端不再显得粗壮）；
            //    可见 0.170 ~ 0.640；
            //  · 圆点：r=0.060（直径 **12.0%**，是竖条上宽的 83%、下宽的 120%），
            //    圆心 0.770，可见 0.710 ~ 0.830；
            //  · 间隙 = 0.710-0.640 = **0.070d**（足够宽，`!` 不会被看成 `1`）；
            //  · 上留白 0.170 / 下留白 0.170 —— **完全对称**，整体不偏不倚。
            val stemTop = d * 0.2425f
            val stemBottom = d * 0.590f
            val rTop = d * 0.0725f
            val rBottom = d * 0.050f
            val dotR = d * 0.060f
            val dotCenterY = d * 0.770f

            val stem = Path().apply {
                // 上端半圆：从左侧起，顺时针经过正上方到右侧。
                arcTo(
                    Rect(cx - rTop, stemTop - rTop, cx + rTop, stemTop + rTop),
                    180f, 180f, false
                )
                // 右侧：从上半宽平滑收到下半宽。控制点只做竖直偏移，
                // 保证与两侧半圆相切（相切=没有拐角，这是「圆滑」的关键）。
                val ctrl = (stemBottom - stemTop) * 0.26f
                cubicTo(
                    cx + rTop, stemTop + ctrl,
                    cx + rBottom, stemBottom - ctrl,
                    cx + rBottom, stemBottom
                )
                // 下端半圆：从右侧经正下方到左侧。
                arcTo(
                    Rect(cx - rBottom, stemBottom - rBottom, cx + rBottom, stemBottom + rBottom),
                    0f, 180f, false
                )
                // 左侧：镜像回到上半宽。
                cubicTo(
                    cx - rBottom, stemBottom - ctrl,
                    cx - rTop, stemTop + ctrl,
                    cx - rTop, stemTop
                )
                close()
            }
            drawPath(stem, Color.White)

            // 底部圆点：明显比竖条下端（总宽 0.084d）大一点，但不夸张。
            // 上一版 0.085d 直径 0.170d，是竖条下端的 2 倍多，视觉上盖过了竖条。
            drawCircle(
                color = Color.White,
                radius = dotR,
                center = Offset(cx, dotCenterY)
            )
        }
    }
    if (onClick == null) {
        dot()
    } else {
        val interaction = remember { MutableInteractionSource() }
        Box(
            Modifier
                .size(touchSize)
                // 与全局一致：圆形触摸区配圆形亮片，形状跟随宿主（半径=尺寸一半）。
                // 此前只有 hapticCombinedClickable（无波纹）而无亮片，点下没有任何反馈。
                .pressFeedback(interaction, radius = touchSize / 2)
                .hapticCombinedClickable(
                    interactionSource = interaction,
                    onClick = onClick,
                    onLongClick = onLongClick
                ),
            contentAlignment = Alignment.Center
        ) { dot() }
    }
}

/**
 * 「被系统相册云备份放回来」的感叹号徽标。
 *
 * 位置口径（用户 2026-12-15 明确）：**压在缩略图正中间，替换视频原来的播放三角**。
 * 缩略图那一侧直接用 [RestoredMarkDot] 叠画（不受 clip 裁切）；
 * 这个带点击的版本给需要独立可点区的场景用。
 */
@Composable
fun RestoredWarningBadge(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** 圆点直径。宫格小卡 18dp、列表行 20dp，与各自图标尺寸相称。 */
    dotSize: Int = 18,
    onLongClick: (() -> Unit)? = null
) {
    Box(
        modifier = modifier.size((dotSize + 12).dp),
        contentAlignment = Alignment.Center
    ) {
        RestoredMarkDot(
            dotSize = dotSize.dp,
            onClick = onClick,
            onLongClick = onLongClick
        )
    }
}

/** 一个相册应用的展示项：包名、名称、图标、能否直接打开这一条。 */
private data class AlbumRow(
    val label: String,
    val packageName: String,
    val supportsItem: Boolean,
    val icon: ImageBitmap?
)

/**
 * 点感叹号后的说明卡。
 *
 * 与 MyPurePlayer 的处置口径完全一致：
 *  · 说明「回收站里还有一份 + 原位置又被补回一份」，当前共存在 **2 份**；
 *  · 根治方式是在相册里删除并关掉云同步，应用无法代为完成（云服务策略）；
 *  · **列出相册应用**，点哪个就用哪个相册打开这一条——这是「去相册处理」的
 *    唯一可执行入口，它必须真能定位到这条文件，而不是只打开相册首页；
 *  · 「忽略」二次确认后摘掉标记，**不动任何文件**；之后若再被补回，是新一次恢复。
 */
@Composable
fun CloudRestoredDialog(
    path: String,
    onDismiss: () -> Unit,
    onClear: (String) -> Unit
) {
    val context = LocalContext.current
    val mime = remember(path) {
        MimeTypeMap.getSingleton()
            .getMimeTypeFromExtension(path.substringAfterLast('.', "").lowercase())
    } ?: "*/*"

    var confirmClear by remember(path) { mutableStateOf(false) }

    // 相册列表 + 媒体库 URI。两者都是查询，必须放 IO
    // （主线程查 PackageManager / ContentResolver 会命中 StrictMode）。
    // **只取系统相册一个**：用户要求「只用显示系统相册，不用显示其它的」。
    var album by remember(path) { mutableStateOf<AlbumRow?>(null) }
    var mediaUri by remember(path) { mutableStateOf<String?>(null) }
    // null = 还在查回收站；查完按实际剩余份数显示（回收站已清空就是 1 份）。
    var copies by remember(path) { mutableStateOf<Int?>(null) }
    var loaded by remember(path) { mutableStateOf(false) }
    LaunchedEffect(path) {
        val (one, uri, count) = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val app = GalleryLink.systemAlbum(context, mime)
            val row = app?.let {
                val drawable = runCatching { pm.getApplicationIcon(it.packageName) }.getOrNull()
                val bmp = runCatching { drawable?.toBitmap(96, 96)?.asImageBitmap() }.getOrNull()
                AlbumRow(it.label, it.packageName, it.supportsItem, bmp)
            }
            val u = runCatching { CloudRestoreWatch.mediaUriFor(context, path) }.getOrNull()
            // 回收站那份可能已被清空 / 自动清理 / 彻底删除，份数必须按磁盘现状算。
            val recycle = runCatching { LocalRepository(context).listRecycle() }.getOrDefault(emptyList())
            Triple(row, u, CloudRestoreMarks.copyCountAfterRestore(path, recycle))
        }
        album = one
        mediaUri = uri
        copies = count
        loaded = true
    }

    // **二次确认不另开一个 Dialog**：Android 上两个 AlertDialog 同时存在时，
    // 后一个常常被前一个的窗口挡住（真机实测点该按钮没反应）。
    // 所以改成同一个 Dialog 内切换内容。
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("忽略本次恢复", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "该标记将被移除，本应用不再提示本次系统相册的恢复。文件不受影响。\n\n" +
                        "此后若系统相册再次还原该文件，将作为一次新的恢复重新标记。",
                    fontSize = 12.sp,
                    lineHeight = 18.sp
                )
            },
            // 用 M3 自带的按钮槽 + 压缩过高度约束的 TextButton（不自绘）。
            confirmButton = {
                // **二次确认里的「忽略」用红色。**
                //
                // 用户 2026-12-15 明确：「第二个忽略应该是红色」。
                // 这一层是**确认执行**——用户已经点过一次「忽略」来到确认页，
                // 这一下的语义是「确定要 irreversible 地执行」，
                // 与主卡上那个「可用但不推荐」的入口不同：
                // 入口用灰（不鼓励），确认用红（提醒这是不可撤销的）。
                DialogTextButton(text = "忽略", destructive = true, onClick = {
                    // 只摘标记，**不动任何文件**：用户可能就是想留下这份。
                    if (path.isNotBlank()) onClear(path)
                    confirmClear = false
                    onDismiss()
                })
            },
            dismissButton = { DialogTextButton(text = "取消", onClick = { confirmClear = false }) }
        )
        return
    }

    AlertDialog(
        shape = RoundedCornerShape(19.dp),
        onDismissRequest = onDismiss,
        title = { Text("该文件已被系统相册恢复", fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                val count = copies
                if (count == null) {
                    Text(
                        "正在确认文件份数…",
                        fontSize = 12.sp,
                        lineHeight = 20.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    val bodyColor = MaterialTheme.colorScheme.onSurfaceVariant
                    // 数字加粗并放大一档，份数一眼可见（用户 2026-12-18）。
                    val countStyle = SpanStyle(
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        buildAnnotatedString {
                            if (count >= 2) {
                                append("该文件已移入回收站，系统相册又把原文件还原到了原位置，当前共存在 ")
                            } else {
                                append("回收站里已没有这份文件，系统相册把原文件还原到了原位置，当前共存在 ")
                            }
                            withStyle(countStyle) { append(count.toString()) }
                            append(" 份。")
                        },
                        fontSize = 12.sp,
                        lineHeight = 20.sp,
                        color = bodyColor
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "彻底解决：于相册内删除该文件，并关闭系统相册中对应目录的云同步。",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(16.dp))
                Text("使用相册打开", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))

                when {
                    !loaded -> Text(
                        "正在检索相册应用",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    album == null -> Text(
                        "未检测到系统相册",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    // 只显示系统相册一个。点它直接打开本条；点不到才提示原因。
                    else -> {
                        // `album` 是委托属性（var），编译器不会在 lambda 里做智能转换，
                        // 这里显式取一个非空局部值。
                        val one = album ?: return@Column
                        AlbumOption(
                            album = one,
                            onClick = {
                                val route = GalleryLink.openWith(context, mediaUri, mime, one.packageName)
                                if (route == GalleryLink.Route.NONE) {
                                    android.widget.Toast.makeText(
                                        context,
                                        "「${one.label}」无法打开该文件",
                                        android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                } else {
                                    onDismiss()
                                }
                            }
                        )
                    }
                }

                if (path.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        path,
                        style = wrapAnywhereStyle(fontSize = 10.sp, lineHeight = 15.sp),
                        color = MutedText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                // 按钮回到 M3 自带的槽位（不自绘），只压缩高度约束以消除上下留白。
            }
        },
        // 「忽略」是可用但不推荐：不删任何文件，只是不再提示这条。引到二次确认（confirmClear）。
        // 以前「取消」被放进 confirmButton 槽、「忽略」放进 dismissButton 且带 neutral，
        // 槽位与语义反了——主槽位上的取消看起来像置灰的次要按钮。现在「忽略」回主槽位、
        // 取消回次槽位，且两者都用完整对比度的可用态样式，不再靠灰字/降透明度表达「不推荐」。
        confirmButton = {
            DialogTextButton(
                text = "忽略",
                neutral = true,
                onClick = { confirmClear = true }
            )
        },
        dismissButton = { DialogTextButton(text = "取消", onClick = onDismiss) }
    )
}

/**
 * 一个相册选项：图标 + 应用名 + 能力说明，整行可点。
 *
 * 风格沿用本项目的列表行：圆角淡片按压反馈、无系统波纹（波纹是矩形）。
 */
@Composable
private fun AlbumOption(album: AlbumRow, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .pressFeedback(interaction, radius = 12.dp)
            .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (album.icon != null) {
            Image(
                bitmap = album.icon,
                contentDescription = null,
                modifier = Modifier.size(32.dp)
            )
        } else {
            // 取不到图标时用首字母占位，不让整行塌成纯文字。
            Box(
                Modifier
                    .size(32.dp)
                    .background(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                        RoundedCornerShape(8.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    album.label.take(1),
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(album.label, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            Text(
                // 说清能力：能直接打开这条 vs 只能打开相册首页。
                if (album.supportsItem) "可打开这条文件" else "仅能打开相册首页",
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

/** 该路径当前是否带「被恢复」标记（列表与宫格共用同一判定）。 */
internal fun restoredMarked(path: String?): Boolean = CloudRestoreMarks.isMarked(path)
