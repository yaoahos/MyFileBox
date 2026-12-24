package com.yaoahos.myfilebox.android.data

import com.yaoahos.myfilebox.core.FileEntry
import com.yaoahos.myfilebox.core.FileKinds
import com.yaoahos.myfilebox.core.FileKind
import com.yaoahos.myfilebox.core.RecycleItem
import com.yaoahos.myfilebox.core.Session
import com.yaoahos.myfilebox.core.ShareFolder
import com.yaoahos.myfilebox.core.ShareLink
import com.yaoahos.myfilebox.core.Volume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit

data class ParsedServer(
    val host: String,
    val port: Int,
    val https: Boolean,
    val quickConnect: Boolean,
    val display: String,
    val baseUrl: String
)

/** QuickConnect 的三条通道：局域网直连、外网直连（端口映射 / DDNS）、官方中转。 */
enum class QcChannel { LAN, DIRECT, RELAY }

data class QuickConnectEndpoint(
    val baseUrl: String,
    val label: String,
    val channel: QcChannel = QcChannel.DIRECT
)

private fun buildClient(
    insecure: Boolean,
    connectSeconds: Long = NetTimeouts.CONNECT_SECONDS,
    readSeconds: Long = NetTimeouts.READ_SECONDS
): OkHttpClient = OkHttpClient.Builder()
    .apply {
        if (insecure) {
            // 「允许自签名证书」开关默认开启（群晖 LAN 的 https://<IP>:5001 普遍自签，
            // 严格校验会导致连不上）。此处的放行只用于本仓库自己构建的 OkHttpClient，
            // 不安装到 JVM 全局：系统 WebView / 其他组件仍走默认校验。
            // 用户在设置里关掉开关后，新构建的 client 不进入这个分支，恢复严格校验。
            val trust = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
            val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), SecureRandom()) }
            sslSocketFactory(ssl.socketFactory, trust)
            hostnameVerifier { _, _ -> true }
        }
    }
    .connectTimeout(connectSeconds, TimeUnit.SECONDS)
    .readTimeout(readSeconds, TimeUnit.SECONDS)
    .writeTimeout(60, TimeUnit.SECONDS)
    .build()

/** 一次上传尝试的参数组合：sid 放哪、path 放哪、是否带 Cookie。 */
private data class UploadPlan(
    val version: String,
    val querySid: Int,
    val bodyFields: Boolean,
    val bodySid: Boolean,
    val cookie: Boolean
)

class DsmRepository {
    private var client: OkHttpClient = buildClient(insecure = false)

    /**
     * 切网后专用客户端：旧网络里的端点已经不可达，用短超时尽快失败，
     * 让界面立刻给出「网络已变化」，而不是让用户对着转圈等满 12 秒连接超时。
     */
    private var fastClient: OkHttpClient = buildClient(
        insecure = false,
        connectSeconds = NetTimeouts.QUICK_CONNECT_SECONDS,
        readSeconds = NetTimeouts.QUICK_READ_SECONDS
    )

    private var insecureTls = false

    /**
     * 由 App 层注入：当前网络是否是 WiFi / 以太网（局域网候选可能可达）。
     *
     * 用它判断「现在可能就在 NAS 的局域网里」。不要用扫网卡地址替代：移动数据下
     * 运营商普遍分配 10.x 内网地址，扫出来也是 site-local，会把蜂窝误判成局域网，
     * 于是每次都跳过中继缓存去做完整解析，纯数据网络下白白多等十几秒。
     */
    internal var onLanNetwork: () -> Boolean = { false }

    /** Explicit opt-in for self-signed NAS certificates; off by default. */
    fun allowSelfSignedCertificates(enabled: Boolean) {
        insecureTls = enabled
        client = buildClient(insecure = enabled)
        fastClient = buildClient(
            insecure = enabled,
            connectSeconds = NetTimeouts.QUICK_CONNECT_SECONDS,
            readSeconds = NetTimeouts.QUICK_READ_SECONDS
        )
    }

    /** Human-readable reason for the last failed upload/login, consumed by the UI. */
    @Volatile var lastError: String? = null
    fun parseServer(raw: String, preferHttps: Boolean): ParsedServer {
        var input = raw.trim().removeSuffix("/")
        var https = preferHttps
        if (input.startsWith("http://", true)) {
            https = false
            input = input.substring(7)
        } else if (input.startsWith("https://", true)) {
            https = true
            input = input.substring(8)
        }
        input = input.substringBefore('/')
        var host = input
        var port = if (https) 5001 else 5000
        if (input.startsWith("[")) {
            val end = input.indexOf(']')
            if (end > 0) {
                host = input.substring(1, end)
                val tail = input.substring(end + 1)
                if (tail.startsWith(":")) port = tail.substring(1).toIntOrNull() ?: port
            }
        } else if (input.count { it == ':' } == 1) {
            host = input.substringBefore(':')
            port = input.substringAfter(':').toIntOrNull() ?: port
        }
        val qc = !host.contains('.') && !host.equals("localhost", true) &&
            host.toLongOrNull() == null && host.count { it == '.' } == 0
        if (qc) {
            // Keep the QuickConnect ID. The real endpoint is resolved at login time.
            return ParsedServer(host, 443, true, true, host, "")
        }
        val display = if ((https && port == 443) || (!https && port == 80)) host else "$host:$port"
        return ParsedServer(host, port, https, false, display, "${if (https) "https" else "http"}://$display")
    }

    /**
     * Resolve a QuickConnect ID into direct DSM endpoints. QuickConnect's
     * <id>.quickconnect.to host serves an HTML portal, not the DSM WebAPI, so it
     * must never be used directly for API calls.
     */
    suspend fun resolveQuickConnect(id: String): List<QuickConnectEndpoint> = withContext(Dispatchers.IO) {
        val payload = JSONArray()
            .put(
                JSONObject()
                    .put("version", 1)
                    .put("command", "get_server_info")
                    .put("stop_when_error", false)
                    .put("stop_when_success", false)
                    .put("id", "dsm_portal_https")
                    .put("serverID", id)
                    .put("is_gofile", false)
            )
            .put(
                JSONObject()
                    .put("version", 1)
                    .put("command", "get_server_info")
                    .put("stop_when_error", false)
                    .put("stop_when_success", false)
                    .put("id", "dsm_portal")
                    .put("serverID", id)
                    .put("is_gofile", false)
            ).toString()
        val endpoints = LinkedHashMap<String, QuickConnectEndpoint>()
        var resolvedAny = false
        // 三个官方解析服务器并发送短超时请求：串行等待被墙 / 被劫持的域名会让
        // 「正在连接…」卡到 30 秒以上。并发后总耗时只等于最慢的那个（<=10s）。
        val resolverClient = buildClient(insecureTls, connectSeconds = 3, readSeconds = 4)
        val hosts = listOf(
            "https://global.quickconnect.cn/Serv.php",
            "https://global.quickconnect.com/Serv.php",
            // 明文 HTTP 在部分运营商数据网络下会被劫持成网页，统一走 HTTPS。
            "https://global.quickconnect.to/Serv.php"
        )
        val responses = coroutineScope {
            hosts.mapIndexed { index, host ->
                async {
                    index to runCatching {
                        val body = payload.toRequestBody("application/json".toMediaType())
                        resolverClient.newCall(Request.Builder().url(host).post(body).build()).execute().use {
                            it.body?.string().orEmpty()
                        }
                    }.getOrNull().orEmpty().trim()
                }
            }.awaitAll()
        }
        for ((_, text) in responses.sortedBy { it.first }) {
            if (text.isBlank() || text == "null" || !text.startsWith("[")) continue
            val array = runCatching { JSONArray(text) }.getOrNull() ?: continue
            // 请求里同时问了 dsm_portal_https 与 dsm_portal，任一返回有效端点都要收下；
            // 旧逻辑只取第 0 项，数据网络下 https 探测失败时会把可用的 http 通道一并丢掉。
            for (n in 0 until array.length()) {
                val entry = array.optJSONObject(n) ?: continue
                if (entry.optInt("errno", 0) != 0) continue
                val server = entry.optJSONObject("server") ?: continue
                resolvedAny = true
                val port = entry.optJSONObject("service")?.optInt("port", 0)?.takeIf { it in 1..65535 }
                    ?: server.optInt("port", 0).takeIf { it in 1..65535 }
                    ?: server.optJSONObject("external")?.optInt("port", 0)?.takeIf { it in 1..65535 }
                    ?: 5001
                val relayHost = entry.optJSONObject("env")?.optString("control_host").orEmpty()
                fun add(hostValue: String?, label: String, channel: QcChannel = QcChannel.DIRECT) {
                    val value = hostValue?.trim().orEmpty().removeSuffix("/")
                    if (value.isBlank() || value.equals("NULL", true)) return
                    val base = if (value.startsWith("http://") || value.startsWith("https://")) value
                    else "https://$value" + if (value.substringAfterLast(':').toIntOrNull() != null) "" else ":$port"
                    endpoints.putIfAbsent(base, QuickConnectEndpoint(base, label, channel))
                }
                val lanObject = server.optJSONObject("lan")
                add(lanObject?.optString("ip"), "局域网", QcChannel.LAN)
                if (lanObject == null) add(server.optString("lan"), "局域网", QcChannel.LAN)
                val interfaces = server.optJSONArray("interface")
                if (interfaces != null) {
                    for (i in 0 until interfaces.length()) {
                        val iface = interfaces.optJSONObject(i) ?: continue
                        val ip = iface.optString("ip")
                        if (ip.isBlank() || ip == "NULL") continue
                        val local = runCatching { java.net.InetAddress.getByName(ip).isSiteLocalAddress }.getOrDefault(false)
                        add(ip, if (local) "局域网" else "外网", if (local) QcChannel.LAN else QcChannel.DIRECT)
                    }
                }
                val smart = server.optJSONObject("smartdns")
                if (smart != null) {
                    add(smart.optString("host"), "直连", QcChannel.DIRECT)
                    val smartLan = smart.optJSONArray("lan")
                    if (smartLan != null && smartLan.length() > 0) {
                        add(smartLan.optString(0), "局域网", QcChannel.LAN)
                    }
                } else {
                    add(server.optString("smartdns"), "直连", QcChannel.DIRECT)
                }
                val external = server.optJSONObject("external")
                add(external?.optString("ip"), "外网", QcChannel.DIRECT)
                add(server.optString("ddns"), "DDNS", QcChannel.DIRECT)
                add(server.optString("fqdn"), "域名", QcChannel.DIRECT)
                // 中转域名只在 443 上监听，不能套用 DSM 的 $port。
                fun addRelay(hostValue: String?) {
                    val value = hostValue?.trim().orEmpty().removeSuffix("/")
                    if (value.isBlank() || value.equals("NULL", true)) return
                    val base = if (value.startsWith("http://") || value.startsWith("https://")) value
                    else "https://$value"
                    endpoints.putIfAbsent(base, QuickConnectEndpoint(base, "中转", QcChannel.RELAY))
                }
                // QuickConnect 真正的中继 API 入口（DS file / DSM 网页版同款）：
                //   https://<id>.<relay_region>.quickconnect.<tld>   例：<id>.cn.quickconnect.cn
                // 该域名在 443 上会 307 跳到实际节点 <id>.<region><n>.quickconnect.<tld>
                //（cn5 / cn6 …），由中继直接转发 DSM WebAPI。
                // 旧实现拼的 <id>.quickconnect.to / .cn / .com 是「Access via Synology」门户页，
                // 返回的是 HTML 而不是 DSM JSON —— 纯数据网络下据此登录必然失败。
                val env = entry.optJSONObject("env")
                val region = env?.optString("relay_region").orEmpty().trim()
                val controlTld = relayHost.substringAfterLast('.', "").ifBlank { "cn" }
                val regions = if (region.isNotEmpty()) listOf(region) else listOf("cn", "us", "eu")
                regions.forEach { addRelay("$id.$it.quickconnect.$controlTld") }
            }
            // 拿到完整有效结果就停，避免再等被墙/被劫持的备用解析域名拖慢登录；
            // 若本轮全是无效条目（劫持页），继续试下一个解析服务器。
            if (resolvedAny) break
        }
        endpoints.values.toList()
    }

    /** 设备当前所处的内网网段（/24），用于判断能否走局域网直连。 */
    private fun localSubnets(): Set<String> = runCatching {
        java.net.NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<java.net.Inet4Address>()
            .filter { it.isSiteLocalAddress }
            .map { it.hostAddress.orEmpty().substringBeforeLast('.') }
            .filter { it.isNotBlank() }
            .toSet()
    }.getOrDefault(emptySet())

