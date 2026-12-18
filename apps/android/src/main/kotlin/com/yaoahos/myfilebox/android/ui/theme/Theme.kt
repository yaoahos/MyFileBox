package com.yaoahos.myfilebox.android.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val LightBackground = Color(0xFFF1F5FC)
internal val DarkBackground = Color(0xFF0B1220)
private val DarkSurface = Color(0xFF121C2C)

/**
 * 动态取色此刻的实际结果，供外观页决定「预置配色该不该显示为选中」。
 *
 * 关键是 [FALLBACK]：开关是打开的，但壁纸色取不到（ROM 只给黑色 / 动态壁纸没实现
 * 取色 / IPC 异常），界面实际用的是自选配色。这时如果预置色块全都不选中，用户会
 * 以为「配色丢了」——把正在生效的那一块标出来才对得上眼睛看到的东西。
 */
enum class DynamicAccentState {
    /** 首帧还没读完壁纸色，先不做任何标记，避免闪一下再跳。 */
    PENDING,

    /** 真的在跟随壁纸，预置色块全部不选中。 */
    FOLLOWING,

    /** 取不到壁纸色，已回落自选配色；预置色块按 accent 选中。 */
    FALLBACK
}

val LocalDynamicAccentState = staticCompositionLocalOf { DynamicAccentState.FALLBACK }

/**
 * 当前未经过亮度 / 饱和度倍率调节的原主色：
 *  · 动态取色跟随壁纸时 = 壁纸种子色换算出的主色；
 *  · 未开启或取不到壁纸色时 = 自选主题色。
 *
 * 外观页的「主题色调节」预览块用它乘滑块倍率，与 [MyFileBoxTheme] 里的
 * rawPrimary → tunedPrimary 完全同源，避免动态取色下预览退回自选色。
 */
internal val LocalRawAccentColor = staticCompositionLocalOf<Color?> { null }

/** 壁纸色的三种状态：读到了 / 读不到 / 还没读完。 */
private sealed interface SeedState {
    data object Pending : SeedState
    data object Unusable : SeedState
    data class Ready(val color: Color) : SeedState
}

private fun seedStateOf(seed: Color?): SeedState =
    if (seed == null) SeedState.Unusable else SeedState.Ready(seed)

/**
 * 选择「未调节的原主色」：壁纸种子可用时以壁纸主色为准，否则退回自选色。
 *
 * 亮度 / 饱和度调节只能在这个基准色之上做倍率微调，不能把基准从壁纸色切换成
 * 自选色——否则开着动态取色拖动滑块，界面会突然不跟壁纸（用户 2026-12-18 反馈）。
 */
internal fun accentBaseColor(dynamicSeed: Color?, selectedAccent: Color, dark: Boolean): Color =
    if (dynamicSeed != null) seedToPrimary(dynamicSeed, dark) else selectedAccent

