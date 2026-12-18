package com.yaoahos.myfilebox.android.ui.theme

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

private const val TAG = "MFB-THEME"

/**
 * 动态取色开关、壁纸色读取、壁纸色监听共用的最低系统版本：Android 12（S / 31）。
 *
 * 以前这里按 34 分段，理由是「getPrimaryColor() 在 31–33 返回 int」——核实后
 * 该前提不成立：AOSP android-13.0.0_r1 是 `public @NonNull Color getPrimaryColor()`，
 * 官方文档标注 Added in API level 27，本项目 release 字节码的调用描述符也是
 * `()Landroid/graphics/Color;`，在 12/13 上能正确解析。getWallpaperColors(FLAG_SYSTEM)
 * 与 addOnColorsChangedListener 同为 27+，Color.toArgb() 是 26+（minSdk 26）。
 *
 * 门槛只在这里定义一次，Theme / 外观页 / Application 都通过 [wallpaperColorSupported]
 * 判断，避免再出现「开关 31+ 可用、取色却要 34+」这类双重口径。
 */
internal const val MIN_WALLPAPER_SDK = 31

internal fun wallpaperColorSupported(): Boolean = Build.VERSION.SDK_INT >= MIN_WALLPAPER_SDK

/** 只响应桌面壁纸（FLAG_SYSTEM）变化；单独换锁屏壁纸不该改主色。 */
internal fun isSystemWallpaperChange(which: Int): Boolean =
    which and WallpaperManager.FLAG_SYSTEM != 0

/**
 * 壁纸色变化的应用内广播。
 *
 * 之前只在 Activity 回到前台时用 LifecycleResumeEffect 重读壁纸色：用户去系统
 * 设置换完壁纸直接回桌面，App 根本没 resume，主色还是旧的；即便再进 App，
 * 也要等下一次 resume 才重读。这里由 Application 注册
 * WallpaperManager.OnColorsChangedListener，回调一到就把新种子推给主题层，
 * 前后台都能立刻重算。
 */
internal object WallpaperColorBus {
    private val _seed = MutableStateFlow<Color?>(null)
    val seed: StateFlow<Color?> = _seed

    /** 优先用回调带来的颜色：部分 ROM 触发回调时 getWallpaperColors 缓存还没刷新。 */
    // primaryColor 是 API 27，lint 按 minSdk 26 报警；实际这个类只被
    // wallpaperColorSupported()（31）之后的 OnColorsChangedListener 调用，走不到 26。
    @Suppress("NewApi")
    fun publish(context: Context, colors: WallpaperColors?) {
        val argb = colors?.let { runCatching { it.primaryColor.toArgb() }.getOrNull() }
        val next = if (argb != null) Color(argb) else wallpaperSeedColor(context)
        _seed.value = next
        Log.d(TAG, "壁纸色变化 #%06X".format((next?.toArgb() ?: 0) and 0xFFFFFF))
    }

    fun refresh(context: Context) {
        _seed.value = wallpaperSeedColor(context)
    }
}

/**
 * 取系统对当前壁纸的取色结果，作为动态配色的种子。
 *
 * 为什么不用 `dynamicLightColorScheme()`：它读的是 SystemUI 的
 * `com.android.systemui:accent` overlay。实测 HyperOS 3 上系统已经把壁纸算成
 * 蓝色（WallpaperColors = #3E5DA8），但 overlay 一直停在旧的绿色（#196B52），
 * 于是 App 的主色与壁纸完全无关，看起来像「动态取色坏了」。
 *
 * `WallpaperManager.getWallpaperColors()` 拿到的是系统对壁纸的真实提取结果，
 * 不经过 overlay，因此绕开了这个卡住的环节。读不到时返回 null，由调用方回落
 * 到系统方案（12 以下 / ROM 未缓存 / 动态壁纸未提供颜色 / 权限异常）。
 */