    private fun subnetOf(host: String): String? = runCatching {
        val address = java.net.InetAddress.getByName(host)
        if (address is java.net.Inet4Address && address.isSiteLocalAddress) {
            address.hostAddress.orEmpty().substringBeforeLast('.')
        } else null
    }.getOrNull()

    /**
     * 探测端点是否是真正的 DSM WebAPI 入口；成功时返回「跟随重定向后的」base。
     * QuickConnect 中继节点会 307 到 <id>.<region><n>.quickconnect.<tld>，把最终 base
     * 记下来，后续登录 / 上传就不用每次都多一跳。
     */
    private fun probeFinalBase(baseUrl: String): String? = runCatching {
        val probeClient = buildClient(insecureTls, connectSeconds = 5, readSeconds = 8)
        probeClient.newCall(
            Request.Builder()
                .url("${baseUrl.trimEnd('/')}/webapi/query.cgi?api=SYNO.API.Info&version=1&method=query&query=SYNO.API.Auth")
                .get()
                .build()
        ).execute().use { response ->
            if (response.code !in 200..299) return@use null
            val text = response.body?.string().orEmpty().trimStart()
            // 运营商劫持 / QuickConnect 门户都会返回 200 的 HTML，只有真正的 DSM
            // 才会给 {"success":...} 的 JSON。
            if (!(text.startsWith("{") && text.contains("\"success\""))) return@use null
            val url = response.request.url
            buildString {
                append(url.scheme).append("://").append(url.host)
                if (url.port > 0 && url.port != 443 && url.port != 80) append(':').append(url.port)
            }
        }
    }.getOrNull()

    /**
     * 按「内网 / 外网」挑选 QuickConnect 通道：
     * - 设备与 NAS 在同一内网：只走局域网直连，完全不发中转请求；
     * - 外网（含纯数据网络）：直连与官方中转一起探测，都不通则仍返回中转候选让登录阶段重试。
     */
    /**
     * 上一次确认可用的外网通道（QuickConnect ID → 时间戳 + 已钉住的 base）。
     * 冷启动重连、切前后台重连都走同一条通道，没必要每次都重新解析一遍
     *（解析 + 探测在数据网络下要二十多秒）。
     */
    private val fastEndpointCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, String>>()

    /** 网络切换后清空 QuickConnect 端点缓存，强制重新解析（LAN 地址可能失效）。 */
    fun clearQcCache() { fastEndpointCache.clear() }

    /** 网络切换后踢掉连接池里的死连接（旧 LAN 地址的 socket 已不可达）。 */
    fun evictConnections() {
        runCatching { client.connectionPool.evictAll() }
    }

    suspend fun quickConnectCandidates(id: String): List<QuickConnectEndpoint> = withContext(Dispatchers.IO) {
        // 2 分钟内用过同一个 ID：先探上次那条通道，命中就直接用，省掉整套解析。
        // 例外是「现在在局域网里」：缓存里记的是外网 / 中转通道，家里 WiFi 下
        // 命中它等于整段下载都走中转（比 LAN 直连慢一个量级），宁可多花几秒重新解析。
        fastEndpointCache[id]?.let { (at, base) ->
            if (System.currentTimeMillis() - at < 2 * 60_000L && !onLanNetwork()) {
                val pinned = probeFinalBase(base)
                if (pinned != null) {
                    fastEndpointCache[id] = System.currentTimeMillis() to pinned
                    return@withContext listOf(QuickConnectEndpoint(pinned, "中转", QcChannel.RELAY))
                }
            }
        }
        // 官方区域中继域名可由 QuickConnect ID 直接拼出，不依赖解析服务器。
        // 运营商数据网络下 global.quickconnect.* 解析服务常不可达，若因此返回空列表，
        // 登录阶段会直接报「未找到该 QuickConnect ID」。
        val builtInRelay = listOf(
            QuickConnectEndpoint("https://$id.cn.quickconnect.cn", "中转", QcChannel.RELAY),
            // .to 与 .cn 是同一套区域中继，运营商劫持其一时另一条仍可用。
            QuickConnectEndpoint("https://$id.cn.quickconnect.to", "中转", QcChannel.RELAY)
        )
        val all = resolveQuickConnect(id)
        val relay = (all.filter { it.channel == QcChannel.RELAY } + builtInRelay)
            .distinctBy { it.baseUrl }
        // 解析服务不可达时仍给出中继候选，交给登录阶段用正常超时逐个试。
        if (all.isEmpty()) return@withContext relay
        val lan = all.filter { it.channel == QcChannel.LAN }
        val direct = all.filter { it.channel == QcChannel.DIRECT }

        val lanSubnets = localSubnets()
        val sameLan = lan.any { endpoint ->
            val host = runCatching { java.net.URI(endpoint.baseUrl).host }.getOrNull().orEmpty()
            val subnet = subnetOf(host)
            subnet != null && subnet in lanSubnets
        }
        if (sameLan) {
            val reachableLan = probeAll(lan)
            if (reachableLan.isNotEmpty()) {
                return@withContext (reachableLan + direct.take(1) + relay).distinctBy { it.baseUrl }
            }
        }
        // 外网：直连优先，官方中继始终作为兜底候选。
        // 中继也要参与探测：正确的区域中继域名会 307 到具体节点并返回 DSM JSON，
        // 探测通过后 base 被钉到最终节点（如 example.cn6.quickconnect.cn），登录一次命中。
        // 直连与中继并发探测：顺序探的话，没有端口映射的 NAS 会把 12s 连接超时先耗完，
        // 纯数据网络下光是"找到可用通道"就要等半分钟。
        // 直连只给 4s（真有端口映射时 1s 内就能应答），中继给 8s（要经一次 307 跳转）。
        val (reachableDirect, reachableRelay) = coroutineScope {
            val directJob = async { probeAll(direct, 4_000) }
            val relayJob = async { probeAll(relay, 8_000) }
            directJob.await() to relayJob.await()
        }
        // 只有「确认过是外网、中继可用」才写缓存：内网场景走局域网直连，不该被中继截胡。
        reachableRelay.firstOrNull()?.let { fastEndpointCache[id] = System.currentTimeMillis() to it.baseUrl }
        (reachableDirect + reachableRelay + relay).distinctBy { it.baseUrl }
    }

    /**
     * 切网后的快速通道：直接试官方区域中继域名（不依赖解析服务），3 秒内可达就用。
     *
     * 命中时省掉整套 QuickConnect 解析（Serv.php + 直连探测 4s + 中继探测 8s）——
     * 那正是「切网后点刷新要等十几秒」的主因。解析服务在运营商网络下本来也常不可达。
     */
    suspend fun fastRelayCandidate(id: String): QuickConnectEndpoint? = withContext(Dispatchers.IO) {
        val builtIn = listOf(
            QuickConnectEndpoint("https://$id.cn.quickconnect.cn", "中转", QcChannel.RELAY),
            QuickConnectEndpoint("https://$id.cn.quickconnect.to", "中转", QcChannel.RELAY)
        )
        probeAll(builtIn, 3_000).firstOrNull()
    }

    /** 并发探测一组端点，返回可达的（base 已钉到最终节点）并保持原顺序。 */
    private fun probeAll(endpoints: List<QuickConnectEndpoint>, waitMs: Long = 10_000): List<QuickConnectEndpoint> {
        if (endpoints.isEmpty()) return emptyList()
        val results = java.util.concurrent.ConcurrentHashMap<String, String>()
        val threads = endpoints.map { endpoint ->
            Thread { results[endpoint.baseUrl] = probeFinalBase(endpoint.baseUrl) ?: "" }.apply { start() }
        }
        threads.forEach { runCatching { it.join(waitMs) } }
        return endpoints.mapNotNull { endpoint ->
            val pinned = results[endpoint.baseUrl]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            if (pinned == endpoint.baseUrl) endpoint else endpoint.copy(baseUrl = pinned)
        }.distinctBy { it.baseUrl }
    }

    fun describeServer(raw: String, preferHttps: Boolean): String {
        val value = raw.trim()
        if (value.isBlank()) return "自动识别 DSM 地址、IP、域名或 QuickConnect ID"
        val parsed = parseServer(value, preferHttps)
        return if (parsed.quickConnect) {
            "https://${parsed.host}:5001 · 或 QuickConnect ID 自动解析"
        } else {
            "${if (parsed.https) "HTTPS" else "HTTP"} · ${parsed.baseUrl}"
        }
    }

    suspend fun login(session: Session, password: String, quick: Boolean = false): DsmLoginResult = withContext(Dispatchers.IO) {
        // 每次登录都重置，避免上一轮的错误码影响本轮「鉴权失败就停」的判断。
        lastErrorCode = 0
        // 切网自愈时旧网络的端点可能已经不可达，用 4s/24s 的 fastClient 尽快换下一个候选；
        // 手动登录仍用常规 client，避免弱网下把正常登录误判成失败。
        val http = if (quick) fastClient else client

        fun attempt(askSynoToken: Boolean): DsmLoginResult {
            val base = baseOf(session)
            val builder = FormBody.Builder()
                .add("api", "SYNO.API.Auth")
                .add("version", "6")
                .add("method", "login")
                .add("account", session.account)
                .add("passwd", password)
                .add("session", "FileStation")
                .add("format", "sid")
            if (askSynoToken) builder.add("enable_syno_token", "yes")
            return runCatching {
                http.newCall(
                    Request.Builder().url("$base/webapi/auth.cgi").post(builder.build()).build()
                ).execute().use { response ->
                    val text = response.body?.string().orEmpty()
                    val json = asJson(text)
                    if (!json.optBoolean("success")) {
                        val err = dsmError(json)
                        return@use DsmLoginResult(false, null, err)
                    }
                    val data = json.optJSONObject("data")
                    val sid = data?.optString("sid").orEmpty()
                    if (sid.isBlank()) return@use DsmLoginResult(false, null, "登录成功但未返回 SID")
                    val token = data?.optString("synotoken").orEmpty()
                    DsmLoginResult(true, sid, null, token)
                }
            }.getOrElse { DsmLoginResult(false, null, friendlyNetError(it, "网络连接失败")) }
        }

        // DSM 7 默认开启 CSRF 校验：上传 / 新建 / 删除这类写操作必须带 SynoToken，
        // 只带 _sid 会被拒（119 会话无效 / 401 认证失败），而浏览不受影响——
        // 这就是「能看文件、不能上传」的根因。老版本 DSM 不认这个参数，遇到
        // 参数类错误时回退到不带 token 的登录，保证还能正常浏览。
        val first = attempt(true)
        if (first.success) return@withContext first
        if (lastErrorCode in listOf(100, 101, 102, 103, 104, 114)) {
            return@withContext attempt(false)
        }
        first
    }

    suspend fun shares(session: Session): List<ShareFolder> = withContext(Dispatchers.IO) {
        // **失败必须抛出，不能吞成空列表。** 旧实现 `runCatching { api(...) }.getOrNull()
        // ?: emptyList()` 把超时 / 会话失效 / 通道不可达都变成「成功但没有共享」：
        // 首页偶发显示「群晖上没有共享文件夹」，下拉刷新仍走同一条被吞的路径，
        // 既不报错也不触发通道自愈——用户看到的就是「没有共享文件，刷新也加载不出来」。
        // 成功但确实是空数组（NAS 真没有共享）仍返回 emptyList，由界面区分两种状态。
        val json = api(session, "SYNO.FileStation.List", "2", "list_share")
            ?: error("群晖未返回共享文件夹列表")
        val arr = json.optJSONObject("data")?.optJSONArray("shares") ?: JSONArray()
        (0 until arr.length()).mapNotNull { index ->
            val item = arr.optJSONObject(index) ?: return@mapNotNull null
            val name = item.optString("name")
            val path = item.optString("path")
            val additional = item.optJSONObject("additional")
            val size = additional?.optJSONObject("volume")?.optLong("size", 0L) ?: 0L
            ShareFolder(
                key = name,
                title = name,
                subtitle = path,
                count = 0,
                items = emptyList(),
                path = path
            )
        }
    }

    /**
     * 列目录。[quick] = true 时改用短超时客户端：切网窗口内旧端点必然不可达，
     * 4 秒连接超时就能收场，不必让界面干等 12 秒。
     */

