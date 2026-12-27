package com.yaoahos.myfilebox.android.update

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * 检查并下载新版本：按所选更新渠道（Gitee / GitHub）读取 Release，
 * 失败时自动回退另一渠道；每次下载逐跳校验域名、ZIP 头与最小体积。
 *
 * 限流 / 404 / 5xx / 坏内容分开提示；渠道级失败保留原因供回退判断，
 * 用户提示里只标注实际命中的检查渠道，不解释回退原因。
 */
object GitHubUpdater {
    const val REPO = "yaoahos/MyFileBox"
    const val REPO_PAGE = "https://github.com/$REPO"
    const val RELEASES_PAGE = "https://github.com/$REPO/releases"

    private const val USER_AGENT = "MyFileBox-Android"

    /** 安装包至少这么大；被劫持成错误页时不可能达到。 */
    private const val MIN_APK_BYTES = 512L * 1024L

    /** 下载与接口跳转最多允许 5 跳。 */
    private const val MAX_REDIRECTS = 5

    /**
     * 只允许从 GitHub / Gitee 的域名取安装包。
     *
     * GitHub 下载会 302 到 release-assets.githubusercontent.com / objects.githubusercontent.com；
     * Gitee 下载会 302 到 gitee.com/attach_files 再落到 foruda.gitee.com。
     * GitHub 的 CDN 域按 `*.githubusercontent.com` 后缀统一放行（主机名会随其 CDN 调整），
     * Gitee 则按精确主机与子域白名单放行，不包含裸域后缀匹配。
     */
    private val ALLOWED_HOSTS = listOf(
        "github.com", "api.github.com",
        "gitee.com", "api.gitee.com", "foruda.gitee.com"
    )

    /** GitHub 的 CDN 域：`.githubusercontent.com` 必须带前导点，避免 evilgithubusercontent.com 混入。 */
    private const val CDN_HOST_SUFFIX = ".githubusercontent.com"

    /** Gitee 的 CDN / 附件域子域后缀（foruda.gitee.com 已精确列出，这里保留扩展空间）。 */
    private val GITEE_CDN_HOSTS = listOf("foruda.gitee.com")

    /** 跳到了白名单之外的域名，多半是被劫持；提示要走得通的手动路径。 */
    private const val BLOCKED_URL_MESSAGE = "下载地址不在官方域名内，请到发布页手动下载"