// lint 认为下面的 produceState 没有赋值：它在 `return@produceState` 之后才赋值，
// 而前置分支（不支持动态取色）也确实提前 return 了。两种写法都赋过值，属于误报。
@Suppress("ProduceStateDoesNotAssignValue")
@Composable
fun MyFileBoxTheme(
    accent: Long = 0xFF1F6BFF,
    dynamic: Boolean = false,
    darkTheme: Boolean = false,
    /** 亮度 / 饱和度调节是否启用：关闭时倍率不生效，主题色回到未调节的原色。 */
    accentAdjustEnabled: Boolean = false,
    /** 主题色饱和度倍率（1f 原样），来自外观页「亮度 / 饱和度」开关。 */
    accentSaturation: Float = 1f,
    /** 主题色亮度倍率（1f 原样），来自外观页「亮度 / 饱和度」开关。 */
    accentBrightness: Float = 1f,
    content: @Composable () -> Unit
) {
    val accentColor = Color(accent)
    val context = LocalContext.current
    // 动态取色与壁纸取色共用 MIN_WALLPAPER_SDK（Android 12 / 31）：低版本
    // 自动回落到自选色，不报错、也不把界面画成灰色（入口处会说明需要 12 以上）。
    val dynamicSupported = dynamic && wallpaperColorSupported()
    val refreshScope = rememberCoroutineScope()
    // 订阅壁纸色变化：前台换壁纸（分屏 / 悬浮窗）也能立刻更新，不用等 Activity resume。
    // key 里带 dynamicSupported，拨开关的那一帧就重新取初值，不会出现「开了动态
    // 取色却还拿着关闭时算出的 null」。
    val seedState by produceState<SeedState>(SeedState.Pending, context, dynamicSupported) {
        if (!dynamicSupported) {
            value = SeedState.Unusable
            return@produceState
        }
        // getWallpaperColors 会走 IPC，AOSP 明确不建议在 UI 线程调用；首帧的两次
        // 读取统一放 IO，避免放宽到 12/13 后拖慢低端机启动。
        value = seedStateOf(withContext(Dispatchers.IO) { wallpaperSeedColor(context) })
        withContext(Dispatchers.IO) { WallpaperColorBus.refresh(context) }
        WallpaperColorBus.seed.collect { latest ->
            value = seedStateOf(
                latest ?: withContext(Dispatchers.IO) { wallpaperSeedColor(context) }
            )
        }
    }
    // 部分 ROM 不发 OnColorsChanged 回调，回前台再兜底重读一次。
    if (dynamicSupported) {
        LifecycleResumeEffect(Unit) {
            // 读取幂等且很短，交给 rememberCoroutineScope，离开组合时自动取消。
            refreshScope.launch(Dispatchers.IO) { WallpaperColorBus.refresh(context) }
            onPauseOrDispose { }
        }
    }
    // 优先用系统对壁纸的取色结果自己算主色；拿不到才交给系统 overlay 方案。
    // 这样即便 ROM 算出壁纸色却不更新 accent overlay（HyperOS 3 实测），
    // 主色也仍然跟着壁纸走。
    // 委托属性不能智能转非空，先取一次快照再进 when。
    val effectiveSeed = (seedState as? SeedState.Ready)?.color
    // 只有真正拿到可用的壁纸色才跟随壁纸。读不到时（部分 ROM 的 WallpaperColors
    // 直接返回黑色，系统 overlay 也随之派生出一片灰蓝）就老老实实用自选配色——
    // 之前会退到 dynamicLightColorScheme，结果整屏是"来路不明的灰"，
    // 用户看到的是"深蓝壁纸却是灰界面"，比不跟随更糟。
    //
    // 派生配色是纯计算（种子 → 主色 → 30 多个 scheme 槽位），但它挂在整棵 UI 的根上，
    // 任何一次重组都会重跑。用 remember 绑住三个输入，滚动/展开这类重组不再白算一遍。
    // 未调节的原主题色：动态取色真正生效（拿到可用壁纸色）时以壁纸主色为基准，
    // 否则用自选色 [accentColor]。此前调节开关打开时这里被强制成 accentColor，
    // 导致开着动态取色一拖滑块就退回自选色、动态取色失效（用户 2026-12-18 反馈）。
    // 壁纸种子 → 主色的换算与未开调节时完全一致，滑块只在这个结果上继续倍率微调。
    // 页面底色只认这个未调节色——滑块只改「主题色影响范围」，不改底色。
    val rawPrimary = remember(effectiveSeed, accentColor, darkTheme) {
        accentBaseColor(effectiveSeed, accentColor, darkTheme)
    }
    // 调节后的主题色：按钮 / 开关 / 选中态 / 底栏高亮 / 文件夹图标等一律用它。
    // 开关关闭时倍率不生效——即便用户拖过滑块，关掉就回到原主题色（动态取色仍在）。
    val scheme = remember(
        rawPrimary, darkTheme, accentAdjustEnabled, accentSaturation, accentBrightness
    ) {
        val tunedPrimary = if (accentAdjustEnabled)
            adjustAccentColor(rawPrimary, accentSaturation, accentBrightness)
        else rawPrimary
        if (darkTheme) darkScheme(tunedPrimary, backgroundSeed = rawPrimary)
        else lightScheme(tunedPrimary, backgroundSeed = rawPrimary)
    }
    // 外观页据此标记预置配色：跟随壁纸时不选，回落自选色时选中正在用的那一块。
    val dynamicAccentState = when {
        seedState is SeedState.Ready -> DynamicAccentState.FOLLOWING
        seedState is SeedState.Pending -> DynamicAccentState.PENDING
        else -> DynamicAccentState.FALLBACK
    }
    val density = LocalDensity.current
    // Mature file managers keep body copy around 14-16sp. Several screens use
    // compact labels, so lift the whole type scale while still respecting the
    // system font-size setting.
    val readableDensity = Density(
        density = density.density,
        fontScale = (density.fontScale * 1.1f).coerceIn(1.0f, 1.35f)
    )
    CompositionLocalProvider(
        LocalDensity provides readableDensity,
        LocalDynamicAccentState provides dynamicAccentState,
        // 未调节的原主色：外观页的主题色调节预览块据此计算，保证
        // 「动态取色 + 调节」时预览与实际界面是同一个基准色。
        LocalRawAccentColor provides rawPrimary
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = wrappedTypography(),
            content = content
        )
    }
}