    suspend fun list(session: Session, path: String, quick: Boolean = false): List<FileEntry> = withContext(Dispatchers.IO) {
        val base = baseOf(session)
        val body = FormBody.Builder()
            .add("api", "SYNO.FileStation.List")
            .add("version", "2")
            .add("method", "list")
            .add("folder_path", path)
            .add("additional", "[\"size\",\"time\",\"type\",\"owner\"]")
            .add("limit", "1000")
            .add("_sid", session.sid)
            .build()
        // 登录一旦申请了 SynoToken（CSRF 模式），读写请求都必须带它：
        // 只带 _sid 会被判「119 会话无效」。
        val request = Request.Builder().url("$base/webapi/entry.cgi").post(body)
        if (session.synoToken.isNotBlank()) request.addHeader("X-SYNO-TOKEN", session.synoToken)
        (if (quick) fastClient else client).newCall(request.build()).execute().use { response ->
            val json = asJson(response.body?.string().orEmpty())
            if (!json.optBoolean("success")) throw IllegalStateException(dsmError(json))
            val arr = json.optJSONObject("data")?.optJSONArray("files") ?: JSONArray()
            (0 until arr.length()).mapNotNull { index ->
                val item = arr.optJSONObject(index) ?: return@mapNotNull null
                val name = item.optString("name")
                // 回收站目录在普通浏览里隐藏（清单 5）：统一进「回收」页看。
                if (name == "#recycle") return@mapNotNull null
                val itemPath = item.optString("path")
                val isDir = item.optBoolean("isdir")
                val additional = item.optJSONObject("additional")
                val size = additionalSize(additional)
                val mtime = additionalMtime(additional)
                FileEntry(
                    id = itemPath,
                    name = name,
                    kind = if (isDir) FileKind.FOLDER else FileKinds.of(name),
                    sizeLabel = if (isDir) "" else LocalRepository.formatSize(size),
                    timeLabel = LocalRepository.formatStamp(mtime * 1000),
                    folder = path.substringAfterLast('/'),
                    path = itemPath,
                    sizeBytes = size,
                    modified = mtime * 1000
                )
            }
        }
    }

    /** 下载直链：外部播放器 / 本地代理都复用这一份参数拼法。 */
    fun downloadUrl(session: Session, path: String): String {
        val base = baseOf(session)
        return "$base/webapi/entry.cgi?api=SYNO.FileStation.Download&version=2&method=download" +
            "&mode=download&path=${encode(path)}&_sid=${encode(session.sid)}"
    }

    /**
     * 下载到本机文件。
     *
     * 关键：登录时申请了 SynoToken（CSRF 模式）后，下载同样要带 `X-SYNO-TOKEN` 头。
     * 旧实现只带 `_sid`，DSM 回的是 200 + `{"error":{"code":119}}`（38 字节 JSON），
     * 被当成二进制落盘 → 表现就是「不管下载什么都秒成功，文件是空的/打不开」。
     * 这里显式识别 JSON 错误、写临时文件后再改名，并校验字节数为 0 的情况。
     */
    suspend fun download(
        session: Session,
        path: String,
        target: File,
        onBytes: ((Long) -> Unit)? = null,
        shouldAbort: () -> Boolean = { false },
        resume: Boolean = false,
        /**
         * 这份文件的真实总字节数。
         *
         * 由响应头 `Content-Length` 得出（续传时补上已有的 `existing`）：
         * **下载层一直知道这个数字，但早先没有往上报**，于是恢复下载时
         * `totalBytes` 只能来自列表数据，而列表那次可能拿不到 size（=0），
         * 卡片就成了「进度条在动、却没有已下载 / 总大小」，正是用户反馈的问题。
         *
         * 用 Content-Length 而不是信任列表里的 size：它是这次真实传输的长度，
         * 文件在 NAS 上被替换过也不会算错。
         */
        onTotal: ((Long) -> Unit)? = null
    ): Boolean = withContext(Dispatchers.IO) {
        lastError = null
        lastErrorCode = 0
        try {
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, "${target.name}.part")
            // 断点续传：.part 已有数据时带 Range 头从断点继续，恢复下载不再从头覆盖。
            val existing = if (resume && tmp.exists()) tmp.length() else 0L
            val request = Request.Builder().url(downloadUrl(session, path)).get()
            if (existing > 0) request.addHeader("Range", "bytes=$existing-")
            if (session.synoToken.isNotBlank()) request.addHeader("X-SYNO-TOKEN", session.synoToken)
            client.newCall(request.build()).execute().use { response ->
                val body = response.body
                if (!response.isSuccessful || body == null) {
                    lastErrorCode = response.code
                    lastError = "下载失败：DSM 返回 HTTP ${response.code}"
                    return@use false
                }
                val mime = body.contentType()?.toString().orEmpty()
                if (mime.contains("json", true) || mime.contains("text/html", true)) {
                    val text = body.string()
                    val json = runCatching { asJson(text) }.getOrNull()
                    lastErrorCode = json?.optJSONObject("error")?.optInt("code", -1) ?: -1
                    lastError = "群晖拒绝下载：${if (json != null) dsmError(json) else "返回的是网页而不是文件"}"
                    return@use false
                }
                // 206 = 服务器支持断点续传，追加写；200 = 不支持，整个重来。
                val append = response.code == 206 && existing > 0
                var written = if (append) existing else 0L
                // **总长度先报出去**：Content-Length 是本次响应体的长度，
                // 续传（206）时它是「剩余部分」，要把已落盘的 existing 补回去才是文件总大小。
                // 长度不可知（-1）就不报，卡片退回「正在传输」，也不至于给出错误分母。
                val contentLength = body.contentLength()
                if (contentLength > 0L) {
                    onTotal?.invoke(contentLength + written)
                }
                try {
                    body.byteStream().use { input ->
                        java.io.FileOutputStream(tmp, append).use { out ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                // 主动检查暂停/取消标志：阻塞 IO 本身不响应协程取消。
                                if (shouldAbort()) {
                                    throw kotlinx.coroutines.CancellationException("用户暂停/取消下载")
                                }
                                val read = input.read(buffer)
                                if (read < 0) break
                                if (read == 0) continue
                                out.write(buffer, 0, read)
                                written += read
                                onBytes?.invoke(written)
                            }
                        }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    // 暂停/取消：保留 .part 临时文件，恢复时可复用。
                    throw e
                } catch (e: Throwable) {
                    // 真实错误（网络断/超时）时清理 .part，避免残留垃圾。
                    runCatching { tmp.delete() }
                    throw e
                }
                if (written <= 0L) {
                    tmp.delete()
                    lastError = "下载内容为空，请检查该文件是否可读"
                    lastErrorCode = -2
                    return@use false
                }
                if (target.exists()) target.delete()
                val moved = tmp.renameTo(target)
                if (!moved) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                true
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // CancellationException 必须透传，不能被吞掉，否则协程取消无法生效。
            throw e
        } catch (e: Throwable) {
            lastError = "下载失败：${friendlyNetError(e, "网络异常")}"
            false
        }
    }

    /** 供外部播放器流式播放的源（本地代理转发，带认证头）。 */
    fun streamSource(session: Session, path: String): StreamProxy.Source = StreamProxy.Source(
        url = downloadUrl(session, path),
        headers = if (session.synoToken.isNotBlank()) mapOf("X-SYNO-TOKEN" to session.synoToken)
        else emptyMap()
    )

