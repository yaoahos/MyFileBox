package com.yaoahos.myfilebox.android.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 切网后「要不要先重建通道」的判定。判错的代价很直接：
 * 该修没修 → 用户白等连接超时；不该修却修 → 平白重解析通道、多等十几秒。
 */
class ChannelPolicyTest {

    @Test
    fun `lan ipv4 ranges are private`() {
        assertTrue(hostLooksPrivate("https://10.0.0.5:5001"))
        assertTrue(hostLooksPrivate("https://192.168.1.10:5001"))
        assertTrue(hostLooksPrivate("https://172.16.0.1"))
        assertTrue(hostLooksPrivate("https://172.31.255.254"))
    }

    @Test
    fun `public and out of range addresses are not private`() {
        assertFalse(hostLooksPrivate("https://172.32.0.1"))
        assertFalse(hostLooksPrivate("https://172.15.0.1"))
        assertFalse(hostLooksPrivate("https://8.8.8.8"))
        assertFalse(hostLooksPrivate("https://example.cn6.quickconnect.cn"))
    }

    @Test
    fun `localhost and malformed input`() {
        assertTrue(hostLooksPrivate("http://localhost:5000"))
        assertTrue(hostLooksPrivate("http://127.0.0.1:5000"))
        assertFalse(hostLooksPrivate(""))
        assertFalse(hostLooksPrivate("not a url"))
    }

    @Test
    fun `private endpoint while off lan needs repair`() {
        assertTrue(needsChannelRepair("https://192.168.1.10:5001", onLanTransport = false))
        // 还在同一局域网里，内网地址正常可用，不该多此一举。
        assertFalse(needsChannelRepair("https://192.168.1.10:5001", onLanTransport = true))
    }

    @Test
    fun `中继升级是优化而不是阻塞：只有不可达的内网端点才挡住请求`() {
        val relay = "https://example.cn6.quickconnect.cn"
        // 中继端点任何位置都可用 → 绝不能挡住请求（否则每次进目录都先重登一遍）。
        assertFalse(blocksRequest(relay, onLanTransport = true))
        assertFalse(blocksRequest(relay, onLanTransport = false))
        // 内网地址还在局域网 → 可直接用，不挡。
        assertFalse(blocksRequest("https://192.168.1.10:5001", onLanTransport = true))
        // 内网地址已离开局域网 → 一定连不上，必须挡。
        assertTrue(blocksRequest("https://192.168.1.10:5001", onLanTransport = false))
        assertFalse(blocksRequest("", onLanTransport = false))
        // 注意：它仍可能被 needsChannelRepair 判成「该升级」，但两者语义不同 ——
        // 「该升级」由后台任务处理，「该阻塞」才是让用户等待的那一类。
        assertTrue(needsChannelRepair(relay, onLanTransport = true, relay = true))
        assertFalse(blocksRequest(relay, onLanTransport = true))
    }

    @Test
    fun `relay endpoint upgrades whenever back on lan`() {
        // 中继地址跨网络可达，不在局域网时不该拦（先重解析等于每次切网白等十几秒）。
        val relay = "https://example.cn6.quickconnect.cn"
        assertTrue(isQuickConnectRelay(relay))
        assertFalse(needsChannelRepair(relay, onLanTransport = false, relay = true))

        // 回到局域网 → 该升级成 LAN 直连。
        //
        // **这里不再要求 `relayUpgradePending`。** 旧判据是「每次联网只给一次机会」，
        // 切网瞬间新网络常常还没就绪，第一次解析失败就把机会用掉了，
        // 之后所有下载 / 阅读都永久留在中继——这就是
        // 「数据网登录 → 回家切 WiFi → 下载还走数据网中继」的根因。
        assertTrue(needsChannelRepair(relay, onLanTransport = true, relay = true))

        // 失败后的冷却期内先按中继用着，不阻塞请求、也不反复白等解析。
        assertFalse(
            needsChannelRepair(
                relay,
                onLanTransport = true,
                relay = true,
                relayUpgradeCoolingDown = true
            )
        )
    }

    @Test
    fun `only quickconnect hosts count as relay`() {
        assertTrue(isQuickConnectRelay("https://abc.cn6.quickconnect.cn"))
        assertTrue(isQuickConnectRelay("https://abc.quickconnect.to"))
        assertTrue(isQuickConnectRelay("https://abc.quickconnect.com"))
        assertFalse(isQuickConnectRelay("https://nas.example.com:5001"))
        assertFalse(isQuickConnectRelay("https://192.168.1.10:5001"))
        assertFalse(isQuickConnectRelay(""))
    }

    @Test
    fun `stable public endpoint never forces a repair`() {
        val ddns = "https://nas.example.com:5001"
        assertFalse(needsChannelRepair(ddns, onLanTransport = true))
        assertFalse(needsChannelRepair(ddns, onLanTransport = false))
    }

    @Test
    fun `blank endpoint is skipped`() {
        assertFalse(needsChannelRepair("", onLanTransport = false))
    }
}
