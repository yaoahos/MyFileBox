package com.yaoahos.myfilebox.android.ui

import androidx.compose.foundation.border
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.yaoahos.myfilebox.android.ui.theme.surfaceAlpha
import androidx.compose.material3.AlertDialog as M3AlertDialog

/**
 * 本应用统一的弹窗外壳：转发给 Material3 的 AlertDialog，只替换容器底与描边。
 *
 * 不做背景模糊（用户 2026-12-18 明确「我要的是弹窗透明一点，不是底部页面模糊」）。
 * 弹窗自身取主题派生的 `surfaceContainerHigh`，透明度走全应用统一的 [surfaceAlpha]；
 * 另加一圈主题色描边，保证弹窗在遮罩之上边界清晰（否则半透明底与背后列表糊在一起）。
 */
@Composable
fun AlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    shape: Shape = AlertDialogDefaults.shape,
    containerColor: Color = dialogContainerColor(),
    iconContentColor: Color = AlertDialogDefaults.iconContentColor,
    titleContentColor: Color = AlertDialogDefaults.titleContentColor,
    textContentColor: Color = AlertDialogDefaults.textContentColor,
    tonalElevation: Dp = AlertDialogDefaults.TonalElevation,
    properties: DialogProperties = DialogProperties()
) {
    M3AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        modifier = modifier.border(1.dp, cardOutlineColor(), shape),
        dismissButton = dismissButton,
        icon = icon,
        title = title,
        text = text,
        shape = shape,
        containerColor = containerColor,
        iconContentColor = iconContentColor,
        titleContentColor = titleContentColor,
        textContentColor = textContentColor,
        tonalElevation = tonalElevation,
        properties = properties
    )
}

/**
 * 弹窗容器色：主题派生的 `surfaceContainerHigh` + 全应用统一的 [surfaceAlpha]。
 *
 * 用户 2026-12-18 要求「几种透明度参数统一一下」，弹窗不再单独定 alpha，
 * 与卡片、底栏、设置分区共用同一口径（浅色 0.96 / 夜间 1.0）。边界靠同口径描边表达。
 */
@Composable
internal fun dialogContainerColor(): Color =
    MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = surfaceAlpha())

/**
 * 卡片 / 弹窗 / 按钮共用的描边色。
 *
 * 只把「边界」这一件事从底色里拆出来：底色负责主题色与可见度（文字对比），
 * 描边负责把相邻两块同族底色分开。这样底色可以放心跟随主题色，不必靠压暗底色
 * 换边界（压暗会伤文字对比度，用户 2026-12-18 反馈「底色调整后看不清边界」）。
 *
 * 明暗两套：浅色取更深的主题描边（0.65），深色的 outlineVariant 本身太暗，
 * 改用白色低透明度，确保深色主题下卡片边界同样清晰。
 */
@Composable
internal fun cardOutlineColor(): Color {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (dark) Color.White.copy(alpha = 0.16f)
    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
}

/**
 * 按钮 / 选项片的柔和描边。
 *
 * 用户 2026-12-18：「按钮和选项的描边太突兀了，优化一下与按钮底色更融合一些」。
 * 底色本身只是淡淡一层同族色（主题底 18% / 错误底 13%），原先描边用 42%~58%
 * 的同族色，边比底色深太多，看着像在按钮外又套了一圈硬框。现在把描边压到与底色
 * 同一档强度，只比底色略深一点，边界仍可辨但不抢眼：
 *  · 语义描边（主题 / 错误）：浅色 24%、夜间 34%；
 *  · 中性描边：outlineVariant 36%（夜间白色 9%）；
 *  · 选中态选项：主题色 36%（夜间 48%），保留辨识度但不形成实线框。
 */
@Composable
internal fun softControlOutlineColor(semantic: Color? = null): Color {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    if (semantic != null) return semantic.copy(alpha = if (dark) 0.34f else 0.24f)
    return if (dark) Color.White.copy(alpha = 0.09f)
    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.36f)
}

/** 选中态选项片的描边：保留主题色辨识度，但比实心 primary 柔一档。 */
@Composable
internal fun selectedControlOutlineColor(): Color {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return MaterialTheme.colorScheme.primary.copy(alpha = if (dark) 0.48f else 0.36f)
}

/**
 * 多选选中态底色。用户 2026-12-21：「选中时的颜色很淡，反过来是不是好一些——
 * 触感反馈淡一些，选中时颜色深一些」。
 *
 * 用实心 primary 的一档透明度而非 primaryContainer：后者本就是浅色容器，
 * 再乘 0.45 压在浅色底上几乎看不出；primary 24% 明显更深，且浓于按压亮片
 * （亮色 15% / 深色 10%，见 [pressFill]），让「持久的选中」始终压过「瞬时的按压」。
 * 24% 仍留足对比度：onSurface 文字叠在其上清晰可读。
 */
@Composable
internal fun selectedRowBackground(): Color {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return MaterialTheme.colorScheme.primary.copy(alpha = if (dark) SELECTED_ROW_ALPHA_DARK else SELECTED_ROW_ALPHA_LIGHT)
}

/** 亮色主题选中态底色的主色透明度。必须高于按压亮片 PRESS_FILL_ALPHA_LIGHT。 */
const val SELECTED_ROW_ALPHA_LIGHT = 0.24f

/** 深色主题选中态底色的主色透明度。必须高于按压亮片 PRESS_FILL_ALPHA_DARK。 */
const val SELECTED_ROW_ALPHA_DARK = 0.30f

/**
 * 分段控件 / 选项组的外槽底色（默认启动页、主题模式、压缩格式等共用）。
 *
 * 用比 [cardOutlineColor] 更淡的主题描边色作槽底：选中格再叠一层 primaryContainer，
 * 靠「槽底 → 选中格」两级 + 各自的描边分出边界，颜色同族不跳（用户 2026-12-18：
 * 「这类选项没有边界区分，颜色也不和谐」）。深浅主题各取合适的一档。
 */
@Composable
internal fun segmentTrackColor(): Color {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (dark) Color.White.copy(alpha = 0.05f)
    else MaterialTheme.colorScheme.primary.copy(alpha = 0.06f).compositeOver(Color.White)
}

/**
 * 弹窗次级按钮底色：保留主题色系，但降一档。
 *
 * 2026-12-18 用户指出「按钮底色跟随主题色，不好区分推荐 / 不推荐 / 置灰」。
 * 解决方式是分层而不是把主题色全部抽掉：普通动作用淡主题底，推荐动作填充主色，
 * 危险动作用错误色，不推荐 / 禁用用中性灰。这样既能区分语义，又不会和整体配色脱节。
 */
@Composable
internal fun dialogButtonContainer(): Color {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (dark) Color.White.copy(alpha = 0.14f)
    else MaterialTheme.colorScheme.primary.copy(alpha = 0.18f).compositeOver(Color.White)
}
