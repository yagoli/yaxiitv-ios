package com.nuvio.app.features.house

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nuvio.app.features.addons.AddonCatalog
import com.nuvio.app.features.addons.ManagedAddon
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

@Immutable
@Serializable
data class LiveChannel(
    val id: String,
    val type: String,
    val name: String,
    val logo: String? = null,
    val program: String? = null,
    val addonBaseUrl: String,
    /** Set for channels of the public lists, which need no add-on to find the link. */
    val directUrl: String? = null,
    val youTubeId: String? = null,
    /** What comes after [program], with its time. */
    val next: String? = null,
) {
    val key: String get() = "$addonBaseUrl|$type|$id"
}

enum class LiveGroup(val label: String) {
    MINE("Meus canais"),
    WORLD("Por país"),
    CAMERAS("Câmeras"),
}

@Immutable
data class LiveCategory(
    val key: String,
    val name: String,
    val addon: ManagedAddon? = null,
    val catalog: AddonCatalog? = null,
    val genre: String? = null,
    val group: LiveGroup = LiveGroup.MINE,
    /** Name of the list in [PublicChannels]. */
    val external: String? = null,
) {
    val isRemote: Boolean get() = catalog != null || external != null
}

@Immutable
data class LiveSource(
    val url: String,
    val headers: Map<String, String>,
    val responseHeaders: Map<String, String>,
    val clearKeys: String?,
    val streamType: String?,
    /** Changes on every request, so the same link can be opened again. */
    val token: Long,
)

enum class LiveStatus { IDLE, SEARCHING, PLAYING, FAILED }

@Immutable
data class LiveUiState(
    val categories: List<LiveCategory> = emptyList(),
    val categoriesLoaded: Boolean = false,
    val selectedCategoryKey: String? = null,
    val channels: List<LiveChannel> = emptyList(),
    val channelsLoading: Boolean = false,
    val channelsFailed: Boolean = false,
    val favorites: Set<String> = emptySet(),
    val sorted: Boolean = false,
    val current: LiveChannel? = null,
    val source: LiveSource? = null,
    val status: LiveStatus = LiveStatus.IDLE,
    val sourceNames: List<String> = emptyList(),
    val sourceIndex: Int = 0,
) {
    val selectedCategory: LiveCategory? get() = categories.firstOrNull { it.key == selectedCategoryKey }

    fun numberOf(channel: LiveChannel?): Int? =
        channels.indexOfFirst { it.key == channel?.key }.takeIf { it >= 0 }?.plus(1)
}

/** State shared between the tabs and the live screen. */
internal object HouseChrome {
    /** True while a channel fills the screen, so the tabs get out of the way. */
    var fullscreen by mutableStateOf(false)
}

/** Favorites, hidden channels and the last channel, kept only on this device. */
internal object LiveStore {
    var favorites: List<LiveChannel> by StoredChannels("favorites")
    var hidden: List<LiveChannel> by StoredChannels("hidden")

    /** Most recent first. The second entry is the "previous channel". */
    var recent: List<LiveChannel> by StoredChannels("recent")

    var sorted: Boolean
        get() = HouseStorage.load("sorted") == "true"
        set(value) = HouseStorage.save("sorted", value.toString())

    var categoryKey: String?
        get() = HouseStorage.load("category")
        set(value) = HouseStorage.save("category", value.orEmpty())
}

private class StoredChannels(private val key: String) {
    private var known: List<LiveChannel>? = null

    operator fun getValue(owner: Any?, property: Any?): List<LiveChannel> = known ?: runCatching {
        houseJson.decodeFromString<List<LiveChannel>>(HouseStorage.load(key) ?: "[]")
    }.getOrDefault(emptyList()).also { known = it }

    operator fun setValue(owner: Any?, property: Any?, value: List<LiveChannel>) {
        known = value
        HouseStorage.save(key, houseJson.encodeToString(value))
    }
}
