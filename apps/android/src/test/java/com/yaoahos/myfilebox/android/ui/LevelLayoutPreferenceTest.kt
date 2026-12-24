package com.yaoahos.myfilebox.android.ui

import com.yaoahos.myfilebox.core.AppPrefs
import com.yaoahos.myfilebox.core.TabKey
import com.yaoahos.myfilebox.core.LevelLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 「排列与排序应用到所有层级」的取值契约。
 *
 * 开启时（默认）完全沿用原有三端偏好；关闭时先冻结三端基准，
 * 回退顺序为「本层覆盖 → 冻结基准 base:* → 端级偏好」，
 * 首页与分类/收藏等虚拟页各有独立键，互不串味。
 */
class LevelLayoutPreferenceTest {

    @Test
    fun `层级键按端隔离并归一化末尾斜杠`() {
        assertEquals("local:/storage/emulated/0/DCIM", levelKeyOf(FileContext.LOCAL, "/storage/emulated/0/DCIM/", netId = null, server = ""))
        assertEquals("syno:10.0.0.5:/共享/子目录", levelKeyOf(FileContext.SYNO, "/共享/子目录/", netId = null, server = "10.0.0.5/"))
        assertEquals("syno:10.0.0.5:/", levelKeyOf(FileContext.SYNO, "", netId = null, server = "10.0.0.5"))
        assertEquals("net:conn-7:/media", levelKeyOf(FileContext.NET, "/media/", netId = "conn-7", server = ""))
        assertNull(levelKeyOf(FileContext.LOCAL, "", netId = null, server = ""))
    }

    @Test
    fun `开启时忽略逐层覆盖，保持原有三端偏好`() {
        val prefs = AppPrefs(
            layoutAllLevels = true,
            tabSorts = mapOf("local_key" to "size", "local_dir" to "desc"),
            tabViews = mapOf("local" to "list", "syno" to "grid", "net" to "grid"),
            levelLayouts = mapOf("local:/DCIM" to LevelLayout("grid", "name", "asc"))
        )
        assertEquals("size", effectiveSortKey(prefs, "local", "local:/DCIM"))
        assertEquals("desc", effectiveSortDir(prefs, "local", "local:/DCIM"))
        assertEquals("list", effectiveViewMode(prefs, TabKey.LOCAL, "local:/DCIM"))
    }

    @Test
    fun `关闭时优先逐层覆盖，未改过的字段回退所在端偏好`() {
        val prefs = AppPrefs(
            layoutAllLevels = false,
            tabSorts = mapOf("local_key" to "size", "local_dir" to "desc"),
            tabViews = mapOf("local" to "list", "syno" to "grid", "net" to "grid"),
            levelLayouts = mapOf(
                "local:/DCIM" to LevelLayout(sortKey = "name", sortDir = "asc"),
                "local:/Download" to LevelLayout(viewMode = "grid")
            )
        )
        // DCIM 只改了排序 → 排列仍沿用本地端的 list
        assertEquals("name", effectiveSortKey(prefs, "local", "local:/DCIM"))
        assertEquals("asc", effectiveSortDir(prefs, "local", "local:/DCIM"))
        assertEquals("list", effectiveViewMode(prefs, TabKey.LOCAL, "local:/DCIM"))
        // Download 只改了排列 → 排序仍沿用本地端的 size/desc
        assertEquals("size", effectiveSortKey(prefs, "local", "local:/Download"))
        assertEquals("desc", effectiveSortDir(prefs, "local", "local:/Download"))
        assertEquals("grid", effectiveViewMode(prefs, TabKey.LOCAL, "local:/Download"))
        // 没有覆盖的目录完全沿用所在端偏好
        assertEquals("size", effectiveSortKey(prefs, "local", "local:/Documents"))
        assertEquals("list", effectiveViewMode(prefs, TabKey.LOCAL, "local:/Documents"))
        assertEquals("grid", effectiveViewMode(prefs, TabKey.SYNO, "syno:10.0.0.5:/"))
    }

    @Test
    fun `收藏分类最近与搜索结果不是真实目录层级`() {
        fun page(
            favorites: Boolean = false,
            localCategory: String? = null,
            groupByDate: Boolean = false,
            fromSearchResult: Boolean = false
        ) = BrowserState(
            title = "t", path = "p", ctx = FileContext.LOCAL, items = emptyList(),
            favorites = favorites, localCategory = localCategory,
            groupByDate = groupByDate, fromSearchResult = fromSearchResult
        )
        assertEquals(true, page().isRealDirectoryLevel())
        assertEquals(false, page(favorites = true).isRealDirectoryLevel())
        assertEquals(false, page(localCategory = "图片").isRealDirectoryLevel())
        assertEquals(false, page(groupByDate = true).isRealDirectoryLevel())
        assertEquals(false, page(fromSearchResult = true).isRealDirectoryLevel())
    }

