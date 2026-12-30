package com.nuvio.app.features.house

import com.nuvio.app.features.addons.httpGetText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Free channels by country and live cameras, from public lists:
 * github.com/Free-TV/IPTV and github.com/AidanWelch/OpenTrafficCamMap.
 */
internal object PublicChannels {
    private const val WORLD = "world:"
    private const val CAMERA = "camera:"
    private const val TRAFFIC = "traffic:"
    private const val MAX_TRAFFIC = 400
    private const val WORLD_URL = "https://raw.githubusercontent.com/Free-TV/IPTV/master/playlist.m3u8"
    private const val TRAFFIC_URL =
        "https://raw.githubusercontent.com/AidanWelch/OpenTrafficCamMap/master/cameras/USA.json"

    private val mutex = Mutex()
    private var world: Map<String, List<LiveChannel>>? = null

    suspend fun worldCategories(): List<LiveCategory> = world().keys
        .sortedWith(compareBy({ it != "Brasil" }, { it }))
        .map { LiveCategory(key = "$WORLD$it", name = it, group = LiveGroup.WORLD, external = "$WORLD$it") }

    fun cameraCategories(): List<LiveCategory> = CAMERAS.keys.map {
        LiveCategory(key = "$CAMERA$it", name = it, group = LiveGroup.CAMERAS, external = "$CAMERA$it")
    } + TRAFFIC_STATES.map { (state, label) ->
        LiveCategory(key = "$TRAFFIC$state", name = label, group = LiveGroup.CAMERAS, external = "$TRAFFIC$state")
    }

    suspend fun load(external: String): List<LiveChannel>? = when {
        external.startsWith(WORLD) -> world()[external.removePrefix(WORLD)]
        external.startsWith(CAMERA) -> CAMERAS[external.removePrefix(CAMERA)]?.map { (name, id) ->
            LiveChannel(
                id = id,
                type = "tv",
                name = name,
                logo = "https://i.ytimg.com/vi/$id/mqdefault.jpg",
                program = null,
                addonBaseUrl = "camera",
                youTubeId = id,
            )
        }
        external.startsWith(TRAFFIC) -> traffic(external.removePrefix(TRAFFIC))
        else -> null
    }

    private suspend fun world(): Map<String, List<LiveChannel>> = mutex.withLock {
        world ?: withContext(Dispatchers.Default) { download(WORLD_URL)?.let(::parsePlaylist).orEmpty() }
            .also { if (it.isNotEmpty()) world = it }
    }

