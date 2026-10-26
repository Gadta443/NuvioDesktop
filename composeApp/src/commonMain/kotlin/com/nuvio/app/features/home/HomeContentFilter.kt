package com.nuvio.app.features.home

import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.features.watchprogress.isSeriesTypeForContinueWatching

/**
 * Which browse tab a home catalog belongs to. [All] catalogs (e.g. live TV channels) only appear on Home.
 */
enum class HomeContentFilter {
    All,
    Movies,
    TvShows,
    Anime,
    Live,
}

/** Ray's personal recommendations addon (served by Nuvio Plus): its rows belong on Home, whatever their type or name. */
internal const val PersonalRecommendationsAddonId = "community.nuvioplus.foryou"

/** Its Top Picks: on desktop they fill Home's banner, whether or not their own row is switched on. */
internal const val PersonalBannerCatalogKey = "$PersonalRecommendationsAddonId:movie:foryou-top"

internal val HomeCatalogDefinition.contentFilter: HomeContentFilter
    get() = if (key.startsWith("$PersonalRecommendationsAddonId:")) {
        HomeContentFilter.All
    } else {
        homeContentFilterFor(
            type = type,
            labels = listOf(key, catalogName, addonName),
        )
    }

/**
 * Anime addons (Kitsu, MAL, AniList, ...) often publish their catalogs as plain `movie` / `series`,
 * so anime is detected from the catalog type first and then from the addon/catalog naming.
 */
internal fun homeContentFilterFor(
    type: String,
    labels: List<String>,
): HomeContentFilter {
    val normalizedType = type.trim().lowercase()
    if (normalizedType == "channel") return HomeContentFilter.Live
    val isAnime = normalizedType == "anime" ||
        labels.any { label -> AnimeCatalogKeywords.any { keyword -> label.contains(keyword, ignoreCase = true) } }
    return when {
        isAnime -> HomeContentFilter.Anime
        normalizedType == "movie" -> HomeContentFilter.Movies
        normalizedType == "series" -> HomeContentFilter.TvShows
        else -> HomeContentFilter.All
    }
}

/** Home as a browse tab sees it: only that tab's catalog rows, and its own hero. */
internal fun HomeUiState.forContentFilter(filter: HomeContentFilter): HomeUiState =
    when (filter) {
        HomeContentFilter.All -> copy(
            heroItems = heroItems.filterNot { it.type.equals("channel", ignoreCase = true) },
            sections = sections.filterNot { it.contentFilter == HomeContentFilter.Live },
        )
        HomeContentFilter.Live -> copy(
            heroItems = emptyList(),
            sections = sections.filter { section -> section.contentFilter == HomeContentFilter.Live },
        )
        else -> copy(
            heroItems = browseHeroItems[filter].orEmpty(),
            sections = sections.filter { section -> section.contentFilter == filter },
        )
    }

internal fun ContinueWatchingItem.matches(filter: HomeContentFilter): Boolean =
    filter == HomeContentFilter.All ||
        homeContentFilterForContent(type = parentMetaType, contentId = parentMetaId) == filter

/** Watched items carry no catalog, so anime is recognised by the anime-database ids (kitsu:, mal:, ...) instead. */
internal fun homeContentFilterForContent(
    type: String,
    contentId: String,
): HomeContentFilter = when {
    type.equals("channel", ignoreCase = true) -> HomeContentFilter.Live
    type.equals("anime", ignoreCase = true) ||
        AnimeContentIdPrefixes.any { prefix -> contentId.startsWith(prefix, ignoreCase = true) } -> HomeContentFilter.Anime
    type.equals("movie", ignoreCase = true) -> HomeContentFilter.Movies
    type.isSeriesTypeForContinueWatching() -> HomeContentFilter.TvShows
    else -> HomeContentFilter.All
}

private val AnimeCatalogKeywords = listOf("anime", "kitsu", "anilist", "myanimelist", "crunchyroll")
private val AnimeContentIdPrefixes = listOf("kitsu:", "mal:", "anilist:", "anidb:")
