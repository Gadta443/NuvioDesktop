package com.nuvio.app.features.updater

data class AppUpdateReleaseSource(
    val owner: String,
    val repo: String,
    val channelBranch: String? = null,
    val includePrereleases: Boolean = false,
    val userAgent: String,
)

data class AppUpdateAssetSelector(
    val fileExtensions: List<String>,
    val contentTypes: List<String> = emptyList(),
    val preferredNameFragments: List<String> = emptyList(),
    val fallbackNameFragments: List<String> = emptyList(),
    // Ray's fork: when not null, only assets whose names end with one of these count (no fallback; an empty list
    // accepts nothing), so an Intel Mac never installs the Apple silicon zip from Ray's feed or the other way round.
    val requiredNameSuffixes: List<String>? = null,
)

/**
 * Ray's fork: the zip suffixes a Mac app of this architecture accepts from Ray's feed
 * (`Nuvio-<version>-macos-arm64.zip` / `Nuvio-<version>-macos-x86_64.zip`; the older `nuvio-mac-<version>-<arch>.zip`
 * names match too). An unknown architecture accepts nothing.
 */
internal fun rayMacZipSuffixesFor(osArch: String): List<String> =
    when (osArch.trim().lowercase()) {
        "aarch64", "arm64" -> listOf("-arm64.zip")
        "x86_64", "amd64", "x64" -> listOf("-x86_64.zip")
        else -> emptyList()
    }

expect object AppUpdaterPlatform {
    val isSupported: Boolean
    val isDebugBuild: Boolean
    val hasSingleUpdateChannel: Boolean

    fun getSupportedAbis(): List<String>

    val releaseSource: AppUpdateReleaseSource

    val assetSelector: AppUpdateAssetSelector

    val currentVersionName: String

    fun getIgnoredTag(): String?

    fun setIgnoredTag(tag: String?)

    fun getUpdateChannel(): String?

    fun setUpdateChannel(channel: String)

    fun deleteDownloadedUpdate(path: String)

    suspend fun downloadUpdateAsset(
        assetUrl: String,
        assetName: String,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
    ): Result<String>

    fun canInstallDownloadedUpdate(): Boolean

    fun openInstallPermissionSettings()

    fun installDownloadedUpdate(path: String): Result<Unit>
}
