package com.yaoahos.myfilebox.android.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Indication
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay

/**
 * 按压反馈。口径与 MyPurePlayer 对齐：**只做视觉，不做任何震动**。
 *
 * ## 为什么不用震动
 *
 * 参照 MyPurePlayer：它唯一的震动是「PIN 输错」这类错误提示，点击与长按都不震。
 * 文件列表一次滚动要划过几十行、一次多选要连点十几下，每一下都震会让手机持续
 * 嗡嗡响、也明显费电；而「按下去有反应」这件事，视觉比触觉更快、更容易在快速
 * 操作中读到。震动只在真正需要打断注意力的错误场景才有价值。
 *
 * ## 视觉怎么表达按压（与 MyPurePlayer 的 GlassPress 同一套参数）
 *
 * 1. **按下 60ms 亮起、松开 200ms 淡出**：亮得快才「跟手」，退得慢才自然。
 * 2. **轻点兜底**：轻点时按下与抬起常落在同一帧，`isPressed` 可能一次都不为真，
 *    卡片完全不亮——MyPurePlayer 的真机反馈原话就是「点了没反应」。
 *    这里额外挂一路「收到 Release 就强制亮 180ms」。
 * 3. **跳页类点击延后 120ms 执行**（[rememberFlashClick]）：抬起与跳页落在同一帧时，
 *    承载按压淡片的组合当场销毁，淡片一次都画不出来。
 */
object PressFeedback {
    /** 按下多快亮起：够快才「跟手」。与 MyPurePlayer 的 GlassPress.RISE_MS 一致。 */
    const val RISE_MS = 60

    /** 松开多久淡出：比亮起慢一档。与 GlassPress.FALL_MS 一致。 */
    const val FALL_MS = 200

    /** 松手后再停留，保证「按住—抬起」交界处不闪断。 */
    const val HOLD_MS = 60L

    /** 轻点兜底：亮多久（不含淡出）。180ms 刚好能看清一次闪动。 */
    const val TAP_MS = 180L

    /** 会立刻跳页的点击，等一次按压淡片亮起再执行动作。 */
    const val ACTION_DELAY_MS = 120L

    /**
     * 按压时的缩放比例。
     *
     * MyPurePlayer 只走淡片、不缩放。这里保留一个极轻微的缩放（0.985），
     * 与淡片叠加后更像实体按键；幅度必须小，否则列表行缩放会推挤相邻行。
     */
    const val PRESSED_SCALE = 0.985f
}

/**
 * 按压状态：按住走 `isPressed`，另挂一路「收到 Release 强制亮 [PressFeedback.TAP_MS]」。
 *
 * 这是 MyPurePlayer `collectPressedWithTap()` 的等价实现，解决的就是「轻点不亮」
 * 这个真机问题。返回值可直接喂给 [pressLevel]。
 */
@Composable
fun MutableInteractionSource.collectPressedWithTap(): State<Boolean> {
    val pressed by collectIsPressedAsState()
    var tapped by remember { mutableStateOf(false) }
    LaunchedEffect(this) {
        interactions.collect { interaction ->
            if (interaction is PressInteraction.Release) {
                tapped = true
                delay(PressFeedback.TAP_MS)
                tapped = false
            }
        }
    }
    // derivedStateOf 必须 remember：每次组合都新建一个 State 对象会让读取方持续重启重组，
    // 而且 lint 会直接判为 Error（UnrememberedMutableState）。
    val pressedState = rememberUpdatedState(pressed)
    val tappedState = rememberUpdatedState(tapped)
    return remember { derivedStateOf { pressedState.value || tappedState.value } }
}

/**
 * 按压强度 0..1：按下升、松开降，节奏与 MyPurePlayer 的 `glassPressLevel` 一致。
 *
 * 淡片与缩放都从这一个值派生，保证「亮起来的速度」和「缩下去的速度」永远同步——
 * 两者各用一套时长时，一屏之内会读出两种手感。
 */
@Composable
fun pressLevel(pressed: Boolean, enabled: Boolean = true): Float {
    val active = enabled && pressed
    val level by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (active) PressFeedback.RISE_MS else PressFeedback.FALL_MS,
            easing = MotionTokens.Easing
        ),
        label = "press-level"
    )
    return level
}

/**
 * 按压缩放（旧入口，保留兼容）。
 *
 * 只有缩放、没有淡片——在网格这种小尺寸区域上几乎看不出来，新代码请用
 * [pressFeedback]（淡片 + 缩放）。这里保留是因为工具栏圆形按钮等「点击区已经
 * 很明确、只需要一点按下感」的地方仍在用。
 */