internal fun wallpaperSeedColor(context: Context): Color? {
    // 见 MIN_WALLPAPER_SDK：壁纸相关 API 从 27 起签名稳定，12/13 同样可用，
    // 不再按 34 分段。返回值可能为空（动态壁纸未实现 onComputeColors、系统仍在
    // 计算、IPC 异常），调用方已有回落到系统配色的兜底。
    if (!wallpaperColorSupported()) return null
    return try {
        val colors = WallpaperManager.getInstance(context)
            .getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
        if (colors == null) {
            Log.d(TAG, "壁纸色缓存为空，回落系统方案")
            return null
        }
        // 只取 primaryColor 会踩坑：部分 ROM（实测 HyperOS / Android 17 组合）
        // 三个候选里只有 secondary / tertiary 是真实色，primary 直接给 #000000，
        // 黑色进 HSL 后饱和度恒为 0，整屏就被推成灰的——正是「深蓝壁纸却是灰界面」。
        // 这里把三个候选都拿出来，按可用性过滤后取最鲜艳的一个。
        val candidates = listOf(
            "primary" to colors.primaryColor,
            "secondary" to colors.secondaryColor,
            "tertiary" to colors.tertiaryColor
        ).mapNotNull { (tag, color) ->
            runCatching { color?.toArgb() }.getOrNull()?.let { tag to it }
        }
        val usable = candidates.filter { (_, argb) -> isUsableSeed(argb) }
        if (usable.isEmpty()) {
            Log.d(
                TAG,
                "壁纸候选色都不可用（${
                    candidates.joinToString { "%s=#%06X".format(it.first, it.second and 0xFFFFFF) }
                }），回落系统方案"
            )
            return null
        }
        val best = usable.maxByOrNull { (_, argb) -> seedScore(argb) }!!
        Log.d(TAG, "壁纸种子色 #%06X（来自 %s）".format(best.second and 0xFFFFFF, best.first))
        Color(best.second)
    } catch (t: Throwable) {
        Log.w(TAG, "读取壁纸色失败：${t.javaClass.simpleName}: ${t.message}")
        null
    }
}

/** 纯黑、透明、近灰都不适合当种子：喂进 HSL 后饱和度接近 0，界面会整片发灰。 */
internal fun isUsableSeed(argb: Int): Boolean {
    val alpha = argb ushr 24 and 0xFF
    if (alpha < 0x10) return false
    val r = argb shr 16 and 0xFF
    val g = argb shr 8 and 0xFF
    val b = argb and 0xFF
    // 纯黑 / 近黑（各通道都极暗）没有可用色相
    if (maxOf(r, g, b) < 24) return false
    val (_, saturation, _) = hslOf(argb)
    return saturation >= MIN_SEED_SATURATION
}

/**
 * 候选排序：饱和度是门槛，明度决定优先级。
 *
 * 旧实现是 `saturation*0.8 + lightness*0.4`（上限 0.25），只看「够不够艳、够不够亮」，
 * 于是浅粉 / 浅天蓝这类接近白的亮色（饱和尚可但明度 0.85）会压过饱和相近、明度
 * 居中的正色。那种种子经 [toneForPrimary] 收敛后仍偏粉偏白，界面发飘。
 *
 * 2026-12-18 优化：饱和仍是大头（0.75），明度改为**偏好中间带**——0.35~0.65
 * 满分，越靠近纯黑 / 纯白线性降权。这样壁纸里同时有「正蓝」和「浅蓝高光」时
 * 会选正蓝，动态取色更接近壁纸主色调而不是高光。
 */
internal fun seedScore(argb: Int): Float {
    val (_, saturation, lightness) = hslOf(argb)
    // 明度中间带 0.35~0.65 得满分，两侧各按距离线性衰减到 0。
    val lightnessScore = when {
        lightness < 0.35f -> (lightness / 0.35f).coerceIn(0f, 1f)
        lightness > 0.65f -> ((1f - lightness) / 0.35f).coerceIn(0f, 1f)
        else -> 1f
    }
    return saturation * 0.75f + lightnessScore * 0.25f
}

/** 低于这个饱和度视为「近灰」，不能作为动态配色的种子。 */
private const val MIN_SEED_SATURATION = 0.12f

/**
 * 把种子色规整成能当 primary 用的色调：色相不动，饱和度略收，明度压到与白字
 * （浅色）或深底（深色）保持 4.5:1 对比的位置。
 *
 * 只做「主色」这一层的换算，是为了让 surface / 容器层级继续沿用 Theme.kt 里
 * 既有的中性色——那里有明确约定：弹窗和菜单不能跟着主题色染色，否则会发灰发紫。
 * 若整套照搬 M3 生成的 surface，就会破坏这条约定。
 *
 * HSL 换算与对比度都用纯 Kotlin：androidx ColorUtils 的 HSLToColor 内部走
 * android.graphics.Color，在 JVM 单测里是恒返回 0 的桩方法，那样这条链路
 * （壁纸色 → 主色）就没法纳入回归。
 */
internal fun seedToPrimary(seed: Color, dark: Boolean): Color =
    Color(toneForPrimary(seed.toArgb(), dark))

