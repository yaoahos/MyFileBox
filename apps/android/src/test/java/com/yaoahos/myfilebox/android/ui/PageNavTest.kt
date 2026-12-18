package com.yaoahos.myfilebox.android.ui

import com.yaoahos.myfilebox.core.TabKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 底栏之间必须按左右顺序滑动，不能跟着「以前去过哪一栏」反转。 */
class PageNavTest {

    private fun motion(vararg keys: String): List<PageMotionKind> {
        val stack = PageStack()
        return keys.map { resolvePageMotion(stack, it) }
    }

    @Test
    fun `底栏切换按左右顺序决定方向`() {
        val kinds = motion("home/LOCAL", "home/NET", "home/SYNO", "home/LOCAL", "home/SYNO")
        assertEquals(PageMotionKind.Forward, kinds[0])
        assertEquals(PageMotionKind.Tab(toRight = true), kinds[1])
        // 中栏在右栏左边：必须往回滑，而不是继续往右。
        assertEquals(PageMotionKind.Tab(toRight = false), kinds[2])
        assertEquals(PageMotionKind.Tab(toRight = false), kinds[3])
        assertEquals(PageMotionKind.Tab(toRight = true), kinds[4])
    }

    @Test
    fun `同一组来回切换方向不会反转`() {
        val stack = PageStack()
        // 本地 → 网络 → 本地 → 网络：两次「本地到网络」必须都是往右。
        val kinds = listOf("home/LOCAL", "home/NET", "home/LOCAL", "home/NET")
            .map { resolvePageMotion(stack, it) }
        assertEquals(PageMotionKind.Tab(toRight = true), kinds[1])
        assertEquals(PageMotionKind.Tab(toRight = false), kinds[2])
        assertEquals(PageMotionKind.Tab(toRight = true), kinds[3])
    }

    @Test
    fun `登录页也算底栏页`() {
        val stack = PageStack()
        resolvePageMotion(stack, "home/LOCAL")
        assertEquals(PageMotionKind.Tab(toRight = true), resolvePageMotion(stack, "login/SYNO"))
        assertEquals(PageMotionKind.Tab(toRight = true), resolvePageMotion(stack, "login/NET"))
    }

    @Test
    fun `底栏切换后进入文件夹仍是前进返回仍是返回`() {
        val stack = PageStack()
        resolvePageMotion(stack, "home/LOCAL")
        resolvePageMotion(stack, "home/NET")
        val enter = resolvePageMotion(stack, "browser/NET//photo/photo/")
        assertEquals(PageMotionKind.Forward, enter)
        val back = resolvePageMotion(stack, "home/NET")
        assertEquals(PageMotionKind.Back, back)
        // 切过来时栈被重设成单层，返回后不会把旧栏目又露出来。
        assertEquals(listOf("home/NET"), stack.keys)
    }

    @Test
    fun `传输跳转深页后进与逐级退方向一致`() {
        val stack = PageStack()
        resolvePageMotion(stack, "home/NET")
        resolvePageMotion(stack, "transfer")
        val leaf = "browser/NET//Backup/Temp/mfbDeep/mfbDeep/"
        val mid = "browser/NET//Backup/Temp/Temp/"
        val root = "browser/NET//Backup/Backup/"
        val chain = listOf("home/NET", root, mid, leaf)

        // 跳转落地：即使 leaf 以前访问过，也强制按前进从右边进。
        val enter = resolvePageMotion(stack, leaf, chain)
        assertEquals(PageMotionKind.Forward, enter)
        assertEquals(chain, stack.keys)

        // 逐级返回：每层 key 都在链里，方向必须都是 Back（从左边退）。
        assertEquals(PageMotionKind.Back, resolvePageMotion(stack, mid))
        assertEquals(PageMotionKind.Back, resolvePageMotion(stack, root))
        assertEquals(PageMotionKind.Back, resolvePageMotion(stack, "home/NET"))
    }

