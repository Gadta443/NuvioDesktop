package com.nuvio.app.features.tmdb

import com.nuvio.app.features.home.MetaPreview
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Ray's fork: filtered-profile 18+ filter
class AllowedTitlesFilterTest {
    private val base = "https://nuvioplus.example:8443/addons/nuvio-plus/safe-abc123/plus"

    @AfterTest
    fun reset() = AllowedTitlesFilter.clearCache()

    private fun movie(id: Int) = MetaPreview(id = "tmdb:$id", type = "movie", name = "Movie $id")
    private fun show(id: Int) = MetaPreview(id = "tmdb:$id", type = "series", name = "Show $id")

    private fun idsOf(url: String): List<String> =
        url.substringAfter("ids=").split(",").filter(String::isNotBlank)

    private fun allowedJson(ids: List<String>) =
        ids.joinToString(prefix = """{"allowed":[""", postfix = "]}", separator = ",") { "\"$it\"" }

    @Test
    fun `detects filtered nuvio plus base from addon urls`() {
        val urls = listOf(
            "https://opensubtitles-v3.strem.io/manifest.json",
            "https://nuvioplus.example:8443/addons/nuvio-plus/safe-abc123/catalog/manifest.json",
            "$base/manifest.json",
        )
        assertEquals(base, AllowedTitlesFilter.filteredBaseFrom(urls))
    }

    @Test
    fun `public and unrelated addon urls are not filtered`() {
        assertNull(
            AllowedTitlesFilter.filteredBaseFrom(
                listOf(
                    "https://nuvioplus.example:8443/addons/nuvio-plus/manifest.json",
                    "https://nuvioplus.example:8443/addons/nuvio-plus/plus/manifest.json",
                    "https://nuvioplus.example:8443/addons/nuvio-plus/safe-abc123/catalog/manifest.json",
                    "https://nuvioplus.example:8443/addons/nuvio-plus/foryou-xyz/manifest.json",
                    "https://torrentio.strem.fun/manifest.json",
                ),
            ),
        )
        assertNull(AllowedTitlesFilter.filteredBaseFrom(emptyList()))
    }

    @Test
    fun `maps preview ids to allowed query ids`() {
        assertEquals("tmdb:movie:1", AllowedTitlesFilter.allowedQueryId(movie(1)))
        assertEquals("tmdb:tv:2", AllowedTitlesFilter.allowedQueryId(show(2)))
        assertEquals("tt0111161", AllowedTitlesFilter.allowedQueryId(MetaPreview(id = "tt0111161", type = "movie", name = "x")))
        assertEquals("tmdb:tv:5", AllowedTitlesFilter.allowedQueryId(MetaPreview(id = "tmdb:tv:5", type = "series", name = "x")))
        assertNull(AllowedTitlesFilter.allowedQueryId(MetaPreview(id = "trakt:9", type = "movie", name = "x")))
    }

    @Test
    fun `drops titles that are not allowed and keeps order`() = runTest {
        val items = listOf(movie(1), show(2), movie(3), MetaPreview(id = "tt42", type = "movie", name = "x"), movie(5))
        val result = AllowedTitlesFilter.filterLists(listOf(items), base) { url ->
            assertTrue(url.startsWith("$base/allowed?ids="))
            allowedJson(listOf("tmdb:movie:5", "tt42", "tmdb:movie:1"))
        }.single()
        assertEquals(listOf("tmdb:1", "tt42", "tmdb:5"), result.map { it.id })
    }

    @Test
    fun `unknown id formats are dropped`() = runTest {
        val items = listOf(MetaPreview(id = "trakt:9", type = "movie", name = "x"), movie(1))
        val result = AllowedTitlesFilter.filterLists(listOf(items), base) { allowedJson(listOf("tmdb:movie:1")) }.single()
        assertEquals(listOf("tmdb:1"), result.map { it.id })
    }

    @Test
    fun `batches ids into groups of 100`() = runTest {
        val items = (1..250).map(::movie)
        val calls = mutableListOf<List<String>>()
        val result = AllowedTitlesFilter.filterLists(listOf(items), base) { url ->
            val ids = idsOf(url)
            calls += ids
            allowedJson(ids)
        }.single()
        assertEquals(listOf(100, 100, 50), calls.map { it.size })
        assertEquals(items, result)
    }

    @Test
    fun `fails closed when the call errors`() = runTest {
        val items = listOf(movie(1), movie(2))
        val result = AllowedTitlesFilter.filterLists(listOf(items), base) { error("HTTP 502") }.single()
        assertTrue(result.isEmpty())
    }

    @Test
    fun `fails closed on a malformed answer and retries next time`() = runTest {
        val items = listOf(movie(1))
        assertTrue(AllowedTitlesFilter.filterLists(listOf(items), base) { "{}" }.single().isEmpty())
        val retried = AllowedTitlesFilter.filterLists(listOf(items), base) { allowedJson(listOf("tmdb:movie:1")) }.single()
        assertEquals(items, retried)
    }

    @Test
    fun `failed batch drops only its own titles`() = runTest {
        val items = (1..150).map(::movie)
        var call = 0
        val result = AllowedTitlesFilter.filterLists(listOf(items), base) { url ->
            call++
            if (call == 1) error("timeout") else allowedJson(idsOf(url))
        }.single()
        assertEquals((101..150).map(::movie), result)
    }

    @Test
    fun `answers are cached per id`() = runTest {
        var calls = 0
        val fetch: suspend (String) -> String = { url -> calls++; allowedJson(idsOf(url).filter { it != "tmdb:movie:2" }) }
        AllowedTitlesFilter.filterLists(listOf(listOf(movie(1), movie(2))), base, fetch)
        val again = AllowedTitlesFilter.filterLists(listOf(listOf(movie(2), movie(1))), base, fetch).single()
        assertEquals(1, calls)
        assertEquals(listOf("tmdb:1"), again.map { it.id })
    }

    @Test
    fun `filters several lists with one call`() = runTest {
        var calls = 0
        val (a, b) = AllowedTitlesFilter.filterLists(listOf(listOf(movie(1), movie(2)), listOf(movie(3), movie(1))), base) { url ->
            calls++
            allowedJson(listOf("tmdb:movie:1", "tmdb:movie:3"))
        }
        assertEquals(1, calls)
        assertEquals(listOf("tmdb:1"), a.map { it.id })
        assertEquals(listOf("tmdb:3", "tmdb:1"), b.map { it.id })
    }

    @Test
    fun `makes no calls when not filtered`() = runTest {
        val items = listOf(movie(1), show(2))
        var calls = 0
        val result = AllowedTitlesFilter.filterLists(listOf(items), base = null) { calls++; "" }.single()
        assertEquals(0, calls)
        assertEquals(items, result)
    }
}
