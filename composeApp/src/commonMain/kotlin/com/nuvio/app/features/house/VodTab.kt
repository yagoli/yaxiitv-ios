package com.nuvio.app.features.house

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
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
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import kotlinx.coroutines.delay

@Composable
internal fun VodTabScreen(
    kind: VodKind,
    onOpen: (MetaPreview) -> Unit,
    onHold: ((MetaPreview) -> Unit)?,
) {
    val controller = remember(kind) { VodController.of(kind) }
    val state by controller.state.collectAsStateWithLifecycle()
    val active = LocalScreenActive.current
    LaunchedEffect(controller, active) {
        while (active) {
            controller.refreshIfStale()
            delay(60_000L)
        }
    }
    if (state.rows.isEmpty()) {
        HouseMessage(if (state.loading) "Carregando…" else "Nenhum conteúdo disponível no momento")
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 6.dp, bottom = nuvioSafeBottomPadding(24.dp)),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        if (state.highlights.size >= VodLists.MOSAIC_SIZE) {
            item(key = "mosaic") { Mosaic(state.highlights, onOpen, onHold) }
        }
        items(state.rows, key = { it.key }) { row ->
            Column {
                HouseSectionTitle(row.title)
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(row.items, key = { _, item -> item.stableKey() }) { index, item ->
                        if (index == row.items.lastIndex) {
                            LaunchedEffect(row.key, row.items.size) { controller.loadMore(row.key) }
                        }
                        Column(modifier = Modifier.width(112.dp)) {
                            Tile(item, item.poster, null, onOpen, onHold, Modifier.size(width = 112.dp, height = 166.dp))
                            Text(
                                text = item.name,
                                modifier = Modifier.padding(top = 6.dp),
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

/** One wide highlight with four small posters under it, and two tall posters beside or below them. */
@Composable
private fun Mosaic(items: List<MetaPreview>, onOpen: (MetaPreview) -> Unit, onHold: ((MetaPreview) -> Unit)?) {
    val gap = Arrangement.spacedBy(6.dp)
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).widthIn(max = 720.dp),
        verticalArrangement = gap,
    ) {
        Tile(
            item = items[0],
            image = items[0].banner ?: items[0].poster,
            title = items[0].name,
            onOpen = onOpen,
            onHold = onHold,
            modifier = Modifier.fillMaxWidth().height(200.dp),
        )
        Row(modifier = Modifier.fillMaxWidth().height(126.dp), horizontalArrangement = gap) {
            for (index in 1..4) {
                Tile(items[index], items[index].poster, null, onOpen, onHold, Modifier.weight(1f).fillMaxHeight())
            }
        }
        Row(modifier = Modifier.fillMaxWidth().height(250.dp), horizontalArrangement = gap) {
            for (index in 5..6) {
                Tile(items[index], items[index].poster, null, onOpen, onHold, Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

@Composable
private fun Tile(
    item: MetaPreview,
    image: String?,
    title: String?,
    onOpen: (MetaPreview) -> Unit,
    onHold: ((MetaPreview) -> Unit)?,
    modifier: Modifier,
) {
    HouseButton(
        onClick = { onOpen(item) },
        onLongClick = onHold?.let { hold -> { hold(item) } },
        modifier = modifier,
        container = HouseColors.card,
    ) {
        AsyncImage(
            model = image,
            contentDescription = item.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        if (title != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                    .padding(start = 12.dp, end = 64.dp, top = 28.dp, bottom = 10.dp),
            ) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (isInTheaters(item)) NowPlayingLabel(Modifier.align(Alignment.TopStart))
        RatingLabel(item.imdbRating, Modifier.align(Alignment.BottomEnd))
    }
}