/** 低于这个饱和度视为「近灰」：不强行着色，否则壁纸近灰时界面会发浑浊的蓝灰。 */
private const val NEUTRAL_THRESHOLD = 0.20f

/**
 * 主色口径：色相不动（用户选紫还是能看出是紫），饱和度 ×0.92 夹到 0.22~0.68，
 * 明度从 0.42（深色模式 0.70）起按 0.025 逐步调整，直到与白底（深色模式下是
 * 深底）达到 4.5:1。中性色保留原有低饱和度，只做明度收敛。
 *
 * 2026-12-18 注：试过把起步明度抬到 0.44 想让黄绿「少压一档」，但白字 4.5:1
 * 是硬约束——高饱和黄绿无论从哪起步，最终都要压到 L≈0.29~0.34；抬起步对
 * 结果几乎无影响，个别色甚至更深，故回退。亮色发闷的解法放在 20 色表本身：
 * 把压暗后发「土」的荧光青柠 / 黄换成同色相更沉稳的版本（见 AccentPresets），
 * 算法保持不动。饱和度上限也保持 0.68——收到 0.64 反而要压得更暗。
 *
 * 这是全局唯一的「主题色 → 实际主色」换算，配色方案与动态取色都走这里；
 * 桌面图标不再跟随主题色之后，它只服务于界面主色。
 *
 * HSL 与对比度都用纯 Kotlin：androidx ColorUtils 内部走 android.graphics.Color，
 * 在 JVM 单测里是恒返回 0 的桩，那样这条链路就没法纳入回归。
 */
internal fun toneForPrimary(argb: Int, dark: Boolean = false): Int {
    val (hue, saturation, _) = hslOf(argb)
    val sat = if (saturation < NEUTRAL_THRESHOLD) {
        saturation
    } else {
        (saturation * 0.92f).coerceIn(0.22f, 0.68f)
    }
    var lightness = if (dark) 0.70f else 0.42f
    val step = if (dark) 0.025f else -0.025f
    val backdrop = if (dark) 0xFF0B1220.toInt() else 0xFFFFFFFF.toInt()
    var candidate = hslToRgb(hue, sat, lightness)
    repeat(24) {
        if (contrastRatio(backdrop, candidate) >= 4.5) return candidate
        lightness = (lightness + step).coerceIn(0.06f, 0.96f)
        candidate = hslToRgb(hue, sat, lightness)
    }
    return candidate
}

/** 两色的 WCAG 对比度（1:1 ~ 21:1）。公开供单测复用。 */
internal fun contrastRatio(a: Int, b: Int): Double {
    val la = relativeLuminance(a)
    val lb = relativeLuminance(b)
    return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
}

private fun hslToRgb(hue: Float, saturation: Float, lightness: Float): Int {
    val chroma = (1f - abs(2f * lightness - 1f)) * saturation
    val sector = (((hue % 360f) + 360f) % 360f) / 60f
    val x = chroma * (1f - abs(sector % 2f - 1f))
    val (r1, g1, b1) = when (sector.toInt()) {
        0 -> Triple(chroma, x, 0f)
        1 -> Triple(x, chroma, 0f)
        2 -> Triple(0f, chroma, x)
        3 -> Triple(0f, x, chroma)
        4 -> Triple(x, 0f, chroma)
        else -> Triple(chroma, 0f, x)
    }
    val m = lightness - chroma / 2f
    val r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255)
    val g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255)
    val b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
    return 0xFF000000.toInt() or (r shl 16) or (g shl 8) or b
}

/** sRGB 相对亮度，用于对比度求解。 */
private fun relativeLuminance(argb: Int): Double {
    fun linear(channel: Int): Double {
        val c = channel / 255.0
        return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * linear(argb shr 16 and 0xFF) +
        0.7152 * linear(argb shr 8 and 0xFF) +
        0.0722 * linear(argb and 0xFF)
}

private fun hslOf(argb: Int): Triple<Float, Float, Float> {
    val r = (argb shr 16 and 0xFF) / 255f
    val g = (argb shr 8 and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val delta = max - min
    val lightness = (max + min) / 2f
    if (delta == 0f) return Triple(0f, 0f, lightness)
    val saturation = delta / (1f - abs(2f * lightness - 1f))
    val raw = when (max) {
        r -> ((g - b) / delta) % 6f
        g -> (b - r) / delta + 2f
        else -> (r - g) / delta + 4f
    }
    var hue = raw * 60f
    if (hue < 0f) hue += 360f
    return Triple(hue, saturation, lightness)
}
