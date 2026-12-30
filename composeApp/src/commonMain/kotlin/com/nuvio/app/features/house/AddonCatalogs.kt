package com.nuvio.app.features.house

import com.nuvio.app.features.addons.AddonCatalog
import com.nuvio.app.features.addons.AddonExtraProperty
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.catalog.CatalogPage
import com.nuvio.app.features.catalog.fetchCatalogPage
import com.nuvio.app.features.catalog.supportsPagination
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

private const val REQUEST_TIMEOUT_MS = 20_000L

internal fun AddonCatalog.genreExtra(): AddonExtraProperty? =
    extra.firstOrNull { it.name.equals("genre", ignoreCase = true) }

private fun AddonCatalog.requires(name: String): Boolean =
    extra.any { it.isRequired && it.name.equals(name, ignoreCase = true) } ||
        extraRequired.any { it.equals(name, ignoreCase = true) }

private fun AddonCatalog.required(): Set<String> =
    (extra.filter { it.isRequired }.map { it.name } + extraRequired).map { it.lowercase() }.toSet()

/** The genre to ask for when the list cannot be opened without one. */
internal fun AddonCatalog.defaultGenre(): String? =
    if (requires("genre")) genreExtra()?.let { it.defaultValue ?: it.options.firstOrNull() } else null

/** Opens without the person typing or choosing anything. */
internal fun AddonCatalog.opensAlone(): Boolean =
    (required() - setOf("skip", "genre")).isEmpty() && (!requires("genre") || defaultGenre() != null)

/** Null on error or timeout. */
internal suspend fun readCatalog(
    addon: ManagedAddon,
    catalog: AddonCatalog,
    genre: String?,
    skip: Int?,
    fresh: Boolean = false,
): CatalogPage? = withTimeoutOrNull(REQUEST_TIMEOUT_MS) {
    try {
        fetchCatalogPage(
            manifestUrl = addon.manifestUrl,
            type = catalog.type,
            catalogId = catalog.id,
            genre = genre ?: catalog.defaultGenre(),
            skip = skip,
            forceRefresh = fresh,
        )
    } catch (error: CancellationException) {
        throw error
    } catch (_: Throwable) {
        null
    }
}

internal fun mergeItems(known: List<MetaPreview>, next: List<MetaPreview>): List<MetaPreview> =
    (known + next).distinctBy { it.stableKey() }

/** Channels that the installed add-ons list. */
internal object AddonChannels {
    private const val MAX_PAGES = 15
    private const val MAX_GENRES = 60
    private val LIVE_TYPES = setOf("tv", "channel", "channels", "live", "iptv")

    fun categories(addons: List<ManagedAddon>): List<LiveCategory> = addons.flatMap { addon ->
        addon.manifest?.catalogs.orEmpty()
            .filter { it.type.lowercase() in LIVE_TYPES }
            .flatMap { catalog -> categoriesOf(addon, catalog) }
    }.distinctBy { it.key }

    private fun categoriesOf(addon: ManagedAddon, catalog: AddonCatalog): List<LiveCategory> {
        if ((catalog.required() - setOf("skip", "genre")).isNotEmpty()) return emptyList()
        val base = "${addon.manifestUrl}|${catalog.type}|${catalog.id}"
        return buildList {
            if (!catalog.requires("genre")) {
                add(LiveCategory(base, catalog.name.ifBlank { addon.displayTitle }, addon, catalog))
            }
            catalog.genreExtra()?.options.orEmpty().filter { it.isNotBlank() }.take(MAX_GENRES).forEach { option ->
                add(LiveCategory("$base|$option", option, addon, catalog, option))
            }
        }
    }

    /** Null when nothing could be read. [onPage] receives everything read so far. */
    suspend fun load(category: LiveCategory, onPage: (List<LiveChannel>) -> Unit = {}): List<LiveChannel>? {
        val addon = category.addon ?: return null
        val catalog = category.catalog ?: return null
        var items = emptyList<MetaPreview>()
        var channels: List<LiveChannel>? = null
        var skip: Int? = null
        for (page in 0 until MAX_PAGES) {
            val next = readCatalog(addon, catalog, category.genre, skip) ?: break
            val merged = mergeItems(items, next.items)
            val grew = merged.size > items.size
            items = merged
            val read = items.map { item ->
                LiveChannel(
                    id = item.id,
                    type = item.type,
                    name = item.name,
                    logo = item.logo ?: item.poster,
                    program = (item.releaseInfo ?: item.description)
                        ?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim(),
                    addonBaseUrl = addon.manifestUrl,
                )
            }
            channels = read
            onPage(read)
            skip = next.nextSkip
            if (!catalog.supportsPagination() || !grew || skip == null) break
        }
        return channels
    }
}
