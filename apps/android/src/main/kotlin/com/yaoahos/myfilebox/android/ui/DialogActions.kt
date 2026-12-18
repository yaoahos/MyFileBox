package com.yaoahos.myfilebox.android.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 弹窗右下角的文字按钮。
 *
 * 2026-12-18 两处修正：
 *  · **边框与底色严格同形同尺寸**：M3 默认把可交互组件的最小尺寸撑到 48dp，
 *    而按钮本体是 40dp。边框画在 48dp 外框、底色画在 40dp 内圈，看起来就是
 *    「边框比底色大一圈」。这里统一把最小触控尺寸关掉（两个按钮都关），
 *    40dp 的布局高度、底色、亮片、描边落在同一块圆角矩形上。
 *  · **语义分色**：推荐操作用主色填充，危险操作用错误色，不推荐操作用中性灰，
 *    禁用态是最淡的灰。不再让所有按钮共用一块主题色底、只靠文字颜色区分。
 */
@Composable
fun DialogTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /** 危险动作（删除、清空、彻底移除），用错误色。 */
    destructive: Boolean = false,
    /** 可用但不推荐的次要动作（例如「忽略提醒」），用淡化中性灰。 */
    neutral: Boolean = false,
    /** 推荐动作：填充主色，视觉上明显高于「取消」等次级动作。 */
    recommended: Boolean = false
) {
    val interaction = remember { MutableInteractionSource() }
    val scheme = MaterialTheme.colorScheme
    val container: Color
    val content: Color
    // 描边只传语义色，透明度统一由 softControlOutlineColor 决定，
    // 避免每个分支写一套 alpha（既难维护，也容易出现「禁用态还挂主题色硬边」）。
    val outlineSemantic: Color?
    when {
        !enabled -> {
            container = dialogButtonContainer().copy(alpha = 0.50f)
            content = scheme.onSurface.copy(alpha = 0.38f)
            outlineSemantic = null
        }
        destructive -> {
            container = scheme.error.copy(alpha = 0.13f)
            content = scheme.error
            outlineSemantic = scheme.error
        }
        recommended -> {
            container = scheme.primary
            content = scheme.onPrimary
            // 填充主按钮本身已有完整色块，再套一圈同色描边只会显得笨重。
            outlineSemantic = null
        }
        neutral -> {
            container = dialogButtonContainer().copy(alpha = 0.62f)
            content = scheme.onSurfaceVariant
            // 底色仍带主题倾向，描边跟着走主题色，避免灰黑硬边。
            outlineSemantic = scheme.primary
        }
        else -> {
            container = dialogButtonContainer()
            content = scheme.onSurface
            // 描边走按钮底色同族色（淡主题底 → 主题色），不再用近黑的 onSurface 硬边。
            // 与 destructive（红底 → 红边）同一口径：描边只降透明度，不换色系。
            outlineSemantic = scheme.primary
        }
    }
    val finalContent = if (recommended && enabled) scheme.onPrimary else content
    val disabledContainer = dialogButtonContainer().copy(alpha = 0.45f)
    // 填充态（推荐按钮）不再加描边；其余按钮用柔和语义色描边，
    // 禁用态统一中性淡灰，不跟主题色走（用户 2026-12-18）。
    val outlineModifier = if (enabled && recommended) Modifier
    else Modifier.border(1.dp, softControlOutlineColor(outlineSemantic), RoundedCornerShape(12.dp))

    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        TextButton(
            onClick = onClick,
            enabled = enabled,
            interactionSource = interaction,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.textButtonColors(
                containerColor = container,
                contentColor = finalContent,
                disabledContainerColor = disabledContainer,
                disabledContentColor = scheme.onSurface.copy(alpha = 0.38f)
            ),
            modifier = modifier
                .height(40.dp)
                .then(outlineModifier)
                .pressOverlay(
                    interaction,
                    radius = 12.dp,
                    enabled = enabled,
                    insetVertical = 0.dp,
                    overrideColor = if (recommended && enabled) scheme.onPrimary.copy(alpha = 0.20f) else null
                )
        ) {
            Text(text, fontSize = 14.sp, maxLines = 1, color = finalContent)
        }
    }
}

/**
 * 弹窗内容区里的**纯文字主题色入口**（无底色、无描边）。
 *
 * 正文里的次级链接（如「查看更早的版本」）用主题色纯文字即可，保留最小
 * 触控高度与按压反馈，语义仍是按钮。
 */
@Composable
fun DialogPlainButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .height(40.dp)
            .clip(RoundedCornerShape(8.dp))
            .pressFeedback(interaction, radius = 8.dp, useCardHighlight = false)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
    }
}

/** 弹窗底部一行按钮（右对齐）。 */
@Composable
fun DialogActionRow(
    modifier: Modifier = Modifier,
    primaryText: String? = null,
    onPrimary: (() -> Unit)? = null,
    primaryDestructive: Boolean = false,
    secondaryText: String? = null,
    onSecondary: (() -> Unit)? = null
) {
    Row(
        modifier,
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (secondaryText != null && onSecondary != null) {
            DialogTextButton(text = secondaryText, onClick = onSecondary)
        }
        if (primaryText != null && onPrimary != null) {
            DialogTextButton(
                text = primaryText,
                onClick = onPrimary,
                destructive = primaryDestructive,
                recommended = !primaryDestructive
            )
        }
    }
}

/** 表单弹窗的填充主按钮：与 [DialogTextButton] 同高 40dp、同圆角 12dp。 */
@Composable
fun DialogPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val interaction = remember { MutableInteractionSource() }
    val scheme = MaterialTheme.colorScheme
    // 可用态是完整主题色填充，描边是多余的一圈硬线；禁用态改中性淡灰描边
    //（用户 2026-12-18：置灰按钮配主题色框线很突兀）。
    val outlineModifier = if (enabled) Modifier
    else Modifier.border(1.dp, softControlOutlineColor(), RoundedCornerShape(12.dp))
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        Button(
            onClick = onClick,
            enabled = enabled,
            interactionSource = interaction,
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            colors = ButtonDefaults.buttonColors(
                disabledContainerColor = scheme.onSurface.copy(alpha = 0.08f),
                disabledContentColor = scheme.onSurface.copy(alpha = 0.38f)
            ),
            modifier = modifier
                .height(40.dp)
                .then(outlineModifier)
                .pressOverlay(
                    interaction,
                    radius = 12.dp,
                    enabled = enabled,
                    insetVertical = 0.dp,
                    overrideColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.20f)
                )
        ) {
            Text(text, fontSize = 14.sp, maxLines = 1)
        }
    }
}
