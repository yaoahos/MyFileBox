package com.yaoahos.myfilebox.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 字符级断点注入的契约。
 *
 * 规则（用户 2026-12-16 定稿）：**每个字符之后插入 U+200B**，
 * 唯一例外「下一个字符是标点」时不插（否则标点会落到行首）。
 *
 * 这里锁住三件事：
 *  1. 断点密度：几乎每个字符后都有断点（不再只处理长 ASCII 串）；
 *  2. 例外方向：判断的是**下一个**字符，不是当前字符；
 *  3. 数据无损：去掉 U+200B 必须与原文完全一致。
 */
class TextWrappingBreakTest {

    private val zwsp = '\u200B'

    @Test
    fun `每个字符之后都有断点`() {
        val out = hardBreakable("abcdef")
        // 6 个字符 → 5 个断点（最后一个字符之后不插，后面没有内容可换行）。
        assertEquals(5, out.count { it == zwsp })
        assertEquals("abcdef", out.replace("\u200B", ""))
    }

    @Test
    fun `中文同样逐字插入断点`() {
        val out = hardBreakable("会议纪要")
        assertEquals(3, out.count { it == zwsp })
        assertEquals("会议纪要", out.replace("\u200B", ""))
    }

    @Test
    fun `下一个字符是标点时不在当前位置插断点`() {
        // 「文」的下一个是「。」→ 「文」之后不插，避免「。」顶到行首。
        val out = hardBreakable("文。字")
        val idx = out.indexOf('文')
        assertFalse(
            "标点前不应有断点",
            idx >= 0 && out.length > idx + 1 && out[idx + 1] == zwsp
        )
        // 「。」的下一个是「字」→ 「。」之后照常插。
        val idx2 = out.indexOf('。')
        assertTrue(
            "标点后应当有断点",
            idx2 >= 0 && out.length > idx2 + 1 && out[idx2 + 1] == zwsp
        )
        assertEquals("文。字", out.replace("\u200B", ""))
    }

    @Test
    fun `任何标点前面都不插断点，左括号同样受保护`() {
        // 规则是「下一个字符是标点就不插」，不区分左/右括号 ——
        // 因为 U+200B 是**强制断点**，一旦插了，断行器就会优先在那里断，
        // 括号（不分左右）都会落到下一行行首。
        val out = hardBreakable("数据）后续")
        val rp = out.indexOf('）')
        assertFalse("右括号前不应有断点", rp >= 0 && out[rp - 1] == zwsp)

        val out2 = hardBreakable("说明（附注")
        val lp = out2.indexOf('（')
        assertFalse("左括号前同样不应有断点", lp >= 0 && out2[lp - 1] == zwsp)

        // 括号之后（下一个字符是普通字）照常插。
        assertTrue(out2.length > lp + 1 && out2[lp + 1] == zwsp)
    }

    @Test
    fun `点与连字符不算行首禁则，不阻断断点`() {
        // '.' 在扩展名前极常见；若把它当标点排除，长文件名会在扩展名前留大段空白。
        val out = hardBreakable("report.final")
        val dot = out.indexOf('.')
        assertTrue(
            "点之前应当有断点（任务要求每字符可断）",
            dot >= 0 && out[dot - 1] == zwsp
        )
        // '-' 同理：日期 2024-05-01 里的连字符落行首可接受。
        val out2 = hardBreakable("2024-05")
        val dash = out2.indexOf('-')
        assertTrue(dash >= 0 && out2[dash - 1] == zwsp)
    }

    @Test
    fun `路径去零宽后与原文完全一致`() {
        val path = "/storage/emulated/0/DCIM/Camera/IMG_20240501_123045.jpg"
        val out = hardBreakable(path)
        // **关键契约**：复制出去必须是原路径，不能夹带零宽字符。
        assertEquals(path, out.replace("\u200B", ""))
        assertEquals(6, out.replace("\u200B", "").count { it == '/' })
    }

    @Test
    fun `空串与单字符不插断点`() {
        assertEquals("", hardBreakable(""))
        assertEquals("字", hardBreakable("字"))
    }
}