/**
 * 全局统一断行策略：**铺满整行再换行，且标点不落行首**。
 *
 * 在主题层做这一件事，而不是在每个 `Text` 上写一遍 `style`：
 *  · 应用里有上百处文本（列表名、路径、提示、弹窗正文、设置说明），
 *    逐处加参数既改不全、也会让新代码不断漏掉；
 *  · `TextStyle` 的 `lineBreak` / `hyphens` 与 `fontSize` 是**独立字段**，
 *    即使调用点显式传了 `fontSize`，断行配置仍从主题的默认样式继承。
 *
 * 用 `Strategy.Simple` + `Strictness.Strict`：贪心铺满整行（塞不下才换行，
 * 各行宽度一致），同时遵循行首禁则（「。」「，」「）」等不会顶到行首）。
 * 不能用 `LineBreak.Paragraph`：它映射到 Android 的 BREAK_STRATEGY_HIGH_QUALITY，
 * 会为了避免孤行主动提前断行，反而让各行右边留白不一。
 * `Hyphens.None` 禁止词内插连字符 —— 路径里的 `-` 会被误读成连字符。
 *
 * 单行的紧凑标签不受影响：它们 `maxLines = 1`，断行策略根本不会触发。
 */
private fun wrappedTypography(): Typography {
    val base = Typography()
    // 口径唯一来源：[com.yaoahos.myfilebox.android.ui.FILL_FIRST_LINE_BREAK]
    // （Strategy.Simple 贪心铺满 + Strictness.Strict 标点不落行首）。
    // 这里不再写死 `LineBreak.Paragraph` —— 它对应 Android 的
    // BREAK_STRATEGY_HIGH_QUALITY，会为了避免孤行提前断行，正是各行留白不一的成因。
    fun androidx.compose.ui.text.TextStyle.wrapped() = copy(
        lineBreak = com.yaoahos.myfilebox.android.ui.FILL_FIRST_LINE_BREAK,
        hyphens = androidx.compose.ui.text.style.Hyphens.None
    )
    return Typography(
        displayLarge = base.displayLarge.wrapped(),
        displayMedium = base.displayMedium.wrapped(),
        displaySmall = base.displaySmall.wrapped(),
        headlineLarge = base.headlineLarge.wrapped(),
        headlineMedium = base.headlineMedium.wrapped(),
        headlineSmall = base.headlineSmall.wrapped(),
        titleLarge = base.titleLarge.wrapped(),
        titleMedium = base.titleMedium.wrapped(),
        titleSmall = base.titleSmall.wrapped(),
        bodyLarge = base.bodyLarge.wrapped(),
        bodyMedium = base.bodyMedium.wrapped(),
        bodySmall = base.bodySmall.wrapped(),
        labelLarge = base.labelLarge.wrapped(),
        labelMedium = base.labelMedium.wrapped(),
        labelSmall = base.labelSmall.wrapped()
    )
}

