package com.nuvio.app.features.house

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.hasPendingEnabledManifests
import com.nuvio.app.features.watched.WatchedClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class GamesUiState(
    val sport: Sport = Sport.SOCCER,
    val games: List<Game> = emptyList(),
    val loading: Boolean = true,
    val failed: Boolean = false,
    val channels: List<LiveChannel> = emptyList(),
)

internal object GamesController {
    private const val MAX_LISTS = 25
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _state = MutableStateFlow(GamesUiState())
    val state: StateFlow<GamesUiState> = _state.asStateFlow()
    private val cache = mutableMapOf<Sport, List<Game>>()
    private var job: Job? = null
    private var started = false

    fun start() {
        if (started) return
        started = true
        select(Sport.SOCCER)
        AddonRepository.initialize()
        scope.launch { loadChannels() }
    }

    fun select(sport: Sport) {
        val known = cache[sport]
        _state.update { it.copy(sport = sport, games = known.orEmpty(), loading = known == null, failed = false) }
        refresh()
    }

    fun refresh() {
        val sport = _state.value.sport
        job?.cancel()
        job = scope.launch {
            val fresh = GamesRepository.load(sport)
            if (fresh != null) cache[sport] = fresh
            _state.update {
                it.copy(games = cache[sport].orEmpty(), loading = false, failed = fresh == null && cache[sport] == null)
            }
        }
    }

