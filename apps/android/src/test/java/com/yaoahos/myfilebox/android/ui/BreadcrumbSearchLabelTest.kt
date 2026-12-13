package com.yaoahos.myfilebox.android.ui

import com.yaoahos.myfilebox.core.MODULE_LABEL_LOCAL
import com.yaoahos.myfilebox.core.MODULE_LABEL_NET
import com.yaoahos.myfilebox.core.MODULE_LABEL_SYNO
import com.yaoahos.myfilebox.core.SEARCH_LABEL_LOCAL
import com.yaoahos.myfilebox.core.SEARCH_LABEL_SYNO
import com.yaoahos.myfilebox.core.breadcrumbModuleLabel
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 面包屑首段：从搜索结果钻进去的目录要写「本地搜索 / 群晖搜索」。
 *
 * 用户原话：进入文件夹后面包屑应该改成「本地搜索」「群晖搜索」，
 * 「以区分这是搜索结果而不是根目录」。
 */
class BreadcrumbSearchLabelTest {

    @Test
    fun `正常浏览时首段仍是模块名`() {
        assertEquals(MODULE_LABEL_LOCAL, breadcrumbModuleLabel(MODULE_LABEL_LOCAL, false))
        assertEquals(MODULE_LABEL_SYNO, breadcrumbModuleLabel(MODULE_LABEL_SYNO, false))
        assertEquals(MODULE_LABEL_NET, breadcrumbModuleLabel(MODULE_LABEL_NET, false))
    }

    @Test
    fun `从本地搜索结果钻进去时首段是本地搜索`() {
        assertEquals(SEARCH_LABEL_LOCAL, breadcrumbModuleLabel(MODULE_LABEL_LOCAL, true))
    }

    @Test
    fun `从群晖搜索结果钻进去时首段是群晖搜索`() {
        assertEquals(SEARCH_LABEL_SYNO, breadcrumbModuleLabel(MODULE_LABEL_SYNO, true))
    }

    @Test
    fun `网络位置不参与搜索标签切换`() {
        // 网络端没有服务端搜索，结果是全连接的索引，不存在「从搜索结果钻进某个共享」的语境。
        assertEquals(MODULE_LABEL_NET, breadcrumbModuleLabel(MODULE_LABEL_NET, true))
    }
}
