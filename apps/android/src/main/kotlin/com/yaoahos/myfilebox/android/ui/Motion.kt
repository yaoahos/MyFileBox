package com.yaoahos.myfilebox.android.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset

/**
 * 全软件唯一的动画时基。
 *
 * 动画按语义分五类——页面转场、底栏切换、浮层显隐、按压反馈、拖拽物理——
 * 但时长只有三档、缓动只有一条曲线。所有 tween 都必须从这里取，
 * 页面里不要再写裸数字：同一个应用里散出 120/140/150/160/180/220/260 七八种时长，
 * 手感就会一个页面一个样，调起来也无处下手。
 */
object MotionTokens {
    /** 手指反馈：按压缩放、底栏随页面显隐这类「瞬时」变化。 */
    const val FEEDBACK_MS = 120
    /** 状态变化入场：颜色过渡、浮层淡入、模态遮罩。 */
    const val STATE_ENTER_MS = 180
    /** 状态变化出场：比入场略快，收尾不拖沓。 */
    const val STATE_EXIT_MS = 150
    /** 页面级：页面转场、模态抽屉入场。 */
    const val PAGE_MS = 300
    /** 底栏切换：平级入口，比页面转场更短。 */
    const val TAB_MS = 180
    /** 模态抽屉出场：略快于入场，关闭更利落。 */
    const val MODAL_EXIT_MS = 240

    val Easing = FastOutSlowInEasing

    /** 按压反馈、底栏显隐。 */
    val Feedback: FiniteAnimationSpec<Float> = tween(FEEDBACK_MS, easing = Easing)
    /** 浮层淡入。 */
    val FadeIn: FiniteAnimationSpec<Float> = tween(STATE_ENTER_MS, easing = Easing)
    /** 浮层淡出。 */
    val FadeOut: FiniteAnimationSpec<Float> = tween(STATE_EXIT_MS, easing = Easing)
    /** 选中色过渡。 */
    val ColorShift: FiniteAnimationSpec<Color> = tween(STATE_ENTER_MS, easing = Easing)
    /** 模态抽屉横向入场。 */
    val ModalSlideIn: FiniteAnimationSpec<IntOffset> = tween(PAGE_MS, easing = Easing)
    /** 模态抽屉横向出场。 */
    val ModalSlideOut: FiniteAnimationSpec<IntOffset> = tween(MODAL_EXIT_MS, easing = Easing)
    /** 模态遮罩出场：与抽屉同长，两者同时收尾，不会出现「遮罩没了抽屉还在滑」。 */
    val ModalFadeOut: FiniteAnimationSpec<Float> = tween(MODAL_EXIT_MS, easing = Easing)
    /** 拖拽让位：快速归位，不带回弹。 */
    val SettleSpring: FiniteAnimationSpec<Float> = spring()
    /** 松手吸附：留一点回弹，收尾更自然。 */
    val SnapSpring: FiniteAnimationSpec<Offset> =
        spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)
}

/**
 * Subtle Material-style press feedback. Compose's tween follows the system
 * animator duration scale, so accessibility settings remain respected.
 */
@Composable
fun Modifier.pressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.96f
): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = MotionTokens.Feedback,
        label = "press-scale"
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** Standard ripple + 150ms press scale for custom clickable rows. */
@Composable
fun Modifier.pressClickable(onClick: () -> Unit): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    return clickable(
        interactionSource = interactionSource,
        indication = LocalIndication.current,
        onClick = onClick
    ).pressScale(interactionSource)
}

/**
 * 让一整块区域都能触发下拉刷新。
 *
 * PullToRefreshBox 本身只是个嵌套滚动的接收方：必须由子级滚动容器把「没被消费的位移」
 * 往上抛，它才动。页面内容比屏幕短时（比如只有两个文件夹的目录、只有一个连接的
 * 网络页），列表只占上方一小截，下半屏的空白不属于任何滚动容器——从那里下拉完全
 * 没有反应，用户会以为下半屏是「死区」。
 *
 * 这里补一个滚动范围为 0 的可滚动节点：它自己不会滚，只负责把位移继续往上传，
 * 于是标题栏、空白区、列表上任意位置下拉都能刷新，也不会和列表本身的滚动打架
 * （有内容可滚时内层先消费，剩下的一层才继续往上抛）。
 */
@Composable
fun Modifier.pullRefreshArea(): Modifier {
    // consumeScrollDelta 恒定返回 0：这条滚动链一点都不吃位移，只负责把位移原样
    // 交给上层。不能用 rememberScrollState()——它的最大滚动值是无穷大，会把位移
    // 全部吞掉自己「滚」进虚空，上层的下拉刷新反而收不到。
    val passThrough = rememberScrollableState { 0f }
    return scrollable(state = passThrough, orientation = Orientation.Vertical)
}
