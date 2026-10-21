package com.nuvio.app.features.streams

import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.buildAddonResourceUrl
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.addons.fetchAddonResponseText
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async

/**
 * Asks the stream addons for a title's streams while its details page is open, so Play doesn't wait seconds for
 * them. A prefetched answer is used once and only while fresh; the links in it are resolved at play time anyway.
 */
internal object StreamPrefetch {
    private class Entry(val response: Deferred<String>, val startedAtMs: Long)

    private const val FRESH_MS = 3L * 60L * 1_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = SynchronizedObject()
    private val entries = mutableMapOf<String, Entry>()

    fun prefetch(type: String, videoId: String) {
        val now = EpisodeReleaseDatePlatform.nowEpochMs()
        val urls = AddonRepository.uiState.value.addons.enabledAddons()
            .mapNotNull { addon -> addon.manifest?.takeIf { it.supportsStream(type, videoId) } }
            .map { manifest ->
                buildAddonResourceUrl(manifestUrl = manifest.transportUrl, resource = "stream", type = type, id = videoId)
            }
        synchronized(lock) {
            entries.entries.removeAll { (_, entry) -> now - entry.startedAtMs >= FRESH_MS }
            urls.filterNot(entries::containsKey).forEach { url ->
                entries[url] = Entry(scope.async { fetchAddonResponseText(url) }, now)
            }
        }
    }

    /** The prefetched response for [url] (waiting for it if still loading), or null when none is fresh. */
    suspend fun take(url: String): String? {
        val entry = synchronized(lock) { entries.remove(url) } ?: return null
        if (EpisodeReleaseDatePlatform.nowEpochMs() - entry.startedAtMs >= FRESH_MS) return null
        return runCatchingUnlessCancelled { entry.response.await() }.getOrNull()
    }
}
