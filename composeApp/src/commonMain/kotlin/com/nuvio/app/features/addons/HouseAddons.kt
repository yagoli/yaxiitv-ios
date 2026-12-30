package com.nuvio.app.features.addons

import com.nuvio.app.features.house.readBundledAddons

/** The family's add-ons, always installed. They can be turned off in settings, not lost. */
internal val houseAddonUrls: List<String> by lazy {
    val family = readBundledAddons().split(Regex("\\s+"))
        .filter { it.isNotBlank() }
        .map { it.replaceFirst("stremio://", "https://") }
    (family + listOf("https://v3-cinemeta.strem.io", "https://anime-kitsu.strem.fun"))
        .map(::ensureManifestSuffix)
        .distinct()
}