    /** 拉取最新版本：按所选渠道优先，失败自动回退其它渠道。 */
    fun fetchLatest(channel: UpdateChannel = UpdateChannel.GITEE, attempts: Int = 3): UpdateInfo {
        var lastError: Exception? = null
        for (candidate in UpdateChannel.orderedFrom(channel)) {
            try {
                // 请求失败按原类型抛出（404 / 限流 / 5xx 各自提示），
                // 只有响应 JSON 解析失败才归为「内容异常」。
                val text = requestBody(candidate.latestApi, attempts)
                return runCatching { toUpdateInfo(JSONObject(text), candidate) }
                    .getOrElse { throw BadPayloadException() }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: BadPayloadException()
    }

    /** 拉取发布列表（在线更新日志用）：同样先走所选渠道，失败回退。 */
    fun fetchReleases(channel: UpdateChannel = UpdateChannel.GITEE, attempts: Int = 3): List<ReleaseNote> {
        var lastError: Exception? = null
        for (candidate in UpdateChannel.orderedFrom(channel)) {
            try {
                val text = requestBody(candidate.releasesApi, attempts)
                return runCatching {
                    val arr = JSONArray(text)
                    (0 until arr.length()).mapNotNull { index ->
                        arr.optJSONObject(index)?.let { toReleaseNote(it) }
                    }
                }.getOrElse { throw BadPayloadException() }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: BadPayloadException()
    }

    /**
     * 网络抖动重试两三次就够；限流、404、4xx/5xx、内容异常都不重试——
     * 重试不会变好，只会多烧一份配额。
     */
    private fun requestBody(url: String, attempts: Int): String {
        if (!isAllowedDownloadUrl(url)) throw UpdateDownloadException(BLOCKED_URL_MESSAGE)
        var lastError: Exception? = null
        for (attempt in 1..attempts) {
            try {
                return requestBodyOnce(url)
            } catch (e: UpdateException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                if (attempt < attempts) Thread.sleep(700L * attempt)
            }
        }
        throw lastError ?: IllegalStateException("检查更新失败")
    }

    private fun requestBodyOnce(url: String): String {
        val isGitee = url.contains("gitee.com")
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            requestMethod = "GET"
            if (isGitee) {
                setRequestProperty("User-Agent", USER_AGENT)
            } else {
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", USER_AGENT)
            }
        }
        try {
            val code = connection.responseCode
            if (code == 404) {
                connection.errorStream?.bufferedReader()?.use { it.readText() }
                throw NoReleaseException()
            }
            if (code == 403 || code == 429) {
                val reset = connection.getHeaderField("X-RateLimit-Reset")?.trim()?.toLongOrNull()
                connection.errorStream?.bufferedReader()?.use { it.readText() }
                throw RateLimitedException(reset)
            }
            if (code !in 200..299) {
                connection.errorStream?.bufferedReader()?.use { it.readText() }
                throw UpdateUnavailableException(code)
            }
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun toUpdateInfo(release: JSONObject, channel: UpdateChannel): UpdateInfo {
        val tag = release.optString("tag_name")
        val version = normalize(tag)
        val assets = release.optJSONArray("assets")
        var apkUrl = ""
        var apkSize = 0L
        for (index in 0 until (assets?.length() ?: 0)) {
            val asset = assets?.optJSONObject(index) ?: continue
            if (asset.optString("name").endsWith(".apk", ignoreCase = true)) {
                val candidate = asset.optString("browser_download_url")
                // 只接受白名单域内的下载地址；镜像仓库若出现外链资产直接忽略，继续找下一个。
                if (isAllowedDownloadUrl(candidate)) {
                    apkUrl = candidate
                    apkSize = asset.optLong("size", 0L)
                    break
                }
            }
        }
        val pageUrl = release.optString("html_url")
            .takeIf { isAllowedDownloadUrl(it) }
            ?: "${channel.pageBase}/releases/tag/${tag.ifBlank { version }}"
        return UpdateInfo(
            version = version,
            tag = tag,
            name = release.optString("name").ifBlank { "MyFileBox $version" },
            notes = release.optString("body").trim(),
            apkUrl = apkUrl,
            pageUrl = pageUrl,
            size = apkSize,
            channel = channel
        )
    }

    private fun toReleaseNote(release: JSONObject): ReleaseNote? {
        if (release.optBoolean("draft") || release.optBoolean("prerelease")) return null
        val tag = release.optString("tag_name")
        if (tag.isBlank()) return null
        val version = normalize(tag)
        val date = localDate(
            release.optString("published_at").ifBlank { release.optString("created_at") }
        )
        return ReleaseNote(
            version = version,
            name = release.optString("name").ifBlank { "MyFileBox $version" },
            notes = release.optString("body").trim(),
            date = date
        )
    }

    /**
     * `published_at` 是 UTC 的 ISO 时间（如 `2026-11-19T16:24:30Z`），
     * 直接截前 10 位会显示成 UTC 的日期——东八区凌晨发布时比本地日期早一天，
     * 与更新日志正文里写的日期对不上。按本机时区换算后再取日期。
     * Gitee 的 Release 接口只有 `created_at`（同样带时区偏移），这里一并兼容。
     */
    internal fun localDate(iso: String): String {
        if (iso.isBlank()) return ""
        val normalized = iso.trim()
        return runCatching {
            val instant = runCatching { java.time.Instant.parse(normalized) }.getOrElse {
                java.time.OffsetDateTime.parse(normalized).toInstant()
            }
            instant.atZone(java.time.ZoneId.systemDefault())
                .toLocalDate()
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy/MM/dd"))
        }.getOrElse { normalized.take(10).replace('-', '/') }
    }

    /** 内置更新日志里挑前几条，格式与发布说明一致。 */
    fun releaseNotes(notes: List<ReleaseNote>, limit: Int = 10): List<ReleaseNote> = notes.take(limit)

    /**
     * 下载地址校验规则（纯函数，可单测）：必须 https，主机名要么精确等于
     * GitHub / Gitee 的域名，要么落在 `*.githubusercontent.com` 下，
     * 要么是 Gitee 的 `foruda.gitee.com`。按整串比较（后缀必须带前导点）——
     * github.com.evil.com、evil-gitee.com、evilgithubusercontent.com 这类伪装过不了。
     */
    fun isAllowedDownloadUrl(url: String): Boolean {
        if (!url.startsWith("https://")) return false
        val authority = url.removePrefix("https://")
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
        // 拒绝 userinfo 与非标准端口：java.net 会把 user:pass@github.com 解析到 evil 域，
        // 而 github.com:8443 又不是官方下载域名形态（原测试已锁定这两条）。
        if (authority.isEmpty() || authority.contains('@') || authority.contains(':')) return false
        val host = authority.lowercase()
        if (ALLOWED_HOSTS.any { host == it }) return true
        // GitHub CDN 必须带子域且带前导点：host 本身要比后缀长，githubusercontent.com 不算。
        if (host.length > CDN_HOST_SUFFIX.length && host.endsWith(CDN_HOST_SUFFIX)) return true
        // Gitee 附件 / 图片域：只精确列出的 CDN 主机，不做任意后缀放行。
        return GITEE_CDN_HOSTS.any { host == it }
    }

    /** 把 Location 解析成绝对地址；相对跳转与协议相对跳转都按 URL 规则处理。 */
    internal fun resolveRedirect(base: String, location: String): String? =
        runCatching { URL(URL(base), location).toString() }.getOrNull()

    /**
     * 下载安装包。四道校验：每一跳地址都必须是 https 且落在允许的官方域名内、
     * 跳转次数受限、内容必须是 ZIP（APK 就是 zip，头两字节 "PK"）、体积不能小得离谱。
     */
    fun download(url: String, target: File, onProgress: (Int) -> Unit) {
        var current = url
        var active: HttpURLConnection? = null
        // 不能依赖 instanceFollowRedirects：那样只校验初始 URL，302 到任意域名都会放行。
        for (hop in 0 until MAX_REDIRECTS) {
            if (!isAllowedDownloadUrl(current)) throw UpdateDownloadException(BLOCKED_URL_MESSAGE)
            val connection = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 60_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/octet-stream")
            }
            // 取响应码本身就可能抛（超时、连接被重置），这条路径同样要断开，否则连接泄漏。
            val code = try {
                connection.responseCode
            } catch (e: Exception) {
                connection.disconnect()
                throw e
            }
            if (code in 300..399) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank()) throw UpdateDownloadException("下载地址跳转无效")
                val next = resolveRedirect(current, location)
                    ?: throw UpdateDownloadException("下载地址跳转无效")
                if (hop == MAX_REDIRECTS - 1) throw UpdateDownloadException("下载地址跳转次数过多")
                current = next
                continue
            }
            if (code !in 200..299) {
                connection.disconnect()
                throw UpdateDownloadException("下载失败，HTTP $code")
            }
            active = connection
            break
        }
        val connection = active ?: throw UpdateDownloadException("下载地址跳转次数过多")
        try {
            val total = connection.contentLengthLong
            target.parentFile?.mkdirs()
            var downloaded = 0L
            var lastPercent = -1
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (total > 0) {
                            val percent = ((downloaded * 100) / total).toInt().coerceIn(0, 100)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress(percent)
                            }
                        }
                    }
                    output.flush()
                }
            }
            if (target.length() < MIN_APK_BYTES || !looksLikeZip(target)) {
                target.delete()
                throw UpdateDownloadException("安装包内容异常，已取消下载")
            }
            onProgress(100)
        } finally {
            connection.disconnect()
        }
    }

    private fun looksLikeZip(file: File): Boolean = runCatching {
        file.inputStream().use { input ->
            val head = ByteArray(2)
            input.read(head) == 2 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()
        }
    }.getOrDefault(false)

    fun isNewer(candidate: String, current: String): Boolean = compare(candidate, current) > 0

    fun normalize(version: String): String =
        version.trim().removePrefix("v").removePrefix("V").ifBlank { version.trim() }

    private fun compare(a: String, b: String): Int {
        val left = numbers(a)
        val right = numbers(b)
        val size = maxOf(left.size, right.size)
        for (index in 0 until size) {
            val l = left.getOrElse(index) { 0 }
            val r = right.getOrElse(index) { 0 }
            if (l != r) return l.compareTo(r)
        }
        return 0
    }

    private fun numbers(version: String): List<Int> = normalize(version)
        .split('.', '-', '+', ' ')
        .mapNotNull { part -> part.takeWhile { it.isDigit() }.toIntOrNull() }
}
