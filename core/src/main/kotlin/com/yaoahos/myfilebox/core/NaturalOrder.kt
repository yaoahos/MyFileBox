package com.yaoahos.myfilebox.core

import java.util.concurrent.ConcurrentHashMap

/**
 * 自然排序：数字段按数值比较，汉字按拼音比较。
 *
 * 纯字典序（`String.compareTo`）有两个明显问题：
 * - 数字按字符比，"10" 会排在 "2" 前面——编号一多文件列表就完全乱掉。
 * - 汉字按 Unicode 码点比，和拼音顺序无关，"张" 会跑到 "安" 前面。
 *
 * 这里逐段扫描：
 * - 连续数字按数值比（位数不同直接比位数，超长编号也不会溢出）。
 * - 连续「字母 / 汉字」拼成一段比较，汉字先展开成无声调全拼（"阿" → "a"、"张" → "zhang"），
 *   因此中文与英文是**混排**的："阿狸"（ali）排在 "apple" 之前、"张"（zhang）排在 "zip" 之前。
 * - 拼音完全相同的字（"八"/"吧"）再按原字符码点兜底，保证顺序确定、不随列表原始顺序抖动。
 * - 标点等其它字符单独成段，按码点排在字母前。
 *
 * 与常见实现的差别：前导零不参与数值比较，但**数值相同时前导零少的排前面**（"1" 在 "01" 之前），
 * 同一目录里 "1" 与 "01" 不会来回抖动。
 *
 * 拼音数据见 [PinyinTable]（GB2312 全集 6763 字，由 tools/gen_pinyin_table.py 生成）。
 * 生僻字（GBK 扩展区）没有拼音数据，退回按码点排序，排在拼音字之后。
 */
object NaturalOrder : Comparator<String> {
    override fun compare(a: String, b: String): Int = compareNatural(a, b)
}

/** 自然比较：[NaturalOrder] 的实现本体，便于在不想要对象的地方直接调用。 */
fun compareNatural(a: String, b: String): Int {
    if (a == b) return 0
    val sa = segmentsOf(a)
    val sb = segmentsOf(b)
    val n = minOf(sa.size, sb.size)
    for (k in 0 until n) {
        val diff = compareSegment(sa[k], sb[k])
        if (diff != 0) return diff
    }
    // 前缀相同：段数少的在前（"abc" < "abcd"）。
    return sa.size - sb.size
}

/**
 * 一个比较单元。
 *
 * @param primary 比较主键：数字段是原始数字串；文本段是小写字母与拼音拼成的串。
 * @param digits  是否数字段（数字段走数值比较，不按字符比）。
 * @param raw     文本段的原始字符，仅在主键相等时兜底（保证同音字顺序确定）。
 */
private class Segment(val primary: String, val digits: Boolean, val raw: String)

private fun compareSegment(x: Segment, y: Segment): Int {
    if (x.digits && y.digits) return compareDigits(x.primary, y.primary)
    if (!x.digits && !y.digits) {
        val diff = x.primary.compareTo(y.primary)
        if (diff != 0) return diff
        return x.raw.compareTo(y.raw)
    }
    // 一段是数字、一段是文本：按首字符定序（'0'..'9' 都小于字母与符号后的字母）。
    val cx = x.primary[0]
    val cy = y.primary[0]
    if (cx != cy) return cx.compareTo(cy)
    return if (x.digits) -1 else 1
}

/** 数字段比较：位数 → 逐位 → 前导零（少的在前）。 */
private fun compareDigits(a: String, b: String): Int {
    var startA = 0
    while (startA < a.length - 1 && a[startA] == '0') startA++
    var startB = 0
    while (startB < b.length - 1 && b[startB] == '0') startB++

    val lenA = a.length - startA
    val lenB = b.length - startB
    if (lenA != lenB) return lenA - lenB
    for (k in 0 until lenA) {
        val diff = a[startA + k].compareTo(b[startB + k])
        if (diff != 0) return diff
    }
    return startA - startB
}

// 排序时同一个文件名会被反复比较，切分结果缓存起来，避免每次都重扫一遍。
private const val CACHE_LIMIT = 8192
private val segmentCache = ConcurrentHashMap<String, Array<Segment>>()

private fun segmentsOf(s: String): Array<Segment> {
    segmentCache[s]?.let { return it }
    val built = buildSegments(s)
    // 目录文件极多时不无限膨胀，超限整体清一次即可（只是重新切分，不影响正确性）。
    if (segmentCache.size >= CACHE_LIMIT) segmentCache.clear()
    segmentCache[s] = built
    return built
}

private fun buildSegments(s: String): Array<Segment> {
    val out = ArrayList<Segment>(s.length + 2)
    var i = 0
    val length = s.length
    while (i < length) {
        val c = s[i]
        if (c in '0'..'9') {
            var end = i + 1
            while (end < length && s[end] in '0'..'9') end++
            out.add(Segment(s.substring(i, end), digits = true, raw = ""))
            i = end
            continue
        }

        // 连续的字母与汉字并成一段：汉字展开成拼音，拼音与字母在同一字母表里比较。
        val letters = StringBuilder()
        val raw = StringBuilder()
        var end = i
        while (end < length) {
            val ch = s[end]
            if (ch in '0'..'9') break
            val pinyin = pinyinOf(ch)
            if (pinyin != null) {
                letters.append(pinyin)
                raw.append(ch)
                end++
                continue
            }
            val lower = ch.lowercaseChar()
            if (lower in 'a'..'z') {
                letters.append(lower)
                raw.append(ch)
                end++
                continue
            }
            break
        }
        if (end > i) {
            out.add(Segment(letters.toString(), digits = false, raw = raw.toString()))
            i = end
        } else {
            // 标点、空格等：单独成段，按码点比较（排在字母之前）。
            out.add(Segment(s[i].lowercaseChar().toString(), digits = false, raw = s[i].toString()))
            i++
        }
    }
    return out.toTypedArray()
}

// 拼音表按需解析：纯英文目录不会触发，省掉一份常驻内存。
private val pinyinTable: Map<Char, String> by lazy { parsePinyin(PinyinTable.data) }

private fun pinyinOf(c: Char): String? {
    if (c.code < 0x3400) return null // 拉丁字母与常见标点直接走快速路径
    return pinyinTable[c]
}

private fun parsePinyin(data: String): Map<Char, String> {
    val map = HashMap<Char, String>(8192)
    var i = 0
    while (i < data.length) {
        val ch = data[i]
        var end = i + 1
        while (end < data.length && data[end] in 'a'..'z') end++
        if (end > i + 1) map[ch] = data.substring(i + 1, end)
        i = end
    }
    return map
}
