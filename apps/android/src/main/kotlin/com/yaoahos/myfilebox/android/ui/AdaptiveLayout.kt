package com.yaoahos.myfilebox.android.ui

import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 平板 / 宽屏的列数口径 —— 全应用唯一来源。
 *
 * ## 之前的问题
 *
 * 宫格写死 `GridCells.Fixed(4)`，列表是单列 `LazyColumn`。手机上四列看着正常，
 * 一到平板就出两个毛病：
 *  · 宫格仍是四列，每格被拉宽到 180dp 以上，缩略图与名字之间出现大片空白，
 *    一屏只放 12 个条目（横向空间完全没用上）；
 *  · 列表仍是一列，每行拉满 1200dp，名称在左边、元信息孤零零飘在右边，
 *    右侧留一大片空，行长与内容严重失衡。
 *
 * ## 做法（对齐 MyPurePlayer）
 *
 * 不写死列数，改为给 `GridCells.Adaptive(minSize)` 一个**按屏幕档位反推的**最小列宽：
 *
 *     列数 = floor((可用宽 + 间距) / (minSize + 间距))
 *
 * 这样列数由宽度自然决定，同一套代码在手机 / 折叠屏 / 平板 / 横屏下都给出合理密度，
 * 不需要为每种设备写死一个数字。
 *
 * 每一档的值都是**按目标列数算出来的**，不是「屏幕越大格子越大」——后者会让
 * 平板变成「列数不变、格子巨大」。
 */
@Composable
@ReadOnlyComposable
fun screenWidthDp(): Int = LocalConfiguration.current.screenWidthDp

/** 是否宽屏（平板 / 折叠屏展开 / 手机横屏）。与 MyPurePlayer 的 600dp 断点一致。 */
@Composable
@ReadOnlyComposable
fun isWideScreen(): Boolean = screenWidthDp() >= 600

/**
 * 宫格的最小列宽。
 *
 * 间距取 8dp、页面左右各 16dp（与本项目列表内容边距一致），
 * 所以「可用宽 ≈ screenWidthDp - 32」：
 *
 * | 屏宽 | minSize | 实得列数 | 单格宽 |
 * |---|---|---|---|
 * | 393（手机竖屏） | 76 | 4 | ≈ 82 |
 * | 600（折叠展开/小平板） | 112 | 4~5 | ≈ 112 |
 * | 700（平板竖屏） | 148 | 4~5 | ≈ 148 |
 * | 1000（平板横屏） | 156 | 6 | ≈ 156 |
 * | 1280（大平板横屏） | 176 | 7 | ≈ 176 |
 *
 * 手机竖屏给 76 而不是 84：393dp 下可用 361dp，84dp 时正好差 1.25dp 放不下第 4 列，
 * 会掉成 3 列、每格 113dp（一行只有三张、每张巨大）。76dp 稳落 4 列。
 */
@Composable
@ReadOnlyComposable
fun mediaGridMinSize(): Dp = when {
    screenWidthDp() >= 1280 -> 176.dp
    screenWidthDp() >= 1000 -> 156.dp
    screenWidthDp() >= 700 -> 148.dp
    screenWidthDp() >= 480 -> 112.dp
    else -> 76.dp
}

/**
 * 宫格列定义。
 *
 * 手机上 `Adaptive` 也能算出正确列数，但每次测量都要按可用宽度反算一遍；
 * 列数在手机上恒为 4，这里直接给 `Fixed`，省掉那一轮计算（MyPurePlayer 用同样做法解决了
 * 「列表进入顿一下」）。宽屏才用 `Adaptive`，因为那里列数确实随宽度变化。
 */
@Composable
@ReadOnlyComposable
fun mediaGridColumns(): GridCells =
    if (isWideScreen()) GridCells.Adaptive(minSize = mediaGridMinSize())
    else GridCells.Fixed(4)

/**
 * 列表（单行一条）模式的最小列宽。
 *
 * 手机上强制单列（给一个远大于屏宽的值）；宽屏按此值自动分 2~3 列，
 * 避免单行被拉到一千多 dp、右侧留一大片空白。
 *
 * 每列至少 380dp：够放 42dp 图标 + 名称 + 元信息，不至于挤成两行。
 */
@Composable
@ReadOnlyComposable
fun listRowMinSize(): Dp = when {
    screenWidthDp() >= 1600 -> 560.dp
    screenWidthDp() >= 1100 -> 520.dp
    screenWidthDp() >= 700 -> 380.dp
    else -> 1_000.dp
}