    @Test
    fun `从设置退出到首页方向恒定为返回`() {
        // 场景 1：正常进入设置再退出，目标首页 key 还在栈里。
        val stack1 = PageStack()
        resolvePageMotion(stack1, "home/LOCAL")
        resolvePageMotion(stack1, "settings")
        assertEquals(PageMotionKind.Back, resolvePageMotion(stack1, "home/LOCAL"))

        // 场景 2：进设置前切过底栏（stack.reset 只留当前栏），退出到另一栏首页。
        // 目标 key 不在栈里，旧逻辑会误判成 Forward（从右进）——用户反馈的
        // 「从设置退出，首页有时从左边有时从右边」正是这一支。
        val stack2 = PageStack()
        resolvePageMotion(stack2, "home/LOCAL")
        resolvePageMotion(stack2, "home/NET") // 底栏互切 → reset 成 [home/NET]
        resolvePageMotion(stack2, "settings")
        assertEquals(PageMotionKind.Back, resolvePageMotion(stack2, "home/NET"))
        assertEquals(listOf("home/NET"), stack2.keys)
    }

    @Test
    fun `从关于主题备份页退出同样恒定为返回`() {
        for (system in listOf("about", "appearance", "backupSync")) {
            val stack = PageStack()
            resolvePageMotion(stack, "home/LOCAL")
            resolvePageMotion(stack, "settings")
            resolvePageMotion(stack, system)
            assertEquals(PageMotionKind.Back, resolvePageMotion(stack, "home/LOCAL"))
        }
    }

    @Test
    fun `退出系统页恢复进入时的底栏而不是异步改过的当前栏`() {
        val tabs = listOf(TabKey.LOCAL, TabKey.SYNO, TabKey.NET)
        // 从网络栏进设置，期间自动重连把 tab 改成群晖：退出仍回网络栏。
        assertEquals(
            TabKey.NET,
            tabAfterClosingScreen(Screen.MAIN, TabKey.NET, TabKey.SYNO, tabs)
        )
        // 设置 → 关于仍算系统页内部，不改底栏。
        assertEquals(
            TabKey.SYNO,
            tabAfterClosingScreen(Screen.ABOUT, TabKey.NET, TabKey.SYNO, tabs)
        )
        // 来源栏后来被隐藏：退回可见的当前栏，不跳到看不到的页面。
        assertEquals(
            TabKey.SYNO,
            tabAfterClosingScreen(Screen.MAIN, TabKey.NET, TabKey.SYNO, listOf(TabKey.SYNO))
        )
        // 没有来源记录（老状态）：保持现状。
        assertEquals(
            TabKey.LOCAL,
            tabAfterClosingScreen(Screen.MAIN, null, TabKey.LOCAL, tabs)
        )
    }


    @Test
    fun `同一栏内首页与登录页按栈判定进与退`() {
        val stack = PageStack()
        assertEquals(PageMotionKind.Forward, resolvePageMotion(stack, "home/SYNO"))
        // 首页 → 登录门 / 编辑连接：同一栏内不是底栏平移，按进入算前进。
        assertEquals(PageMotionKind.Forward, resolvePageMotion(stack, "login/SYNO"))
        // 返回 / 登录成功回首页：目标是栈里那一页，按返回算。
        assertEquals(PageMotionKind.Back, resolvePageMotion(stack, "home/SYNO"))
        assertEquals(listOf("home/SYNO"), stack.keys)
    }

    @Test
    fun `底栏重排后方向按实际显示顺序判定`() {
        val stack = PageStack()
        resolvePageMotion(stack, "home/SYNO")
        // 显示顺序 [群晖, 本地, 网络]：群晖 → 本地是往右切。
        assertEquals(
            PageMotionKind.Tab(toRight = true),
            resolvePageMotion(stack, "home/LOCAL", tabOrder = listOf(TabKey.SYNO, TabKey.LOCAL, TabKey.NET))
        )
        // 本地 → 群晖是往左切。
        assertEquals(
            PageMotionKind.Tab(toRight = false),
            resolvePageMotion(stack, "home/SYNO", tabOrder = listOf(TabKey.SYNO, TabKey.LOCAL, TabKey.NET))
        )
    }

    @Test
    fun `文件夹多级返回仍按栈判定`() {
        val stack = PageStack()
        resolvePageMotion(stack, "home/LOCAL")
        resolvePageMotion(stack, "browser/LOCAL//a/a/")
        val deep = resolvePageMotion(stack, "browser/LOCAL//a/b/b/")
        assertEquals(PageMotionKind.Forward, deep)
        val up = resolvePageMotion(stack, "browser/LOCAL//a/a/")
        assertEquals(PageMotionKind.Back, up)
        assertTrue(stack.keys.size == 2)
    }
}
