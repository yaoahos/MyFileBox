package com.yaoahos.myfilebox.android.ui

import kotlin.math.abs
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.SideEffect
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawWithCache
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.material3.LocalContentColor
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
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

    /**
     * 判定「这是一次长按」的下限。超过它的按压在抬手时**不补兜底光**，
     * 让淡片立刻开始淡出。取值对齐 Compose 的长按阈值（ViewConfiguration 默认 400ms）。
     */
    const val LONG_PRESS_THRESHOLD_MS = 400L

    /** 会立刻跳页的点击，等一次按压淡片亮起再执行动作。 */
    const val ACTION_DELAY_MS = 120L

    /**
     * 按压时的缩放比例。
     *
     * **1f = 不缩放。** 与 MyPurePlayer 完全一致：只走淡片。
     *
     * 曾经取 0.985 做「实体按键」的手感，代价是通栏列表行（`FileRow` /
     * `FolderListRow` 铺满页面宽度）缩小后左右各让出约 2.5dp，露出页面底色的
     * 竖直细条——用户看到的就是「点击列表时最左侧有个白条一闪而过」。
     * 磁贴类留白在卡片内部（按圆角淡片铺满），缩放也不会露出底色；
     * 通栏行则一定会露，所以统一改为不缩放，视觉差异由淡片承担。
     */
    const val PRESSED_SCALE = 1f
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
        // 记录按下时刻，用来区分「轻点」和「长按结束」。
        var pressStartedAt = 0L
        interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> pressStartedAt = System.currentTimeMillis()
                is PressInteraction.Release -> {
                    // **只有短按才补一段「亮着」的兜底光。**
                    //
                    // 轻点时按下与抬起常落在同一帧，isPressed 可能一次都不为真，
                    // 磁贴完全不亮（用户反馈「点了没反应」）。所以抬手后额外点亮一段。
                    //
                    // 但长按结束时也走 Release：早先无条件兜底 180ms，
                    // 于是手指松开后磁贴还要再亮近 0.2 秒才开始淡出，
                    // 读起来就是「长按的亮片消失很慢」。这里按持续时长区分：
                    // 超过长按阈值就视为长按，不补兜底光，抬手即淡出。
                    val heldMs = if (pressStartedAt > 0L) {
                        System.currentTimeMillis() - pressStartedAt
                    } else 0L
                    if (heldMs < PressFeedback.LONG_PRESS_THRESHOLD_MS) {
                        tapped = true
                        delay(PressFeedback.TAP_MS)
                        tapped = false
                    }
                }
                else -> Unit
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
 * [overrideColor] 用于「本身已有彩色底板、默认淡片读不出来」的区域（主色填充按钮）。
 * 底栏切换原先传白色，与其余亮片不同色（用户 2026-12-18 要求一致），已改回默认
 * [pressFill]：除彩色主按钮外，全应用统一用这一支口径。
 */
