package com.yaoahos.myfilebox.android.ui

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.ui.unit.IntOffset

/**
 * 全软件唯一的页面转场参数。
 *
 * 页面栈与底栏共用同一套交叉淡化、缓动与时长分档；位移按导航语义分两种：
 * 页面栈前进/返回严格互逆（原版差速位移），底栏是平级关系，用左右对称全屏位移。
 * 底栏方向只跟底栏左右顺序走——见 [PageMotionKind.Tab]。
 */
object PageMotion {
    /** 前进与返回都是 300ms，tween 缓动。时长取自 [MotionTokens.PAGE_MS]。 */
    const val DURATION_MS = MotionTokens.PAGE_MS
    /**
     * 底栏切换单独用更短的时长。底栏是平级入口，不必像层级导航那样铺满 300ms；
     * 但 180ms 体感偏「傻快」，取 240ms 在从容与轻快之间平衡，
     * 同时仍比页面转场短，压缩状态与画面的不同步窗口。
     */
    const val TAB_DURATION_MS = MotionTokens.TAB_MS
    val Easing = MotionTokens.Easing

    /** 左边缘手势返回的可响应区域。 */
    const val EDGE_DP = 20f

    /**
     * 边缘兜底手势的提交阈值（dp）。系统返回手势由系统判方位与速度，
     * 这里只补部分 ROM 漏手势的空档，扫够一段位移就当作「要返回」，
     * 不再做比例 / 速度判定（自绘跟手预览已撤掉，旧的 COMMIT_* 常量随之作废）。
     */
    const val EDGE_COMMIT_DP = 56f
}

/**
 * 一次页面转场的全部数值参数。页面栈的前进与返回严格互为逆过程；
 * 底栏是平级关系，改用左右对称的全屏位移，但淡化、时长分档与 zIndex 口径与全局一致。
 */
internal data class PageTransitionSpec(
    /** 目标页入场位移 / 屏宽。 */
    val enterOffsetRatio: Float,
    /** 初始页出场位移 / 屏宽。 */
    val exitOffsetRatio: Float,
    val durationMs: Int,
    val targetZIndex: Float
)

internal fun pageTransitionSpec(
    pop: Boolean,
    durationMs: Int = PageMotion.DURATION_MS
): PageTransitionSpec = if (pop) {
    PageTransitionSpec(
        enterOffsetRatio = -1f / 3,
        exitOffsetRatio = 1f,
        durationMs = durationMs,
        targetZIndex = -1f
    )
} else {
    PageTransitionSpec(
        enterOffsetRatio = 1f,
        exitOffsetRatio = -1f / 3,
        durationMs = durationMs,
        targetZIndex = 1f
    )
}

/**
 * 底栏左右切换：平级入口用对称全屏位移（新页整屏进、旧页整屏出，距离相等），
 * 不复用页面栈的差速位移——差速位移是层级导航语汇，往右是「推入新层」、往左是
 * 「抽走当前层」，用在平级底栏上会让两个方向的重量感不一致。
 * zIndex 恒为 1f：新页在上，与页面栈前进时同层。
 */
internal fun tabTransitionSpec(toRight: Boolean): PageTransitionSpec = PageTransitionSpec(
    enterOffsetRatio = if (toRight) 1f else -1f,
    exitOffsetRatio = if (toRight) -1f else 1f,
    durationMs = PageMotion.TAB_DURATION_MS,
    targetZIndex = 1f
)

/**
 * 全软件唯一的页面转场 —— 与 Navigation Compose 的四个参数一一对应：
 *
 * | 方向 | enter (enterTransition)                    | exit (exitTransition)                      |
 * |------|--------------------------------------------|--------------------------------------------|
 * | 前进 | slideInHorizontally { it } + fadeIn(0→1)   | slideOutHorizontally { -it / 3 } + fadeOut(1→0) |
 * | 返回 | slideInHorizontally { -it / 3 } + fadeIn(0→1) | slideOutHorizontally { it } + fadeOut(1→0) |
 *
 * 位移公式恒为 12-17 确认的原版，不做缩放、不用共享元素。所有页面（含底栏互切）
 * 统一叠加上下两页的交叉淡化：之前只给「跨结构」页面且只让上层做透明过渡，
 * 既造成从首页出发去设置会淡、进目录不淡、切底栏不淡的三套观感，幅度也偏轻。
 * 透明度用线性缓动贯穿整个时长，避免 FastOutSlowInEasing 前半段就淡掉八成、
 * 后半段几乎看不出变化；且与位移同长，两者同时收尾。两页一进一出合成后的
 * 不透明度 ≥ 0.75（t·(1-t) 最大 0.25），不会透出宿主底色闪一下。
 *
 * zIndex：前进时新页覆盖旧页；返回时当前页覆盖即将回来的上一页（把目标页压到下层）。
 */
fun pageTransition(pop: Boolean, durationMs: Int = PageMotion.DURATION_MS): ContentTransform =
    transitionFromSpec(pageTransitionSpec(pop, durationMs))

/** 由转场参数组装实际动画；页面栈与底栏共用这一份，保证淡化与收尾节奏完全一致。 */
private fun transitionFromSpec(s: PageTransitionSpec): ContentTransform {
    val spec = tween<IntOffset>(s.durationMs, easing = PageMotion.Easing)
    val alphaSpec = tween<Float>(s.durationMs, easing = LinearEasing)
    val enter = slideInHorizontally(animationSpec = spec) { (s.enterOffsetRatio * it).toInt() } +
        fadeIn(alphaSpec)
    val exit = slideOutHorizontally(animationSpec = spec) { (s.exitOffsetRatio * it).toInt() } +
        fadeOut(alphaSpec)
    // 关掉默认的尺寸动画。两个页面都是整屏，尺寸本该恒定；但只要有一页在转场中
    // 内容高度变了（列表从空到有、键盘收起），默认的 SizeTransform 会用 spring
    // 把整块内容缩一下再弹回去，看起来就是「返回时页面回弹一下」。
    return ContentTransform(
        targetContentEnter = enter,
        initialContentExit = exit,
        targetContentZIndex = s.targetZIndex,
        sizeTransform = SizeTransform(clip = true) { _, _ -> snap() }
    )
}

/**
 * 底栏之间的转场：平移改成左右对称（见 [tabTransitionSpec]），方向只由底栏左右顺序
 * 决定，与「这是第几次切换、以前去过哪一栏」无关。淡化、缓动、时长分档仍与全局共用
 * 同一份 [transitionFromSpec]，只保留 [PageMotion.TAB_DURATION_MS]（240ms）的时基分档，
 * 既比页面转场 300ms 轻快，又不会短到一闪而过。
 */
fun tabTransition(toRight: Boolean): ContentTransform = transitionFromSpec(tabTransitionSpec(toRight))

/** 由 [PageMotionKind] 取得实际转场。 */
internal fun motionTransition(kind: PageMotionKind): ContentTransform = when (kind) {
    PageMotionKind.Forward -> pageTransition(false)
    PageMotionKind.Back -> pageTransition(true)
    is PageMotionKind.Tab -> tabTransition(kind.toRight)
}
