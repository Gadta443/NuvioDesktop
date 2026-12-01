package com.nuvio.app.features.updater

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

// Ray's fork: Mac update assets are locked to the running architecture (the filtered profile's Mac is Intel).
class RayMacAssetSelectionTest {
    private val version = "0.1.39-alpha.ray.4400"

    private val dualFeed = listOf(
        asset("Nuvio-$version-macos-arm64.zip"),
        asset("Nuvio-$version-macos-arm64.zip.sig"),
        asset("Nuvio-$version-macos-x86_64.zip"),
        asset("Nuvio-$version-macos-x86_64.zip.sig"),
    )

    // What the feed publishes today (nuvio-update/mac-update.sh).
    private val currentScriptFeed = listOf(
        asset("nuvio-mac-$version-arm64.zip"),
        asset("nuvio-mac-$version-arm64.zip.sig"),
        asset("nuvio-mac-$version-x86_64.zip"),
        asset("nuvio-mac-$version-x86_64.zip.sig"),
    )

    /** The selector as built by this version of the app, for the given os.arch. */
    private fun newSelector(osArch: String, archFragments: List<String>) = AppUpdateAssetSelector(
        fileExtensions = listOf(".zip"),
        preferredNameFragments = archFragments + listOf("macos", "mac", "darwin"),
        fallbackNameFragments = listOf("universal", "all"),
        requiredNameSuffixes = rayMacZipSuffixesFor(osArch),
    )

    private val armSelector = newSelector("aarch64", listOf("arm64", "aarch64"))
    private val intelSelector = newSelector("x86_64", listOf("x64", "x86_64", "amd64"))

    /** The selector in already-installed apps (before requiredNameSuffixes existed), on Apple silicon. */
    private val oldArmSelector = AppUpdateAssetSelector(
        fileExtensions = listOf(".zip"),
        preferredNameFragments = listOf("arm64", "aarch64", "macos", "mac", "darwin"),
        fallbackNameFragments = listOf("universal", "all"),
    )

    @Test
    fun `apple silicon picks the arm64 zip`() {
        assertEquals("Nuvio-$version-macos-arm64.zip", selectBestUpdateAsset(dualFeed, armSelector)?.name)
        assertEquals("nuvio-mac-$version-arm64.zip", selectBestUpdateAsset(currentScriptFeed, armSelector)?.name)
    }

    @Test
    fun `intel picks the x86_64 zip`() {
        assertEquals("Nuvio-$version-macos-x86_64.zip", selectBestUpdateAsset(dualFeed, intelSelector)?.name)
        assertEquals("nuvio-mac-$version-x86_64.zip", selectBestUpdateAsset(currentScriptFeed, intelSelector)?.name)
        assertEquals(listOf("-x86_64.zip"), rayMacZipSuffixesFor("amd64"))
    }

    @Test
    fun `old installed apps still get the arm64 zip from a dual asset feed`() {
        assertEquals("Nuvio-$version-macos-arm64.zip", selectBestUpdateAsset(dualFeed, oldArmSelector)?.name)
        assertEquals(
            "Nuvio-$version-macos-arm64.zip",
            selectBestUpdateAsset(dualFeed.reversed(), oldArmSelector)?.name,
        )
        assertEquals("nuvio-mac-$version-arm64.zip", selectBestUpdateAsset(currentScriptFeed, oldArmSelector)?.name)
    }

    @Test
    fun `no matching architecture means no update`() {
        val armOnly = listOf(asset("Nuvio-$version-macos-arm64.zip"), asset("Nuvio-$version-macos-arm64.zip.sig"))
        val intelOnly = listOf(asset("Nuvio-$version-macos-x86_64.zip"))
        val unnamed = listOf(asset("Nuvio-$version.zip"))
        assertNull(selectBestUpdateAsset(armOnly, intelSelector))
        assertNull(selectBestUpdateAsset(intelOnly, armSelector))
        assertNull(selectBestUpdateAsset(unnamed, armSelector))
        assertNull(selectBestUpdateAsset(unnamed, intelSelector))
        assertNull(selectBestUpdateAsset(dualFeed, newSelector("ppc64le", emptyList())))
    }

    @Test
    fun `selectUpdate offers nothing to intel when the release has only arm64`() {
        val body = """
            [{"tag_name":"$version","name":"t","assets":[
              {"name":"Nuvio-$version-macos-arm64.zip","browser_download_url":"https://example/a.zip"},
              {"name":"Nuvio-$version-macos-arm64.zip.sig","browser_download_url":"https://example/a.zip.sig"}
            ]}]
        """.trimIndent()
        assertNull(AppUpdaterRepository.selectUpdate(body, UpdateChannel.BETA, emptyList(), intelSelector))
        assertEquals(
            "Nuvio-$version-macos-arm64.zip",
            AppUpdaterRepository.selectUpdate(body, UpdateChannel.BETA, emptyList(), armSelector)?.assetName,
        )
    }

    private fun asset(name: String) = AppUpdateAssetCandidate(name = name, downloadUrl = "https://example/$name")
}
