package com.yaoahos.myfilebox.android.update

/**
 * 更新渠道：Gitee 为国内默认，GitHub 作为备用与自动回退。
 *
 * 与 MyPurePlayer 同一口径：检查更新时先走所选渠道，失败自动回退到另一渠道；
 * 两者都以 GitHub / Gitee 仓库的 Release 为准，页面地址随渠道对应切换。
 */
enum class UpdateChannel(
    val key: String,
    val label: String,
    val summary: String,
    val latestApi: String,
    val releasesApi: String,
    val pageBase: String
) {
    GITEE(
        key = "gitee",
        label = "Gitee",
        summary = "国内直连，默认",
        latestApi = "https://gitee.com/api/v5/repos/${GitHubUpdater.REPO}/releases/latest",
        releasesApi = "https://gitee.com/api/v5/repos/${GitHubUpdater.REPO}/releases?per_page=50",
        pageBase = "https://gitee.com/${GitHubUpdater.REPO}"
    ),
    GITHUB(
        key = "github",
        label = "GitHub",
        summary = "GitHub Releases",
        latestApi = "https://api.github.com/repos/${GitHubUpdater.REPO}/releases/latest",
        releasesApi = "https://api.github.com/repos/${GitHubUpdater.REPO}/releases?per_page=50",
        pageBase = "https://github.com/${GitHubUpdater.REPO}"
    );

    /** 更新日志弹窗末尾「查看更早的版本」跳转地址。 */
    val releasesPage: String get() = "$pageBase/releases"

    companion object {
        /** 未知 / 空值统一回落到 Gitee，与默认渠道保持一致。 */
        fun fromKey(key: String?): UpdateChannel =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: GITEE

        /** 首选渠道排最前，其余渠道兜底；镜像还未同步时仍能落到 GitHub。 */
        fun orderedFrom(channel: UpdateChannel): List<UpdateChannel> =
            listOf(channel) + entries.filterNot { it == channel }
    }
}
