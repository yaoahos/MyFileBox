package com.yaoahos.myfilebox.android.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 面包屑箭头相对文字的竖直补偿。
 *
 * 用户 2026-12-17：「检查下面包屑的箭头是不是与文字水平居中」。
 *
 * 上一版符号写反了：`return extra.dp`（正值 = Compose 的 `offset(y=正)` = **向下**），
 * 而注释写的是「需要把箭头上移」。结果箭头比文字墨迹中心低约 0.84dp。
 *
 * 这个测试锁的就是**符号**，因为这类错误从代码上看不出（正数也能通过编译）。
 */
class CrumbChevronOffsetTest {

    @Test
    fun `补偿必须为负 即把箭头上移`() {
        // 当前实际参数：lineHeight 14sp / fontSize 12sp
        val dy = crumbChevronOffset(14f, 12f)
        assertTrue(
            "补偿必须是负值（上移）；当前是 ${dy.value}，正值会把箭头往下推",
            dy.value < 0f
        )
        // 绝对值：((14-12)/2)*0.24 = 0.24dp
        assertEquals(-0.24f, dy.value, 0.001f)
    }

    @Test
    fun `行框越大 上移越多`() {
        // 行高从 14 加到 16（默认真实字体的行高），补偿随之增大，方向仍为负。
        val small = crumbChevronOffset(14f, 12f)
        val large = crumbChevronOffset(16f, 12f)
        assertTrue("行高更大时应上移更多", large.value < small.value)
        assertEquals(-0.48f, large.value, 0.001f)
    }

    @Test
    fun `行高等于字号时无需补偿`() {
        assertEquals(0f, crumbChevronOffset(12f, 12f).value, 0.001f)
    }

    @Test
    fun `修正后的偏差比不补偿更小`() {
        // 复算几何：20dp 行框、文字 14dp 居中、12sp 字、箭头 13dp。
        val lineBox = 20f
        val textH = 14f
        val emTop = (lineBox - textH) / 2f + (textH - 12f) / 2f   // = 4.0
        val inkCenter = emTop + 0.48f * 12f                        // = 9.76
        val chevGeo = lineBox / 2f                                 // = 10.0

        val noOffset = kotlin.math.abs(chevGeo - inkCenter)
        val withOffset = kotlin.math.abs(chevGeo + crumbChevronOffset(14f, 12f).value - inkCenter)
        // 系数 0.24 时残差为 0，严格小于不补偿的 0.24dp。
        assertTrue(
            "修正后偏差($withOffset)应小于不补偿($noOffset)",
            withOffset < noOffset
        )
        assertEquals(0f, withOffset, 0.02f)
    }
}
