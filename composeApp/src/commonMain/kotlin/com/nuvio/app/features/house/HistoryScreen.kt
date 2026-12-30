package com.nuvio.app.features.house

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import com.nuvio.app.features.watchprogress.WatchProgressRepository

@Composable
internal fun HistoryScreen(
    onBack: () -> Unit,
    onResume: (WatchProgressEntry) -> Unit,
    onOpen: (WatchProgressEntry) -> Unit,
) {
    val progress by remember {
        WatchProgressRepository.ensureLoaded()
        WatchProgressRepository.uiState
    }.collectAsStateWithLifecycle()
    // One card per title, from its latest episode; the unfinished ones first.
    val latest = remember(progress.entries) {
        progress.entries
            .sortedByDescending { it.lastUpdatedEpochMs }
            .distinctBy { it.parentMetaId }
            .sortedBy { it.isCompleted }
    }
    val (movies, series) = remember(latest) {
        latest.partition { it.parentMetaType.equals("movie", ignoreCase = true) }
    }

    NuvioScreen {
        item(key = "header") { NuvioScreenHeader(title = "Histórico", onBack = onBack) }
        if (latest.isEmpty()) {
            item(key = "empty") {
                Text(
                    text = "O que você assistir aparece aqui",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        section("movies", "Filmes", movies, onResume, onOpen)
        section("series", "Séries", series, onResume, onOpen)
    }
}

private fun LazyListScope.section(
    key: String,
    title: String,
    entries: List<WatchProgressEntry>,
    onResume: (WatchProgressEntry) -> Unit,
    onOpen: (WatchProgressEntry) -> Unit,
) {
    if (entries.isEmpty()) return
    item(key = key) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(entries, key = { it.parentMetaId }) { entry ->
                    HistoryCard(entry) { if (entry.isCompleted) onOpen(entry) else onResume(entry) }
                }
            }
        }
    }
}

@Composable
private fun HistoryCard(entry: WatchProgressEntry, onClick: () -> Unit) {
    val watched = when {
        entry.isCompleted -> 1f
        entry.durationMs > 0L -> (entry.lastPositionMs.toFloat() / entry.durationMs).coerceIn(0f, 1f)
        else -> ((entry.progressPercent ?: 0f) / 100f).coerceIn(0f, 1f)
    }
    Column(
        modifier = Modifier.width(220.dp).clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            AsyncImage(
                model = entry.episodeThumbnail ?: entry.background ?: entry.poster,
                contentDescription = entry.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth(watched)
                    .height(4.dp)
                    .background(Color(0xFF19D3A2)),
            )
        }
        Text(
            text = entry.title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onBackground,
        )
        val season = entry.seasonNumber
        val episode = entry.episodeNumber
        val detail = listOfNotNull(
            if (season != null && episode != null) "T$season E$episode" else null,
            if (entry.isCompleted) "Assistido" else null,
        ).joinToString("  ")
        if (detail.isNotEmpty()) {
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 2.dp),
            )
        }
    }
}
