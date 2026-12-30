package com.nuvio.app.features.house

/** Makes "BR | ESPN 2 FHD [H265]" and "ESPN 2" the same channel. */
internal object ChannelNames {
    private val ASIDE = Regex("\\[[^\\]]*\\]|\\([^)]*\\)|^[^/|]{3,30}/[A-Z]{2}\\s+")
    private val NOISE = setOf(
        "hd", "fhd", "sd", "uhd", "4k", "hevc", "h264", "h265", "full", "ultra", "tv", "br",
        "alternativo", "alt", "opcao", "backup"
    )
    private val NETWORKS = mapOf(
        "globo" to setOf("news", "play", "internacional"),
        "record" to setOf("news"),
        "band" to setOf("news", "sports"),
        "sbt" to setOf("news")
    )
    private val ALIASES = mapOf(
        "premiereclubes" to "premiere", "premiere1" to "premiere", "sportv1" to "sportv", "espn1" to "espn",
        "espnbrasil" to "espn", "redetv" to "rede", "universaltv" to "universal", "cartoon" to "cartoonnetwork",
        "paramountnetwork" to "paramount", "historia" to "history", "tntserie" to "tntseries"
    )
    private val MARKS = Regex("[\u0300-\u036f]+")
    private val SEPARATORS = Regex("[^a-z0-9]+")
    private val PRETTY_NOISE = Regex("\\s+(HD|FHD|SD)?\\s*[²³]*\\s*$")
    private const val ACCENTED = "áàâãäåāăąçćčďéèêëēėęěíìîïīįłñńňóòôõöøōőřśšşťúùûüūůűýÿžźżº"
    private const val PLAIN = "aaaaaaaaacccdeeeeeeeeiiiiiilnnnoooooooorssstuuuuuuuyyzzzo"

    fun plain(text: String): String {
        val lower = text.lowercase()
        val plain = buildString(lower.length) {
            lower.forEach { char ->
                val index = if (char.code < 128) -1 else ACCENTED.indexOf(char)
                append(if (index >= 0) PLAIN[index] else char)
            }
        }
        return plain.replace(MARKS, "").replace("+", " plus ").replace(SEPARATORS, " ").trim()
    }

    fun key(name: String): String = makeKey(name)

    fun pretty(name: String): String = name.replace(ASIDE, "").replace(PRETTY_NOISE, "").trim().ifEmpty { name }

    private fun makeKey(name: String): String {
        val text = plain(name.replace(ASIDE, " ")).ifEmpty { plain(name) }
        var words = text.split(' ').filter { it.isNotEmpty() }
        words = words.filterNot { it in NOISE }.ifEmpty { words }
        if (words.size > 1 && words[0] == "rede" && words[1] in NETWORKS) words = words.drop(1)
        // Local stations ("Globo SP", "Record Rio") follow the network.
        val others = NETWORKS[words.firstOrNull()]
        if (others != null && words.getOrNull(1) !in others) return words[0]
        val joined = words.joinToString("")
        val short = joined.removeSuffix("channel").ifEmpty { joined }
        return ALIASES[short] ?: short
    }
}
