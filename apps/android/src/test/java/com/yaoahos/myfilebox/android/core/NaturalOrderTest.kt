package com.yaoahos.myfilebox.android.core

import com.yaoahos.myfilebox.core.NaturalOrder
import com.yaoahos.myfilebox.core.compareNatural
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NaturalOrderTest {

    private fun sorted(vararg items: String): List<String> = items.toList().sortedWith(NaturalOrder)

    @Test
    fun `数字按数值排序而不是字典序`() {
        assertEquals(
            listOf("1", "2", "3", "9", "10", "11", "12", "100"),
            sorted("10", "2", "1", "100", "12", "11", "3", "9")
        )
    }

    @Test
    fun `文件名带编号时按数字段比较`() {
        assertEquals(
            listOf("图1.jpg", "图2.jpg", "图10.jpg", "图11.jpg"),
            sorted("图10.jpg", "图1.jpg", "图11.jpg", "图2.jpg")
        )
        assertEquals(
            listOf("第1章 开始", "第2章 展开", "第10章 结束"),
            sorted("第10章 结束", "第1章 开始", "第2章 展开")
        )
    }

    @Test
    fun `超长数字按位数比较不会溢出`() {
        assertEquals(
            listOf("9", "10", "99999999999999999999"),
            sorted("99999999999999999999", "9", "10")
        )
    }

    @Test
    fun `前导零数值相同则零少的在前`() {
        assertEquals(listOf("1", "01", "001"), sorted("001", "1", "01"))
    }

    @Test
    fun `前缀短的在前`() {
        assertEquals(listOf("abc", "abc1", "abcd"), sorted("abcd", "abc1", "abc"))
    }

    @Test
    fun `大小写不敏感但同字母时顺序确定`() {
        assertEquals(listOf("A", "a", "B", "b"), sorted("b", "A", "a", "B"))
    }

    @Test
    fun `数字段与非数字段混排`() {
        val list = sorted("文件B", "文件A", "文件10", "文件2")
        assertTrue(list.indexOf("文件2") < list.indexOf("文件10"))
        assertTrue(list.containsAll(listOf("文件A", "文件B")))
    }

    @Test
    fun `相同字符串比较为零`() {
        assertEquals(0, compareNatural("报告2026.docx", "报告2026.docx"))
    }

    // ---- 中文拼音排序 ----

    @Test
    fun `中文文件名按拼音排序`() {
        assertEquals(
            listOf("阿狸", "北京", "上海", "西安", "自在"),
            sorted("西安", "北京", "自在", "阿狸", "上海")
        )
    }

    @Test
    fun `中文与英文按拼音混排`() {
        // 阿狸 ali、apple、banana、波 bo
        assertEquals(
            listOf("阿狸", "apple", "banana", "波"),
            sorted("banana", "阿狸", "apple", "波")
        )
    }

    @Test
    fun `拼音相同的字按码点兜底且顺序稳定`() {
        assertEquals(listOf("八", "把"), sorted("把", "八"))
        assertEquals(0, compareNatural("八", "八"))
    }

    @Test
    fun `中文带编号时数字仍按数值比较`() {
        assertEquals(
            listOf("第1章", "第2章", "第10章"),
            sorted("第10章", "第1章", "第2章")
        )
        // 中文数字（一二三）属于汉字，按拼音参与比较，不是数字段。
        assertEquals(
            listOf("第二章", "第一章"),
            sorted("第一章", "第二章") // er < yi
        )
    }

    @Test
    fun `多音字按单字常用读音排序`() {
        // 逐字转换，不做词组消歧：重 → zhong（"重庆" 也按 zhongqing 参与排序）。
        assertEquals(listOf("长", "重"), sorted("重", "长")) // chang < zhong
    }

    @Test
    fun `生僻字与符号不会打乱比较`() {
        val list = sorted("喆.txt", "★收藏", "阿狸.txt", "0000")
        assertEquals(4, list.size)
        assertEquals(0, compareNatural("喆", "喆"))
        assertTrue(list.indexOf("0000") < list.indexOf("阿狸.txt"))
    }

    @Test
    fun `真实目录混合文件名排序`() {
        assertEquals(
            listOf(
                "阿狸.txt", "Apple.txt",
                "报告1.txt", "报告2.txt", "报告10.txt",
                "北京.txt", "波.txt", "苹果.txt", "上海.txt",
                "照片2024-10.jpg", "重庆.txt", "zzz.txt"
            ),
            sorted(
                "重庆.txt", "苹果.txt", "Apple.txt", "报告10.txt", "报告2.txt",
                "报告1.txt", "照片2024-10.jpg", "zzz.txt", "阿狸.txt", "北京.txt",
                "上海.txt", "波.txt"
            )
        )
    }
}
