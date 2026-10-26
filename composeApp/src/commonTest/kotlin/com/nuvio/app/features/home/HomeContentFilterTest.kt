package com.nuvio.app.features.home

import com.nuvio.app.features.catalog.CatalogTarget
import kotlin.test.Test
import kotlin.test.assertEquals

class HomeContentFilterTest {
    @Test
    fun plainMovieAndSeriesCatalogsGoToTheirTabs() {
        assertEquals(
            HomeContentFilter.Movies,
            homeContentFilterFor(type = "movie", labels = listOf("com.linvo.cinemeta:movie:top", "Popular", "Cinemeta")),
        )
        assertEquals(
            HomeContentFilter.TvShows,
            homeContentFilterFor(type = "series", labels = listOf("com.linvo.cinemeta:series:top", "Popular", "Cinemeta")),
        )
    }

    @Test
    fun animeTypeWinsOverEverythingElse() {
        assertEquals(
            HomeContentFilter.Anime,
            homeContentFilterFor(type = "Anime", labels = listOf("addon:anime:trending", "Trending", "Some Addon")),
        )
    }

    @Test
    fun animeAddonsPublishingMovieOrSeriesCatalogsGoToAnime() {
        assertEquals(
            HomeContentFilter.Anime,
            homeContentFilterFor(type = "series", labels = listOf("community.kitsu:series:kitsu-trending", "Trending", "Kitsu")),
        )
        assertEquals(
            HomeContentFilter.Anime,
            homeContentFilterFor(type = "movie", labels = listOf("addon:movie:popular", "Popular Anime Movies", "Catalogs")),
        )
    }

    @Test
    fun personalRecommendationRowsStayOnHomeEvenWhenNamedAnime() {
        fun definition(type: String, id: String, name: String) = HomeCatalogDefinition(
            key = "$PersonalRecommendationsAddonId:$type:$id",
            defaultTitle = name,
            catalogName = name,
            addonName = "For You",
            manifestUrl = "https://example.test/foryou/manifest.json",
            type = type,
            catalogId = id,
            supportsPagination = false,
            descriptorSignature = "",
        )

        assertEquals(HomeContentFilter.All, definition("movie", "foryou-movies", "Recommended Movies").contentFilter)
        assertEquals(HomeContentFilter.All, definition("series", "foryou-anime", "Anime for You").contentFilter)
    }

    @Test
    fun watchedContentIsSortedByTypeAndAnimeIds() {
        assertEquals(HomeContentFilter.Movies, homeContentFilterForContent(type = "movie", contentId = "tt0111161"))
        assertEquals(HomeContentFilter.TvShows, homeContentFilterForContent(type = "series", contentId = "tt0903747"))
        assertEquals(HomeContentFilter.Anime, homeContentFilterForContent(type = "series", contentId = "kitsu:1376"))
        assertEquals(HomeContentFilter.Anime, homeContentFilterForContent(type = "movie", contentId = "mal:199"))
        assertEquals(HomeContentFilter.Anime, homeContentFilterForContent(type = "anime", contentId = "tt5311514"))
    }

    @Test
    fun browseTabsSeeOnlyTheirRowsAndHero() {
        val movieRow = section("movies", HomeContentFilter.Movies)
        val animeRow = section("anime", HomeContentFilter.Anime)
        val animeHero = listOf(MetaPreview(id = "kitsu:1", type = "anime", name = "Hero"))
        val state = HomeUiState(
            heroItems = listOf(MetaPreview(id = "tt1", type = "movie", name = "Home hero")),
            sections = listOf(movieRow, animeRow),
            browseHeroItems = mapOf(HomeContentFilter.Anime to animeHero),
        )

        val anime = state.forContentFilter(HomeContentFilter.Anime)
        assertEquals(listOf(animeRow), anime.sections)
        assertEquals(animeHero, anime.heroItems)
        assertEquals(emptyList(), state.forContentFilter(HomeContentFilter.TvShows).sections)
        assertEquals(state, state.forContentFilter(HomeContentFilter.All))
    }

    private fun section(key: String, filter: HomeContentFilter) = HomeCatalogSection(
        key = key,
        title = key,
        subtitle = "",
        addonName = "",
        target = CatalogTarget.Addon(manifestUrl = "", contentType = "movie", catalogId = key),
        items = listOf(MetaPreview(id = key, type = "movie", name = key)),
        contentFilter = filter,
    )

    @Test
    fun homeBannerTakesTurnsBetweenTabs() {
        val movies = listOf("m1", "m2", "m3")
        val shows = listOf("s1")
        val anime = listOf("a1", "a2")
        assertEquals(listOf("m1", "s1", "a1", "m2", "a2", "m3"), listOf(movies, shows, anime).interleaved())
        assertEquals(emptyList(), emptyList<List<String>>().interleaved())
    }

    @Test
    fun otherTypesOnlyAppearOnHome() {
        assertEquals(
            HomeContentFilter.All,
            homeContentFilterFor(type = "tv", labels = listOf("addon:tv:channels", "Channels", "Live TV")),
        )
    }

    @Test
    fun channelCatalogsGoToLiveWhateverTheirName() {
        assertEquals(
            HomeContentFilter.Live,
            homeContentFilterFor(type = "channel", labels = listOf("addon:channel:news", "News", "Live TV")),
        )
        assertEquals(
            HomeContentFilter.Live,
            homeContentFilterFor(type = "channel", labels = listOf("community.kitsu:channel:anime-tv", "Anime Live", "Kitsu")),
        )
    }

    @Test
    fun watchedChannelContentGoesToLive() {
        assertEquals(
            HomeContentFilter.Live,
            homeContentFilterForContent(type = "channel", contentId = "live:123"),
        )
    }

    @Test
    fun liveTabHasNoHeroAndOnlyLiveSections() {
        val movieRow = section("movies", HomeContentFilter.Movies)
        val liveRow = section("live", HomeContentFilter.Live)
        val liveHero = listOf(MetaPreview(id = "channel:1", type = "channel", name = "Channel Hero"))
        val state = HomeUiState(
            heroItems = listOf(MetaPreview(id = "tt1", type = "movie", name = "Home hero")),
            sections = listOf(movieRow, liveRow),
            browseHeroItems = mapOf(HomeContentFilter.Live to liveHero),
        )

        val live = state.forContentFilter(HomeContentFilter.Live)
        assertEquals(listOf(liveRow), live.sections)
        assertEquals(emptyList(), live.heroItems)
    }

    @Test
    fun homeTabExcludesLiveSectionsAndChannelHeroItems() {
        val movieRow = section("movies", HomeContentFilter.Movies)
        val liveRow = section("live", HomeContentFilter.Live)
        val movieHero = MetaPreview(id = "tt1", type = "movie", name = "Home hero")
        val channelHero = MetaPreview(id = "channel:1", type = "channel", name = "Channel hero")
        val state = HomeUiState(
            heroItems = listOf(movieHero, channelHero),
            sections = listOf(movieRow, liveRow),
        )

        val home = state.forContentFilter(HomeContentFilter.All)
        assertEquals(listOf(movieRow), home.sections)
        assertEquals(listOf(movieHero), home.heroItems)
    }
}