@Composable
fun Modifier.pressFeedback(
    interactionSource: MutableInteractionSource,
    enabled: Boolean = true,
    overrideColor: Color? = null,
    /**
     * 按压淡片的圆角。默认 [GlassPressRadius]。
     *
     * **必须跟着宿主形状走**：淡片按自己的圆角路径填充，圆角比卡片小时
     * 四角会留出一弯没盖住的白弧；比卡片大时又会溢出轮廓。
     */
    radius: Dp = GLASS_PRESS_RADIUS,
    /**
     * 淡片相对卡片边缘的内缩量。**默认 0dp：让淡片与描边重叠。**
     *
     * 曾按 MyPurePlayer 的做法内缩 1dp，理由是「避开卡片描边、不把白边染淡」。
     * 但用户明确要求**保持与描边重叠**（2026-12-13）：内缩后淡片与卡片边界之间
     * 会留出一圈没被高亮的缝，看起来像「高亮没铺满整行」；重叠之后整行是完整的一块，
     * 描边被同色覆盖反而是预期的「整行按下去了」。
     *
     * 保留这个参数是为了个别确实需要留白的位置（如自带外框的控件）仍能调。
     */
    inset: Dp = 0.dp,
    /**
     * 强制点亮（不受手指是否按着影响）。
     *
     * 给**拖拽排序中被拖起的那一行**用：手指长按后进入拖动，此时按压事件已经结束，
     * 淡片会立刻淡出——用户看到的是「拖起来的那一行没有高亮」，与周围被让位的行
     * 形成两套视觉。拖动期间保持 [forceLit] = true，那一行就一直是「被拿着」的样子。
     */
    forceLit: Boolean = false,
    /**
     * 是否把高亮交给外层设置卡片绘制。默认跟随环境：
     * 在 [SettingsSection] 的卡片里就用卡片画（整行高亮才能贴到卡片两侧与圆角）。
     *
     * **行内的小控件必须传 `false`。** 例如「默认启动页」分段控件的每一格：
     * 它只有几十 dp 宽，按下去亮起的应该是**这一格自己的圆角小片**；
     * 交给卡片画就变成整行宽的一条 19dp 大块，把旁边两个选项一起盖住——
     * 用户反馈的「默认启动页的亮片搞错了，应该是选项的亮片」就是它。
     */
    useCardHighlight: Boolean = true,
    pressedScale: Float = PressFeedback.PRESSED_SCALE
): Modifier = composed {
    val pressedNow by interactionSource.collectPressedWithTap()
    val pressed = forceLit || pressedNow
    val level = pressLevel(pressed, enabled)
    // 若外层是设置卡片，高亮改由**卡片**绘制：
    // 行自己画的范围永远等于行本身，贴不到卡片两侧，也决定不了最外行的圆角。
    val inSettingsCard = LocalSettingsCardPress.current
    val cardPress = if (useCardHighlight) inSettingsCard else null
    val levelStateForCard = rememberUpdatedState(level)
    val enabledForCard = rememberUpdatedState(enabled)
    // 本行相对卡片的矩形。**由本行自己测量并保存**，不写进共享状态——
    // onGloballyPositioned 对每行都会触发，谁最后布局谁就把共享值覆盖掉，
    // 高亮会画到末行去。只有在「本行确实按下 / 被拖起」时才把矩形提交给卡片。
    var ownTop by remember { mutableFloatStateOf(0f) }
    var ownBottom by remember { mutableFloatStateOf(0f) }
    // 本行的身份标记：只有「开启高亮的那一行」才有权关闭它。
    // 用对象引用而不是坐标比对——坐标在首帧之前是 0（尚未布局），
    // 拿它比对会让收尾失败、高亮卡住不消失。
    val holder = remember { Any() }
    val measuring = if (cardPress != null) {
        Modifier.onGloballyPositioned { coords ->
            ownTop = coords.positionInWindow().y - cardPress.cardTopInWindow
            ownBottom = ownTop + coords.size.height.toFloat()
        }
    } else Modifier
    if (cardPress != null) {
        SideEffect {
            val lit = enabledForCard.value && levelStateForCard.value > 0.001f
            if (lit) {
                cardPress.rowTop = ownTop
                cardPress.rowBottom = ownBottom
                cardPress.level = levelStateForCard.value
                cardPress.holder = holder
                cardPress.active = true
            } else if (cardPress.active && cardPress.holder === holder) {
                // 只由「当前高亮的那一行」负责收尾：别的行的 SideEffect 也在跑，
                // 不加这层判断就会被它们把正在淡出的高亮提前关掉。
                cardPress.active = false
            }
        }
    }
    // **高亮归属从「卡片」切到「本行自己」时，清掉卡片上残留的亮片。**
    //
    // 可拖拽行被拖起的瞬间 useCardHighlight 由 true 变 false（亮片改由本行画，
    // 才能跟着 graphicsLayer.translationY 走）。切换后上面的 SideEffect 因
    // cardPress == null 不再执行，若此刻卡片上正亮着本行此前提交的高亮，
    // 就没有任何代码去关它——卡片层会一直在旧位置画着一块不动的亮片，
    // 与跟手的那块叠加，正是「亮片到下层固定了」。
    // DisposableEffect 的 key 是 cardPress：切换那一刻会 dispose 上一次的块，
    // 在闭包里用旧 cardPress 判断 holder 身份，只清本行提交的那一块。
    DisposableEffect(cardPress) {
        onDispose {
            if (cardPress != null && cardPress.active && cardPress.holder === holder) {
                cardPress.active = false
            }
        }
    }
    val fill = overrideColor ?: pressFill()
    // **拖拽抬起的那一行不缩放。**
    //
    // forceLit 时 pressed 恒为 true，若照常缩到 0.985，行自绘的亮片也跟着缩小：
    // 卡片宽约 360dp 时两侧各少 2.7dp，正是用户说的「拖拽时亮片左右覆盖不全」。
    // 拖动的行已经靠 translationY + 阴影表达「拿起来了」，不需要再靠缩放表达按压。
    val scaled = enabled && pressed && !forceLit
    val scale by animateFloatAsState(
        targetValue = if (scaled) pressedScale else 1f,
        animationSpec = tween(
            durationMillis = if (scaled) PressFeedback.RISE_MS else PressFeedback.FALL_MS,
            easing = MotionTokens.Easing
        ),
        label = "press-scale"
    )
    // 不缩放时**连 graphicsLayer 都不加**：它会给每个节点分配一个离屏图层，
    // 列表一屏十几行就是十几个 RenderNode，纯属白花时间；而缩放恒为 1f 时
    // 该图层没有任何可见作用。
    val scaleLayer = if (pressedScale != 1f) {
        Modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
    } else Modifier
    // 见下方 drawWithCache 里的说明：绘制回调只能读 State，不能捕获 Float。
    val levelState = rememberUpdatedState(level)
    val fillState = rememberUpdatedState(fill)
    this
        .then(measuring)
        .then(scaleLayer)
        // **按圆角路径直接填色，不建图层、不 clip。**
        //
        // 早先用 drawBehind + drawRect：那是一块**矩形**，压在圆角卡片上时
        // 四角会露出直角（用户截图里「圆角里套了个方框」）。用 clip 修又会
        // 为每一行建一个离屏图层，图层边界仍是方的，浅色主题下依然能看到直角边
        // —— 这正是 MyPurePlayer 踩过并写在 GlassPress 注释里的坑。
        // 正确做法是 createOutline + drawPath：边界永远跟着圆角走，开销也更低。
        .drawWithCache {
            // **在设置卡片里由卡片绘制，行自己不画**：两边都画会叠加成两倍亮度，
            // 而且行自己那块永远贴不到卡片两侧（这正是用户反馈的缝的来源）。
            if (!enabled || cardPress != null) return@drawWithCache onDrawBehind {}
            // **level 必须用 State 读，不能捕获普通 Float。**
            //
            // `level` 是 animateFloatAsState 返回的值，它在组合之间变化；
            // 而 drawWithCache 的 onDrawBehind 只会随缓存失效重新执行，
            // 直接捕获 Float 会把「创建那一刻的值」（通常是 0）固化进绘制回调，
            // 结果是**淡片永远不显示**——即便逻辑上 pressed 已经为 true。
            // rememberUpdatedState 让回调每次读到的都是最新值（State 在组合期就已创建好）。
            val insetPx = inset.toPx()
            val w = (size.width - insetPx * 2f).coerceAtLeast(0f)
            val h = (size.height - insetPx * 2f).coerceAtLeast(0f)
            val outline = RoundedCornerShape(radius).createOutline(Size(w, h), layoutDirection, this)
            val path = Path().apply {
                addOutline(outline)
                translate(Offset(insetPx, insetPx))
            }
            // drawBehind 的绘制范围**不会**超出本节点边界。节点尺寸就是卡片内区，
            // 所以淡片最多铺到卡片内区边缘，描边本身仍会露出来一圈。
            // 视觉上这就是「淡片与描边之间还有缝」——即便 inset 已经是 0。
            onDrawBehind {
                val lv = levelState.value
                if (lv <= 0.001f) return@onDrawBehind
                val c = fillState.value
                drawPath(path, c.copy(alpha = c.alpha * lv))
            }
        }
}