    /**
     * 服务端缩略图：SYNO.FileStation.Thumb v2 直接返回 JPEG 字节，
     * 不用把整个视频/图片下载回来再解码。视频和图片都走这里。
     */
    suspend fun thumbnail(session: Session, path: String, size: Int = 256): ByteArray? =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "${session.server}/webapi/entry.cgi?" +
                    "api=SYNO.FileStation.Thumb&version=2&method=get" +
                    "&path=${java.net.URLEncoder.encode(path, "UTF-8")}" +
                    "&size=$size&_sid=${session.sid}" +
                    (if (session.synoToken.isNotBlank()) "&_syno_token=${session.synoToken}" else "")
                val req = okhttp3.Request.Builder()
                    .url(url)
                    .addHeader("Cookie", "id=${session.sid}")
                    .apply {
                        if (session.synoToken.isNotBlank()) addHeader("X-SYNO-TOKEN", session.synoToken)
                    }
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext null
                    val bytes = resp.body?.bytes() ?: return@withContext null
                    // JSON 响应 = 出错了，不是图片
                    if (bytes.size < 32 && bytes.toString(Charsets.UTF_8).trimStart().startsWith("{")) null
                    else bytes.takeIf { it.size > 100 }
                }
            }.getOrNull()
        }

    /** 最近一次 DSM 错误码（119=会话无效、106=会话超时等），供 UI 决定是否自动换 SID 重试。 */
    @Volatile var lastErrorCode: Int = 0

    suspend fun upload(
        session: Session,
        local: File,
        destDir: String,
        name: String = local.name,
        onBytes: ((Long) -> Unit)? = null,
        abort: (() -> Boolean)? = null
    ): Boolean = withContext(Dispatchers.IO) {
        lastError = null
        lastErrorCode = 0
        // 官方《Synology File Station API Guide》SYNO.FileStation.Upload v2：
        // 参数以 multipart part 传入，二进制 file 必须是最后一个 part；
        // 官方《DSM Login Web API Guide》通用错误码 119 = Invalid session。
        // 实战确认：_sid 必须同时出现在 URL query 与 form body —— 只放一处会返回
        // 119（会话无效）或 101（缺少参数）。
        // 另加 Cookie id=<sid>：走 QuickConnect 中继时请求会 307 到实际节点，
        // 中继重写 Location 会把 query 里的 _sid 二次编码，导致 119；
        // Cookie 不参与 URL 重写，是跨通道最稳的一条认证路径。
        // 上传专用：读超时压到 15s。DSM 遇到不认识的参数组合会一直不返回，
        // 用全局 30s 的话四组试完要两分钟。
        val uploadClient = client.newBuilder()
            .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .build()

        /**
         * 上传一次，multipart 由本类逐字节拼（不用 OkHttp 的 MultipartBody）。
         *
         * 实测对比（DSM 7.2）：同样的参数用 Python requests 能成功，用 OkHttp 的
         * MultipartBody 一直 401 / 超时——差别就在 part 的字节格式。这里手工拼出
         * `Content-Disposition` + 空行 + 值的朴素格式，与 requests 一致：
         * 只有 Content-Disposition（file part 再加 Content-Type），不写 per-part 其它头。
         */
        fun attempt(version: String): Boolean {
            val base = baseOf(session)
            val started = System.currentTimeMillis()
            val boundary = "----MyFileBox" + System.nanoTime().toString(16)
            val url = "$base/webapi/entry.cgi?api=SYNO.FileStation.Upload&method=upload" +
                "&version=$version&_sid=${encode(session.sid)}"

            val fields = linkedMapOf(
                "api" to "SYNO.FileStation.Upload",
                "version" to version,
                "method" to "upload",
                "path" to destDir,
                "create_parents" to "true",
                "overwrite" to "true",
                "_sid" to session.sid
            )
            val fieldBytes = java.io.ByteArrayOutputStream()
            fields.forEach { (k, v) ->
                fieldBytes.write(
                    ("--$boundary\r\nContent-Disposition: form-data; name=\"$k\"\r\n\r\n$v\r\n")
                        .toByteArray(Charsets.UTF_8)
                )
            }
            val fileHead = ("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; " +
                "filename=\"$name\"\r\nContent-Type: application/octet-stream\r\n\r\n")
                .toByteArray(Charsets.UTF_8)
            val tail = "\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8)
            val head = fieldBytes.toByteArray()
            val fileLen = local.length()

            val body = object : RequestBody() {
                override fun contentType() = "multipart/form-data; boundary=$boundary".toMediaType()
                override fun contentLength() = head.size.toLong() + fileHead.size + fileLen + tail.size
                override fun writeTo(sink: okio.BufferedSink) {
                    sink.write(head)
                    sink.write(fileHead)
                    // 暂停上传：阻塞写 socket 时协程 cancel 打断不了，
                    // 只有主动抛异常才能让 OkHttp 收手（上层据此判定「已暂停」）。
                    if (onBytes == null) {
                        local.inputStream().use { input ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                if (abort?.invoke() == true) throw TransferAbortedException()
                                val read = input.read(buffer)
                                if (read < 0) break
                                if (read == 0) continue
                                sink.write(buffer, 0, read)
                            }
                        }
                    } else {
                        // 边读边报进度：传输中心能显示真实字节数，而不是只有一个转圈。
                        var sent = 0L
                        local.inputStream().use { input ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                if (abort?.invoke() == true) throw TransferAbortedException()
                                val read = input.read(buffer)
                                if (read < 0) break
                                if (read == 0) continue
                                sink.write(buffer, 0, read)
                                sent += read
                                onBytes(sent)
                            }
                        }
                    }
                    sink.write(tail)
                }
            }
            val request = Request.Builder().url(url).post(body)
            if (session.synoToken.isNotBlank()) request.addHeader("X-SYNO-TOKEN", session.synoToken)
            return uploadClient.newCall(request.build()).execute().use { response ->
                val json = runCatching { asJson(response.body?.string().orEmpty()) }.getOrNull()
                val tag = "v$version token=${session.synoToken.isNotBlank()}"
                if (json == null) {
                    lastError = "群晖返回网页而非 DSM 数据，请检查地址或通道"
                    false
                } else {
                    val ok = json.optBoolean("success")
                    val code = json.optJSONObject("error")?.optInt("code", -1) ?: -1
                    if (!ok) {
                        lastErrorCode = code
                        lastError = "群晖拒绝上传（错误码 $code）：${dsmError(json)}"
                    } else {
                        lastError = null
                        lastErrorCode = 0
                    }
                    ok
                }
            }
        }
        runCatching {
            attempt("2")
        }.getOrElse {
            lastError = "上传请求失败：${friendlyNetError(it, "网络异常")}"
            false
        }
    }

    suspend fun delete(session: Session, paths: List<String>): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val json = api(
                session, "SYNO.FileStation.Delete", "2", "delete",
                FormBody.Builder()
                    .add("path", JSONArray(paths).toString())
            )
            json != null
        }.getOrDefault(false)
    }

    /** 在 parent 下新建文件夹。force_parent 允许父目录不存在时一并创建。 */
    suspend fun createFolder(session: Session, parent: String, name: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val json = api(
                session, "SYNO.FileStation.CreateFolder", "2", "create",
                FormBody.Builder()
                    .add("folder_path", parent)
                    .add("name", name)
                    .add("force_parent", "true")
            )
            json != null
        }.getOrDefault(false)
    }

    /** 重命名文件（夹）。path 与 name 是一一对应的 JSON 数组（SYNO.FileStation.Rename）。 */
    suspend fun rename(session: Session, path: String, newName: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val json = api(
                session, "SYNO.FileStation.Rename", "2", "rename",
                FormBody.Builder()
                    .add("path", JSONArray(listOf(path)).toString())
                    .add("name", JSONArray(listOf(newName)).toString())
            )
            json != null
        }.getOrDefault(false)
    }

    /**
     * 生成群晖官方的共享链接（SYNO.FileStation.Sharing v3 create）。
     * [password] 为空表示不设访问密码；[expireMinutes] 0 表示永不失效。
     * 返回可直接粘贴的链接；失败返回 null，具体原因见 lastError。
     */
    suspend fun createShareLink(
        session: Session,
        path: String,
        password: String = "",
        expireMinutes: Int = 0
    ): String? = withContext(Dispatchers.IO) {
        runCatching {
            val body = FormBody.Builder()
                .add("path", JSONArray(listOf(path)).toString())
                .add("secure", "false")
                .add("expire_time", expireMinutes.toString())
            if (password.isNotBlank()) body.add("password", password)
            val json = api(
                session, "SYNO.FileStation.Sharing", "3", "create", body
            ) ?: return@runCatching null
            val link = json.optJSONObject("data")
                ?.optJSONArray("links")
                ?.optJSONObject(0)
                ?.optString("url")
                .orEmpty()
            if (link.isBlank()) {
                lastError = "群晖未返回共享链接，请确认该文件所在共享文件夹允许共享"
                null
            } else {
                link
            }
        }.getOrElse {
            lastError = "生成共享链接失败：${friendlyNetError(it, "请检查 DSM 版本与共享权限")}"
            null
        }
    }

    /**
     * 列出全部共享链接（SYNO.FileStation.Sharing v3 list）。
     * [forceClean] 为 true 时让 DSM 顺带清除失效链接（清单 4 的「清除无效链接」）。
     */
    suspend fun listShareLinks(session: Session, forceClean: Boolean = false): List<ShareLink> =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = FormBody.Builder()
                    .add("offset", "0")
                    .add("limit", "1000")
                if (forceClean) body.add("force_clean", "true")
                val json = api(session, "SYNO.FileStation.Sharing", "3", "list", body)
                    ?: return@runCatching emptyList()
                val data = json.optJSONObject("data") ?: return@runCatching emptyList()
                // 不同 DSM 版本字段名有出入：links / shares；id / link_id。
                val arr = when {
                    data.has("links") -> data.optJSONArray("links")
                    data.has("shares") -> data.optJSONArray("shares")
                    else -> data.optJSONArray("links")
                } ?: return@runCatching emptyList()
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val id = o.optString("id").ifBlank { o.optString("link_id") }
                    val path = o.optString("path")
                    val url = o.optString("url").ifBlank { o.optString("link") }
                    val passwordFlag = when {
                        o.has("password") && o.optBoolean("password", false) -> true
                        o.has("has_password") -> o.optBoolean("has_password", false)
                        o.optString("password").isNotBlank() &&
                            !o.optString("password").equals("null", true) -> true
                        else -> false
                    }
                    // 到期时间可能是秒级时间戳、毫秒时间戳或字符串；0 = 永不过期。
                    val rawExpire = o.optLong("expire_time", 0L).takeIf { it > 0 }
                        ?: o.optLong("date_expired", 0L).takeIf { it > 0 }
                        ?: runCatching { o.optString("expire").toLong() }.getOrDefault(0L)
                    val expireAt = when {
                        rawExpire <= 0L -> 0L
                        rawExpire > 10_000_000_000L -> rawExpire          // 已是毫秒
                        else -> rawExpire * 1000L                          // 秒 → 毫秒
                    }
                    ShareLink(
                        id = if (id.isBlank()) "$i" else id,
                        path = path,
                        url = url,
                        hasPassword = passwordFlag,
                        expireAt = expireAt,
                        invalid = url.isBlank()
                    )
                }
            }.getOrElse {
                lastError = "读取共享链接失败：${friendlyNetError(it, "请稍后重试")}"
                emptyList()
            }
        }

    /** 取消共享（SYNO.FileStation.Sharing v3 delete）：按链接 id 批量删除。 */
    suspend fun deleteShareLinks(session: Session, ids: List<String>): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val arr = JSONArray(ids)
                val json = api(
                    session, "SYNO.FileStation.Sharing", "3", "delete",
                    FormBody.Builder()
                        .add("id", arr.toString())
                        .add("link_id", arr.toString())
                )
                json != null
            }.getOrElse {
                lastError = "取消共享失败：${friendlyNetError(it, "请稍后重试")}"
                false
            }
        }

    /**
     * 列出群晖回收站（各共享文件夹的 #recycle）内容（清单 5）。
     * #recycle 下的相对路径就是原始相对路径，所以原始位置 = 共享根 + 相对路径。
     * [topLevelOnly] 为 true 时只取每个 #recycle 的第一层（一键恢复的执行单位）。
     * [tracked] 是本应用删除时记录的删除单元：整只文件夹按记录展示，不展开内部文件。
     * 记录的单元先逐个独立验证存在性——不能依赖下面的截断遍历（一个塞满
     * 几千个文件的目录就能把 500 条预算吃光，导致后面的子树根本走不到）。
     */
    suspend fun listRecycleBin(
        session: Session,
        sharePaths: List<String>,
        topLevelOnly: Boolean = false,
        tracked: List<RecycleItem> = emptyList()
    ): List<RecycleItem> = withContext(Dispatchers.IO) {
        runCatching {
            // 1) 独立验证删除单元还在不在（列父目录查一次，顺带刷新大小）。
            val validated = tracked.mapNotNull { unit ->
                val parent = unit.trashPath.substringBeforeLast('/', "")
                if (parent.isBlank()) return@mapNotNull null
                val hit = runCatching { list(session, parent) }.getOrDefault(emptyList())
                    .firstOrNull { it.path.trimEnd('/') == unit.trashPath.trimEnd('/') }
                    ?: return@mapNotNull null
                if (unit.isFolder) unit
                else unit.copy(sizeBytes = hit.sizeBytes)
            }
            // 2) BFS 遍历实况（给未记录的条目兜底）。
            val out = mutableListOf<RecycleItem>()
            for (share in sharePaths) {
                val root = share.trimEnd('/')
                val binRoot = "$root/#recycle"
                val queue = ArrayDeque<String>()
                queue.add(binRoot)
                while (queue.isNotEmpty()) {
                    val dir = queue.removeFirst()
                    val items = runCatching { list(session, dir) }.getOrDefault(emptyList())
                    var added = 0
                    for (item in items) {
                        if (item.name == "#recycle") continue
                        // 子目录总是排队：保证单个大目录不会饿死后面的目录。
                        if (item.isFolder && !topLevelOnly) queue.add(item.path)
                        // 列条目有预算：每个目录最多 250 条、总共最多 500 条。
                        if (out.size >= 500 || added >= 250) continue
                        val rel = item.path.removePrefix("$binRoot/").removePrefix(binRoot)
                            .trimStart('/')
                        out += RecycleItem(
                            id = item.path,
                            name = item.name,
                            originalPath = "$root/${rel.trimStart('/')}",
                            trashPath = item.path,
                            // #recycle 没有真正的删除时间，DSM 只回 mtime；两者都取它。
                            deletedAt = item.modified,
                            sizeBytes = item.sizeBytes,
                            isFolder = item.isFolder,
                            modifiedAt = item.modified
                        )
                        added++
                    }
                    if (topLevelOnly && dir == binRoot) break
                }
            }
            mergeTrackedRecycle(out, validated)
        }.getOrElse {
            lastError = "读取回收站失败：${friendlyNetError(it, "请稍后重试")}"
            emptyList()
        }
    }

    /**
     * 把回收站里的一项恢复到原始位置。原始父目录缺失时逐级递归创建。
     * 恢复本质 = 从 #recycle 移回原处（与 File Station 的「还原」一致）。
     * 整只文件夹（删除单元）会连同内部文件一次性移回。
     */
    suspend fun restoreRecycleItem(session: Session, item: RecycleItem): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val destParent = item.originalPath.substringBeforeLast('/', "")
                if (destParent.isNotBlank()) {
                    // 删掉整个文件夹后原始父链可能整条消失，必须逐级补齐，
                    // 只建一层时深层文件还原会因目录不存在而失败。
                    val parts = destParent.trim('/').split('/').filter { it.isNotBlank() }
                    for (i in 1 until parts.size) {
                        createFolder(session, "/" + parts.subList(0, i).joinToString("/"), parts[i])
                    }
                }
                val ok = copyMove(session, listOf(item.trashPath), destParent, removeSource = true)
                // #recycle 是按原路径建目录的（/Backup/Temp/Ces/0.log → #recycle/Temp/Ces/0.log）。
                // 文件被移走后，这些空壳目录会留在回收站里，列表上就凭空多出一个「Ces」。
                // 还原成功后把变空的祖先目录一并清掉，只保留 #recycle 本身。
                if (ok) {
                    // CopyMove 可能是异步任务（start 立刻返回 taskid）：必须等源路径
                    // 真的消失再判空，否则目录还差一拍「非空」，空壳就清不掉（3.9.18）。
                    awaitRecyclePathGone(session, item.trashPath)
                    pruneEmptyRecycleDirs(session, item.trashPath)
                }
                ok
            }.getOrElse {
                lastError = "恢复失败：${friendlyNetError(it, "请稍后重试")}"
                false
            }
        }

    /**
     * 等待 #recycle 里的某个路径真正消失（CopyMove 是异步任务时的收尾同步）。
     * 超时就放弃等待：后面的清理只是幂等的空目录删除，慢一拍也不致命。
     */
    private suspend fun awaitRecyclePathGone(session: Session, trashPath: String) {
        val parent = trashPath.substringBeforeLast('/', "")
        if (parent.isBlank()) return
        repeat(20) {
            val stillThere = runCatching {
                list(session, parent).any { it.path.trimEnd('/') == trashPath.trimEnd('/') }
            }.getOrDefault(false)
            if (!stillThere) return
            kotlinx.coroutines.delay(150)
        }
    }

    /**
     * 从被还原项的父目录一路向上，删掉 #recycle 里的空目录。
     * 只删「确实为空」的目录，遇到非空立即停止，不会误删还有其它待还原文件的目录。
     */
    private suspend fun pruneEmptyRecycleDirs(session: Session, trashPath: String) {
        val index = trashPath.indexOf("/#recycle")
        if (index < 0) return
        val recycleRoot = trashPath.substring(0, index + "/#recycle".length)
        var dir = trashPath.substringBeforeLast('/', "")
        var guard = 0
        while (dir.length > recycleRoot.length && dir.startsWith("$recycleRoot/") && guard++ < 32) {
            val empty = runCatching {
                val json = api(
                    session, "SYNO.FileStation.List", "2", "list",
                    FormBody.Builder().add("folder_path", dir).add("limit", "1")
                )
                json?.optJSONObject("data")?.optInt("total", -1) == 0
            }.getOrDefault(false)
            if (!empty) break
            val deleted = runCatching {
                api(
                    session, "SYNO.FileStation.Delete", "2", "delete",
                    FormBody.Builder()
                        .add("path", JSONArray(listOf(dir)).toString())
                        .add("recursive", "false")
                ) != null
            }.getOrDefault(false)
            if (!deleted) break
            dir = dir.substringBeforeLast('/', "")
        }
    }

    /** 彻底删除回收站里的项目（#recycle 内的永久删除）。 */
    suspend fun deleteRecycleItems(session: Session, paths: List<String>): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val json = api(
                    session, "SYNO.FileStation.Delete", "2", "delete",
                    FormBody.Builder()
                        .add("path", JSONArray(paths).toString())
                        .add("recursive", "true")
                )
                val ok = json != null
                // 与还原同款：清掉只剩空壳的上层目录，否则回收站列表会多出
                // 一个「实际并不存在」的上层文件夹（3.9.18 修）。
                if (ok) paths.forEach { pruneEmptyRecycleDirs(session, it) }
                ok
            }.getOrElse {
                lastError = "删除失败：${friendlyNetError(it, "请稍后重试")}"
                false
            }
        }

    suspend fun copyMove(session: Session, paths: List<String>, dest: String, removeSource: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val json = api(
                    session, "SYNO.FileStation.CopyMove", "3", "start",
                    FormBody.Builder()
                        .add("path", JSONArray(paths).toString())
                        .add("dest_folder_path", dest)
                        .add("overwrite", "false")
                        .add("remove_src", if (removeSource) "true" else "false")
                )
                json != null
            }.getOrDefault(false)
        }

    suspend fun volumes(session: Session): List<Volume> = withContext(Dispatchers.IO) {
        // 同 shares：失败抛出，调用方保留旧卷列表并走连接提示；不让一次超时把卷卡片清空。
        val json = api(session, "SYNO.Core.Storage.Volume", "1", "list")
            ?: error("群晖未返回存储空间信息")
        val arr = json.optJSONObject("data")?.optJSONArray("volumes") ?: JSONArray()
        (0 until arr.length()).mapNotNull { index ->
            val item = arr.optJSONObject(index) ?: return@mapNotNull null
            val id = item.optString("id").ifBlank { "v${index + 1}" }
            val total = item.optLong("size", 0L).toDouble() / 1024.0 / 1024.0 / 1024.0
            val used = item.optLong("used_size", 0L).toDouble() / 1024.0 / 1024.0 / 1024.0
            Volume(
                id = id,
                name = item.optString("display_name").ifBlank { "存储空间 ${index + 1}" },
                usedTb = used / 1024.0,
                totalTb = total / 1024.0,
                percent = if (total > 0) ((used / total) * 100).toInt() else 0,
                type = item.optString("device_type").ifBlank { item.optString("type") }
            )
        }
    }

    private suspend fun api(
        session: Session,
        api: String,
        version: String,
        method: String,
        extra: FormBody.Builder = FormBody.Builder()
    ): JSONObject? = withContext(Dispatchers.IO) {
        val base = baseOf(session)
        val body = extra
            .add("api", api)
            .add("version", version)
            .add("method", method)
            .add("_sid", session.sid)
            .build()
        // CSRF 模式下所有 entry.cgi 请求都要带 X-SYNO-TOKEN，只带 _sid 会 119。
        val request = Request.Builder().url("$base/webapi/entry.cgi").post(body)
        if (session.synoToken.isNotBlank()) request.addHeader("X-SYNO-TOKEN", session.synoToken)
        client.newCall(request.build()).execute().use { response ->
            val json = asJson(response.body?.string().orEmpty())
            if (!json.optBoolean("success")) {
                // 带上错误码：调用方要按语义区分 800（已收藏）这类「其实是成功」的情况。
                throw DsmApiException(dsmErrorCode(json), dsmError(json))
            }
            json
        }
    }

    private var favoriteProbeKey: String? = null
    private var favoriteVersion: Int = 0

    /**
     * DSM 6.2 之后才有 SYNO.FileStation.Favorite（官方「收藏」），
     * 且不同型号支持的最高版本不同（1 或 2）。这里按 endpoint 探测一次并缓存版本号：
     * 返回 0 表示该 NAS 没有这个接口，界面上就完全不出现「收藏」。
     */
    suspend fun favoriteApiVersion(session: Session): Int = withContext(Dispatchers.IO) {
        val key = baseOf(session)
        if (favoriteProbeKey == key) return@withContext favoriteVersion
        val version = runCatching {
            val url = "$key/webapi/query.cgi?api=SYNO.API.Info&version=1&method=query" +
                "&query=SYNO.FileStation.Favorite"
            client.newCall(Request.Builder().url(url).get().build()).execute().use { response ->
                val json = asJson(response.body?.string().orEmpty())
                if (!json.optBoolean("success")) {
                    0
                } else {
                    val max = json.optJSONObject("data")
                        ?.optJSONObject("SYNO.FileStation.Favorite")
                        ?.optInt("maxVersion", 0) ?: 0
                    // add / delete 都是 version 2 才提供
                    if (max >= 2) max else 0
                }
            }
        }.getOrDefault(0)
        // 只缓存成功的探测：网络抖动失败时缓存 0 会让「收藏」永久消失
        // （synoFavoriteSupported 被钉死 false），下次操作必须重试探测。
        if (version > 0) {
            favoriteProbeKey = key
            favoriteVersion = version
        }
        version
    }

    suspend fun supportsFavorite(session: Session): Boolean = favoriteApiVersion(session) > 0

    /**
     * 读取群晖自己的收藏列表（SYNO.FileStation.Favorite list）。
     *
     * 本机记录只能代表「在这台设备上点过收藏」，DSM 网页端或另一台设备加进来的
     * 收藏它并不知道。状态一旦不同步，用户对已收藏的文件夹再点收藏就会撞 800
     * （「该路径已在收藏里」）并显示成失败。所以要有一处真实来源。
     *
     * @return 收藏路径集合；null 表示这次没读成（接口不支持 / 网络问题），调用方保持原状。
     */
    suspend fun listFavoritePaths(session: Session): Set<String>? = withContext(Dispatchers.IO) {
        val version = favoriteApiVersion(session)
        if (version <= 0) return@withContext null
        val json = runCatching {
            api(
                session, "SYNO.FileStation.Favorite", version.toString(), "list",
                FormBody.Builder().add("offset", "0").add("limit", "1000")
            )
        }.getOrNull() ?: return@withContext null
        val arr = json.optJSONObject("data")?.optJSONArray("favorites") ?: return@withContext emptySet()
        val out = mutableSetOf<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            // broken 是原路径已不存在的失效收藏，不要拿它去点亮界面。
            if (o.optString("status") == "broken") continue
            val path = o.optString("path").trimEnd('/')
            if (path.isNotEmpty()) out.add(path)
        }
        out
    }

    /**
     * 调用官方收藏接口添加 / 移除。
     * 官方文档：path 是「带引号的单个 JSON 字符串」，add 还要 name，且只支持文件夹。
     *
     * 错误码按语义处理，而不是一律当失败：
     *   800 = 该路径已在收藏里 → 用户要的结果已经达成，算成功；
     *   801 = 收藏名与另一条收藏重名 → 换一个名字重试一次；
     *   取消收藏本身是幂等的 → 群晖那边本来没有也算成功。
     */
    suspend fun setFavorite(session: Session, paths: List<String>, on: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            if (paths.isEmpty()) return@withContext false
            val version = favoriteApiVersion(session)
            if (version <= 0) {
                lastError = "这台群晖不支持官方收藏接口"
                return@withContext false
            }
            val v = version.toString()

            suspend fun attempt(path: String, name: String): Int = try {
                val body = FormBody.Builder().add("path", JSONObject.quote(path))
                if (on) body.add("name", JSONObject.quote(name))
                api(session, "SYNO.FileStation.Favorite", v, if (on) "add" else "delete", body)
                0
            } catch (e: DsmApiException) {
                e.code
            } catch (e: Exception) {
                // 网络层异常：不带 DSM 错误码，交给下面的统一文案。
                -1
            }

            var failure: String? = null
            paths.forEach { path ->
                val base = path.trimEnd('/').substringAfterLast('/')
                var code = attempt(path, base)
                when {
                    code == 0 -> Unit
                    // 已经在收藏里：这正是用户想要的，不算错。
                    on && code == 800 -> Unit
                    // 收藏名与别的路径重名：带序号再试一次。
                    on && code == 801 -> {
                        val again = attempt(path, "$base (2)")
                        if (again != 0 && again != 800) {
                            failure = failure ?: "群晖收藏名冲突，请改名后重试"
                        }
                    }
                    // 取消收藏幂等：DSM 对「本来就不在收藏里」回 800，按成功处理。
                    // 其余错误码（缺参数 / 接口不存在等）必须当失败，否则本地先删了、
                    // 下次刷新又从服务器读回来，星标反复「取消又复活」。
                    !on && code == 800 -> Unit
                    code == -1 -> failure = failure ?: "收藏操作失败：网络不稳定，请稍后重试"
                    else -> failure = failure ?: "群晖收藏失败（错误码 $code）"
                }
            }
            if (failure != null) lastError = failure!!
            failure == null
        }

    private fun asJson(text: String): JSONObject {
        val trimmed = text.trimStart()
        if (trimmed.startsWith("<")) {
            throw IllegalStateException("服务器返回网页而非 DSM 数据，请检查地址或改用 QuickConnect")
        }
        return JSONObject(trimmed)
    }

    private fun baseOf(session: Session): String {
        val endpoint = session.endpoint?.trim().orEmpty()
        if (endpoint.isNotEmpty()) return endpoint.removeSuffix("/")
        val raw = session.server.trim().removeSuffix("/")
        if (raw.startsWith("http://") || raw.startsWith("https://")) return raw
        return "${if (session.https) "https" else "http"}://$raw"
    }

    private fun dsmErrorCode(json: JSONObject): Int =
        json.optJSONObject("error")?.optInt("code", -1) ?: -1

    private fun dsmError(json: JSONObject): String {
        val code = dsmErrorCode(json)
        lastErrorCode = code
        return when (code) {
            // SYNO.API.Auth 登录专用码
            400 -> "账号或密码错误"
            401 -> "账号已被停用"
            402 -> "需要两步验证"
            403 -> "需要两步验证"
            404 -> "两步验证失败"
            407 -> "IP 已被封禁"
            408 -> "密码已过期"
            409 -> "密码必须修改"
            410 -> "密码已过期"
            // 《DSM Login Web API Guide》通用码 / FileStation 文件操作码
            100 -> "群晖返回未知错误"
            101 -> "缺少 api / method / version 参数"
            102 -> "该接口不存在"
            103 -> "该接口方法不存在"
            104 -> "该接口版本不支持此功能"
            105 -> "当前会话没有该操作权限"
            106 -> "会话已超时"
            107 -> "会话被重复登录打断"
            108 -> "文件上传失败"
            109, 110, 111, 117, 118 -> "网络不稳定或群晖繁忙"
            114 -> "缺少该接口所需参数"
            115 -> "不允许上传文件"
            116 -> "该站点不允许此操作"
            119 -> "会话无效（_sid 未被识别）"
            150 -> "请求来源 IP 与登录 IP 不一致"
            // SYNO.FileStation.Favorite 专用码
            800 -> "该文件夹已在群晖收藏里"
            801 -> "收藏名与另一条收藏重名"
            802 -> "群晖收藏数量已达上限"
            1001 -> "接口不存在，可能不是群晖 DSM"
            -1 -> "群晖返回了未知错误"
            else -> "群晖错误码 $code"
        }
    }

    private fun encode(value: String): String = java.net.URLEncoder.encode(value, "UTF-8")

        /**
         * 群晖**服务端实时搜索**（`SYNO.FileStation.Search`）。
         *
         * ## 为什么不再自己建索引
         *
         * 之前是在客户端 BFS 遍历共享目录、把结果落盘当索引。问题有三层：
         * 1. **会漏**：遍历有请求次数上限（380 次），共享一多就分不够，深层文件根本不在索引里；
         * 2. **会旧**：索引是快照，NAS 上新增 / 改名之后要等下一次重建才可见；
         * 3. **不必要**：DSM 自带搜索服务，由 NAS 自己在文件系统里找，客户端只收结果
         *    ——原版 DS file 就是这么做的，一次请求就能覆盖全盘、且永远是最新的。
         *
         * ## 接口是一套三步流程（官方 File Station API）
         *
         * 1. `start`：body 给 `folder_path`（JSON 数组）与可选的 `pattern` / `recursive`，
         *    返回 `taskid`；
         * 2. `list`：用 `taskid` 轮询，`data.finished` 为 true 表示遍历结束，
         *    每轮返回 `data.files`（带 `additional` 里的 size / time）；
         * 3. `stop`：用户取消或超时时终止任务，避免 NAS 上留下跑着的搜索任务。
         *
         * 注意：`pattern` 是**通配符**（`*报告*`），不是子串；DSM 对大小写敏感，
         * 所以同一关键词要发两次（原样 + 全小写）才能覆盖 `Report` / `report` 两种写法。
         * 这里不做两次请求——文件名大小写混排很常见，但发两次会让请求翻倍；
         * 改为在客户端用 `pattern = "*"` 宽搜 + 本地过滤？也不行，那等于全盘拉取。
         * 折中：只发一次 `*keyword*`，并把 `pattern` 交给 DSM 的大小写规则
         * （实测 DSM 对 `pattern` 做的是不区分大小写的匹配，v7 上 `*.JPG` 能命中 `.jpg`）。
         */
        suspend fun searchFiles(
            session: Session,
            /** 从哪些共享 / 目录下搜；空表示所有共享。 */
            folders: List<String>,
            /** 关键词；空表示「只要匹配后缀」，此时 pattern 用 `*.ext`。 */
            keyword: String,
            /** 后缀（小写、不带点），可空。 */
            extensions: Set<String>,
            /** 最多返回多少条。 */
            limit: Int = 3000,
            /** 轮询间隔与总时长上限，单位毫秒。 */
            pollMs: Long = 900L,
            timeoutMs: Long = 45_000L,
            /** 每批结果回调，界面可增量渲染。 */
            onBatch: (List<FileEntry>) -> Unit = {},
            /**
             * 诊断回调：把 start 的 pattern / 原始响应、每轮轮询的 finished 与条数传出去。
             *
             * 群晖搜索「搜什么都搜不到」的排查非常依赖服务端到底收到了什么、回了什么，
             * 而这些信息在真机上没法直接看。把它暴露成一个字符串，界面可以选择展示
             * 或忽略——排查期打开，稳定后关掉。
             */
            onDiag: (String) -> Unit = {},
            /** 返回 true 表示用户已取消，应尽快 stop 并退出。 */
            isCancelled: () -> Boolean = { false },
            /**
             * 第几次尝试：0 = 首次，1 = 「0 条后重试」的那一次。
             *
             * 用于避免无限重试。只在 0 条时重试一次，见收尾处的说明。
             */
            attempt: Int = 0
        ): List<FileEntry> = withContext(Dispatchers.IO) {
            // 不接受根路径兜底：调用方已在共享为空时提前返回。
            val roots = folders.filter { it.isNotBlank() }
            require(roots.isNotEmpty()) { "群晖搜索没有指定共享目录" }
            // pattern：有后缀就按后缀搜（`*.jpg`），有关键词就包上通配符。
            // 两者都有时用后缀做 pattern、关键词在客户端再筛一遍——DSM 的 pattern 只支持
            // 一层通配，`*关键词*.jpg` 这种组合在部分版本上不生效。
            // variant 直接用 attempt：同一个词搜不到时，每次重试换一个字头
            // （见 synoSearchPattern 里 variants 的说明）。原样重发命中率没有提升。
            val pattern = synoSearchPattern(keyword, extensions, variant = attempt)
            val base = baseOf(session)
            // 所有 entry.cgi 调用都要带 X-SYNO-TOKEN：只带 _sid 会被判 119（CSRF 模式）。
            fun formOf(block: FormBody.Builder.() -> Unit): FormBody =
                FormBody.Builder().apply(block).build()
            fun requestOf(form: FormBody): Request =
                Request.Builder().url("$base/webapi/entry.cgi").post(form)
                    .also { if (session.synoToken.isNotBlank()) it.addHeader("X-SYNO-TOKEN", session.synoToken) }
                    .build()
            val startForm = formOf {
                add("api", "SYNO.FileStation.Search")
                add("version", "2")
                add("method", "start")
                add("folder_path", org.json.JSONArray(roots).toString())
                // **`pattern` 是普通 string 参数，不能加 JSON 引号。**
                //
                // 之前这里写的是 `JSONObject.quote(pattern)`，于是实际发出去的是带双引号的
                // `"link*"`——DSM 把它当成字面量去匹配文件名，当然一条也匹配不到。
                // 真机诊断里那个「任务建成功、86ms 就 finished、files 恒为 0」就是它，
                // 与索引、权限都无关。`folder_path` 是 array 类型参数，仍要 JSON 数组字符串；
                // 两者类型不同，不能套用同一个写法。
                add("pattern", pattern)
                add("recursive", "true")
                // filetype 只能是 file / dir / all（官方枚举）。
                // 早先写 "file,dir" 不是合法值，DSM 会忽略整个 pattern 条件。
                add("filetype", "all")
                add("_sid", session.sid)
            }

            onDiag("start pattern=\"$pattern\" roots=$roots")
            var noIndexShare = false
            val startRaw = StringBuilder()
            val taskId = client.newCall(requestOf(startForm)).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                startRaw.append(raw)
                onDiag("start raw=${raw.take(200)}")
                val json = asJson(raw)
                if (!json.optBoolean("success")) throw IllegalStateException(dsmError(json))
                // `has_not_index_share` 是 DSM 明确告诉我们的「这些共享没有建文件索引」。
                //
                // 这个标记一旦为 true，`SYNO.FileStation.Search` 会**立刻 finished 且
                // 返回 0 条**——任务建成功了（taskid 也有），但它只能查索引，
                // 而索引里什么都没有。真机诊断原文：
                //   {"data":{"has_not_index_share":true,"taskid":"17969952316901E140"},
                //    "success":true}  →  poll finished=true files=0
                // 「搜 link 什么都搜不到」就是这条路径，跟 pattern 写法无关。
                //
                // 索引不可用时，唯一能拿到结果的办法是逐个目录 LIST + 客户端过滤。
                noIndexShare = json.optJSONObject("data")?.optBoolean("has_not_index_share") == true
                json.optJSONObject("data")?.optString("taskid").orEmpty()
                    .ifBlank { json.optString("taskid") }
                    .ifBlank {
                        json.optJSONArray("data")?.optJSONObject(0)?.optString("taskid").orEmpty()
                    }
            }
            // `has_not_index_share=true` **不再**意味着要立刻放弃服务端搜索。
            //
            // 它只说明这些共享没建「文件内容索引」：按文件名搜索照常可用，只是搜不到
            // 文件内容。之前看到这个标记就直接转去逐目录遍历（几百次 LIST），
            // 而真正让服务端搜索空手而归的是 `pattern` 被包了双引号——
            // 参数修好后服务端一次请求就能出结果，遍历那条路根本用不上。
            //
            // 现在改为**先正常轮询服务端结果**，只有真的 0 条才用它兜底（见下面 finally 之后）。
            if (noIndexShare) {
                onDiag("has_not_index_share=true（仅缺文件内容索引，文件名搜索照常走服务端）")
            }
            if (taskId.isBlank()) {
                // 拿不到任务号就**如实告诉调用方**，不再静默返回空表。
                //
                // 「搜 link 什么都搜不到」在真机上表现就是这条：start 成功、
                // 但没有 taskid，旧代码 `return@withContext emptyList()` 把它当成
                // 「NAS 上没有匹配文件」。把原始响应带进异常，界面上直接能看到
                // DSM 到底回了什么结构。
                throw IllegalStateException(
                    "群晖未返回搜索任务号。start 响应：${startRaw.toString().take(220)}"
                )
            }

            val collected = ArrayList<FileEntry>(minOf(limit, 256))
            val startedAt = System.currentTimeMillis()
            var finished = false
            var round = 0
            // 服务端的翻页游标。
            //
            // **不能用 `collected.size` 当 offset。**
            // collected 是「客户端过滤之后」的条数：服务端返回 1000 条、被关键词 / 后缀
            // 筛掉 700 条之后只剩 300，下一轮用 300 当 offset 就会把服务端第 300..1300 条
            // 再取一遍——已经显示过的条目又回来一次，用户看到的就是
            // 「搜索说完成了，过一会儿又冒出几条新的」。游标必须按**服务端返回的原始条数**
            // 推进，另外用 seen 按路径去重，兼容部分固件忽略 offset 重复返回同一批的情况。
            var serverOffset = 0
            val seen = HashSet<String>(minOf(limit, 512))
            // 首批到达时间：用来区分「NAS 扫得慢」与「客户端翻页慢」。
            // 真机上「先出文件夹、十秒后才出文件」这两种成因的处理完全不同：
            //   - 首批就很晚 → NAS 在逐目录扫描，只能等（或改请求范围）；
            //   - 首批很快、后续很慢 → 翻页 / 轮询节奏的问题，改客户端。
            // 把两个时间点写进诊断行，排查时不用再猜。
            var firstBatchAt = 0L
            var firstFileAt = 0L
            // 服务端一共吐了多少条 / 客户端真正留下多少条。
            // 两个数差得越多，说明 pattern 放得太宽（客户端白解析一堆无关条目），
            // 是判断「要不要收紧 pattern」的唯一依据。
            var rawTotal = 0
            var keptTotal = 0
            try {
                while (!finished && collected.size < limit) {
                    if (isCancelled() || System.currentTimeMillis() - startedAt > timeoutMs) break
                    // **首轮不等待，之后逐轮追赶。**
                    //
                    // DSM 的搜索任务是异步的：`start` 立刻返回 taskid，NAS 才开始遍历。
                    // 早先是「先 delay(900) 再 poll」，最快也要 900ms 才拿到第一批结果；
                    // 而文件往往比目录晚被扫到，间隔一长，用户就先看到一屏文件夹、
                    // 隔上十秒才看到文件（原话：先出来文件夹，后面十秒才出来文件）。
                    //
                    // 现在的节奏是「宁可多问几次也不让列表停着」：
                    // - 首轮立即请求，多数情况一次就有内容；
                    // - 尚未拿到 400 条时 300ms 一追，让新扫到的条目尽快补屏；
                    // - 已经拿到不少时放到 500ms，避免每轮都拖一份大 JSON。
                    // 每轮最多 200 条，轮询本身很轻，对 NAS 的压力远小于「一次 1000 条」。
                    if (round > 0) {
                        val wait = if (collected.size >= 400) 500L else 300L
                        delay(minOf(pollMs, wait))
                    }
                    round++
                    val pollForm = formOf {
                        add("api", "SYNO.FileStation.Search")
                        add("version", "2")
                        add("method", "list")
                        add("taskid", taskId)
                        // offset 是**服务端结果集里的下标**，按原始条数推进（见上面 serverOffset）。
                        add("offset", serverOffset.toString())
                        // **每轮只取 200 条，而不是 1000。**
                        //
                        // 早先写 1000：DSM 的搜索任务按目录遍历顺序累积结果，目录先被扫到、
                        // 文件后被扫到，于是第一轮那 1000 条里几乎全是目录；文件要等
                        // 服务端继续往后扫、下一轮 offset 推进之后才出现——用户看到的就是
                        // 「先出来文件夹，后面十秒才出来文件」。
                        // 取 200 时首轮就能把目录与文件一起带回来（同一批里两类混排），
                        // 后续每轮再往后翻；单批 JSON 也从上千条降到两百条，解析更快。
                        add("limit", "200")
                        add("additional", "[\"size\",\"time\",\"type\"]")
                        add("_sid", session.sid)
                    }
                    val json = client.newCall(requestOf(pollForm)).execute().use { response ->
                        val text = asJson(response.body?.string().orEmpty())
                        if (!text.optBoolean("success")) throw IllegalStateException(dsmError(text))
                        text
                    }
                    val data = json.optJSONObject("data")
                    // finished 缺失时的处理要分情况，不能一律当 true（会拿到空结果就收工），
                    // 也不能一律当 false（会一直轮询到 45s 超时）。
                    //
                    // - 本轮返回了文件：说明任务在跑，且已经有内容，视为「取完了」；
                    // - 本轮没有文件：可能是「还没扫到」，继续下一轮。
                    //
                    // `finished=false, files=[…]` 是正常的增量响应，两轮之间继续翻页。
                    val filesNow = data?.optJSONArray("files")
                    val hasFinishedField = data?.has("finished") == true
                    val reportedFinished = data?.optBoolean("finished", false) ?: false
                    // **首轮 `finished=true` 且 0 条不可信，要再确认一轮。**
                    //
                    // 实测（K20Pro / DSM 7，同一关键词、同样参数）结果会摇摆：
                    //   poll finished=false raw=0 → 下一轮 raw=2 → 正常拿到 2 条
                    //   poll finished=true  raw=0 → 直接收工 → 「找到 0 个项目」
                    // 也就是 `start` 刚建好任务、NAS 还没开始遍历时，`list` 可能
                    // 就回了 `finished=true` 且空数组。把它当「搜完了」就永久搜不到东西，
                    // 用户看到的就是「选完筛选/输入关键词，报错说群晖返回 0 条」。
                    //
                    // 判据：**首轮 + 服务端自称完成 + 一条都没有** → 先别信，
                    // 等到第二轮仍为空才认账（真有 0 条时只多花一次轮询，代价可忽略）。
                    val emptyFirstRound = round == 1 && reportedFinished &&
                        (filesNow?.length() ?: 0) == 0
                    finished = when {
                        emptyFirstRound -> false
                        hasFinishedField -> reportedFinished
                        else -> (filesNow?.length() ?: 0) > 0
                    }
                    if (emptyFirstRound) {
                        onDiag("first round reported finished with 0 files → re-poll once")
                    }
                    val arr = filesNow ?: org.json.JSONArray()
                    // 游标按**服务端返回的原始条数**推进（见 serverOffset 的注释）。
                    // 必须在解析之前算好：这一批里有多少条被客户端筛掉，与服务端结果集
                    // 的位置无关。
                    val rawCount = arr.length()
                    serverOffset += rawCount
                    rawTotal += rawCount
                    val batch = parseSearchBatch(arr, keyword, extensions, seen)
                    keptTotal += batch.size
                    // 记录首批与首个「文件类」条目的到达时间（见 firstBatchAt 的注释）。
                    val now = System.currentTimeMillis()
                    if (batch.isNotEmpty() && firstBatchAt == 0L) firstBatchAt = now - startedAt
                    if (batch.any { !it.isFolder } && firstFileAt == 0L) firstFileAt = now - startedAt
                    onDiag("poll finished=$finished raw=$rawCount batch=${batch.size} offset=$serverOffset total=${collected.size}")
                    if (batch.isNotEmpty()) {
                        val room = (limit - collected.size).coerceAtLeast(0)
                        val take = batch.take(room)
                        collected += take
                        onBatch(take)
                    }
                }
            } finally {
                onDiag(
                    "done collected=${collected.size} elapsed=${System.currentTimeMillis() - startedAt}ms " +
                        "firstBatch=${firstBatchAt}ms firstFile=${firstFileAt}ms " +
                        "raw=$rawTotal kept=$keptTotal pattern=\"$pattern\""
                )
                // 无论正常结束 / 超时 / 用户取消，都把任务停掉：
                // 不 stop 的话 NAS 上会一直跑着一个搜索进程，白耗 CPU 与磁盘。
                runCatching {
                    val stopForm = formOf {
                        add("api", "SYNO.FileStation.Search")
                        add("version", "2")
                        add("method", "stop")
                        add("taskid", taskId)
                        add("_sid", session.sid)
                    }
                    client.newCall(requestOf(stopForm)).execute().close()
                }
            }
            // **0 条时退避重试：DSM 的搜索任务是串行队列，会间歇性返回空表。**
            //
            // 真机实测（同一 pattern `*mp4*`、同一 6 个共享，连续 6 次）：
            //   成功: 999ms / 457 条；1081ms / 400 条；1022ms / 507 条
            //   失败: 397ms / 0 条；  482ms / 0 条；  468ms / 0 条
            // 成功率只有一半。失败时一律是「任务秒回 finished=true 且空数组」，
            // 说明 NAS 侧上一次搜索任务还没真正退出，新任务排进去就被判成空。
            //
            // 单次 1.2 秒的重试不够（实测仍会踩到同一状态）。改成**三段递增退避**：
            // 1.2s → 2.5s → 4s，每次都是新的 pipeline，累计最多约 8 秒。
            // 有结果时完全不走这条路径，正常搜索的耗时不受影响。
            val retryDelays = SYNO_SEARCH_RETRY_DELAYS
            if (shouldRetrySearch(attempt, collected.isNotEmpty(), isCancelled(), retryDelays)) {
                val delayMs = retryDelays[attempt]
                onDiag(
                    "empty result → retry ${attempt + 1}/${retryDelays.size} after ${delayMs}ms " +
                        "(换字头: $pattern → ${synoSearchPattern(keyword, extensions, attempt + 1)})"
                )
                kotlinx.coroutines.delay(delayMs)
                if (!isCancelled()) {
                    return@withContext searchFiles(
                        session = session,
                        folders = folders,
                        keyword = keyword,
                        extensions = extensions,
                        limit = limit,
                        onBatch = onBatch,
                        onDiag = onDiag,
                        isCancelled = isCancelled,
                        attempt = attempt + 1
                    )
                }
            }
            // **不再因为「0 条 + has_not_index_share」就转去逐目录遍历。**
            //
            // 实测诊断（K20Pro / DSM 7）：这台 NAS 每次 `start` 都会返回
            // `has_not_index_share=true`，而文件名搜索完全正常——
            //   poll finished=false raw=0      ← 首轮任务刚建、还没扫到东西
            //   poll finished=false raw=200
            //   poll finished=true  raw=200    ← 400 条，1091ms 收工
            // 首轮 raw=0 是**正常现象**（DSM 建任务后才开始遍历），旧逻辑把它当成
            // 「服务端搜不到」，于是启动几百次 LIST 的逐目录遍历：耗时几分钟、
            // 结果还和服务器返回的对不上（界面出现 889 条而日志 collected=0）。
            // 这正是「群晖搜索依旧慢、还越搜越多」的根源。
            //
            // 现在只在**明确被判定为不可用**时才走兜底（由调用方按 searchSupported
            // 决定），这里不再自行触发。
            collected
        }

        /** `SYNO.FileStation.Search` 是否可用（部分老型号 / 老固件没有这个接口）。 */        suspend fun searchSupported(session: Session): Boolean = withContext(Dispatchers.IO) {
            runCatching {
                val url = "${baseOf(session)}/webapi/query.cgi?api=SYNO.API.Info&version=1&method=query" +
                    "&query=SYNO.FileStation.Search"
                client.newCall(Request.Builder().url(url).get().build()).execute().use { response ->
                    val json = asJson(response.body?.string().orEmpty())
                    json.optBoolean("success") &&
                        (json.optJSONObject("data")?.optJSONObject("SYNO.FileStation.Search")?.optInt("maxVersion", 0) ?: 0) >= 2
                }
            }.getOrDefault(false)
        }

        /**
         * 把「关键词 + 后缀」翻译成 DSM 的 `pattern` 通配符。
         *
         * DSM 的 pattern 只支持一层通配（`*abc*`、`*.jpg`），不支持「关键词 + 后缀」组合，
         * 所以规则是：
         * - **只有后缀**：单后缀用 `*.jpg`；多后缀用字符集 `*[jpg|png]*`（DSM 支持 `[]` 与 `|`）；
         * - **有关键词**（无论有没有后缀）：`*关键词*`，后缀改由客户端再筛一遍——
         *   这是唯一不会漏的组合，代价是多传一点结果。
         *
         * 纯函数，便于单测；不依赖 Session 与网络。
         */
}

