package com.nuvio.app.features.house

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import kotlinx.coroutines.launch

private const val MAX_ITEMS = 40

@Composable
internal fun HistoryScreen(
    onResume: (WatchProgressEntry) -> Unit,
    onOpen: (WatchProgressEntry) -> Unit,
    onChannel: (LiveChannel) -> Unit,
) {
    val progress by remember {
        WatchProgressRepository.ensureLoaded()
        WatchProgressRepository.uiState
    }.collectAsStateWithLifecycle()
    val active = LocalScreenActive.current
    val channels = remember(active) { LiveStore.recent }
    // One card per title, from its latest episode; the unfinished ones first.
    val (movies, series) = remember(progress.entries) {
        progress.entries
            .sortedByDescending { it.lastUpdatedEpochMs }
            .distinctBy { it.parentMetaId }
            .sortedBy { it.isCompleted }
            .partition { it.parentMetaType.equals("movie", ignoreCase = true) }
            .let { (first, second) -> first.take(MAX_ITEMS) to second.take(MAX_ITEMS) }
    }
    var tags by remember { mutableStateOf(emptyMap<String, EpisodeTag>()) }
    LaunchedEffect(series, active) {
        if (!active) return@LaunchedEffect
        series.forEach { entry ->
            launch {
                val tag = EpisodeNewsRepository.tagFor(entry)
                tags = if (tag == null) tags - entry.parentMetaId else tags + (entry.parentMetaId to tag)
            }
        }
    }
    if (movies.isEmpty() && series.isEmpty() && channels.isEmpty()) {
        HouseMessage("O que você assistir aparece aqui")
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 8.dp, bottom = nuvioSafeBottomPadding(24.dp)),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        titles("movies", "Filmes", movies, emptyMap(), onResume, onOpen)
        titles("series", "Séries", series, tags, onResume, onOpen)
        if (channels.isNotEmpty()) {
            item(key = "channels") {
                HistoryRow("Canais") {
                    items(channels, key = { it.key }) { channel ->
                        HouseButton(
                            onClick = { onChannel(channel) },
                            modifier = Modifier.size(width = 132.dp, height = 90.dp),
                            container = HouseColors.card,
                        ) {
                            AsyncImage(
                                model = channel.logo,
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.align(Alignment.TopCenter).padding(top = 10.dp).size(80.dp, 40.dp),
                            )
                            Text(
                                text = channel.name,
                                modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp),
                                color = HouseColors.text,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.titles(
    key: String,
    title: String,
    entries: List<WatchProgressEntry>,
    tags: Map<String, EpisodeTag>,
    onResume: (WatchProgressEntry) -> Unit,
    onOpen: (WatchProgressEntry) -> Unit,
) {
    if (entries.isEmpty()) return
    item(key = key) {
        HistoryRow(title) {
            items(entries, key = { it.parentMetaId }) { entry ->
                HistoryCard(entry, tags[entry.parentMetaId]) {
                    if (entry.isCompleted) onOpen(entry) else onResume(entry)
                }
            }
        }
    }
}

@Composable
private fun HistoryRow(title: String, content: LazyListScope.() -> Unit) {
    Column {
        HouseSectionTitle(title)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
private fun HistoryCard(entry: WatchProgressEntry, tag: EpisodeTag?, onClick: () -> Unit) {
    val watched = when {
        entry.durationMs > 0L -> entry.lastPositionMs.toFloat() / entry.durationMs
        else -> (entry.progressPercent ?: 0f) / 100f
    }.coerceIn(0f, 1f)
    Column(modifier = Modifier.width(210.dp)) {
        HouseButton(
            onClick = onClick,
            modifier = Modifier.size(width = 210.dp, height = 118.dp),
            container = HouseColors.card,
        ) {
            AsyncImage(
                model = entry.background ?: entry.episodeThumbnail ?: entry.poster,
                contentDescription = entry.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (tag != null) {
                Text(
                    text = tag.text,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .background(
                            if (tag.isNew) HouseColors.yellow else Color(0xD904130F),
                            RoundedCornerShape(6.dp),
                        )
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    color = if (tag.isNew) HouseColors.ink else HouseColors.jade,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            if (entry.isCompleted) {
                Text(
                    text = "✓ Assistido",
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .background(Color(0xD904130F), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                    color = HouseColors.jade,
                    fontSize = 12.sp,
                )
            } else {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(Color(0x99000000)),
                ) {
                    Box(Modifier.fillMaxWidth(watched).height(4.dp).background(HouseColors.jade))
                }
            }
        }
        Text(
            text = entry.title,
            modifier = Modifier.padding(top = 6.dp),
            color = HouseColors.text,
            fontSize = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val season = entry.seasonNumber
        val episode = entry.episodeNumber
        if (season != null && episode != null) {
            Text(text = "T$season E$episode", color = HouseColors.muted, fontSize = 12.sp)
        }
    }
}
