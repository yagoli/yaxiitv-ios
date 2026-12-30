package com.nuvio.app.features.house

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.features.player.EnterImmersivePlayerMode
import com.nuvio.app.features.player.LockPlayerToLandscape
import com.nuvio.app.features.player.PlatformPlayerSurface
import com.nuvio.app.features.player.PlayerResizeMode
import kotlinx.coroutines.delay

private const val INFO_BAR_MS = 5_000L
private const val OPEN_TIMEOUT_MS = 25_000L

private enum class LiveSheet { CATEGORIES, OPTIONS, SOURCES }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiveScreen() {
    val state by remember {
        LiveController.start()
        LiveController.state
    }.collectAsStateWithLifecycle()
    val active = LocalScreenActive.current
    val fullscreen = HouseChrome.fullscreen && active
    var sheet by remember { mutableStateOf<LiveSheet?>(null) }
    var optionsFor by remember { mutableStateOf<LiveChannel?>(null) }
    var stretch by remember { mutableStateOf(false) }
    var infoVisible by remember { mutableStateOf(false) }

    PlatformBackHandler(enabled = fullscreen) { HouseChrome.fullscreen = false }
    DisposableEffect(Unit) { onDispose { HouseChrome.fullscreen = false } }
    LaunchedEffect(active) {
        if (!active) {
            HouseChrome.fullscreen = false
            sheet = null
        }
        while (active) {
            LiveController.refreshIfStale()
            delay(60_000L)
        }
    }
    LaunchedEffect(fullscreen, state.current?.key) { infoVisible = fullscreen }
    LaunchedEffect(infoVisible, state.current?.key) {
        if (infoVisible) {
            delay(INFO_BAR_MS)
            infoVisible = false
        }
    }
    if (fullscreen) {
        LockPlayerToLandscape()
        EnterImmersivePlayerMode(keepScreenAwake = true)
    }

    fun openOptions(channel: LiveChannel?) {
        optionsFor = channel ?: return
        sheet = LiveSheet.OPTIONS
    }

    Column(modifier = Modifier.fillMaxSize().then(if (fullscreen) Modifier.background(Color.Black) else Modifier)) {
        // The same box in both sizes, so going full screen does not open the channel again.
        Box(
            modifier = (if (fullscreen) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                .background(Color.Black),
        ) {
            if (active) LivePlayer(state.source, stretch, Modifier.fillMaxSize())
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(fullscreen, state.status) {
                        detectTapGestures(
                            onLongPress = { openOptions(state.current) },
                            onTap = {
                                when {
                                    state.current == null -> Unit
                                    state.status == LiveStatus.FAILED -> LiveController.retryChannel()
                                    !fullscreen -> HouseChrome.fullscreen = true
                                    else -> infoVisible = !infoVisible
                                }
                            },
                        )
                    }
                    .pointerInput(fullscreen) {
                        if (!fullscreen) return@pointerInput
                        var moved = 0f
                        detectVerticalDragGestures(
                            onDragStart = { moved = 0f },
                            onDragEnd = {
                                if (moved < -80.dp.toPx()) LiveController.zap(1)
                                if (moved > 80.dp.toPx()) LiveController.zap(-1)
                            },
                        ) { _, amount -> moved += amount }
                    },
                contentAlignment = Alignment.Center,
            ) {
                LiveStatusMessage(state)
            }
            if (fullscreen && infoVisible) {
                Row(modifier = Modifier.align(Alignment.TopEnd).padding(20.dp)) {
                    RoundButton(Icons.Rounded.KeyboardArrowUp, "Próximo canal") { LiveController.zap(1) }
                    RoundButton(Icons.Rounded.KeyboardArrowDown, "Canal anterior da lista") { LiveController.zap(-1) }
                    RoundButton(Icons.Rounded.MoreVert, "Opções") { openOptions(state.current) }
                    RoundButton(Icons.Rounded.Close, "Sair da tela cheia") { HouseChrome.fullscreen = false }
                }
                InfoBar(state, Modifier.align(Alignment.BottomCenter))
            }
        }
        if (!fullscreen) {
            NowOn(state) { openOptions(state.current) }
            CategorySwitcher(state.selectedCategory?.name ?: "Lista de canais") { sheet = LiveSheet.CATEGORIES }
            ChannelList(
                state = state,
                onClick = { channel ->
                    if (channel.key == state.current?.key && state.status != LiveStatus.FAILED) {
                        HouseChrome.fullscreen = true
                    } else {
                        LiveController.play(channel)
                    }
                },
                onLongClick = ::openOptions,
                modifier = Modifier.weight(1f),
            )
        }
    }