/**
 * 按压淡片的圆角。与设置卡片 19dp 相差 5dp，贴在内侧读作同一族。
 * 与 MyPurePlayer 的 `GlassPress.radius = 14.dp` 同口径（卡片 20dp / 淡片 14dp）。
 */
val GLASS_PRESS_RADIUS: Dp = 14.dp

/**
 * 按压淡片颜色。用户 2026-12-21：「触感反馈淡一些，选中时颜色深一些」——
 * 把按压从原先的亮色主色 20% / 深色白 12% 适度降一档，
 * 让持久的选中态（[selectedRowBackground]，primary 16%）在视觉权重上压过瞬时按压。
 *
 * 为什么不降得更低：旧值 0.06 压在淡色卡片上只差 2~3/255，用户反馈「点击完全没有触感」。
 * 这里保留 15% 主色 / 10% 白——仍远高于看不出的旧值，能读出明确的色片，
 * 又不会盖住文字；深色下必须换白，否则主色压在深底上等于没画。
 */
@Composable
fun pressFill(): Color {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (dark) Color.White.copy(alpha = PRESS_FILL_ALPHA_DARK)
    else MaterialTheme.colorScheme.primary.copy(alpha = PRESS_FILL_ALPHA_LIGHT)
}

/** 亮色主题下按压淡片的强度（主色 15%）。低于选中态，仍远高于看不出的旧值 0.06。 */
const val PRESS_FILL_ALPHA_LIGHT = 0.15f

