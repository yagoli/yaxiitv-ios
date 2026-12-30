package com.nuvio.app.features.house

import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.addons.buildAddonResourceUrl
import com.nuvio.app.features.addons.fetchAddonResponseText
import com.nuvio.app.features.addons.hasPendingEnabledManifests
import com.nuvio.app.features.addons.supportsResource
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.player.sanitizePlaybackHeaders
import com.nuvio.app.features.player.sanitizePlaybackResponseHeaders
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamParser
import com.nuvio.app.features.streams.YouTubeStreamResolver
import com.nuvio.app.features.watched.WatchedClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal object LiveController {
    private const val FAVORITES = "house:favorites"
    private const val HIDDEN = "house:hidden"
    private const val CHANNELS_MAX_AGE_MS = 5L * 60 * 1000
    private const val MAX_RECENT = 20
    private const val STREAM_TIMEOUT_MS = 25_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _state = MutableStateFlow(LiveUiState())
    val state: StateFlow<LiveUiState> = _state.asStateFlow()

    private val loadedChannels = mutableMapOf<String, List<LiveChannel>>()
    private val loadedAt = mutableMapOf<String, Long>()
    private var started = false
    private var worldLoaded = false
    private var publicCategories: List<LiveCategory> = emptyList()
    private var addons: List<ManagedAddon> = emptyList()
    private var channelsJob: Job? = null
    private var playJob: Job? = null
    private var guideJob: Job? = null
    private var streams: List<StreamItem> = emptyList()
    private var streamIndex = 0
    private var token = 0L

    fun start() {
        if (started) return
        started = true
        _state.update { it.copy(favorites = LiveStore.favorites.map { c -> c.key }.toSet(), sorted = LiveStore.sorted) }
        scope.launch {
            publicCategories = PublicChannels.cameraCategories()
            onAddonsChanged(addons, _state.value.categoriesLoaded)
            publicCategories = PublicChannels.worldCategories() + publicCategories
            worldLoaded = true
            onAddonsChanged(addons, _state.value.categoriesLoaded)
        }
        AddonRepository.initialize()
        scope.launch {
            AddonRepository.uiState
                .map { state -> state.addons.filter { it.isActive } to !state.addons.hasPendingEnabledManifests() }
                .distinctUntilChanged()
                .collect { (active, loaded) -> onAddonsChanged(active, loaded) }
        }
    }

    private fun onAddonsChanged(installed: List<ManagedAddon>, loaded: Boolean) {
        addons = installed
        val categories = buildCategories(installed)
        val selected = _state.value.selectedCategoryKey?.takeIf { key -> categories.any { it.key == key } }
        _state.update { it.copy(categories = categories, categoriesLoaded = loaded || it.categoriesLoaded) }
        if (selected != null) return
        val saved = LiveStore.categoryKey?.takeIf { key -> categories.any { it.key == key } }
        // The last country chosen only shows up once that list has been downloaded.
        if (saved == null && !worldLoaded && LiveStore.categoryKey?.startsWith("world:") == true) return
        val initial = saved
            ?: categories.firstOrNull { it.catalog != null }?.key
            ?: categories.firstOrNull { it.external != null }?.key?.takeIf { loaded }
            ?: return
        selectCategory(initial)
        if (_state.value.current == null) LiveStore.recent.firstOrNull()?.let(::play)
    }

    private fun buildCategories(installed: List<ManagedAddon>): List<LiveCategory> = buildList {
        add(LiveCategory(FAVORITES, "Favoritos"))
        addAll(AddonChannels.categories(installed))
        if (LiveStore.hidden.isNotEmpty()) add(LiveCategory(HIDDEN, "Ocultos"))
        addAll(publicCategories)
    }

    fun selectCategory(key: String) {
        val category = _state.value.categories.firstOrNull { it.key == key } ?: return
        LiveStore.categoryKey = key
        channelsJob?.cancel()
        _state.update { it.copy(selectedCategoryKey = key, channelsFailed = false, channelsLoading = false) }
        if (!category.isRemote || loadedChannels.containsKey(key)) {
            publishChannels()
            return
        }
        _state.update { it.copy(channels = emptyList(), channelsLoading = true) }
        channelsJob = scope.launch {
            val channels = read(category) { page ->
                scope.launch {
                    loadedChannels[category.key] = page
                    publishChannels()
                }
            }
            if (channels != null) {
                loadedChannels[category.key] = channels
                loadedAt[category.key] = WatchedClock.nowEpochMs()
                publishChannels()
            }
            _state.update { it.copy(channelsLoading = false, channelsFailed = channels == null) }
        }
    }

    fun moveCategory(step: Int) {
        val state = _state.value
        if (state.categories.isEmpty()) return
        val index = state.categories.indexOfFirst { it.key == state.selectedCategoryKey }
        selectCategory(state.categories[(index + step).mod(state.categories.size)].key)
    }

    fun retryChannels() {
        _state.value.selectedCategoryKey?.let(::selectCategory)
    }

    private suspend fun read(category: LiveCategory, onPage: (List<LiveChannel>) -> Unit = {}): List<LiveChannel>? =
        withContext(Dispatchers.Default) {
            if (category.external != null) PublicChannels.load(category.external) else AddonChannels.load(category, onPage)
        }

    /** Reads the open list again when it is old, without emptying it on screen. */
    fun refreshIfStale() {
        updateGuide()
        val category = _state.value.selectedCategory ?: return
        val readAt = loadedAt[category.key] ?: return
        if (!category.isRemote || channelsJob?.isActive == true) return
        if (WatchedClock.nowEpochMs() - readAt < CHANNELS_MAX_AGE_MS) return
        channelsJob = scope.launch {
            val channels = read(category) ?: return@launch
            loadedChannels[category.key] = channels
            loadedAt[category.key] = WatchedClock.nowEpochMs()
            publishChannels()
        }
    }

    private fun publishChannels() {
        val key = _state.value.selectedCategoryKey ?: return
        val hidden = LiveStore.hidden.map { it.key }.toSet()
        val list = when (key) {
            FAVORITES -> LiveStore.favorites
            HIDDEN -> LiveStore.hidden
            else -> loadedChannels[key].orEmpty().filterNot { it.key in hidden }
        }
        _state.update { current ->
            current.copy(
                channels = if (current.sorted) list.sortedBy { it.name.lowercase() } else list,
                favorites = LiveStore.favorites.map { it.key }.toSet(),
            )
        }
        updateGuide()
    }

    /** Writes what is on now, and what comes next, on the channels being shown. */
    private fun updateGuide() {
        guideJob?.cancel()
        guideJob = scope.launch {
            val guide = Epg.load()
            if (guide.until == 0L) return@launch
            val before = _state.value
            val (channels, current) = withContext(Dispatchers.Default) {
                val now = WatchedClock.nowEpochMs()
                before.channels.map { withGuide(it, guide, now) } to before.current?.let { withGuide(it, guide, now) }
            }
            _state.update { state ->
                state.copy(
                    channels = if (state.channels === before.channels) channels else state.channels,
                    current = if (state.current?.key == current?.key) current else state.current,
                )
            }
        }
    }

    private fun withGuide(channel: LiveChannel, guide: Guide, now: Long): LiveChannel {
        if (channel.directUrl != null || channel.youTubeId != null) return channel
        val (current, next) = guide.nowAndNext(ChannelNames.key(channel.name), now)
        if (current == null && next == null) return channel
        return channel.copy(
            program = current?.title ?: channel.program,
            next = next?.let { "${HouseTime.hour(it.start)}  ${it.title}" },
        )
    }

    fun toggleSort() {
        LiveStore.sorted = !LiveStore.sorted
        _state.update { it.copy(sorted = LiveStore.sorted) }
        publishChannels()
    }

    private fun List<LiveChannel>.toggled(channel: LiveChannel): List<LiveChannel> =
        if (any { it.key == channel.key }) filterNot { it.key == channel.key } else this + channel

    fun toggleFavorite(channel: LiveChannel) {
        LiveStore.favorites = LiveStore.favorites.toggled(channel)
        publishChannels()
    }

    fun isHidden(channel: LiveChannel): Boolean = LiveStore.hidden.any { it.key == channel.key }

    fun toggleHidden(channel: LiveChannel) {
        LiveStore.hidden = LiveStore.hidden.toggled(channel)
        val categories = buildCategories(addons)
        _state.update { it.copy(categories = categories) }
        if (categories.none { it.key == _state.value.selectedCategoryKey }) {
            categories.firstOrNull { it.catalog != null }?.let { selectCategory(it.key) }
        } else {
            publishChannels()
        }
    }

    fun zap(step: Int) {
        val state = _state.value
        if (state.channels.isEmpty()) return
        val index = state.channels.indexOfFirst { it.key == state.current?.key }
        play(state.channels[if (index < 0) 0 else (index + step).mod(state.channels.size)])
    }

    fun playPrevious() {
        LiveStore.recent.firstOrNull { it.key != _state.value.current?.key }?.let(::play)
    }

    fun play(channel: LiveChannel) {
        playJob?.cancel()
        streams = emptyList()
        streamIndex = 0
        LiveStore.recent = (listOf(channel) + LiveStore.recent.filterNot { it.key == channel.key }).take(MAX_RECENT)
        _state.update {
            it.copy(current = channel, source = null, status = LiveStatus.SEARCHING, sourceNames = emptyList())
        }
        updateGuide()
        playJob = scope.launch {
            streams = withContext(Dispatchers.Default) { findStreams(channel) }
            _state.update { state ->
                state.copy(
                    sourceNames = streams.mapIndexed { index, stream ->
                        val name = (stream.name ?: stream.title)?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim()
                        listOf(name ?: "Fonte ${index + 1}", stream.addonName).distinct().joinToString(" · ")
                    }
                )
            }
            openStream()
        }
    }

    private suspend fun findStreams(channel: LiveChannel): List<StreamItem> {
        if (channel.directUrl != null || channel.youTubeId != null) {
            val stream = StreamItem(
                name = channel.name,
                url = channel.directUrl,
                ytId = channel.youTubeId,
                addonName = "Lista pública",
                addonId = "house",
            )
            return listOfNotNull(attempt { YouTubeStreamResolver.Default.resolve(stream) }).filter(::isPlayable)
        }
        val owner = addons.firstOrNull { it.manifestUrl == channel.addonBaseUrl }
        val own = owner?.let { streamsOf(it, channel) }.orEmpty()
        if (own.isNotEmpty()) return own
        // Links can also come from another add-on, or be listed inside the channel's own details.
        val others = coroutineScope {
            addons.filter {
                it.manifestUrl != channel.addonBaseUrl &&
                    it.manifest?.supportsResource("stream", channel.type, channel.id) == true
            }.map { async { streamsOf(it, channel) } }.awaitAll().flatten()
        }
        if (others.isNotEmpty()) return others
        return attempt { MetaDetailsRepository.fetch(channel.type, channel.id, cacheResult = false) }
            ?.videos.orEmpty().flatMap { it.streams }.filter(::isPlayable)
    }

    private suspend fun streamsOf(addon: ManagedAddon, channel: LiveChannel): List<StreamItem> = attempt {
        StreamParser.parse(
            payload = fetchAddonResponseText(
                buildAddonResourceUrl(addon.manifestUrl, "stream", channel.type, channel.id),
            ),
            addonName = addon.displayTitle,
            addonId = addon.manifestUrl,
        ).filter(::isPlayable)
    }.orEmpty()

    private suspend fun <T> attempt(block: suspend () -> T): T? = withTimeoutOrNull(STREAM_TIMEOUT_MS) {
        try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            null
        }
    }

    private fun isPlayable(stream: StreamItem): Boolean =
        !stream.isTorrentStream && stream.playableDirectUrl != null

    private fun openStream() {
        val stream = streams.getOrNull(streamIndex)
        val url = stream?.playableDirectUrl
        if (url == null) {
            _state.update { it.copy(source = null, status = LiveStatus.FAILED) }
            return
        }
        token++
        _state.update {
            it.copy(
                source = LiveSource(
                    url = url,
                    headers = sanitizePlaybackHeaders(stream.behaviorHints.proxyHeaders?.request),
                    responseHeaders = sanitizePlaybackResponseHeaders(stream.behaviorHints.proxyHeaders?.response),
                    clearKeys = stream.behaviorHints.clearKeys,
                    streamType = stream.streamType,
                    token = token,
                ),
                sourceIndex = streamIndex,
                status = LiveStatus.SEARCHING,
            )
        }
    }

    fun onPlaying(source: LiveSource) {
        val state = _state.value
        if (state.source == source && state.status != LiveStatus.PLAYING) {
            _state.update { it.copy(status = LiveStatus.PLAYING) }
        }
    }

    /** The link stopped working: try the next one the add-ons returned. */
    fun onSourceFailed(source: LiveSource) {
        if (_state.value.source != source) return
        streamIndex++
        openStream()
    }

    fun chooseSource(index: Int) {
        if (index !in streams.indices) return
        streamIndex = index
        openStream()
    }

    fun retryChannel() {
        _state.value.current?.let(::play)
    }
}
