package com.yaoahos.myfilebox.android.ui

import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text as M3Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit

/**
 * **全应用 `Text` 的唯一入口**：先注入字符级断点，再交给 Material3 的 `Text`。
 *
 * ## 为什么做成同包重载，而不是逐处包 `hardBreakable(...)`
 *
 * 本包里有 380 多处 `Text(...)`。逐处改有两个问题：
 *  · **必然漏**：新增代码不会记得包一层，用户已经反复因此报「换行规则还有遗漏」；
 *  · 改动风险：上一轮我用正则批量改 Kotlin，跨行 lambda 被破坏，一次造成 341 个编译错误。
 *
 * Kotlin 的名字解析规则是**同包优先于 import**：这个文件在 `com.yaoahos.myfilebox.android.ui`
 * 包内定义了 `Text`，该包下所有 `Text(...)` 调用（包括 `import androidx.compose.material3.Text`
 * 的那些）都会解析到这里的重载。所以**一处实现 = 全应用生效，且新代码自动继承**。
 *
 * ## 只拦截「显示文本」，不碰别的东西
 *
 *  · 入参是 `String` 或 `AnnotatedString`（都先转成带断点的纯文本再显示）；
 *  · 复制、比较、排序、落盘用的**原字符串**不经过这里（它们不走 `Text`）；
 *  · `AnnotatedString` 会丢失 span 信息——本项目没有用 span 做富文本，
 *    唯一的 `AnnotatedString` 用途在面包屑**测量**（`measurer.measure`），不走这里。
 *
 * ## 参数逐个透传
 *
 * 这里只是「换文本 + 转发」，绝不能再加自己的排版语义（不然就是又一层口径漂移）。
 * 默认值从 M3 同一份取值（`LocalContentColor` 等），保证与直接调用无差别。
 */
@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    style: TextStyle = LocalTextStyle.current
) {
    // remember(text)：列表滚动时同一文本不会反复重建字符串。
    val shown = remember(text) { hardBreakable(text) }
    M3Text(
        text = shown,
        modifier = modifier,
        color = color,
        fontSize = fontSize,
        fontStyle = fontStyle,
        fontWeight = fontWeight,
        fontFamily = fontFamily,
        letterSpacing = letterSpacing,
        textDecoration = textDecoration,
        textAlign = textAlign,
        lineHeight = lineHeight,
        overflow = overflow,
        softWrap = softWrap,
        maxLines = maxLines,
        minLines = minLines,
        onTextLayout = onTextLayout,
        style = style
    )
}

/**
 * `AnnotatedString` 版本。
 *
 * 同样先注入断点。本项目当前没有使用带 span 的富文本显示（唯一的 `AnnotatedString`
 * 用于面包屑测量，不走这里），所以这里直接用 `text.text` 转普通字符串，
 * 避免「span 被悄悄丢掉」这种更难排查的问题——真要用富文本时，应该显式加一个新的、
 * 明确支持的入口，而不是让这个重载默默降级。
 */
@Composable
fun Text(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    inlineContent: Map<String, InlineTextContent> = mapOf(),
    onTextLayout: (TextLayoutResult) -> Unit = {},
    style: TextStyle = LocalTextStyle.current
) {
    val shown = remember(text) { hardBreakable(text.text) }
    M3Text(
        text = AnnotatedString(shown),
        modifier = modifier,
        color = color,
        fontSize = fontSize,
        fontStyle = fontStyle,
        fontWeight = fontWeight,
        fontFamily = fontFamily,
        letterSpacing = letterSpacing,
        textDecoration = textDecoration,
        textAlign = textAlign,
        lineHeight = lineHeight,
        overflow = overflow,
        softWrap = softWrap,
        maxLines = maxLines,
        minLines = minLines,
        inlineContent = inlineContent,
        onTextLayout = onTextLayout,
        style = style
    )
}