/** 深色主题下按压淡片的强度（白色 10%）。深底上主色压不出变化，必须换白。 */
const val PRESS_FILL_ALPHA_DARK = 0.10f

/**
 * 长按之后「吃掉那次 click」的时限（毫秒）。
 *
 * 取值理由：长按被识别后，抬起产生的 click 与长按判定几乎同一时刻（几十毫秒内）；
 * 而用户紧接着的下一次真实点按，人手最快也要 150ms 以上。取 300ms 足够吃掉
 * 长按尾巴的 click，又不会误伤正常点按。
 *
 * 早先用一次性布尔标记，长按（在真机上不派发 click）会让标记永久挂着，
 * 把下一次真正的点按吞掉——「长按后第一次点按没反应、第二次才生效」。
 */
const val LONG_PRESS_CLICK_GUARD_MS = 300L

/**
 * 带底色的按钮专用按压亮片：**画在按钮内容之上**。
 *
 * 为什么不能用 [pressFeedback]：它是 `onDrawBehind`，对没有底板的磁贴/列表行可见，
 * 但 M3 `Button` / `TextButton` 的 Surface 底色画在更内层，会把外层的淡片盖掉。
 * 这里改用 `onDrawWithContent`（先画内容、再叠亮片），底色与 ripple 都能被盖住。
 *
 * M3 自带的 ripple 本身只有 10% 状态层，在蓝色主按钮 / 浅底文字按钮上变化很淡
 * （真机按住登录按钮实测通道差约 9/255，截图几乎看不出——用户 2026-12-17：
 * 「点击按钮时没有触感亮片」）。叠加这一层 20% 亮片后按住有明确的整块提亮。
 *
 * @param insetVertical 按钮视觉高度比触控区小多少（M3 48dp 触控区里 40dp 按钮上下各
 *   多 4dp）：亮片只盖按钮本体，不溢出到触控区外。
 */
