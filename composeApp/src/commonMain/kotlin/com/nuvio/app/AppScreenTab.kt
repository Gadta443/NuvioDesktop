package com.nuvio.app

import com.nuvio.app.core.ui.NativeNavigationTab
import com.nuvio.app.features.home.HomeContentFilter

enum class AppScreenTab {
    Home,
    Movies,
    TvShows,
    Anime,
    Live,
    Search,
    Library,
    Settings,
    ;

    companion object {
        fun fromName(name: String): AppScreenTab =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: Home
    }
}

/** The catalog filter shown by a browse tab (Movies / TV Shows / Anime), or null for every other tab. */
internal val AppScreenTab.browseFilter: HomeContentFilter?
    get() = when (this) {
        AppScreenTab.Movies -> HomeContentFilter.Movies
        AppScreenTab.TvShows -> HomeContentFilter.TvShows
        AppScreenTab.Anime -> HomeContentFilter.Anime
        AppScreenTab.Live -> HomeContentFilter.Live
        else -> null
    }

/** Tabs that open on a full-bleed hero, so the desktop navigation bar treats them like Home. */
internal val AppScreenTab.isHomeFeed: Boolean
    get() = this == AppScreenTab.Home || browseFilter != null

// The native (iOS) tab bar only knows the original four tabs; browse tabs live under Home there.
internal fun AppScreenTab.toNativeNavigationTab(): NativeNavigationTab = when (this) {
    AppScreenTab.Home,
    AppScreenTab.Movies,
    AppScreenTab.TvShows,
    AppScreenTab.Anime,
    AppScreenTab.Live,
    -> NativeNavigationTab.Home
    AppScreenTab.Search -> NativeNavigationTab.Search
    AppScreenTab.Library -> NativeNavigationTab.Library
    AppScreenTab.Settings -> NativeNavigationTab.Settings
}

internal fun NativeNavigationTab.toAppScreenTab(): AppScreenTab = when (this) {
    NativeNavigationTab.Home -> AppScreenTab.Home
    NativeNavigationTab.Search -> AppScreenTab.Search
    NativeNavigationTab.Library -> AppScreenTab.Library
    NativeNavigationTab.Settings -> AppScreenTab.Settings
}