    val open = sheet ?: return
    NuvioModalBottomSheet(
        onDismissRequest = { sheet = null },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        when (open) {
            LiveSheet.CATEGORIES -> CategoryPicker(state) { key ->
                sheet = null
                LiveController.selectCategory(key)
            }
            LiveSheet.SOURCES -> SourcePicker(state) { index ->
                sheet = null
                LiveController.chooseSource(index)
            }
            LiveSheet.OPTIONS -> optionsFor?.let { channel ->
                Options(
                    channel = channel,
                    state = state,
                    stretch = stretch,
                    onStretch = { stretch = !stretch },
                    onSources = { sheet = LiveSheet.SOURCES },
                    onDismiss = { sheet = null },
                )
            }
        }
    }
}

@Composable
private fun LivePlayer(source: LiveSource?, stretch: Boolean, modifier: Modifier) {
    if (source == null) return
    key(source.token) {
        var playing by remember { mutableStateOf(false) }
        var failed by remember { mutableStateOf(false) }
        val current by rememberUpdatedState(source)
        fun fail() {
            if (failed) return
            failed = true
            LiveController.onSourceFailed(current)
        }
        LaunchedEffect(playing) {
            if (!playing) {
                delay(OPEN_TIMEOUT_MS)
                fail()
            }
        }
        PlatformPlayerSurface(
            sourceUrl = source.url,
            sourceHeaders = source.headers,
            sourceResponseHeaders = source.responseHeaders,
            clearKeys = source.clearKeys,
            streamType = source.streamType,
            modifier = modifier,
            resizeMode = if (stretch) PlayerResizeMode.Fill else PlayerResizeMode.Fit,
            onControllerReady = {},
            onSnapshot = { snapshot ->
                if (snapshot.isEnded || snapshot.endedEarly) fail()
                playing = snapshot.isPlaying && !snapshot.isLoading
                if (playing) LiveController.onPlaying(current)
            },
            onError = { message -> if (message != null) fail() },
        )
    }
}

@Composable
private fun RoundButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    HouseButton(
        onClick = onClick,
        modifier = Modifier.padding(start = 10.dp),
        container = Color(0xB304130F),
        corner = 26.dp,
    ) {
        Icon(icon, label, Modifier.padding(11.dp).size(28.dp), tint = Color.White)
    }
}

@Composable
private fun NowOn(state: LiveUiState, onOptions: () -> Unit) {
    val channel = state.current ?: return
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                channel.name,
                color = HouseColors.text,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            listOfNotNull(channel.program, channel.next?.let { "Depois: $it" }).filter { it.isNotBlank() }.forEach {
                Text(it, color = HouseColors.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        HouseButton(onClick = onOptions, corner = 22.dp) {
            Icon(Icons.Rounded.MoreVert, "Opções do canal", Modifier.padding(10.dp).size(24.dp), tint = HouseColors.text)
        }
    }
}

@Composable
private fun CategorySwitcher(name: String, onOpen: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        @Composable
        fun arrow(text: String, step: Int) = HouseButton(
            onClick = { LiveController.moveCategory(step) },
            container = HouseColors.elevated,
        ) {
            Text(text, Modifier.padding(horizontal = 18.dp, vertical = 9.dp), color = HouseColors.text, fontSize = 18.sp)
        }
        arrow("‹", -1)
        HouseButton(onClick = onOpen, modifier = Modifier.weight(1f), container = HouseColors.elevated) {
            Text(
                text = name,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 11.dp),
                color = HouseColors.text,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        arrow("›", 1)
    }
}

@Composable
private fun ChannelList(
    state: LiveUiState,
    onClick: (LiveChannel) -> Unit,
    onLongClick: (LiveChannel) -> Unit,
    modifier: Modifier,
) {
    val listState = rememberLazyListState()
    val currentIndex = state.channels.indexOfFirst { it.key == state.current?.key }
    LaunchedEffect(state.selectedCategoryKey, state.channels.isNotEmpty()) {
        if (state.channels.isNotEmpty()) listState.scrollToItem((currentIndex - 2).coerceAtLeast(0))
    }
    if (state.channels.isEmpty()) {
        Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            when {
                state.channelsFailed -> HouseButton(
                    onClick = LiveController::retryChannels,
                    container = HouseColors.card,
                ) {
                    Text("Não abriu. Tentar de novo", Modifier.padding(14.dp), color = HouseColors.text, fontSize = 16.sp)
                }
                state.channelsLoading || !state.categoriesLoaded -> HouseMessage("Carregando canais…")
                else -> HouseMessage("Nenhum canal aqui")
            }
        }
        return
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = nuvioSafeBottomPadding(16.dp)),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        itemsIndexed(state.channels, key = { _, channel -> channel.key }) { index, channel ->
            val playing = index == currentIndex
            HouseButton(
                onClick = { onClick(channel) },
                onLongClick = { onLongClick(channel) },
                selected = playing,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(54.dp).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AsyncImage(
                        model = channel.logo,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(width = 46.dp, height = 34.dp),
                    )
                    Text(
                        text = if (playing) "▶" else (index + 1).toString(),
                        modifier = Modifier.width(44.dp),
                        color = if (playing) HouseColors.yellow else HouseColors.muted,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = channel.name,
                            color = HouseColors.text,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!channel.program.isNullOrBlank()) {
                            Text(
                                text = channel.program,
                                color = HouseColors.muted,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (channel.key in state.favorites) Text("★", color = HouseColors.yellow, fontSize = 16.sp)
                }
            }
        }
    }
}