    private suspend fun loadChannels() {
        val addons = AddonRepository.uiState.first { state ->
            state.addons.any { it.isActive } && !state.addons.hasPendingEnabledManifests()
        }.addons.filter { it.isActive }
        val categories = AddonChannels.categories(addons)
        // A whole list already has every channel, so its genres are only needed when there is none.
        val whole = categories.filter { it.genre == null }
        val listed = whole.map { it.addon?.manifestUrl to it.catalog?.id }.toSet()
        val wanted = whole + categories.filter {
            it.genre != null && (it.addon?.manifestUrl to it.catalog?.id) !in listed
        }
        wanted.take(MAX_LISTS).forEach { category ->
            val read = withContext(Dispatchers.Default) { AddonChannels.load(category) }.orEmpty()
            _state.update { it.copy(channels = (it.channels + read).distinctBy(LiveChannel::key)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GamesScreen(onChannel: (LiveChannel) -> Unit) {
    val state by remember {
        GamesController.start()
        GamesController.state
    }.collectAsStateWithLifecycle()
    var opened by remember { mutableStateOf<Game?>(null) }
    val live = state.games.any { it.state == GameState.LIVE }
    val active = LocalScreenActive.current

    LaunchedEffect(live, active) {
        while (active) {
            delay(if (live) 60_000L else 10 * 60_000L)
            GamesController.refresh()
        }
    }
    Column(modifier = Modifier.fillMaxSize()) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(Sport.entries, key = { it.name }) { sport ->
                HouseButton(
                    onClick = { GamesController.select(sport) },
                    selected = sport == state.sport,
                    container = HouseColors.elevated,
                    corner = 18.dp,
                ) {
                    Text(
                        text = sport.label,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        color = if (sport == state.sport) HouseColors.yellow else HouseColors.text,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
        if (state.games.isEmpty()) {
            HouseMessage(
                when {
                    state.loading -> "Carregando jogos…"
                    state.failed -> "Não deu para buscar os jogos agora"
                    else -> "Nada marcado para os próximos dias"
                }
            )
        } else {
            GameList(state.games) { opened = it }
        }
    }
    opened?.let { game ->
        NuvioModalBottomSheet(
            onDismissRequest = { opened = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            GameDetails(
                game = game,
                channels = remember(game, state.channels) {
                    val onAir = game.onAir.map { it.channelKey }
                    state.channels.filter { ChannelNames.key(it.name) in onAir }
                        .sortedBy { onAir.indexOf(ChannelNames.key(it.name)) }
                },
                onChannel = {
                    opened = null
                    onChannel(it)
                },
            )
        }
    }
}

@Composable
private fun GameList(games: List<Game>, onOpen: (Game) -> Unit) {
    val days = remember(games) { games.groupBy { HouseTime.localDay(it.start) }.toList() }
    val today = HouseTime.localDay(WatchedClock.nowEpochMs())
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = nuvioSafeBottomPadding(24.dp)),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        days.forEach { (day, dayGames) ->
            item(key = "day:$day") {
                Text(
                    text = HouseTime.dayLabel(day, today),
                    modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
                    color = HouseColors.text,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            items(dayGames, key = { it.id }) { game -> GameRow(game) { onOpen(game) } }
        }
    }
}

@Composable
private fun GameRow(game: Game, onClick: () -> Unit) {
    HouseButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        container = HouseColors.elevated,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.width(66.dp)) {
                Text(HouseTime.hour(game.start), color = HouseColors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                when (game.state) {
                    GameState.LIVE ->
                        Text("AO VIVO", color = Color(0xFFFF6B5E), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    GameState.FINISHED -> Text("Encerrado", color = HouseColors.muted, fontSize = 11.sp)
                    GameState.UPCOMING -> Unit
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(game.league, color = HouseColors.jade, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val home = game.home
                val away = game.away
                if (home == null || away == null) {
                    Text(
                        game.title,
                        color = HouseColors.text,
                        fontSize = 15.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    TeamLine(home, game.state)
                    TeamLine(away, game.state)
                }
                Text(
                    text = when {
                        game.onAir.isNotEmpty() -> game.onAir.joinToString(", ") { it.channelName }
                        game.scheduleKnown -> "Fora dos canais de TV"
                        else -> "Canal ainda não saiu"
                    },
                    color = if (game.onAir.isNotEmpty()) HouseColors.yellow else HouseColors.muted,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun TeamLine(team: Team, state: GameState) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AsyncImage(team.logo, null, Modifier.size(22.dp), contentScale = ContentScale.Fit)
        Text(
            text = team.name,
            modifier = Modifier.weight(1f),
            color = HouseColors.text,
            fontSize = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (state != GameState.UPCOMING) {
            Text(team.score ?: "0", color = HouseColors.yellow, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun GameDetails(game: Game, channels: List<LiveChannel>, onChannel: (LiveChannel) -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = nuvioSafeBottomPadding(20.dp)),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Text(game.league, color = HouseColors.jade, fontSize = 14.sp)
            Text(
                text = listOfNotNull(game.home?.name, game.away?.name).takeIf { it.size == 2 }
                    ?.joinToString(" x ") ?: game.title,
                color = HouseColors.text,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = when {
                    game.onAir.isNotEmpty() -> "Na programação de: " + game.onAir.joinToString(", ") { it.channelName }
                    !game.scheduleKnown -> "A programação dos canais para esse dia ainda não saiu"
                    else -> "Não está na programação de nenhum canal de TV"
                },
                modifier = Modifier.padding(top = 6.dp),
                color = HouseColors.text,
                fontSize = 15.sp,
            )
            if (game.onAir.isEmpty() && game.broadcasters.isNotEmpty()) {
                Text(
                    text = "Este campeonato costuma ficar em: " + game.broadcasters.joinToString(", "),
                    modifier = Modifier.padding(top = 6.dp),
                    color = HouseColors.muted,
                    fontSize = 14.sp,
                )
            }
            if (game.onAir.isNotEmpty() && channels.isEmpty()) {
                Text(
                    text = "Esse canal não está na sua lista",
                    modifier = Modifier.padding(top = 6.dp),
                    color = HouseColors.muted,
                    fontSize = 14.sp,
                )
            }
        }
        items(channels, key = { it.key }) { channel ->
            HouseButton(
                onClick = { onChannel(channel) },
                modifier = Modifier.fillMaxWidth(),
                container = HouseColors.card,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AsyncImage(
                        channel.logo,
                        null,
                        Modifier.size(width = 46.dp, height = 30.dp),
                        contentScale = ContentScale.Fit,
                    )
                    Text(
                        text = channel.name,
                        modifier = Modifier.padding(start = 12.dp),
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