/**
 * 列表模式的列定义。
 *
 * 手机恒为单列 → 直接 `Fixed(1)`（`Adaptive(1000dp)` 结果一样但每次测量多算一轮）；
 * 宽屏用 `Adaptive` 分 2~3 列。
 */
@Composable
@ReadOnlyComposable
fun listColumns(): GridCells =
    if (isWideScreen()) GridCells.Adaptive(minSize = listRowMinSize())
    else GridCells.Fixed(1)

/**
 * 由**实际可用宽**反推列表列数（手工分行场景用，如首页 `FolderList`）。
 *
 * 与 [listColumns] 是**同一套档位**，只是这里返回整数而不是 `GridCells`。
 * 手工分行必须用它，不能各写一份：用户明确要求「不要搞两套规则」，
 * 而 `FolderList` 嵌在 `LazyColumn` 的 item 里，不能换成 `LazyVerticalGrid`。
 *
 * 手机恒为 1 列：列表行拉满屏宽才是手机上该有的样子，分成两列会让名称与元信息挤在一起。
 */
fun listColumnsForWidth(availableDp: Float): Int {
    fun raw(minSize: Float, spacing: Float = 12f) =
        ((availableDp + spacing) / (minSize + spacing)).toInt()
    val columns = when {
        // 大平板横屏：单行至少 560dp，且至少 3 列（1100~1600 段已能到 3）
        availableDp >= 1600f -> maxOf(raw(560f), 3)
        // 平板横屏：单行至少 520dp，且至少 2 列（700~1100 段已到 2）
        availableDp >= 1100f -> maxOf(raw(520f), 2)
        // 平板竖屏：单行至少 380dp，且至少 2 列
        availableDp >= 700f -> maxOf(raw(380f), 2)
        // 手机竖屏 / 折叠展开 / 分屏：单列
        else -> 1
    }
    return columns.coerceIn(1, 3)
}

/**
 * 首页文件夹格的列数（首页用 `chunked(n)` 手工分行，不是 LazyGrid）。
 *
 * 首页那一块是「文件夹卡片 + 文件卡片」混排，用 `FolderGridRow` 手工分行，
 * 所以这里给的是**整数列数**而不是 `GridCells`。口径与宫格一致：
 * 由 [mediaGridMinSize] 反推，避免首页与目录页列数不一样（切换底栏时列数跳动）。
 */
@Composable
@ReadOnlyComposable
fun homeGridColumns(): Int = gridColumnsForWidth((screenWidthDp() - 32).toFloat())

/**
 * 由**实际可用宽**反推宫格列数（手工分行场景用，如首页 `chunked(n)`）。
 *
 * 与 [mediaGridMinSize] 是同一套档位，只是这里要的是整数列数而不是 `GridCells`。
 * 优先用 `BoxWithConstraints` 的 `maxWidth`（已扣掉父级 padding），比读屏宽再减常数更准。
 *
 * 公式与 `GridCells.Adaptive` 内部一致：
 *
 *     列数 = floor((可用宽 + 间距) / (minSize + 间距))
 *
 * 下限 4 列：手机上宫格一直就是 4 列，不能因为分屏或窄窗口掉成 3 列——
 * 3 列时每格 113dp，一行只有三张、每张巨大，用户明确反馈过「一行三个太大了」。
 */
/**
 * 由**实际可用宽**反推宫格列数（手工分行场景用，如首页 `chunked(n)`）。
 *
 * ## 为什么不能直接用 `(avail + 间距) / (minSize + 间距)`
 *
 * 单格宽要按屏档位放大（平板不能沿用手机的 76dp，否则 781dp 排成 8 列、
 * 单格只有 88dp，缩略图小到看不清）。但**档位切换时列数会往回掉**：
 * 448dp 处从 76dp 档（5 列）跳到 112dp 档（4 列），968dp 处 148→156 也会掉回 5 列。
 * 用户拖动窗口 / 旋转屏幕时列数一增一减，比「一直少一列」更难受。
 *
 * ## 做法：每档带一个「下界」
 *
 * 每档算完原始列数后，与「更窄区间已经达到过的列数」取 max（即下面的 `atLeast`）。
 * 这样列数只增不减，同时每档仍保留自己那份 `minSize`（单格不会被压小）。
 *
 * 校验过的取值（可用宽 → 列数 / 单格宽）：
 *
 * | 可用宽 | 场景 | 列数 | 单格 |
 * |---|---|---|---|
 * | 361 | 手机竖屏 393dp | 4 | 83.5dp |
 * | 781 | 平板竖屏 813dp | 5 | 149dp |
 * | 968 | 平板横屏 1000dp | 6 | 153.8dp |
 * | 1248 | 大平板横屏 1280dp | 7 | 170.6dp |
 *
 * 下限 4 列：手机一直就是 4 列，不能因为分屏变窄掉到 3 列（3 列时每格 113dp，
 * 一行只有三张、每张巨大，用户明确反馈过「一行三个太大了」）。
 */