@Composable
fun Modifier.pressOverlay(
    interactionSource: MutableInteractionSource,
    radius: Dp = 12.dp,
    enabled: Boolean = true,
    insetVertical: Dp = 0.dp,
    overrideColor: Color? = null
): Modifier = composed {
    val pressedNow by interactionSource.collectPressedWithTap()
    val level = pressLevel(pressedNow, enabled)
    val levelState = rememberUpdatedState(level)
    val fill = overrideColor ?: pressFill()
    val fillState = rememberUpdatedState(fill)
    this.drawWithCache {
        val insetPx = insetVertical.toPx()
        val h = (size.height - insetPx * 2f).coerceAtLeast(0f)
        val outline = RoundedCornerShape(radius).createOutline(Size(size.width, h), layoutDirection, this)
        val path = Path().apply {
            addOutline(outline)
            translate(Offset(0f, insetPx))
        }
        onDrawWithContent {
            drawContent()
            val lv = levelState.value
            if (lv > 0.001f) {
                val c = fillState.value
                drawPath(path, c.copy(alpha = c.alpha * lv))
            }
        }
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
 * **默认不画系统波纹**（`indication = null`）。原因与 MyPurePlayer 的
 * `glassPressable` 完全一致：M3 的 ripple 是按**矩形**铺满点击区的填充，
 * 整行可点的设置行横跨圆角卡片，按下去就是一块直角亮斑，压在圆角上「一眼就是错的」；
 * 部分 ROM 还会给可点节点补一圈直角焦点框。
 *
 * 按压反馈改由 [pressFeedback] 按圆角路径自绘。需要波纹的少数场景仍可显式传入
 * `indication` 覆盖默认值。
 *
 * 名字保留 `haptic` 前缀只是为了让既有调用点不用改动——**它没有任何震动**，
 * 项目口径是只有错误提示才值得震动。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.hapticCombinedClickable(
    interactionSource: MutableInteractionSource? = null,
    indication: Indication? = null,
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

/**
 * 只有点击的场景（工具栏按钮、设置行、分类磁贴）。
 *
 * 与 [hapticCombinedClickable] 一样**默认不画系统波纹**，按压反馈交给 [pressFeedback]
 * 按圆角自绘：系统波纹是矩形，压在圆角卡片/磁贴上会在四角露出直角。
 */
@Composable
fun Modifier.hapticClickable(
    interactionSource: MutableInteractionSource? = null,
    indication: Indication? = null,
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
 * 标题栏 / 工具栏图标按钮的统一入口：**只有一层按压反馈**。
 *
 * M3 `IconButton` 自带 ripple（LocalIndication），调用方若再叠 [pressFeedback]，
 * 一次点击会同时亮起「系统波纹 + 自绘淡片」两层反馈——用户 2026-12-21 反馈的
 * 「右上角更多、排序等按钮有多个触感反馈」正是这个叠加。这里不用 M3 IconButton，
 * 改用 [Box] + [hapticClickable]（默认 `indication = null`，从根上不画系统波纹）
 * + [pressFeedback]，只保留全应用统一口径的一层淡片；原本裸用 IconButton（排序、
 * 视图切换等）也由此获得一致的点按反馈。
 *
 * 尺寸默认 40dp：与现有标题栏口径一致（IconButton 的 48dp 最小触控区会把标题栏
 * 撑高，进入选择态时整页跳动）。
 */
@Composable
fun RipplelessIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier.size(40.dp),
    enabled: Boolean = true,
    radius: Dp = 20.dp,
    pressedScale: Float = 0.94f,
    content: @Composable () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .hapticClickable(interactionSource = interaction, enabled = enabled, onClick = onClick)
            .pressFeedback(interaction, radius = radius, enabled = enabled, pressedScale = pressedScale),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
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

/**
 * 下拉菜单项：与全应用统一的一层按压淡片，不画 M3 默认的矩形波纹。
 *
 * M3 `DropdownMenuItem` 自带 `LocalIndication` 波纹，与标题栏
 * [RipplelessIconButton] 的自绘淡片是两套反馈——右上角「更多」菜单点下去
 * 会先闪一下直角波纹，和刚点过的图标按钮观感不一致。这里沿用
 * `DropdownMenuItem` 的 48dp 最小高与 4dp 圆角，把按压反馈换成全局口径，
 * 并把「图标 + 文字」作为一个整体在菜单内水平居中：
 * 图标槽与实际 18dp 图标等宽（不再多出 3dp 空白），图标与文字间距 10dp，
 * 左侧 14dp、右侧 20dp，右侧多留 6dp，避免菜单项贴右侧边界显得局促。
 */
@Composable
fun PressableDropdownMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    leadingIcon: @Composable (() -> Unit)? = null,
    enabled: Boolean = true
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .hapticClickable(interactionSource = interaction, enabled = enabled, onClick = onClick)
            .pressFeedback(interaction, radius = 4.dp, enabled = enabled)
            .padding(start = 14.dp, top = 8.dp, end = 20.dp, bottom = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leadingIcon != null) {
                Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) { leadingIcon() }
                Spacer(Modifier.width(10.dp))
            }
            Box { text() }
        }
    }
}