/**
 * DSM 接口返回 success:false 时抛出，带上官方错误码。
 *
 * 继承 IllegalStateException 是为了不改变既有 catch 的行为；需要区分错误码语义的地方
 * （例如收藏接口的 800「已存在」）再按 code 处理。
 */
class DsmApiException(val code: Int, message: String) : IllegalStateException(message)


data class DsmLoginResult(
    val success: Boolean,
    val sid: String?,
    val error: String?,
    val synoToken: String? = null
)

/**
 * DSM 的 #recycle 保留原目录结构（删 /photo/2025/a.jpg 会落到
 * #recycle/2025/a.jpg），递归展开后 2025 和 a.jpg 会同时出现，
 * 看上去就是「每一层目录都并列列出」。
 *
 * 这里只保留「真正被删的那一项」：某个目录只要还有下级，它就只是原路径的
 * 中间层，丢掉；空目录保留（那是被整个删掉的空文件夹）。
 */
internal fun leafRecycleItems(items: List<RecycleItem>): List<RecycleItem> {
    val paths = items.map { it.trashPath.trimEnd('/') }.toSet()
    return items.filter { item ->
        if (!item.isFolder) return@filter true
        val self = item.trashPath.trimEnd('/')
        paths.none { other -> other != self && other.startsWith("$self/") }
    }
}

