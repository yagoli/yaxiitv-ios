package com.nuvio.app.features.house

import com.nuvio.app.features.addons.AddonCatalog
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.addons.hasPendingEnabledManifests
import com.nuvio.app.features.catalog.supportsPagination
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.watched.WatchedClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal enum class VodKind { MOVIES, SERIES, KIDS, ANIME }

internal data class VodRow(val key: String, val title: String, val items: List<MetaPreview>, val nextSkip: Int?)

internal data class VodUiState(
    val rows: List<VodRow> = emptyList(),
    val highlights: List<MetaPreview> = emptyList(),
    val loading: Boolean = true,
)

internal data class VodRequest(
    val key: String,
    val title: String,
    val addon: ManagedAddon,
    val catalog: AddonCatalog,
    val genre: String? = null,
)

/** Which lists of the add-ons each tab shows, and in which order. */
internal object VodLists {
    private const val MAX_ROWS = 14
    private const val HIGHLIGHT_ROWS = 4
    private const val MIN_ROW_FOR_HIGHLIGHTS = 8
    const val MOSAIC_SIZE = 7
    private val SINGLE_SHOW = Regex("one\\s?pace|onepace", RegexOption.IGNORE_CASE)
    private val ANIME = Regex("anime|one\\s?pace|onepace|kitsu|crunchyroll|myanimelist|anilist", RegexOption.IGNORE_CASE)
    private val TRENDING = Regex("trending|popular|top|em alta|mais vist|destaque")
    private val NEW = Regex("new|lan[cç]amento|recent|novo|latest|estreia")
    private val KITSU_TITLES = mapOf(
        "kitsu-anime-trending" to "Em alta",
        "kitsu-anime-airing" to "Lançando agora",
        "kitsu-anime-popular" to "Mais populares",
        "kitsu-anime-rating" to "Mais bem avaliados",
    )
    private val KIDS_GENRES = mapOf(
        "animation" to "Animação", "animação" to "Animação", "family" to "Família", "família" to "Família",
        "kids" to "Infantil", "children" to "Infantil", "infantil" to "Infantil",
    )

    fun of(addons: List<ManagedAddon>, kind: VodKind): List<VodRequest> {
        val types = when (kind) {
            VodKind.MOVIES -> setOf("movie")
            VodKind.SERIES -> setOf("series")
            VodKind.KIDS -> setOf("movie", "series")
            VodKind.ANIME -> setOf("movie", "series", "anime")
        }
        return addons.flatMap { addon ->
            addon.manifest?.catalogs.orEmpty().filter { it.type.lowercase() in types }.flatMap { catalog ->
                when {
                    kind == VodKind.ANIME -> animeRequests(addon, catalog)
                    isAnime(addon, catalog) -> emptyList()
                    kind == VodKind.KIDS -> kidsRequests(addon, catalog)
                    catalog.opensAlone() -> listOf(
                        VodRequest(keyOf(addon, catalog), catalog.name.ifBlank { addon.displayTitle }, addon, catalog)
                    )
                    else -> emptyList()
                }
            }
        }.distinctBy { it.key }.sortedBy(::rank).take(MAX_ROWS)
    }

    private fun keyOf(addon: ManagedAddon, catalog: AddonCatalog) = "${addon.manifestUrl}|${catalog.type}|${catalog.id}"

    private fun isAnime(addon: ManagedAddon, catalog: AddonCatalog): Boolean =
        catalog.type.equals("anime", ignoreCase = true) || ANIME.containsMatchIn(
            "${addon.manifest?.id} ${addon.manifest?.name} ${catalog.id} ${catalog.name}"
        )

    private fun animeRequests(addon: ManagedAddon, catalog: AddonCatalog): List<VodRequest> {
        if (isAnime(addon, catalog)) {
            if (!catalog.opensAlone()) return emptyList()
            val title = KITSU_TITLES[catalog.id] ?: catalog.name.ifBlank { addon.displayTitle }
            return listOf(VodRequest(keyOf(addon, catalog), title, addon, catalog))
        }
        val option = catalog.genreExtra()?.options.orEmpty()
            .firstOrNull { it.trim().equals("anime", ignoreCase = true) } ?: return emptyList()
        return listOf(VodRequest("${keyOf(addon, catalog)}|$option", "Anime: ${catalog.name}", addon, catalog, option))
    }

    private fun kidsRequests(addon: ManagedAddon, catalog: AddonCatalog): List<VodRequest> {
        val kindName = if (catalog.type.equals("series", ignoreCase = true)) "Séries" else "Filmes"
        return catalog.genreExtra()?.options.orEmpty().mapNotNull { option ->
            val label = KIDS_GENRES[option.trim().lowercase()] ?: return@mapNotNull null
            val title = "$label: $kindName (${catalog.name})"
            VodRequest("${keyOf(addon, catalog)}|$option", title, addon, catalog, option)
        }
    }

