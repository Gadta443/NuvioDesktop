package com.nuvio.app.features.tmdb

import co.touchlab.kermit.Logger
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.httpGetText
import com.nuvio.app.features.catalog.CatalogPage
import com.nuvio.app.features.home.MetaPreview
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Ray's fork: filtered-profile 18+ filter.
 *
 * A profile is "filtered" when one of its installed add-ons is the filtered Nuvio Plus
 * (`…/addons/nuvio-plus/safe-<token>/plus/manifest.json`). For such a profile, title lists the
 * app fetches straight from TMDB (and the other non-add-on lists: Trakt/Simkl related, TMDB and
 * Trakt collection sources) are passed through that add-on's `/allowed?ids=` endpoint before
 * they are shown. Anything not allowed is dropped; if the call fails, the whole batch is
 * dropped (fail closed, no error shown). Answers are cached per id for the session.
 * Profiles without that add-on are untouched and cause no extra calls.
 */
object AllowedTitlesFilter {
    private val log = Logger.withTag("AllowedTitles")
    private val json = Json { ignoreUnknownKeys = true }

    internal const val BATCH_SIZE = 100
    private const val REQUEST_TIMEOUT_MS = 3_000L

    private val filteredPlusManifest = Regex(
        """^(https?://[^?#]*/addons/nuvio-plus/safe-[^/?#]+/plus)/manifest\.json(?:[?#].*)?$""",
        RegexOption.IGNORE_CASE,
    )
    private val imdbId = Regex("""^tt\d+$""", RegexOption.IGNORE_CASE)
    private val typedTmdbId = Regex("""^tmdb:(movie|tv):(\d+)$""", RegexOption.IGNORE_CASE)
    private val bareTmdbId = Regex("""^tmdb:(\d+)$""", RegexOption.IGNORE_CASE)

    private val answers = mutableMapOf<String, Boolean>()
    private val answersLock = SynchronizedObject()

    /** The filtered Nuvio Plus base URL (without `/manifest.json`), or null when none is installed. */
    internal fun filteredBaseFrom(manifestUrls: Iterable<String>): String? =
        manifestUrls.firstNotNullOfOrNull { url ->
            filteredPlusManifest.matchEntire(url.trim())?.groupValues?.get(1)
        }

    private fun currentFilteredBase(): String? {
        AddonRepository.initialize()
        return filteredBaseFrom(AddonRepository.uiState.value.addons.map { it.manifestUrl })
    }

    suspend fun filter(items: List<MetaPreview>): List<MetaPreview> =
        filterAll(listOf(items)).first()

    /** Filters several lists with one round of `/allowed` calls. Returns the lists in the same order. */
    suspend fun filterAll(lists: List<List<MetaPreview>>): List<List<MetaPreview>> {
        if (lists.all { it.isEmpty() }) return lists
        val base = currentFilteredBase() ?: return lists
        return filterLists(lists, base, ::httpGetText)
    }

    suspend fun filterPage(page: CatalogPage): CatalogPage {
        val filtered = filter(page.items)
        return if (filtered.size == page.items.size) page else page.copy(items = filtered)
    }

    /** Maps a preview to the id format `/allowed` understands, or null when it can't be checked. */
    internal fun allowedQueryId(item: MetaPreview): String? {
        val id = item.id.trim()
        if (imdbId.matches(id)) return id.lowercase()
        typedTmdbId.matchEntire(id)?.let { match ->
            return "tmdb:${match.groupValues[1].lowercase()}:${match.groupValues[2]}"
        }
        val numeric = bareTmdbId.matchEntire(id)?.groupValues?.get(1) ?: return null
        val mediaType = when (item.type.trim().lowercase()) {
            "movie", "film" -> "movie"
            "series", "tv", "show", "tvshow" -> "tv"
            else -> return null
        }
        return "tmdb:$mediaType:$numeric"
    }

    internal suspend fun filterLists(
        lists: List<List<MetaPreview>>,
        base: String?,
        fetch: suspend (String) -> String,
    ): List<List<MetaPreview>> {
        if (base == null) return lists
        val queryIds = lists.flatten().mapNotNull(::allowedQueryId).distinct()
        val unanswered = synchronized(answersLock) {
            queryIds.filterNot { answers.containsKey(cacheKey(base, it)) }
        }
        unanswered.chunked(BATCH_SIZE).forEach { chunk ->
            // A failed chunk stays unanswered, so its titles are dropped this time (fail closed).
            val allowed = fetchAllowed(base, chunk, fetch) ?: return@forEach
            synchronized(answersLock) {
                chunk.forEach { id -> answers[cacheKey(base, id)] = id in allowed }
            }
        }
        val allowedNow = synchronized(answersLock) {
            queryIds.filterTo(mutableSetOf()) { answers[cacheKey(base, it)] == true }
        }
        return lists.map { list ->
            list.filter { item -> allowedQueryId(item)?.let(allowedNow::contains) == true }
        }
    }

    internal fun clearCache() {
        synchronized(answersLock) { answers.clear() }
    }

    private fun cacheKey(base: String, id: String): String = "$base|$id"

    private suspend fun fetchAllowed(
        base: String,
        ids: List<String>,
        fetch: suspend (String) -> String,
    ): Set<String>? {
        val url = "$base/allowed?ids=${ids.joinToString(",")}"
        return try {
            withTimeoutOrNull(REQUEST_TIMEOUT_MS) {
                json.decodeFromString<AllowedResponse>(fetch(url)).allowed.mapTo(mutableSetOf()) { it.trim().lowercase() }
            }.also { if (it == null) log.w { "allowed check timed out (${ids.size} ids)" } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log.w { "allowed check failed (${ids.size} ids): ${e::class.simpleName}" }
            null
        }
    }

    @Serializable
    private data class AllowedResponse(val allowed: List<String>)
}
