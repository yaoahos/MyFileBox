package com.yaoahos.myfilebox.android.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.TextUnit

/**
 * 全局统一的「铺满即断」文本样式。
 *
 * ## 规则（用户 2026-12-15 定稿）
 *
 * **文字铺满整行再换行，只要标点符号不落在行首，任何位置都可以断开。**
 *
 * ## 为什么不是 `LineBreak.Paragraph`（上一版选错了）
 *
 * 反编译 `ui-text` 的 `LineBreak` 常量与 `AndroidParagraph` 的
 * `toLayoutBreakStrategy` 映射可以确认：
 *
 * | Compose | Strategy | Android |
 * |---|---|---|
 * | `LineBreak.Simple` | `Simple(1)` | `BREAK_STRATEGY_SIMPLE`(0)，**贪心铺满，不做优化** |
 * | `LineBreak.Paragraph` | `HighQuality(2)` | `BREAK_STRATEGY_HIGH_QUALITY`(1)，**为避免孤行/孤词主动提前断行** |
 *
 * 也就是说，`Paragraph` 里的 `HighQuality` 恰好是「各行空白不一」的成因：
 * 它为了不让最后一行只剩一两个字符，会把前一行**提前断开**，
 * 于是每行都短一截、右边留一片空白。用户反复说的「为了整词换行，
 * 有的行只有一个词，后面全是空的」正是这个策略的行为。
 *
 * 所以这里改成 **`Strategy.Simple` + `Strictness.Strict`**：
 *  · `Simple` = 贪心填满每一行，塞不下才换行，各行宽度一致；
 *  · `Strict` = 行首禁则：`。` `，` `）` 这类标点不允许出现在行首
 *    （这正是用户要的那半句规则）。
 *
 * `WordBreak.Default` 保持默认，`Hyphens.None` 禁止词内插连字符 ——
 * 路径里的 `-` 会被误读成连字符。
 *
 * 用法：`Text(..., style = wrapAnywhereStyle(fontSize = 12.sp))`。
 * **所有会换行的用户可见文本都走它**（标题、名称、路径、提示、弹窗正文）；
 * 只有确定单行的紧凑标签（`maxLines = 1`）保持默认，视觉更整齐。
 */
@Composable
fun wrapAnywhereStyle(
    fontSize: TextUnit,
    lineHeight: TextUnit? = null
): TextStyle = TextStyle(
    fontSize = fontSize,
    lineHeight = lineHeight ?: TextUnit.Unspecified,
    lineBreak = FILL_FIRST_LINE_BREAK,
    hyphens = Hyphens.None
)

/**
 * 全应用唯一的断行口径：**贪心铺满 + 标点不落行首**。
 *
 * 抽成常量是因为它必须被主题层（`Theme.kt` 的 `wrappedTypography`）
 * 和逐处调用（[wrapAnywhereStyle]）共用同一份值。两处各写一遍必然漂移，
 * 而漂移的后果就是用户说的「换行规则还是有一堆遗漏」。
 */
val FILL_FIRST_LINE_BREAK: LineBreak = LineBreak(
    strategy = LineBreak.Strategy.Simple,
    strictness = LineBreak.Strictness.Strict,
    wordBreak = LineBreak.WordBreak.Default
)

/** 同上，但把规则叠加到已有的 TextStyle 上（保留颜色 / 字重 / 字号）。 */
fun TextStyle.wrapAnywhere(): TextStyle = copy(
    lineBreak = FILL_FIRST_LINE_BREAK,
    hyphens = Hyphens.None
)

/**
 * 全局断点注入：**在每个字符之后插入 U+200B 零宽空格**，让每个位置都成为合法断点。
 *
 * ## 规则（用户 2026-12-16 定稿）
 *
 * 1. 每个字符之后插一个 U+200B —— 这样任何两字之间都能断开，
 *    不再依赖「英文只有空格可断」「数字串无法断」这类字符本身的断点规则；
 * 2. **唯一例外**：若「下一个字符是标点」，则不在当前字符后插入。
 *
 * ## 为什么例外是「下一个是标点」而不是「当前是标点」
 *
 * 断点插在 A 与 B 之间，决定的是「能不能在 A 之后换行」，也就是
 * **下一行的行首会是 B**。所以要让标点不落到行首，必须判断 B 是不是标点：
 *  · `文字。` → 在「字」之后不插（否则「。」会被顶到行首）；
 *  · `。文字` → 在「。」之后照常插（下一行首是「文」，没问题）。
 * 判断对象是「下一个」而不是「当前」，方向搞反会变成「标点永远不能出现在行尾」，
 * 那是另一条完全不同的规则。
 *
 * `LineBreak.Strictness.Strict` 也做行首禁则，但它的判定依赖 Android 的断行器，
 * 而 U+200B 是**我们主动插入的强制断点**——断行器会优先在它处断，
 * 所以必须由我们自己在插入时就把「下一字符是标点」这一层挡掉，
 * 否则会出现「。」独占行首。
 *
 * ## 为什么这样不会破坏数据
 *
 * U+200B 宽度为 0、不参与字形渲染，只在断行时作为候选点。
 * 但**它确实进入了字符串本身**，所以：
 *  · **只在显示层调用**（`Text(...)` 的入参）；
 *  · 复制、比较、排序、落盘、路径拼接一律用原字符串。
 * 有单测锁「去掉 U+200B 后必须与原文完全一致」。
 *
 * ## 代价
 *
 * 文本长度翻倍，`Text` 的测量与布局会多扫一遍字符。对列表项（每项几十字符）
 * 可以忽略；这也是用户明确要求的口径，按需求实现。
 */
fun hardBreakable(text: String): String {
    if (text.length < 2) return text
    val sb = StringBuilder(text.length * 2)
    for (i in text.indices) {
        sb.append(text[i])
        // 最后一个字符之后不插：末尾的断点没有意义（后面没有内容可换行）。
        if (i == text.lastIndex) break
        // **唯一例外**：下一个字符是标点时不在当前位置插断点，
        // 否则该标点会被推到下一行行首。
        if (isPunctuation(text[i + 1])) continue
        sb.append('\u200B')
    }
    return sb.toString()
}

/**
 * 标点判定：**行首禁则**覆盖的字符集。
 *
 * 取 Unicode 的 `Po`（其他标点）、`Pd`（破折号）、`Pe`（右括号/右引号）、
 * `Pf`（右引号尾）与常见 ASCII 标点，外加中日韩全角标点。
 *
 * 刻意**不含** `-`（连字符）与 `.`（点在文件扩展名里极常见）：
 *  · `.` 是 `Po`，但 `a.jpg` 的 `.` 若不让断，长文件名会在扩展名前留一大段空白；
 *    而 `.` 落行首的观感问题远小于「路径拦腰截断」；
 *  · `-` 属 `Pd`，但 `2024-05-01` 这类日期里，`-` 落行首是可接受的。
 * 下面是显式字符集而不是按 Unicode 类别全收，就是为了排除这两类。
 */
private fun isPunctuation(c: Char): Boolean = when (c) {
    // 中文 / 全角标点
    '，', '。', '、', '；', '：', '？', '！', '（', '）', '【', '】',
    '《', '》', '「', '」', '『', '』', '〈', '〉', '“', '”', '‘', '’',
    '…', '—', '～', '·', '＊', '％', '＃', '＠', '＆', '｜',
    // ASCII 右括号与右引号（落行首最刺眼的一类）
    ')', ']', '}', '>', '"', '\'',
    // ASCII 句读（不含 '.' 与 '-'，理由见上）
    ',', ';', ':', '?', '!',
    -> true
    else -> false
}
