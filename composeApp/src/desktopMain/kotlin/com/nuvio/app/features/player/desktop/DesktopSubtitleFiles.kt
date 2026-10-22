package com.nuvio.app.features.player.desktop

import co.touchlab.kermit.Logger
import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.features.addons.httpDownloadToFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Addon subtitles, downloaded by the app rather than by mpv. mpv's `sub-add` of a URL downloads it while holding the
 * macOS main thread (and so the player and its controls) for up to a few seconds; a local file loads at once.
 * The preferred ones are fetched as soon as the addon lists them, usually before the video has started.
 */
internal object DesktopSubtitleFiles {
    private val log = Logger.withTag("DesktopSubtitleFiles")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val downloads = ConcurrentHashMap<String, Deferred<Path?>>()
    private const val DOWNLOAD_TIMEOUT_MS = 15_000L
    private val EXTENSIONS = listOf(".srt", ".vtt", ".ass")
    private val KEEP_FOR_MS = TimeUnit.DAYS.toMillis(7)

    private val directory: Path by lazy {
        DesktopStorage.cacheDir.resolve("subtitles").also { dir ->
            Files.createDirectories(dir)
            runCatching {  // a week is plenty to come back to an episode
                Files.list(dir).use { files ->
                    files.filter { file -> System.currentTimeMillis() - Files.getLastModifiedTime(file).toMillis() > KEEP_FOR_MS }
                        .forEach { file -> Files.deleteIfExists(file) }
                }
            }
        }
    }

    fun prefetch(url: String) {
        if (url.isHttp()) download(url)
    }

    /** Calls [onReady] (off the main thread) with the local file, or with the URL itself if it couldn't be fetched. */
    fun whenReady(url: String, onReady: (String) -> Unit) {
        scope.launch {
            val file = if (url.isHttp()) withTimeoutOrNull(DOWNLOAD_TIMEOUT_MS) { download(url).await() } else null
            onReady(file?.toString() ?: url)
        }
    }

    private fun download(url: String): Deferred<Path?> {
        downloads[url]?.let { existing ->
            if (!existing.isCompleted || existing.getCompletedOrNull() != null) return existing
            downloads.remove(url, existing)  // failed earlier: try again
        }
        return downloads.computeIfAbsent(url) {
            scope.async {
                runCatching {
                    val name = fileName(url)
                    EXTENSIONS.map { extension -> directory.resolve(name + extension) }.firstOrNull(Files::exists)
                        ?: run {
                            val raw = directory.resolve(name)
                            httpDownloadToFile(url, raw)
                            Files.move(raw, raw.resolveSibling(name + extensionOf(raw)), StandardCopyOption.REPLACE_EXISTING)
                        }
                }.onFailure { error -> log.w { "subtitle download failed: ${error.message}" } }.getOrNull()
            }
        }
    }

    private fun fileName(url: String): String =
        MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }

    /** mpv probes the content anyway; the extension just helps it guess right. */
    private fun extensionOf(file: Path): String {
        val head = runCatching { Files.newInputStream(file).use { it.readNBytes(512) } }.getOrNull()
            ?.toString(Charsets.UTF_8)?.trimStart('﻿', ' ', '\n', '\r').orEmpty()
        return when {
            head.startsWith("WEBVTT") -> ".vtt"
            head.contains("[Script Info]") -> ".ass"
            else -> ".srt"
        }
    }

    private fun String.isHttp() = startsWith("http://") || startsWith("https://")

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun Deferred<Path?>.getCompletedOrNull(): Path? = runCatching { getCompleted() }.getOrNull()
}