    @Test
    fun `页面转场退出页按快照计算偏好不受实时浏览页影响`() {
        val prefs = AppPrefs(
            layoutAllLevels = false,
            tabSorts = mapOf("local_key" to "name", "local_dir" to "asc"),
            tabViews = mapOf("local" to "list"),
            levelLayouts = mapOf("local:/storage/emulated/0/DCIM" to LevelLayout("grid", "size", "desc"))
        )
        val homeSnapshot = MyFileBoxState(prefs = prefs)
        val folderState = MyFileBoxState(
            prefs = prefs,
            browser = BrowserState(
                title = "DCIM", path = "内部存储 / DCIM", ctx = FileContext.LOCAL,
                items = emptyList(), location = "/storage/emulated/0/DCIM"
            )
        )
        // 新目录读到自己的逐层覆盖
        assertEquals("grid", viewModeOfState(folderState, TabKey.LOCAL, folderState.browser))
        assertEquals("size", sortKeyOfState(folderState, "local", folderState.browser))
        assertEquals("desc", sortDirOfState(folderState, "local", folderState.browser))
        // 退出的首页快照仍按所在端偏好计算，不被实时 state.browser 改写
        assertEquals("list", viewModeOfState(homeSnapshot, TabKey.LOCAL, null))
        assertEquals("name", sortKeyOfState(homeSnapshot, "local", null))
        assertEquals("asc", sortDirOfState(homeSnapshot, "local", null))
    }

    @Test
    fun `首页分类收藏最近与真实目录各有独立层级键`() {
        val s = MyFileBoxState(tab = TabKey.LOCAL)
        assertEquals("virtual:local:home", levelKeyOfState(s, null))
        assertEquals(
            "virtual:local:category:图片", levelKeyOfState(s, BrowserState(
                title = "图片", path = "内部存储 / 图片", ctx = FileContext.LOCAL,
                items = emptyList(), localCategory = "图片"
            ))
        )
        assertEquals(
            "virtual:local:favorites", levelKeyOfState(s, BrowserState(
                title = "收藏", path = "内部存储", ctx = FileContext.LOCAL,
                items = emptyList(), favorites = true
            ))
        )
        assertEquals(
            "virtual:local:category:最近", levelKeyOfState(s, BrowserState(
                title = "最近", path = "内部存储 / 最近", ctx = FileContext.LOCAL,
                items = emptyList(), localCategory = "最近", groupByDate = true
            ))
        )
        assertEquals(
            "local:/storage/emulated/0/DCIM", levelKeyOfState(s, BrowserState(
                title = "DCIM", path = "内部存储 / DCIM", ctx = FileContext.LOCAL,
                items = emptyList(), location = "/storage/emulated/0/DCIM"
            ))
        )
    }

    @Test
    fun `关闭开关冻结基准后首页与分类改动不波及目录`() {
        val before = AppPrefs(
            layoutAllLevels = true,
            tabSorts = mapOf("local_key" to "name", "local_dir" to "asc"),
            tabViews = mapOf("local" to "list", "syno" to "grid", "net" to "grid")
        )
        val closed = layoutAllLevelsPrefsAfterToggle(before, on = false)
        assertEquals(false, closed.layoutAllLevels)
        assertEquals("name", closed.levelLayouts[baseLevelKeyOf("local")]?.sortKey)
        assertEquals("list", closed.levelLayouts[baseLevelKeyOf("local")]?.viewMode)

        // 首页改排序、图片分类改排列、DCIM 改排序：各自只写自己的键。
        val homeKey = virtualLevelKeyOf("local", "home")
        val categoryKey = virtualLevelKeyOf("local", "category:图片")
        val dcimKey = "local:/storage/emulated/0/DCIM"
        val after = closed.copy(levelLayouts = closed.levelLayouts + mapOf(
            homeKey to LevelLayout(sortKey = "size", sortDir = "desc"),
            categoryKey to LevelLayout(viewMode = "grid"),
            dcimKey to LevelLayout(sortKey = "time", sortDir = "desc")
        ))
        // 首页与分类各自生效
        assertEquals("size", effectiveSortKey(after, "local", homeKey))
        assertEquals("grid", effectiveViewMode(after, TabKey.LOCAL, categoryKey))
        assertEquals("name", effectiveSortKey(after, "local", categoryKey))
        // DCIM 只改了排序，排列仍取冻结基准；其它未改目录完全保持关闭瞬间的样子
        assertEquals("time", effectiveSortKey(after, "local", dcimKey))
        assertEquals("list", effectiveViewMode(after, TabKey.LOCAL, dcimKey))
        assertEquals("name", effectiveSortKey(after, "local", "local:/storage/emulated/0/Download"))
        assertEquals("asc", effectiveSortDir(after, "local", "local:/storage/emulated/0/Download"))
        assertEquals("list", effectiveViewMode(after, TabKey.LOCAL, "local:/storage/emulated/0/Download"))
    }

    @Test
    fun `重新开启逐层以首页偏好为准并清空逐层覆盖`() {
        val before = AppPrefs(
            layoutAllLevels = true,
            tabSorts = mapOf("local_key" to "name", "local_dir" to "asc"),
            tabViews = mapOf("local" to "list", "syno" to "grid", "net" to "grid")
        )
        val closed = layoutAllLevelsPrefsAfterToggle(before, on = false)
        val homeKey = virtualLevelKeyOf("local", "home")
        val changed = closed.copy(levelLayouts = closed.levelLayouts + (
            homeKey to LevelLayout(viewMode = "grid", sortKey = "size", sortDir = "desc")
        ))
        val reopened = layoutAllLevelsPrefsAfterToggle(changed, on = true)
        assertEquals(true, reopened.layoutAllLevels)
        assertEquals(emptyMap<String, LevelLayout>(), reopened.levelLayouts)
        assertEquals("size", reopened.tabSorts["local_key"])
        assertEquals("desc", reopened.tabSorts["local_dir"])
        assertEquals("grid", reopened.tabViews["local"])
        assertEquals("grid", reopened.tabViews["syno"])
    }
}