    /** General lists first, so one add-on about a single show never takes the highlights. */
    private fun rank(request: VodRequest): Int {
        val name = "${request.catalog.id} ${request.catalog.name}".lowercase()
        return when {
            request.catalog.id.startsWith("kitsu-anime-trending") -> 0
            TRENDING.containsMatchIn(name) -> 1
            NEW.containsMatchIn(name) -> 2
            SINGLE_SHOW.containsMatchIn("${request.addon.manifest?.id} ${request.addon.manifest?.name} $name") -> 9
            else -> 5
        }
    }

    /** One title from each list in turn, so the highlights are varied. */
    fun highlightsOf(rows: List<VodRow>): List<MetaPreview> {
        val sources = rows.filter { it.items.size >= MIN_ROW_FOR_HIGHLIGHTS }.take(HIGHLIGHT_ROWS)
            .ifEmpty { rows.take(HIGHLIGHT_ROWS) }
        val longest = sources.maxOfOrNull { it.items.size } ?: 0
        return (0 until longest).asSequence()
            .flatMap { index -> sources.asSequence().mapNotNull { it.items.getOrNull(index) } }
            .filter { !it.poster.isNullOrBlank() }
            .distinctBy { it.stableKey() }
            .take(MOSAIC_SIZE)
            .toList()
    }
}

internal class VodController private constructor(private val kind: VodKind) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _state = MutableStateFlow(VodUiState())
    val state: StateFlow<VodUiState> = _state.asStateFlow()

    private var requests: List<VodRequest> = emptyList()
    private var loadJob: Job? = null
    private var loadedAt = 0L
    private val pagesLoading = mutableSetOf<String>()

    init {
        AddonRepository.initialize()
        scope.launch {
            AddonRepository.uiState
                .map { state ->
                    VodLists.of(state.addons.filter { it.isActive }, kind) to !state.addons.hasPendingEnabledManifests()
                }
                .distinctUntilChanged()
                .collect { (next, loaded) ->
                    if (next.isNotEmpty() && next.map { it.key } == requests.map { it.key }) return@collect
                    requests = next
                    loadedAt = 0L
                    loadJob?.cancel()
                    if (next.isEmpty()) {
                        _state.value = VodUiState(loading = !loaded)
                    } else {
                        loadJob = scope.launch { loadRows(next, fresh = false) }
                    }
                }
        }
    }

    /** Called while the tab is on screen: reads everything again when it is old. */
    fun refreshIfStale() {
        if (loadedAt == 0L || loadJob?.isActive == true) return
        if (WatchedClock.nowEpochMs() - loadedAt < MAX_AGE_MS) return
        loadJob = scope.launch { loadRows(requests, fresh = true) }
    }

    private suspend fun loadRows(targets: List<VodRequest>, fresh: Boolean) {
        val loaded = mutableMapOf<String, VodRow>()
        // On a refresh the old rows stay on screen until everything new has arrived.
        val refreshing = _state.value.rows.isNotEmpty() && fresh
        if (!refreshing) _state.value = VodUiState(loading = true)
        val gate = Semaphore(PARALLEL_REQUESTS)
        coroutineScope {
            targets.forEach { request ->
                launch {
                    val page = gate.withPermit { readCatalog(request.addon, request.catalog, request.genre, null, fresh) }
                    if (page == null || page.items.isEmpty()) return@launch
                    loaded[request.key] = VodRow(
                        key = request.key,
                        title = request.title,
                        items = mergeItems(emptyList(), page.items),
                        nextSkip = page.nextSkip.takeIf { request.catalog.supportsPagination() },
                    )
                    if (!refreshing) _state.update { it.copy(rows = targets.mapNotNull { one -> loaded[one.key] }) }
                }
            }
        }
        val rows = targets.mapNotNull { loaded[it.key] }
        _state.update {
            if (rows.isEmpty()) it.copy(loading = false) else VodUiState(rows, VodLists.highlightsOf(rows), loading = false)
        }
        if (rows.isNotEmpty()) loadedAt = WatchedClock.nowEpochMs()
    }

    fun loadMore(rowKey: String) {
        val request = requests.firstOrNull { it.key == rowKey } ?: return
        val skip = _state.value.rows.firstOrNull { it.key == rowKey }?.nextSkip ?: return
        if (!pagesLoading.add(rowKey)) return
        scope.launch {
            val page = readCatalog(request.addon, request.catalog, request.genre, skip)
            _state.update { state ->
                state.copy(
                    rows = state.rows.map { row ->
                        if (row.key != rowKey) return@map row
                        val items = mergeItems(row.items, page?.items.orEmpty())
                        row.copy(items = items, nextSkip = page?.nextSkip?.takeIf { items.size > row.items.size })
                    }
                )
            }
            pagesLoading.remove(rowKey)
        }
    }

    companion object {
        private const val PARALLEL_REQUESTS = 3
        private const val MAX_AGE_MS = 15L * 60 * 1000
        private val open = mutableMapOf<VodKind, VodController>()

        fun of(kind: VodKind): VodController = open.getOrPut(kind) { VodController(kind) }
    }
}