/**
 * 由主题色派生一块「带主题倾向的浅色 / 深色底」。
 *
 * 以前弹窗、底栏、卡片、网络连接、分类区、设置分区这些白底都是固定白 / 固定蓝灰，
 * 换主题色后只有图标和按钮变，大片底色仍停在原来的白与蓝灰上（用户 2026-12-17：
 * 「把现有所有白色底色……颜色与主题色绑定」）。现在所有中性容器层都由 primary
 * 与中性底混合得到：保留同一套明度层级，色相跟着主题色走。
 */
private fun tintOn(base: Color, tint: Color, alpha: Float): Color =
    tint.copy(alpha = alpha).compositeOver(base)

/**
 * 容器透明度 —— **全应用唯一一处口径**。
 *
 * 2026-12-18 用户：「去除透明度，让整体显得厚重有质感一些，目前 UI 下透明只会
 * 显得廉价」。此前浅色容器用 0.96，会透出底下一层——真机截图里「Documents 329.8 KB」
 * 透过白色底栏与「本地」重叠，整屏发飘。现在日间、夜间一律完全不透明：
 * 卡片、底栏、弹窗、各级容器都是实底，靠明度层级而非透出底层表达厚薄。
 *
 * 这只管**容器底色**。按压亮片、选中薄纱、描边仍保留各自的淡 alpha——
 * 它们必须叠加在实底之上，做成不透明会盖住文字。
 */
private const val SURFACE_ALPHA_LIGHT = 1.0f
private const val SURFACE_ALPHA_DARK = 1.0f

/** 供弹窗等应用容器色统一取用（跟随当前主题明暗）。 */
@Composable
internal fun surfaceAlpha(): Float =
    if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) SURFACE_ALPHA_DARK else SURFACE_ALPHA_LIGHT

/**
 * 浅色方案：表面 / 容器 / 描边 / 选中底色全部由 primary 与白底混合派生。
 *
 * 明度顺序必须保持：background < surfaceVariant/容器高 > 卡片 surface 最亮，
 * 这样「页面底 → 卡片 → 卡片上的交互块」层次仍清楚，文字对比度也不受影响。
 */
internal fun lightScheme(primary: Color, backgroundSeed: Color = primary): ColorScheme {
    val white = Color.White
    // 2026-12-18 用户口径（几轮反复后的定稿）：
    //  · 卡片 / 区域白底（surface）还原原版纯白 Color.White——分类卡片、悬浮底栏、
    //    网络连接、设置分区都用这一层，白底就该是干净的白；
    //  · 页面大底色（background）保留 1% 主题倾向：以原版 #F1F5FC 为底混一点
    //    原主题色，让页面底与纯白卡片之间有一层极淡的主题色层次，而不是全白一片。
    //    [backgroundSeed] 是「未经过亮度/饱和度调节」的原色——滑块只改主题色影响范围，
    //    不改页面底色；默认与 primary 相同，便于现有调用与单测。
    // 仍是 SURFACE_ALPHA_LIGHT = 1 的实底，不回到透明叠加。
    return lightColorScheme(
        primary = primary,
        onPrimary = readableOn(primary),
        primaryContainer = tintOn(white, primary, 0.14f),
        onPrimaryContainer = primary.darken(0.3f),
        secondary = Color(0xFF5E6C84),
        onSecondary = Color.White,
        // 筛选 / 排序 / 单选等「选项选中」用的容器色：跟主题色走。
        secondaryContainer = tintOn(white, primary, 0.18f).copy(alpha = SURFACE_ALPHA_LIGHT),
        onSecondaryContainer = Color(0xFF14233D),
        tertiary = primary,
        onTertiary = readableOn(primary),
        // 页面大底色：原版 #F1F5FC + 1% 原主题色，比纯白卡片深一档；不受滑块调节影响。
        background = tintOn(LightBackground, backgroundSeed, 0.01f),
        onBackground = Color(0xFF101828),
        // 分类区域 / 底栏 / 网络连接 / 设置分区共用的白底：还原原版纯白。
        surface = Color.White.copy(alpha = SURFACE_ALPHA_LIGHT),
        onSurface = Color(0xFF101828),
        // 弹窗内次级按钮（DialogTextButton）用：比弹窗底再深一档，保证轮廓可辨。
        surfaceVariant = tintOn(Color(0xFFF4F7FC), primary, 0.08f).copy(alpha = SURFACE_ALPHA_LIGHT),
        onSurfaceVariant = Color(0xFF7B879C),
        error = Color(0xFFEF4444),
        outline = tintOn(white, primary, 0.22f),
        outlineVariant = tintOn(white, primary, 0.30f),
        surfaceTint = Color.Transparent,
        surfaceContainerLowest = tintOn(white, primary, 0.025f),
        surfaceContainerLow = tintOn(Color(0xFFF8FAFE), primary, 0.035f).copy(alpha = SURFACE_ALPHA_LIGHT),
        surfaceContainer = tintOn(Color(0xFFF5F8FD), primary, 0.045f).copy(alpha = SURFACE_ALPHA_LIGHT),
        surfaceContainerHigh = tintOn(white, primary, 0.05f).copy(alpha = SURFACE_ALPHA_LIGHT),
        surfaceContainerHighest = tintOn(Color(0xFFEFF4FB), primary, 0.065f).copy(alpha = SURFACE_ALPHA_LIGHT)
    )
}