@Composable
fun Modifier.pressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = PressFeedback.PRESSED_SCALE
): Modifier = composed {
    val pressed by interactionSource.collectPressedWithTap()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = tween(
            durationMillis = if (pressed) PressFeedback.RISE_MS else PressFeedback.FALL_MS,
            easing = MotionTokens.Easing
        ),
        label = "press-scale"
    )
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * 统一的按压反馈：**淡片（主）+ 极轻微缩放（辅）**。
 *
 * 为什么不能只靠缩放：网格磁贴只有 ~80dp，0.985 的缩放只差 1.2dp，肉眼几乎读不出；
 * 列表行因为很长、边缘位移大，同样的幅度才勉强可见。用户反馈「网格时点击、长按
 * 没有视觉反馈」就是这个问题。
 *
 * 现在两者叠加：淡片在整块区域上铺一层，幅度足够在任何尺寸上读出来，
 * 缩放只作为「按下去了」的立体感补充。
 *
 * [overrideColor] 用于「本身已有彩色底板」的区域（分类磁贴的色块、底栏的选中项）。
 * 这类区域上默认的 onSurface 淡片会把彩色底压脏，改用白色淡片才读得出「按下去」。
 */
@Composable
fun Modifier.pressFeedback(
    interactionSource: MutableInteractionSource,
    enabled: Boolean = true,
    overrideColor: Color? = null,
    pressedScale: Float = PressFeedback.PRESSED_SCALE
): Modifier = composed {
    val pressed by interactionSource.collectPressedWithTap()
    val level = pressLevel(pressed, enabled)
    val fill = overrideColor ?: LocalContentColor.current
    val scale by animateFloatAsState(
        targetValue = if (enabled && pressed) pressedScale else 1f,
        animationSpec = tween(
            durationMillis = if (enabled && pressed) PressFeedback.RISE_MS else PressFeedback.FALL_MS,
            easing = MotionTokens.Easing
        ),
        label = "press-scale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .drawBehind {
            if (level <= 0.001f) return@drawBehind
            // 淡片强度 0.10：足够看清，又不会在浅色主题下显得脏。
            // 用内容色（onSurface 系）而不是主色——图标本身就常是主色系，
            // 压上去会读不出变化。
            drawRect(color = fill.copy(alpha = 0.10f * level))
        }
}

/** 标准按压 + 点击：给自定义点击行用（含轻点兜底的缩放）。 */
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
 * 长按点击：替代裸的 `Modifier.combinedClickable`。
 *
 * 参数与 `combinedClickable` 一一对应，调用方原有的 interactionSource（按压缩放）
 * 与 indication（水波纹）行为不变。
 *
 * 名字保留 `haptic` 前缀只是为了让既有调用点不用改动——**它不再有任何震动**，
 * 长按与点击一样只走视觉（按压淡片 + 水波纹）。需要震动时请重新评估：按项目口径，
 * 只有错误提示类场景才值得震动。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.hapticCombinedClickable(
    interactionSource: MutableInteractionSource? = null,
    indication: Indication? = LocalIndication.current,
    enabled: Boolean = true,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
): Modifier = composed {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val currentClick = rememberUpdatedState(onClick)
    val currentLong = rememberUpdatedState(onLongClick)
    combinedClickable(
        interactionSource = source,
        indication = indication,
        enabled = enabled,
        onClick = { currentClick.value.invoke() },
        onLongClick = currentLong.value?.let { { it.invoke() } }
    )
}

/** 只有点击的场景（工具栏按钮、菜单项）。 */
@Composable
fun Modifier.hapticClickable(
    interactionSource: MutableInteractionSource? = null,
    indication: Indication? = LocalIndication.current,
    enabled: Boolean = true,
    onClick: () -> Unit
): Modifier = composed {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val currentClick = rememberUpdatedState(onClick)
    clickable(
        interactionSource = source,
        indication = indication,
        enabled = enabled,
        onClick = { currentClick.value.invoke() }
    )
}

/**
 * 「先闪后跳」：点击会立刻跳页 / 打开文件的列表项专用。
 *
 * 抬起与跳页落在同一帧时，承载按压淡片的那个组合当场被销毁，淡片一次都没画出来
 * ——MyPurePlayer 用真机 30fps 录屏确认过这个现象，也正是「点了完全没反应」的成因。
 *
 * 这里用主线程 `Handler` 延后 [PressFeedback.ACTION_DELAY_MS] 再执行动作：
 * - Handler 不随 Compose 组合销毁，跳页后动作照常执行；
 * - 120ms 足够让淡片亮起来，又不会让列表点击显得迟钝。
 *
 * 用法：`onClick = rememberFlashClick { vm.openFolder(file) }`。
 * 纯本地状态变化（切换勾选、展开筛选）**不要**用它——那些没有页面销毁问题，
 * 加上延迟反而让勾选显得迟钝。
 */
@Composable
fun rememberFlashClick(onClick: () -> Unit): () -> Unit {
    val current by rememberUpdatedState(onClick)
    val handler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    return remember(handler) {
        {
            handler.postDelayed({ current() }, PressFeedback.ACTION_DELAY_MS)
        }
    }
}
