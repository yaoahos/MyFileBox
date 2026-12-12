package com.yaoahos.myfilebox.android.data

import java.net.URI

/**
 * endpoint 的 host 是否内网地址。只看字面量，不做 DNS（避免在切网瞬间再引入一次阻塞解析）。
 */
internal fun hostLooksPrivate(endpoint: String): Boolean {
    val host = runCatching { URI(endpoint).host }.getOrNull().orEmpty()
    if (host.isBlank()) return false
    if (host == "localhost" || host.startsWith("127.")) return true
    val parts = host.split('.')
    if (parts.size != 4) return false
    val first = parts[0].toIntOrNull() ?: return false
    val second = parts[1].toIntOrNull() ?: return false
    return first == 10 ||
        (first == 192 && second == 168) ||
        (first == 172 && second in 16..31)
}

/**
 * 端点是否是 QuickConnect 官方中转（host 形如 `<id>.<region>.quickconnect.<tld>`）。
 *
 * 只看域名，不看 `session.mode`：mode 是登录时写下的展示文案（「中转」「局域网」「直连」），
 * 换通道后可能还没同步；域名直接说明这条地址是不是中转节点。
 */
internal fun isQuickConnectRelay(endpoint: String): Boolean {
    val host = runCatching { URI(endpoint).host }.getOrNull().orEmpty().lowercase()
    if (host.isBlank()) return false
    return host.endsWith(".quickconnect.cn") ||
        host.endsWith(".quickconnect.to") ||
        host.endsWith(".quickconnect.com")
}

/**
 * 切网后是否必须先重建通道、再发业务请求。
 *
 * 判据一：端点是内网地址、而当前不在局域网 —— 这个地址已经不可达，
 * 直接发请求只会把连接超时耗完。
 *
 * 判据二：端点是 QuickConnect 中转、而当前**在局域网** —— 该升级成局域网直连。
 * 中继跨网络可达，不升级只是慢；但回到家 WiFi 时 NAS 往往就在同一网段，
 * 继续走中继会让整段下载慢一个量级。
 *
 * **判据二不再要求「本次联网只试一次」**（旧实现靠 `relayUpgradePending`）。
 * 那个一次性标记有致命弱点：切网瞬间新网络往往还没就绪，第一次解析失败后标记就被
 * 清掉，于是「数据网登录 → 回家切 WiFi → 下载」这条链路整段都留在中继，直到下次切网。
 * 现在改为「每次请求前都核对，失败只做冷却」（[relayUpgradeCoolingDown]），
 * 冷却结束后会继续尝试，直到真的拿到局域网地址。
 */
internal fun needsChannelRepair(
    endpoint: String,
    onLanTransport: Boolean,
    relay: Boolean = false,
    relayUpgradePending: Boolean = false,
    relayUpgradeCoolingDown: Boolean = false
): Boolean {
    if (endpoint.isBlank()) return false
    if (hostLooksPrivate(endpoint)) return !onLanTransport
    // 在局域网里却还挂着中继节点：升级到直连。冷却期内先按中继用着，不阻塞请求。
    if (relay && onLanTransport && !relayUpgradeCoolingDown) return true
    return relay && onLanTransport && relayUpgradePending
}
