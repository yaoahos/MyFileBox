package com.yaoahos.myfilebox.android.ui

import com.yaoahos.myfilebox.core.TabKey

/** 一次页面切换该用哪种转场。 */
sealed interface PageMotionKind {
    /** 进入下一层页面。 */
    data object Forward : PageMotionKind
    /** 回到上一层页面。 */
    data object Back : PageMotionKind
    /** 底栏切换：[toRight] 为 true 表示切到右边那一栏。 */
    data class Tab(val toRight: Boolean) : PageMotionKind
}

/**
 * 判定这次页面切换的方向。
 *
 * - 两次都是底栏页（首页 / 登录页）：按底栏左右顺序决定方向，并且**不进入**前进/返回栈。
 *   底栏是平级的三个入口，不是层级；把它们压进栈会让方向随历史反转，
 *   于是同一排底栏「一会左一会右」。
 * - 其它情况仍按真实回退栈判断：新 key 在栈里 = 返回，否则 = 前进。
 */
internal fun resolvePageMotion(
    stack: PageStack,
    key: String,
    /** 非空表示这是一次跳转：按这条完整层级链重建页面栈，保证进/出方向一致。 */
    chain: List<String>? = null,
    /** 底栏实际显示顺序（用户可在设置里重排）：左右的判定按这个顺序，不按枚举顺序。 */
    tabOrder: List<TabKey> = TabKey.entries
): PageMotionKind {
    if (!chain.isNullOrEmpty()) {
        stack.replaceChain(chain)
        return PageMotionKind.Forward
    }
    val previous = stack.current
    val fromTab = tabKeyOf(previous)
    val toTab = tabKeyOf(key)
    // **从系统页（设置 / 关于 / 主题 / 备份同步）退回底栏首页：方向必须是固定的返回。**
    //
    // 设置页可以从底栏首页、文件夹页、搜索 / 回收站 / 传输页等多处进入；进入时
    // pageKeyOf 把系统页排在最高优先级，但**下层状态并没清掉**。退出时目标页 key
    // 由当时的 state 决定：若之前切过底栏（stack.reset 只留当前栏）或走过跳转链
    // （replaceChain 重建过栈），目标首页 key 可能已不在栈里，于是 stack.update 判成
    // Forward（从右进）；目标仍在栈里时判成 Back（从左进）——这就是「从设置退出，
    // 首页有时从左边、有时从右边出来」。
    // 系统页是覆盖在底栏之上的一层，退出语义恒为「回到下层」，一律 Back，
    // 并把栈收敛到目标底栏页单元素，让下一次进入的方向也有确定基准。
    if (previous != null && previous != key && isSystemPageKey(previous) && toTab != null) {
        stack.reset(key)
        return PageMotionKind.Back
    }
    // 只有**跨栏**才是底栏平移。同一栏内首页 ↔ 登录页（登录门 / 编辑连接）
    // 也各自带 tab 前缀，若按底栏处理会被算成 Tab(toRight=false) 从左滑入——
    // 登录成功后又从左边滑回来，看起来就和其它页面进/退方向不一致。
    // 同一栏内的切换按普通页面走回退栈：进登录是前进、退出/登录成功回首页是返回。
    if (previous != null && previous != key && fromTab != null && toTab != null && fromTab != toTab) {
        stack.reset(key)
        val fromIndex = tabOrder.indexOf(fromTab)
        val toIndex = tabOrder.indexOf(toTab)
        val toRight = if (fromIndex >= 0 && toIndex >= 0) {
            toIndex > fromIndex
        } else {
            toTab.ordinal > fromTab.ordinal
        }
        return PageMotionKind.Tab(toRight = toRight)
    }
    stack.update(key)
    return if (stack.pop) PageMotionKind.Back else PageMotionKind.Forward
}

/**
 * 覆盖在底栏之上的系统页：退出它们一律是「回到下层」。
 *
 * 这里的字面量与 `pageKeyOf` 里各系统页分支的返回值一致（常量定义在 PageHost.kt
 * 且为文件私有，这里不引用以保持两个文件解耦；要改 key 时两处必须一起改）。
 */
private fun isSystemPageKey(key: String): Boolean =
    key == "settings" || key == "appearance" || key == "about" || key == "backupSync"

/** 底栏页面的 key 里取底栏；不是底栏页返回 null。 */
private fun tabKeyOf(key: String?): TabKey? {
    if (key == null) return null
    val name = when {
        key.startsWith(PAGE_HOME) -> key.removePrefix(PAGE_HOME)
        key.startsWith(PAGE_LOGIN) -> key.removePrefix(PAGE_LOGIN)
        else -> return null
    }
    return runCatching { TabKey.valueOf(name) }.getOrNull()
}

/**
 * 页面回退栈：只记录「页面 key」，不管它是首页、底栏还是文件夹。
 * 用真实栈判定方向：新 key 在栈里 = pop，否则 = 前进，
 * 因此不依赖 ViewModel 里可能过期的 navDir，多级返回也不会判错。
 */
class PageStack {
    val keys = mutableListOf<String>()
    var pop: Boolean = false
        private set

    /** 栈顶（当前页面）；尚未入栈时为空。 */
    val current: String?
        get() = keys.lastOrNull()

    fun update(key: String) {
        if (keys.isEmpty()) {
            keys.add(key)
            pop = false
            return
        }
        if (keys.last() == key) return
        val index = keys.indexOfLast { it == key }
        pop = index >= 0
        if (index >= 0) {
            while (keys.size > index + 1) keys.removeAt(keys.size - 1)
        } else {
            keys.add(key)
        }
    }

    /**
     * 重设栈：底栏切换是平级跳转，切完只留当前这一栏当基准，
     * 否则以前去过的栏目会一直躺在栈里影响后面方向判断。
     */
    fun reset(key: String) {
        keys.clear()
        keys.add(key)
        pop = false
    }

    /**
     * 一次「跳转」直接落到一个深页，中间层没有真正打开过。
     *
     * 把这些中间层的 key 一并补齐，页面栈才和真实的层级链一致：
     * 进去是前进，退回每一层都命中栈里的 key、判成返回。否则目标 key 若恰好
     * 以前访问过会被误判成返回（从左边进），返回的父级又因没入栈被判成前进
     * （从右边进），表现就是「一会左一会右」。
     *
     * [keysIn] 从最外层到目标页（含目标），最后一个必须等于当前 pageKey。
     */
    fun replaceChain(keysIn: List<String>) {
        keys.clear()
        keys.addAll(keysIn)
        pop = false
    }

    /** 当前页之下那一页（返回时要露出来的真实页面）。 */
    fun under(): String? = keys.getOrNull(keys.size - 2)
}