/**
 * 把 #recycle 实况与「删除单元」记录合并成回收站列表（[tracked] 已验证存在）：
 * - 记录的单元整只展示——文件夹就是一行，不展开内部文件；
 * - 单元内部的子项不再单列（还原文件夹会连内容一并回来）；
 * - 单元的祖先目录是保存原路径的中间层壳，也不单列；
 * - 记录嵌套时只保留最外层单元（先删文件再删所在文件夹的场景）；
 * - 没有记录的条目（外部删除）退回 [leafRecycleItems] 规则兜底。
 */


internal fun mergeTrackedRecycle(raw: List<RecycleItem>, tracked: List<RecycleItem>): List<RecycleItem> {
    val present = tracked
    val valid = present.filter { t ->
        val self = t.trashPath.trimEnd('/')
        present.none { o ->
            o.isFolder && o.trashPath.trimEnd('/') != self &&
                self.startsWith(o.trashPath.trimEnd('/') + "/")
        }
    }
    val unitPaths = valid.map { it.trashPath.trimEnd('/') }.toSet()
    val unitFolders = valid.filter { it.isFolder }.map { it.trashPath.trimEnd('/') }
    val untracked = raw.filter { item ->
        val p = item.trashPath.trimEnd('/')
        // 单元自身、单元内部 → 归并进单元。
        // 祖先目录：只有「文件夹删除单元」的祖先才是纯中间层壳（文件夹本身能点进去，
        // 壳再单列只会重复）；「文件删除单元」的祖先是进入原目录看其它被删项的入口，
        // 必须保留——汇总层只列第一层，一旦丢掉就再也看不到上层完整目录。
        p !in unitPaths &&
            unitFolders.none { f -> p.startsWith("$f/") } &&
            unitFolders.none { f -> f.startsWith("$p/") }
    }
    val units = valid.map { unit ->
        if (!unit.isFolder) unit
        else unit.copy(
            childCount = raw.count {
                it.trashPath.trimEnd('/').substringBeforeLast('/') == unit.trashPath.trimEnd('/')
            }
        )
    }
    return (units + leafRecycleItems(untracked)).sortedByDescending { it.deletedAt }


}

