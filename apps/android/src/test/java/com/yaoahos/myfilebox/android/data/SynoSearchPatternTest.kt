package com.yaoahos.myfilebox.android.data

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 群晖服务端搜索的 pattern 翻译规则。
 *
 * DSM 的 `pattern` 只支持一层通配，无法表达「关键词 + 后缀」；翻译错了就会
 * 「搜不到」或「搜出一堆无关文件」，而这两者用户都只能理解为搜索坏了。
 */
class SynoSearchPatternTest {

    @Test
    fun `关键词只加后置星号，不加前置`() {
        // 官方 File Station 帮助（DSM 7 关键字搜索运算符）明确写着：
        //   `*[X]*` 列出包含 [X] 的匹配项，且 [X] 之后有零及以上个任意字符；
        //   **当放置在关键字之前（如 `*[X]`）时，此运算符不起作用。**
        // 即 DSM 的 glob 不支持前置通配符。早先一律写 `*词*`，那个前置 `*`
        // 被忽略后语义退化成「必须以该词开头」——`my-link.txt` 就永远搜不到，
        // 这正是「搜 link 什么都搜不到」的根因。
        assertEquals("*报告*", synoSearchPattern("报告", emptySet()))
        assertEquals("*2024*", synoSearchPattern("2024", emptySet()))
    }

    @Test
    fun `只选单个后缀时按扩展名匹配`() {
        assertEquals("*.jpg", synoSearchPattern("", setOf("jpg")))
        assertEquals("*.pdf", synoSearchPattern("", setOf("pdf")))
    }

    @Test
    fun `多后缀用空格分隔，最多取八个`() {
        // 官方只支持 glob 的 ? / * 与**空格分隔的多个 pattern**；
        // 早先写的 `*[jpg|png]*` 用了 DS file 客户端的「字符集」写法，
        // 服务端不认，于是筛选后缀时什么都搜不到。
        assertEquals("*.jpg *.png", synoSearchPattern("", setOf("jpg", "png")))
        val many = (1..12).map { "e$it" }.toSet()
        val pattern = synoSearchPattern("", many)
        assertEquals(8, pattern.split(' ').size)
    }

    @Test
    fun `关键词与后缀同时存在时只用关键词`() {
        // 组合通配在部分 DSM 版本不生效，所以这里必须退化成关键词，
        // 后缀交给客户端再筛一遍。
        assertEquals("*报告*", synoSearchPattern("报告", setOf("pdf")))
    }

    @Test
    fun `两者都空时匹配全部`() {
        // 调用方会用这个 pattern 做一次「列全盘」，但真正的空搜索在
        // ViewModel 层就被拦住了（关键词与后缀都空不搜索）。
        assertEquals("*", synoSearchPattern("", emptySet()))
    }

    @Test
    fun `关键词里的通配符原样保留，不做转义`() {
        // 用户输入 `a*b` 时保留它的通配语义：DSM 自己会解释。
        // 若在这里转义成 `a\*b`，反而搜不到任何东西。
        assertEquals("*a*b*", synoSearchPattern("a*b", emptySet()))
    }

    /**
     * 中文长词必须截短——这是真机实测出来的 DSM 缺陷，不是预防性设计。
     *
     * 同一个文件夹 `奥本海默.Oppenheimer.2023.IMAX.UHD...`：
     *   奥本（2 字）→ 2 条；海默（2 字）→ 2 条；奥本海（3 字）→ 0 条；奥本海默 → 0 条
     * 而 `朱雅篇`（3 字）能搜到 12 条，说明与字数无关，是特定多字节序列匹配不上。
     * 服务端修不了，只能把 pattern 收到前两个字，剩余字符由客户端精确过滤。
     */
    @Test
    fun `中文关键词超过两字时服务端只取前两字`() {
        assertEquals("*奥本*", synoSearchPattern("奥本海默", emptySet()))
        assertEquals("*奥本*", synoSearchPattern("奥本海", emptySet()))
        // 两个字的中文关键词本来就能命中，保持原样、不多此一举。
        assertEquals("*奥本*", synoSearchPattern("奥本", emptySet()))
        assertEquals("*朱雅*", synoSearchPattern("朱雅篇", emptySet()))
    }

    @Test
    fun `ASCII 关键词不截短`() {
        // mp4 / link / 2023 这类实测从未失败，截短只会让服务端多扫无用条目。
        assertEquals("*mp4*", synoSearchPattern("mp4", emptySet()))
        assertEquals("*oppenheimer*", synoSearchPattern("oppenheimer", emptySet()))
        assertEquals("*2023*", synoSearchPattern("2023", emptySet()))
    }

    @Test
    fun `中文与后组合时也只取前两字做服务端筛选`() {
        assertEquals("*报告*", synoSearchPattern("报告", setOf("pdf")))
        assertEquals("*奥本*", synoSearchPattern("奥本海默", setOf("mp4")))
    }

    @Test
    fun `前后空白不影响截取`() {
        assertEquals("*奥本*", synoSearchPattern("  奥本海默  ", emptySet()))
    }

    /**
     * 重试时换字头，而不是原样重发。
     *
     * 实测同一个 `*士兵*` 会摇摆：一次 raw=63（62 条命中），另一次 raw=0。
     * 原样重发等于赌同一个失效序列再次成功；换一个字头能绕开那一段。
     */
    @Test
    fun `重试换字头，而不是原样重发`() {
        val v0 = synoSearchPattern("士兵突击", emptySet(), variant = 0)
        val v1 = synoSearchPattern("士兵突击", emptySet(), variant = 1)
        val v2 = synoSearchPattern("士兵突击", emptySet(), variant = 2)
        assertEquals("*士兵*", v0)
        // 从第二个字起取两字：避开「开头两字恰好落在失效序列」的情况。
        assertEquals("*兵突*", v1)
        // 最后退回整词：个别固件上完整词反而可用。
        assertEquals("*士兵突击*", v2)
        // 三次必须互不相同，否则「换字头」没有实际作用。
        assertEquals(3, listOf(v0, v1, v2).distinct().size)
    }

    @Test
    fun `变体序号按周期回绕，不越界`() {
        // 重试上限是 3 次（见 SYNO_SEARCH_RETRY_DELAYS），但别指望调用方一定传这个范围。
        // 用取模而不是「夹到最后一个」：后者会让 variant=0 也落到别的变体上
        //（两字中文词只剩一个变体时尤其明显，见下一条）。
        assertEquals("*士兵*", synoSearchPattern("士兵突击", emptySet(), variant = 9))
        // 9 % 3 == 0，回到第一个变体。
        assertEquals(synoSearchPattern("士兵突击", emptySet(), variant = 0),
            synoSearchPattern("士兵突击", emptySet(), variant = 9))
    }

    @Test
    fun `两个字的中文词不会退化成空 pattern`() {
        // 两个字时 take(2) 与整词相同，去重后只剩一个变体，
        // 任何 variant 都要落在它上面，绝不能在 pattern 里出现 `**`。
        assertEquals("*士兵*", synoSearchPattern("士兵", emptySet(), variant = 0))
        assertEquals("*士兵*", synoSearchPattern("士兵", emptySet(), variant = 5))
    }

    @Test
    fun `ASCII 关键词不受变体影响`() {
        // ASCII 从不截短，换字头对它没有意义；三个变体应当完全一致。
        assertEquals("*mp4*", synoSearchPattern("mp4", emptySet(), variant = 0))
        assertEquals("*mp4*", synoSearchPattern("mp4", emptySet(), variant = 1))
        assertEquals("*mp4*", synoSearchPattern("mp4", emptySet(), variant = 2))
    }
}