    private fun parsePlaylist(text: String): Map<String, List<LiveChannel>> {
        val result = LinkedHashMap<String, MutableList<LiveChannel>>()
        var info: String? = null
        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.startsWith("#EXTINF")) {
                info = line
            } else if (line.startsWith("http")) {
                val header = info ?: return@forEach
                info = null
                val group = attribute(header, "group-title") ?: return@forEach
                if (group.startsWith("VOD")) return@forEach
                val country = COUNTRIES[group] ?: group
                val name = attribute(header, "tvg-name") ?: header.substringAfterLast(',').trim()
                val youTube = YOUTUBE_ID.find(line)?.groupValues?.get(1)
                if (youTube == null && line.contains("youtube.com")) return@forEach
                result.getOrPut(country) { mutableListOf() } += LiveChannel(
                    id = line,
                    type = "tv",
                    name = name,
                    logo = attribute(header, "tvg-logo"),
                    program = null,
                    addonBaseUrl = "public",
                    directUrl = line.takeIf { youTube == null },
                    youTubeId = youTube
                )
            }
        }
        return result.mapValues { (_, channels) -> channels.distinctBy { it.key } }
    }

    private fun attribute(header: String, name: String): String? =
        Regex("$name=\"([^\"]*)\"").find(header)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }

    private suspend fun traffic(state: String): List<LiveChannel>? = withContext(Dispatchers.Default) {
        val text = download(TRAFFIC_URL) ?: return@withContext null
        val counties = parseObject(text)?.child(state) ?: return@withContext null
        val channels = mutableListOf<LiveChannel>()
        counties.forEach { (county, node) -> collectCameras(node, county, channels) }
        channels.distinctBy { it.key }.take(MAX_TRAFFIC)
    }

    private fun collectCameras(node: JsonElement, county: String, into: MutableList<LiveChannel>) {
        when (node) {
            is JsonArray -> node.filterIsInstance<JsonObject>().forEach { camera ->
                if (camera.text("format") != "M3U8") return@forEach
                val url = camera.text("url")?.takeIf { it.startsWith("http") } ?: return@forEach
                into += LiveChannel(
                    id = url,
                    type = "tv",
                    name = camera.text("description") ?: county,
                    logo = null,
                    program = county,
                    addonBaseUrl = "camera",
                    directUrl = url,
                )
            }
            is JsonObject -> node.values.forEach { collectCameras(it, county, into) }
            else -> Unit
        }
    }

    private suspend fun download(url: String): String? = try {
        httpGetText(url).takeIf { it.isNotBlank() }
    } catch (error: CancellationException) {
        throw error
    } catch (_: Throwable) {
        null
    }

    private val CAMERAS: Map<String, List<Pair<String, String>>> = mapOf(
        "Brasil" to listOf(
            "Copacabana, Rio de Janeiro" to "1wHvXwpc1Kk",
            "Copacabana, vista panorâmica" to "Bz9Hkrk1NcY",
            "Arraial do Cabo, RJ" to "Lphei3ftzIc",
            "Praia do Forte, Cabo Frio" to "JcQoKSXE2lw",
            "Balneário Camboriú, Av. Atlântica" to "XQ9MBlM0kCU",
            "Balneário Camboriú, câmera 2" to "oDyk_-FQ3Ac",
            "Bombinhas, SC" to "WkM6SODIRx4",
            "Porto de Galinhas, PE" to "Nf2l84pYsCw",
            "Ponta Negra, Manaus" to "xt5k4nWXOEc",
            "Guarujá, Pitangueiras" to "qM1f082SLHI",
            "Guarujá, Pitangueiras câmera 2" to "q5jrRV0Tc-Y",
            "Guarujá, Enseada" to "v5Y6WsD577M",
            "Praia Grande, Canto do Forte" to "9W0PELeFnUw",
            "Praia Grande, Ocian" to "N_UQicZLqv8",
            "Ubatuba, Tenório" to "E3W_tfPwLPc",
            "Ubatuba, Praia Grande" to "bFPQwoGBXOM",
            "Câmeras pelo Brasil" to "Od2LSCRtWz8",
        ),
        "Pelo mundo" to listOf(
            "Times Square, Nova York" to "ZxCeWQ3Lcig",
            "Times Square, cruzamento" to "KHy_n-EMWY8",
            "Dublin, Irlanda" to "3nyPER2kzqk",
            "Veneza, Itália" to "a1mcaV3Sf9U",
            "Venice Beach, Los Angeles" to "EO_1LWqsCNE",
            "Volta ao mundo, SkylineWebcams" to "EFum1rGUdkk",
            "Volta ao mundo, earthTV" to "HfgIFGbdGJ0",
            "Volta ao mundo, câmeras variadas" to "i10aOLMK76k",
        ),
    )

    private val YOUTUBE_ID = Regex("youtube\\.com/watch\\?v=([A-Za-z0-9_-]{11})")
    private val TRAFFIC_STATES = listOf(
            "California" to "Trânsito: Califórnia",
            "Hawaii" to "Trânsito: Havaí",
            "Tennessee" to "Trânsito: Tennessee",
            "Delaware" to "Trânsito: Delaware"
        )
    private val COUNTRIES = mapOf(
            "Albania" to "Albânia", "Argentina" to "Argentina", "Armenia" to "Armênia", "Australia" to "Austrália",
            "Austria" to "Áustria", "Azerbaijan" to "Azerbaijão", "Belarus" to "Belarus", "Belgium" to "Bélgica",
            "Bosnia and Herzegovina" to "Bósnia", "Brazil" to "Brasil", "Bulgaria" to "Bulgária",
            "Business" to "Mundial: Negócios", "Canada" to "Canadá", "Chad" to "Chade", "Chile" to "Chile",
            "China" to "China", "Croatia" to "Croácia", "Cyprus" to "Chipre", "Czech Republic" to "Tchéquia",
            "Denmark" to "Dinamarca", "Documentaries (AR)" to "Mundial: Documentários (árabe)",
            "Documentaries (EN)" to "Mundial: Documentários (inglês)", "Dominican Republic" to "Rep. Dominicana",
            "Egypt" to "Egito", "Estonia" to "Estônia", "Faroe Islands" to "Ilhas Faroé", "Finland" to "Finlândia",
            "France" to "França", "Georgia" to "Geórgia", "Germany" to "Alemanha", "Greece" to "Grécia",
            "Greenland" to "Groenlândia", "Hungary" to "Hungria", "Iceland" to "Islândia", "India" to "Índia",
            "Indonesia" to "Indonésia", "Iran" to "Irã", "Iraq" to "Iraque", "Ireland" to "Irlanda",
            "Italy" to "Itália", "Kazakhstan" to "Cazaquistão", "Kenya" to "Quênia", "Korea" to "Coreia do Sul",
            "Latvia" to "Letônia", "Lebanon" to "Líbano", "Lithuania" to "Lituânia", "Luxembourg" to "Luxemburgo",
            "Mexico" to "México", "Moldova" to "Moldávia", "Monaco" to "Mônaco", "Mongolia" to "Mongólia",
            "Music (EN)" to "Mundial: Música", "Netherlands" to "Holanda", "News" to "Mundial: Notícias",
            "News (AR)" to "Mundial: Notícias (árabe)", "News (ES)" to "Mundial: Notícias (espanhol)",
            "Nigeria" to "Nigéria", "North Korea" to "Coreia do Norte", "North Macedonia" to "Macedônia do Norte",
            "Norway" to "Noruega", "Paraguay" to "Paraguai", "Poland" to "Polônia", "Qatar" to "Catar",
            "Romania" to "Romênia", "Russia" to "Rússia", "Saudi Arabia" to "Arábia Saudita", "Serbia" to "Sérvia",
            "Slovakia" to "Eslováquia", "Slovenia" to "Eslovênia", "Somalia" to "Somália", "Spain" to "Espanha",
            "Sweden" to "Suécia", "Switzerland" to "Suíça", "Trinidad" to "Trinidad e Tobago", "Turkey" to "Turquia",
            "Turkmenistan" to "Turcomenistão", "UK" to "Reino Unido", "USA" to "Estados Unidos", "Ukraine" to "Ucrânia",
            "United Arab Emirates" to "Emirados Árabes", "Weather" to "Mundial: Tempo", "日本 / Japan" to "Japão"
        )
}
