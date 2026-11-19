package com.nuvio.app.features.details

import co.touchlab.kermit.Logger
import com.nuvio.app.core.network.ServerConfigurationRepository
import com.nuvio.app.core.network.SupabaseProvider
import com.nuvio.app.features.addons.httpRequestRaw
import com.nuvio.app.features.tmdb.TmdbService
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** One block of a written recap ("Season 1", "Where you left off"). */
@Serializable
data class RecapSection(val heading: String, val text: String)

@Serializable
data class RecapThrough(val season: Int, val episode: Int? = null)

@Serializable
data class SeriesRecap(
    val available: Boolean = false,
    val reason: String? = null,
    val title: String? = null,
    val sections: List<RecapSection> = emptyList(),
    val through: RecapThrough? = null,
    val provider: String? = null,
    val cached: Boolean = false,
)

@Serializable
private data class RecapRequest(
    val tmdb_id: Int,
    val season: Int,
    val episode: Int? = null,
    val language: String = "en",
)

@Serializable
private data class RecapVideo(
    val id: String,
    val title: String,
    val channel: String = "",
    val duration: String = "",
    val thumbnail: String = "",
)

@Serializable
private data class RecapVideosResponse(val videos: List<RecapVideo> = emptyList())

sealed interface RecapResult {
    data class Ready(val recap: SeriesRecap) : RecapResult
    data object NotEnoughInfo : RecapResult
    data object SignedOut : RecapResult
    data object Busy : RecapResult
    data object Failed : RecapResult
}

/**
 * Talks to the recap endpoints on Ray's engine (/engine/recap on the same host as the Nuvio backend).
 * The engine writes the recap from TMDB episode synopses and caches it; this keeps a per-run copy too.
 */
object RecapRepository {
    private val log = Logger.withTag("Recap")
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val mutex = Mutex()
    private val recaps = mutableMapOf<String, SeriesRecap>()
    private val videos = mutableMapOf<String, List<MetaTrailer>>()

    private fun engineUrl(path: String): String =
        ServerConfigurationRepository.active.value.backendUrl.trimEnd('/') + "/engine" + path

    private fun accessToken(): String? =
        runCatching { SupabaseProvider.client.auth.currentSessionOrNull()?.accessToken }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }

    suspend fun tmdbIdFor(meta: MetaDetails): Int? =
        runCatching { TmdbService.ensureTmdbId(meta.id, "tv", meta.imdbId)?.toIntOrNull() }.getOrNull()

    fun cachedRecap(tmdbId: Int, season: Int, episode: Int?): SeriesRecap? =
        recaps[recapKey(tmdbId, season, episode)]

    private fun recapKey(tmdbId: Int, season: Int, episode: Int?) = "$tmdbId:$season:${episode ?: "end"}"

    suspend fun recap(tmdbId: Int, season: Int, episode: Int?): RecapResult {
        val key = recapKey(tmdbId, season, episode)
        mutex.withLock { recaps[key] }?.let { return RecapResult.Ready(it) }
        val token = accessToken() ?: return RecapResult.SignedOut
        val body = json.encodeToString(RecapRequest(tmdb_id = tmdbId, season = season, episode = episode))
        val response = runCatching {
            httpRequestRaw(
                method = "POST",
                url = engineUrl("/recap"),
                headers = mapOf(
                    "Authorization" to "Bearer $token",
                    "Content-Type" to "application/json",
                    "Accept" to "application/json",
                ),
                body = body,
            )
        }.getOrElse {
            log.w { "recap request failed: ${it::class.simpleName}" }
            return RecapResult.Failed
        }
        return when (response.status) {
            200 -> {
                val recap = runCatching { json.decodeFromString<SeriesRecap>(response.body) }.getOrNull()
                    ?: return RecapResult.Failed
                if (!recap.available || recap.sections.isEmpty()) {
                    RecapResult.NotEnoughInfo
                } else {
                    mutex.withLock { recaps[key] = recap }
                    RecapResult.Ready(recap)
                }
            }
            401 -> RecapResult.SignedOut
            429 -> RecapResult.Busy
            else -> {
                log.w { "recap HTTP ${response.status}" }
                RecapResult.Failed
            }
        }
    }

    /** YouTube recap videos for the show (or one season), as trailer cards. Empty on any failure. */
    suspend fun recapVideos(tmdbId: Int, season: Int?): List<MetaTrailer> {
        val key = "$tmdbId:${season ?: "all"}"
        mutex.withLock { videos[key] }?.let { return it }
        val token = accessToken() ?: return emptyList()
        val query = buildString {
            append("?tmdb_id=").append(tmdbId)
            if (season != null) append("&season=").append(season)
        }
        val response = runCatching {
            httpRequestRaw(
                method = "GET",
                url = engineUrl("/recap/videos$query"),
                headers = mapOf("Authorization" to "Bearer $token", "Accept" to "application/json"),
                body = "",
            )
        }.getOrNull() ?: return emptyList()
        if (response.status != 200) return emptyList()
        val parsed = runCatching { json.decodeFromString<RecapVideosResponse>(response.body) }.getOrNull()
            ?: return emptyList()
        val trailers = parsed.videos.map { video ->
            MetaTrailer(
                id = "recap-${video.id}",
                key = video.id,
                name = video.title,
                site = "YouTube",
                type = RECAP_VIDEO_TYPE,
                seasonNumber = season,
                displayName = video.title,
            )
        }
        mutex.withLock { videos[key] = trailers }
        return trailers
    }
}

/** TMDB's video type for recaps; such videos move from the trailer row to the Recap section. */
const val RECAP_VIDEO_TYPE = "Recap"

fun MetaTrailer.isRecapVideo(): Boolean = type.equals(RECAP_VIDEO_TYPE, ignoreCase = true)