fun gridColumnsForWidth(availableDp: Float, spacing: Float = 9f): Int {
    fun raw(minSize: Float) = ((availableDp + spacing) / (minSize + spacing)).toInt()
    val columns = when {
        // 大平板横屏：单格 176dp，且至少 7 列（968~1248 段已到 6）
        availableDp >= 1248 -> maxOf(raw(176f), 7)
        // 平板横屏：单格 156dp，且至少 6 列（668~968 段已到 5）
        availableDp >= 968 -> maxOf(raw(156f), 6)
        // 平板竖屏：单格 148dp，且至少 5 列（448~668 段已到 5）
        availableDp >= 668 -> maxOf(raw(148f), 5)
        // 小平板 / 折叠展开 / 分屏：单格 112dp，且至少 5 列（440dp 处已到 5）
        availableDp >= 448 -> maxOf(raw(112f), 5)
        // 手机竖屏：单格 76dp
        else -> raw(76f)
    }
    return columns.coerceIn(4, 8)
}

/**
 * 网络位置连接卡的列数。
 *
 * 连接卡片的密度和文件格不同：它只有「名称 + 协议 + 状态」三行小字，
 * 单卡 200dp 就够用，而文件格需要 76dp 才不挤。所以单独一套档位：
 * 手机 2 列、平板 3~4 列。两者如果共用一套，不是手机卡片太窄就是平板太空。
 */
@Composable
@ReadOnlyComposable
fun netTileColumns(): Int {
    val available = (screenWidthDp() - 40).toFloat()  // NetHome 左右各 20dp
    val minSize = 210f
    val spacing = 9f
    return (((available + spacing) / (minSize + spacing)).toInt()).coerceIn(2, 4)
}

/**
 * 分类页（图片 / 视频 / 音频 / 文档 …）宫格的列数。
 *
 * 分类页的格子是 `MiniFileCard`——只有缩略图 + 一行名字，没有元信息，
 * 单格 96dp 就够用。所以它能比目录页宫格多排几列：
 * 手机 4 列（与目录页一致，切换时不觉得密度突变）、平板 6~9 列。
 *
 * 与 [gridColumnsForWidth] 分开，是因为两者对单格最小宽的要求不同；
 * 共用一套会让分类页在平板上排得比目录页少，看起来「内容更稀」。
 */
@Composable
@ReadOnlyComposable
fun categoryGridColumns(): Int {
    val available = (screenWidthDp() - 48).toFloat()  // 分类页左右各 8dp + 组内 6dp 间距
    return adaptiveCount(available, listOf(1248f to 112f, 968f to 104f, 668f to 96f), 96f)
        .coerceIn(4, 9)
}

/**
 * 「按档位取 minSize，并保证列数单调不减」的通用实现。
 *
 * [bands] 是（起效可用宽 → 该档最小单格宽），按宽度从大到小排列；
 * [phoneMinSize] 是最窄一档的单格宽。
 *
 * 每档的列数取 `max(本档原始列数, 上一档已能达到的列数)`，
 * 由调用方的 `coerceIn` 兜住上下限。这样档位切换处不会出现列数回退。
 */
internal fun adaptiveCount(
    availableDp: Float,
    bands: List<Pair<Float, Float>>,
    phoneMinSize: Float,
    spacing: Float = 6f
): Int {
    fun raw(minSize: Float) = ((availableDp + spacing) / (minSize + spacing)).toInt()
    // 把 bands 按「起效宽度从小到大」排序后逐档累进：
    // 每档的结果至少等于更窄档位已经达到的列数，从而保证整体单调不减。
    var floor = 0
    var result = raw(phoneMinSize)
    floor = maxOf(floor, result)
    bands.sortedBy { it.first }.forEach { (from, minSize) ->
        if (availableDp >= from) {
            result = maxOf(raw(minSize), floor)
        }
        floor = maxOf(floor, result)
    }
    return result
}