@Composable
private fun CategoryPicker(state: LiveUiState, onCategory: (String) -> Unit) {
    var group by remember { mutableStateOf(state.selectedCategory?.group ?: LiveGroup.MINE) }
    val categories = state.categories.filter { it.group == group }
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 8.dp)) {
            LiveGroup.entries.forEach { option ->
                HouseButton(
                    onClick = { group = option },
                    selected = option == group,
                    container = HouseColors.elevated,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = option.label,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                        color = if (option == group) HouseColors.yellow else HouseColors.text,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                }
            }
        }
        LazyColumn(
            contentPadding = PaddingValues(bottom = nuvioSafeBottomPadding(16.dp)),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            items(categories, key = { it.key }) { category ->
                HouseButton(
                    onClick = { onCategory(category.key) },
                    selected = category.key == state.selectedCategoryKey,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = category.name,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                        color = HouseColors.text,
                        fontSize = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun SourcePicker(state: LiveUiState, onChoose: (Int) -> Unit) {
    Column {
        HouseSectionTitle("Fontes")
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = nuvioSafeBottomPadding(16.dp)),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            itemsIndexed(state.sourceNames) { index, name ->
                val playing = index == state.sourceIndex
                HouseButton(onClick = { onChoose(index) }, selected = playing, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = if (playing) "▶  $name" else name,
                        modifier = Modifier.padding(14.dp),
                        color = HouseColors.text,
                        fontSize = 15.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun Options(
    channel: LiveChannel,
    state: LiveUiState,
    stretch: Boolean,
    onStretch: () -> Unit,
    onSources: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = nuvioSafeBottomPadding(16.dp)),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(channel.name, color = HouseColors.text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        @Composable
        fun option(label: String, closes: Boolean = true, action: () -> Unit) = HouseButton(
            onClick = {
                if (closes) onDismiss()
                action()
            },
            container = HouseColors.card,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(label, Modifier.padding(14.dp), color = HouseColors.text, fontSize = 16.sp)
        }
        if (channel.key == state.current?.key && state.sourceNames.isNotEmpty()) {
            option("Ver fontes", closes = false, action = onSources)
        }
        option(if (channel.key in state.favorites) "Tirar dos favoritos" else "Favoritar") {
            LiveController.toggleFavorite(channel)
        }
        option("Canal anterior") { LiveController.playPrevious() }
        option(if (state.sorted) "Ordem original" else "Ordenar de A a Z") { LiveController.toggleSort() }
        option(if (stretch) "Imagem normal" else "Imagem esticada", action = onStretch)
        option(if (LiveController.isHidden(channel)) "Mostrar canal" else "Ocultar canal") {
            LiveController.toggleHidden(channel)
        }
    }
}

@Composable
private fun InfoBar(state: LiveUiState, modifier: Modifier) {
    val channel = state.current ?: return
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xE604130F))
            .padding(horizontal = 32.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = channel.logo,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(width = 80.dp, height = 50.dp),
        )
        Column(modifier = Modifier.weight(1f).padding(horizontal = 18.dp)) {
            Text(
                text = listOfNotNull(state.numberOf(channel)?.toString(), channel.name).joinToString("   "),
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            listOfNotNull(channel.program, channel.next?.let { "Depois: $it" }).filter { it.isNotBlank() }.forEach {
                Text(it, color = Color(0xFFD0D0D6), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        HouseClock()
    }
}

@Composable
private fun LiveStatusMessage(state: LiveUiState) {
    val message = when (state.status) {
        LiveStatus.SEARCHING -> "Abrindo ${state.current?.name.orEmpty()}…"
        LiveStatus.FAILED -> "Este canal não abriu. Escolha outro ou toque para tentar de novo"
        LiveStatus.IDLE -> if (state.categoriesLoaded) "Escolha um canal" else ""
        LiveStatus.PLAYING -> return
    }
    Text(
        text = message,
        modifier = Modifier.padding(24.dp),
        color = HouseColors.muted,
        fontSize = 15.sp,
        textAlign = TextAlign.Center,
    )
}