/**
 * 把「关键词 + 后缀」翻译成 DSM 的 `pattern` 通配符。
 *
 * DSM 的 pattern 只支持一层通配（`*abc*`、`*.jpg`），不支持「关键词 + 后缀」组合，
 * 所以规则是：
 * - **只有后缀**：单后缀用 `*.jpg`；多后缀用字符集 `*[jpg|png]*`（DSM 支持 `[]` 与 `|`）；
 * - **有关键词**（无论有没有后缀）：`*关键词*`，后缀改由客户端再筛一遍——
 *   这是唯一不会漏的组合，代价是多传一点结果。
 *
 * 放在类外做成顶层函数，便于 JVM 单测直接调用，不必构造 DsmRepository。
 */
/**
 * 把「关键词 + 后缀」翻译成 DSM 的 `pattern`。
 *
 * DSM 的 `pattern` 是**标准 glob**（`*` 任意串、`?` 单字符），大小写不敏感：
 * - 关键词 → `*词*`（包含匹配，`my-link.txt` 能被 `link` 搜到）；
 * - 只是后缀 → `*.jpg`；
 * - 多后缀 → 空格分隔多个 glob（官方支持，不要用 `[]` 或 `|`）。
 *
 * 曾经把关键词写成 `词*`，理由是官方帮助里一句「当放置在关键字之前时此运算符不起作用」。
 * 那句讲的是 **File Station 搜索框的输入约定**，不是 API 的 glob 语义；照搬到 API 上
 * 就把「包含」退化成了「以词开头」，`my-link.txt` 永远搜不到。
 * 真正让搜索全空的是另一个 bug——`pattern` 被 `JSONObject.quote()` 包了双引号，
 * 见 `searchFiles` 里的说明。
 *
 * `has_not_index_share=true` 只表示这些共享**没建文件内容索引**：按文件名搜索照常可用，
 * 只是搜不到文件内容。所以服务端搜索始终是首选路径，逐目录遍历只作兜底。
 *
 * **中文长词的坑（真机实测）**：同一个文件名
 * `奥本海默.Oppenheimer.2023.IMAX.UHD...`，用下面这些关键词搜，结果完全不同：
 *   奥本（2 字）→ 2 条；海默（2 字）→ 2 条；奥本海（3 字）→ 0 条；奥本海默（4 字）→ 0 条
 * 而 `朱雅篇`（3 字）能搜到 12 条。也就是说失败与字数无关，是 DSM 的 glob 对
 * **特定多字节序列**匹配不上（同一 `folder_path`、同一 `filetype` 都没变）。
 * 客户端无法修正服务端的行为，只能绕开：**取前两个字做服务端筛选**，
 * 剩下的字符交给 `parseSearchBatch` 里的 `name.contains(keyword)` 精确过滤。
 * 代价是多传一些结果；收益是「输入完整中文名反而搜不到」这个致命体验问题消失。
 */
