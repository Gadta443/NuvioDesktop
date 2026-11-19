package com.nuvio.app.features.details.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaTrailer
import com.nuvio.app.features.details.RecapRepository
import com.nuvio.app.features.details.RecapResult
import com.nuvio.app.features.details.SeriesRecap
import com.nuvio.app.features.details.isRecapVideo
import kotlinx.coroutines.launch

/** How far a recap goes: through one episode, or to the end of a season (episode == null). */
internal data class RecapPoint(val season: Int, val episode: Int?)

/**
 * The last episode the viewer has finished, given the episode they're up to next.
 * Null when they haven't started (the next episode is the first one).
 */
internal fun MetaDetails.recapPointBefore(nextSeason: Int?, nextEpisode: Int?): RecapPoint? {
    if (nextSeason == null || nextEpisode == null) return null
    val ordered = videos
        .filter { (it.season ?: 0) >= 1 && (it.episode ?: 0) >= 1 }
        .distinctBy { it.season to it.episode }
        .sortedWith(compareBy({ it.season }, { it.episode }))
    val index = ordered.indexOfFirst { it.season == nextSeason && it.episode == nextEpisode }
    if (index <= 0) return null
    val previous = ordered[index - 1]
    return RecapPoint(previous.season!!, previous.episode!!)
}

@Composable
fun DetailRecapSection(
    meta: MetaDetails,
    nextSeasonNumber: Int?,
    nextEpisodeNumber: Int?,
    onVideoClick: (MetaTrailer) -> Unit,
    horizontalScrollPadding: Dp = 0.dp,
    modifier: Modifier = Modifier,
) {
    val seasons = remember(meta.videos) {
        meta.videos.mapNotNull { it.season }.filter { it >= 1 }.distinct().sorted()
    }
    if (seasons.isEmpty()) return

    val wherePoint = remember(meta.videos, nextSeasonNumber, nextEpisodeNumber) {
        meta.recapPointBefore(nextSeasonNumber, nextEpisodeNumber)
    }
    var selected by remember(meta.id, wherePoint) {
        mutableStateOf(wherePoint ?: RecapPoint(seasons.first(), null))
    }
    val tmdbId by produceState<Int?>(null, meta.id) { value = RecapRepository.tmdbIdFor(meta) }

    val tmdbRecapVideos = remember(meta.trailers) { meta.trailers.filter { it.isRecapVideo() } }
    val searchedVideos by produceState(emptyList<MetaTrailer>(), tmdbId, selected.season) {
        val id = tmdbId ?: return@produceState
        value = RecapRepository.recapVideos(id, selected.season)
    }
    val recapVideos = remember(tmdbRecapVideos, searchedVideos) {
        (tmdbRecapVideos + searchedVideos).distinctBy { it.key }
    }

    var recap by remember(meta.id, selected) { mutableStateOf<SeriesRecap?>(null) }
    var loading by remember(meta.id, selected) { mutableStateOf(false) }
    var message by remember(meta.id, selected) { mutableStateOf<String?>(null) }
    LaunchedEffect(tmdbId, selected) {
        val id = tmdbId ?: return@LaunchedEffect
        recap = RecapRepository.cachedRecap(id, selected.season, selected.episode)
    }
    val scope = rememberCoroutineScope()
    val requestRecap: () -> Unit = {
        val id = tmdbId
        if (id != null && !loading) {
            loading = true
            message = null
            val point = selected
            scope.launch {
                when (val result = RecapRepository.recap(id, point.season, point.episode)) {
                    is RecapResult.Ready -> recap = result.recap
                    RecapResult.NotEnoughInfo -> message = "There aren't enough episode summaries yet to write a recap."
                    RecapResult.SignedOut -> message = "Sign in to your Nuvio account to get recaps."
                    RecapResult.Busy -> message = "That's a lot of recaps today. Try again tomorrow."
                    RecapResult.Failed -> message = "Couldn't write the recap just now. Try again in a minute."
                }
                loading = false
            }
        }
    }

    DetailSection(title = "Recap", modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (recapVideos.isNotEmpty()) {
                DetailTrailersSection(
                    trailers = recapVideos,
                    onTrailerClick = onVideoClick,
                    showHeader = false,
                    horizontalScrollPadding = horizontalScrollPadding,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (wherePoint != null) {
                    FilterChip(
                        selected = selected == wherePoint,
                        onClick = { selected = wherePoint },
                        label = { Text("Up to S${wherePoint.season} E${wherePoint.episode}") },
                    )
                }
                seasons.forEach { season ->
                    val point = RecapPoint(season, null)
                    FilterChip(
                        selected = selected == point,
                        onClick = { selected = point },
                        label = { Text("Season $season") },
                    )
                }
            }

            val current = recap
            when {
                current != null -> RecapText(current)
                loading -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(
                        "Writing your recap…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = requestRecap, enabled = tmdbId != null) {
                        Text(
                            if (selected.episode != null) {
                                "Catch me up to S${selected.season} E${selected.episode}"
                            } else {
                                "Recap season ${selected.season}"
                            },
                        )
                    }
                    message?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecapText(recap: SeriesRecap) {
    var expanded by remember(recap) { mutableStateOf(false) }
    val sections = if (expanded || recap.sections.size <= 2) recap.sections else recap.sections.takeLast(2)
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        modifier = Modifier.fillMaxWidth().animateContentSize(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp).widthIn(max = 820.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            sections.forEach { section ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        section.heading,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        section.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (recap.sections.size > 2) {
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "Show less" else "Show earlier seasons")
                }
            }
            Text(
                "Written by AI from TMDB episode summaries. Nothing after this point is mentioned.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            )
        }
    }
}