/** 深色方案：同样把各级表面与描边从中性深蓝底改为由主题色轻微染色。 */
private fun darkScheme(primary: Color, backgroundSeed: Color = primary): ColorScheme {
    val darkBase = Color(0xFF111A2A)
    return darkColorScheme(
        primary = primary,
        onPrimary = readableOn(primary),
        primaryContainer = tintOn(darkBase, primary, 0.22f),
        onPrimaryContainer = Color(0xFFDCE9FF),
        secondary = Color(0xFFB6C4DA),
        onSecondary = Color(0xFF101828),
        secondaryContainer = tintOn(Color(0xFF1B2A42), primary, 0.14f).copy(alpha = SURFACE_ALPHA_DARK),
        onSecondaryContainer = Color(0xFFDCE9FF),
        tertiary = primary,
        onTertiary = readableOn(primary),
        // 夜间页面底色同样只认未调节的原主题色，滑块不改它。
        background = tintOn(Color(0xFF0A111D), backgroundSeed, 0.06f),
        onBackground = Color(0xFFF2F6FD),
        surface = tintOn(darkBase, primary, 0.12f).copy(alpha = SURFACE_ALPHA_DARK),
        onSurface = Color(0xFFF2F6FD),
        surfaceVariant = tintOn(Color(0xFF16253B), primary, 0.14f).copy(alpha = SURFACE_ALPHA_DARK),
        onSurfaceVariant = Color(0xFF9FB0C7),
        error = Color(0xFFFF7A70),
        outline = tintOn(Color(0xFF22334A), primary, 0.10f),
        outlineVariant = tintOn(Color(0xFF283A54), primary, 0.12f),
        surfaceTint = Color.Transparent,
        surfaceContainerLowest = tintOn(Color(0xFF070D18), primary, 0.04f),
        surfaceContainerLow = tintOn(Color(0xFF0F1828), primary, 0.06f).copy(alpha = SURFACE_ALPHA_DARK),
        surfaceContainer = tintOn(Color(0xFF131E30), primary, 0.08f).copy(alpha = SURFACE_ALPHA_DARK),
        surfaceContainerHigh = tintOn(Color(0xFF172438), primary, 0.10f).copy(alpha = SURFACE_ALPHA_DARK),
        surfaceContainerHighest = tintOn(Color(0xFF1D2C44), primary, 0.13f).copy(alpha = SURFACE_ALPHA_DARK)
    )
}

private fun readableOn(color: Color): Color =
    if (color.luminance() > 0.55f) Color(0xFF101828) else Color.White

private fun Color.darken(amount: Float): Color = Color(
    red = (red * (1f - amount)).coerceIn(0f, 1f),
    green = (green * (1f - amount)).coerceIn(0f, 1f),
    blue = (blue * (1f - amount)).coerceIn(0f, 1f),
    alpha = alpha
)