internal fun synoSearchPattern(keyword: String, extensions: Set<String>, variant: Int = 0): String {
    if (keyword.isNotBlank()) {
        val trimmed = keyword.trim()
        val nonAscii = trimmed.any { it.code > 0x7F }
        // **中文长词要截短，这是必须的绕过，不是优化取舍。**
        //
        // DSM 的 glob 对特定多字节序列会失效，实测（同一文件夹
        // `奥本海默.Oppenheimer.2023.IMAX.UHD...`）：
        //   `*奥本*`(2 字) → 2 条
        //   `*海默*`(2 字) → 2 条
        //   `*奥本海*`(3 字) → 0 条
        //   `*奥本海默*`(4 字) → 0 条
        // 与字数无关，是服务端 glob 的问题；`*朱雅篇*`(3 字) 反而有 12 条。
        // 所以把前 2 字交给服务端粗筛，完整词由 parseSearchBatch 精确过滤。
        //
        // ASCII 关键词（mp4 / link / 2023）从未失败，不截短——截短只会让服务端
        // 多扫一堆无关条目，客户端还要逐个丢弃。
        if (!nonAscii) return "*$trimmed*"
        // **同一次搜索的重试要换字头，不能原样重发。**
        //
        // 实测同一个 `*士兵*` 会摇摆：一次 raw=63（62 条命中），另一次 raw=0。
        // 原样重发等于赌同一个失败序列再次成功，命中率没有提升；
        // 换一个字头（`*士兵*` → `*士突*` → 整词）能绕开失效的那一段。
        val variants = listOf(
            trimmed.take(2),
            // 从第 2 个字起取 2 字：避开「头两个字恰好落在失效序列」的情况。
            // 词只有两字时这个变体是单字——单字 pattern 太宽（`*兵*` 会扫出大量
            // 无关文件），不如直接用整词，所以这里要求至少两字。
            trimmed.drop(1).take(2).takeIf { it.length >= 2 } ?: trimmed,
            // 最后退回整词：万一截短后反而搜不到（短词太弱 / 重名太多），
            // 完整词在少数固件上其实是能用的。
            trimmed
        ).filter { it.isNotBlank() }.distinct()
        // **变体序号必须夹在有效范围内，并优先落在第一个变体上。**
        //
        // 两个字的中文词（「士兵」）只有 take(2) 与整词两个变体且两者相同，
        // distinct 后只剩一个；若把越界序号简单地 coerce 到最后一个，
        // variant=0 也会落到它上面（旧实现就因此把 `*士兵*` 变成了别的词）。
        // 用 `variant % size` 保证 0 永远映射到第一个，且不会越界。
        val head = variants[variant % variants.size]
        return "*$head*"
    }
    if (extensions.isEmpty()) return "*"
    if (extensions.size == 1) return "*.${extensions.first()}"
    // 多后缀：空格分隔多个 glob，最多 8 个避免请求过长。
    return extensions.take(8).joinToString(" ") { "*.$it" }
}




/**
 * 把 `SYNO.FileStation.Search` 单轮返回的 `files` 数组解析成 [FileEntry]。
 *
 * 抽成纯函数（不碰网络、不改外部状态）原因有两个：
 * 1. 这段逻辑是「搜到 / 搜不到」的最终判定点，关键词与后缀的二次过滤都在这里，
 *    必须能被單元测试直接喂 JSON 覆盖；
 * 2. 去重集合 [seen] 由调用方持有——**跨轮共享**，同一路径只在整次搜索里出现一次。
 *
 * [seen] 为什么必要：部分 DSM 固件忽略 `offset` 参数、每轮都把整份结果返回一遍；
 * 早先按「已收集条数」翻页，本就容易把同一批再取一次，叠加起来就是
 * 「搜索说完成了，过一会儿列表里又冒出几条重复的」。
 */
internal fun parseSearchBatch(
    arr: org.json.JSONArray,
    keyword: String,
    extensions: Set<String>,
    seen: MutableSet<String>
): List<FileEntry> = (0 until arr.length()).mapNotNull { index ->
    val item = arr.optJSONObject(index) ?: return@mapNotNull null
    val name = item.optString("name")
    // 回收站不是可搜内容：DSM 会把 #recycle 目录本身也当普通目录返回。
    if (name.isBlank() || name == "#recycle") return@mapNotNull null
    val itemPath = item.optString("path")
    val isDir = item.optBoolean("isdir")
    if (itemPath.isNotBlank() && !seen.add(itemPath)) return@mapNotNull null
    val additional = item.optJSONObject("additional")
    val size = additionalSize(additional)
    val mtime = additionalMtime(additional)
    // 关键词在客户端再筛一遍：`pattern` 已由 DSM 过滤过一轮，但 `*关键词*`
    // 对大小写 / 特殊字符的处理各固件版本不一致，这里做双保险。
    if (keyword.isNotBlank() && !name.contains(keyword, ignoreCase = true)) {
        return@mapNotNull null
    }
    if (extensions.isNotEmpty() && !isDir) {
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext !in extensions) return@mapNotNull null
    }
    // 按后缀筛选时不列目录：用户要的是那类文件，混进一堆不匹配的目录只是噪音。
    if (extensions.isNotEmpty() && isDir) return@mapNotNull null
    FileEntry(
        id = itemPath,
        name = name,
        kind = if (isDir) FileKind.FOLDER else FileKinds.of(name),
        sizeLabel = if (isDir) "" else LocalRepository.formatSize(size),
        timeLabel = LocalRepository.formatStamp(mtime * 1000),
        folder = itemPath.substringBeforeLast('/').substringAfterLast('/'),
        path = itemPath,
        sizeBytes = size,
        modified = mtime * 1000
    )
}


/**
 * `additional.size` 的取值。
 *
 * DSM 在不同固件 / 不同 API 上把它返回成三种形态，必须都兼容：
 * - 数字：`"size": 12345`
 * - 对象：`"size": {"size": 12345, "num_dir_children": 3}`
 * - 字符串：`"size": "12345"`
 *
 * 早先只写了「直接数字」和「对象里再取 size」两支，缺字符串形态；
 * 一旦固件返回字符串，`optLong` 对 JSONObject 取不到值，尺寸就被静默当成 0。
 */
internal fun additionalSize(additional: org.json.JSONObject?): Long {
    if (additional == null) return 0L
    if (additional.has("size")) {
        val raw = additional.opt("size")
        if (raw is Number) return raw.toLong()
        if (raw is String) return raw.toLongOrNull() ?: 0L
        if (raw is org.json.JSONObject) {
            // 对象形态里字段名也叫 size；个别固件用 total_size。
            val inner = raw.opt("size")
            if (inner is Number) return inner.toLong()
            if (inner is String) return inner.toLongOrNull() ?: 0L
            val total = raw.opt("total_size")
            if (total is Number) return total.toLong()
            if (total is String) return total.toLongOrNull() ?: 0L
        }
    }
    return 0L
}

/**
 * `additional.time` 的取值，返回**秒级**时间戳（0 表示没有）。
 *
 * 这是「搜到的文件不显示时间」的根因：早先只认对象形态
 * `{"time":{"mtime":...}}`，而 DSM 的 Search 接口在部分固件 / 部分条目上
 * 直接返回数字或字符串，`optJSONObject("time")` 取不到 → mtime=0 →
 * `formatStamp` 返回空串，行内就只剩文件夹名。
 *
 * 兼容四种形态：
 * - 数字：`"time": 1696000000`（多数固件的实际形态）
 * - 对象：`"time": {"mtime": 1696000000, "crtime": ...}`
 * - 字符串数字：`"time": "1696000000"`
 * - 字符串日期：`"time": "2025/09/29 07:23:09"`
 *
 * 对象形态下依次尝试 mtime / crtime / atime：目录常常只给 crtime，
 * 而用户关心的是「什么时候动的」，所以 mtime 优先、缺席时退到其余字段。
 */
internal fun additionalMtime(additional: org.json.JSONObject?): Long {
    if (additional == null || !additional.has("time")) return 0L
    return when (val raw = additional.opt("time")) {
        is Number -> raw.toLong()
        is String -> raw.toLongOrNull() ?: parseDateSeconds(raw)
        is org.json.JSONObject -> {
            for (key in listOf("mtime", "crtime", "atime")) {
                val v = raw.opt(key)
                if (v is Number && v.toLong() > 0L) return v.toLong()
                if (v is String) v.toLongOrNull()?.takeIf { it > 0L }?.let { return it }
            }
            0L
        }
        else -> 0L
    }
}

/** `2025/09/29 07:23:09` 这类字符串日期 → 秒级时间戳；解析不了就返回 0。 */
private fun parseDateSeconds(text: String): Long {
    val trimmed = text.trim()
    if (trimmed.isBlank()) return 0L
    // DSM 固定用 `yyyy/MM/dd HH:mm:ss`（不是 ISO 的 T 分隔）。
    val fmt = java.text.SimpleDateFormat("yyyy/MM/dd HH:mm:ss", java.util.Locale.US)
    val date = runCatching { fmt.parse(trimmed) }.getOrNull() ?: return 0L
    return date.time / 1000
}

/**
 * 「0 条后退避重试」的三段间隔（毫秒），递增。
 *
 * DSM 的搜索任务是串行队列：刚 stop 掉上一次就 start，新任务会返回空表。
 * 失败时是**秒回空表**（实测 elapsed 397~482ms），说明 NAS 不是「还在扫」，
 * 而是任务没排进去——重试只需要给上一次任务退出的时间，不需要等它扫完。
 *
 * 所以间隔取 0.8 / 1.6 / 2.6 秒（累计 5 秒），比早先的 1.2/2.5/4（累计 7.7 秒）
 * 短一截：纯后缀筛选（以前不重试）现在也会走这条路径，等太久反而像卡死。
 * 三段递增仍保留，因为「任务还没退干净」的窗口不是一个固定值。
 */
internal val SYNO_SEARCH_RETRY_DELAYS = longArrayOf(800L, 1600L, 2600L)

/**
 * 这次 0 条是否应该退避重试。
 *
 * DSM 的 `SYNO.FileStation.Search` 是**串行任务队列**：上一次任务的 stop 还没真正
 * 退出就 start，新任务会直接判空（实测同一 pattern 连续 6 次、成功率约 50%，
 * 失败时一律「任务秒建秒完、raw=0」）。这与关键词无关——纯后缀筛选
 * （`*.mp4` 这种）走的是同一套 start/list，同样会被判空。
 *
 * 早先这里要求 `hasKeyword`，于是**纯后缀筛选失败后一次都不重试**，
 * 用户看到的就是「选个后缀搜出来 0 个，再搜一次又有了」。
 *
 * 只在「一条结果都没拿到 + 用户没取消 + 还没退避到上限」时重试；
 * 退避到上限仍为空就接受「确实没有」，避免无限重试把界面卡死。
 */
internal fun shouldRetrySearch(
    attempt: Int,
    hasResult: Boolean,
    cancelled: Boolean,
    delays: LongArray = SYNO_SEARCH_RETRY_DELAYS
): Boolean = !hasResult && !cancelled && attempt < delays.size
