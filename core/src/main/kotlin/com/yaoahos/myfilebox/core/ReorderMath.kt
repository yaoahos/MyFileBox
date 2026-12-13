package com.yaoahos.myfilebox.core

/**
 * 拖拽排序的位置换算。
 *
 * 抽成纯函数的理由：这套算式（拖动位移 → 跨行步数 → 让位位移）在真机上
 * 一旦算错，表现就是「手指过一半就跳行」「松手落位与视觉对不上」，
 * 而这些都属于**只在真机才看得见**的缺陷，很难靠人工回归。
 * 把算式拿出来用单测锁住，比每次手动拖一遍可靠。
 *
 * 三处约定：
 * 1. 跨行步数按**被拖那一行的实际高度**取整（行高随内容变化，不能写死）；
 * 2. 让位位移用**被让位那一行自己的高度**（相邻行不等高时才对得齐）；
 * 3. 拖动位移限制在「首行/末行」之间，用同一套实际行高。
 */
object ReorderMath {

    /** 把拖动位移限制在合法范围。 */
    fun clampOffset(offsetPx: Float, fromIndex: Int, totalCount: Int, rowHeightPx: Float): Float {
        if (fromIndex < 0 || totalCount <= 0 || rowHeightPx <= 0f) return 0f
        val min = -fromIndex * rowHeightPx
        val max = (totalCount - 1 - fromIndex) * rowHeightPx
        return offsetPx.coerceIn(min, max)
    }

    /**
     * 净跨行数。过半行才算跨过——这样松手落位总与手指停下的位置一致。
     * [rowHeightPx] 是被拖行的实际高度。
     */
    fun netSteps(offsetPx: Float, rowHeightPx: Float): Int {
        if (rowHeightPx <= 0f) return 0
        return kotlin.math.round(offsetPx / rowHeightPx).toInt()
    }

    /**
     * 某一行该往哪个方向让位。
     *
     * @param fromIndex 被拖行的原始下标
     * @param steps 净跨行数（带符号）
     * @param index 当前行的下标
     * @return 位移像素（0 表示不动）
     */
    fun shiftFor(
        fromIndex: Int,
        steps: Int,
        index: Int,
        selfHeightPx: Float
    ): Float {
        if (fromIndex < 0 || steps == 0) return 0f
        val target = fromIndex + steps
        return when {
            // 向下拖：被跨过的行往上让一格
            steps > 0 && index in (fromIndex + 1)..target -> -selfHeightPx
            // 向上拖：被跨过的行往下让一格
            steps < 0 && index in target until fromIndex -> selfHeightPx
            else -> 0f
        }
    }
}
